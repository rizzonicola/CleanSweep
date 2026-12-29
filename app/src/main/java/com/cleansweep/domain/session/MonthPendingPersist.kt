package com.cleansweep.domain.session

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Process-wide coordination for saved month-pending writes (S2/R1).
 *
 * Jobs and generations are keyed by month: persisting, clearing or
 * redoing one month cancels/invalidates only that month's in-flight
 * write, never another month's flush. A global history reset is the
 * only operation that invalidates every month ([invalidateAll]).
 *
 * All actual DataStore writes (persist, scoped clear, global reset)
 * additionally run under one shared mutex via [withWriteLock], with
 * the generation check inside the lock: a write that was queued
 * before a clear/reset either lands before it (and is then cleared)
 * or is discarded by the generation check, so cleared decisions can
 * never resurrect. Shared across ViewModel instances and Settings,
 * because the previous instance's flush must serialize with a
 * re-entered month and with a reset from Settings (F1/R1).
 */
object MonthPendingPersist {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()

    private val lock = Any()
    private val jobs = mutableMapOf<String, Job>()
    private val monthGenerations = mutableMapOf<String, Int>()
    private var globalGeneration = 0

    /**
     * Sentinel key in [persistFailedMonths] for a failed GLOBAL reset:
     * it is not tied to one month, so only a successful global reset
     * clears it; a single month's write succeeding must not hide it.
     */
    const val GLOBAL_FAILURE_KEY = ""

    private val _persistFailedMonths = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Month keys whose last pending write/clear failed (RR3), plus
     * [GLOBAL_FAILURE_KEY] after a failed global reset. Per month on
     * purpose: the old single global flag was cleared by ANY month's
     * successful write, so a failed exit flush of month A vanished
     * silently as soon as the user swiped once in month B. A month
     * leaves the set only when a write/clear OF THAT MONTH succeeds
     * (or a global reset succeeds, clearing all). Shared so the
     * failure is still visible in home and when the user re-enters
     * the month with a fresh ViewModel; the UI toasts on entry/return
     * while it stays set, never once per swipe.
     */
    val persistFailedMonths: StateFlow<Set<String>> =
        _persistFailedMonths.asStateFlow()

    private val _persistFailed = MutableStateFlow(false)

    /** True while any month (or a global reset) has a failed write. */
    val persistFailed: StateFlow<Boolean> = _persistFailed.asStateFlow()

    private val persistFailedLock = Any()

    private fun updatePersistFailed(transform: (Set<String>) -> Set<String>) {
        // Lock so the derived boolean can never be assigned from a
        // stale read racing another month's mark/clear.
        synchronized(persistFailedLock) {
            _persistFailedMonths.update(transform)
            _persistFailed.value = _persistFailedMonths.value.isNotEmpty()
        }
    }

    /** [monthKey] null = global reset failure (see [GLOBAL_FAILURE_KEY]). */
    fun markPersistFailed(monthKey: String? = null) {
        updatePersistFailed { it + (monthKey ?: GLOBAL_FAILURE_KEY) }
    }

    /**
     * [monthKey] null = global reset succeeded: every failure is
     * cleared. With a month key, only that month's failure clears;
     * other months (and a global failure) stay visible.
     */
    fun markPersistSucceeded(monthKey: String? = null) {
        updatePersistFailed { failed ->
            if (monthKey == null) emptySet() else failed - monthKey
        }
    }

    /**
     * Whether a failure must be shown for [monthKey] (null = no month
     * context, e.g. home/folder session: any failure counts there,
     * home is where a failed exit flush surfaces). In a month session
     * only that month's failure (or a global one) counts, so another
     * month's failure does not toast over this month's swipes.
     */
    fun isPersistFailed(monthKey: String?): Boolean {
        val failed = _persistFailedMonths.value
        return if (monthKey == null) failed.isNotEmpty()
        else GLOBAL_FAILURE_KEY in failed || monthKey in failed
    }

    private val _resetEpoch = MutableStateFlow(0)

    /**
     * Global-reset generation (RR1), bumped by every [invalidateAll].
     * A swiper still alive in the back stack under Settings observes
     * it and drops its in-memory pending/decided state: without this,
     * its next decision would persist the whole pre-reset set under a
     * fresh token and resurrect exactly what the reset cleared. The
     * epoch is bumped when the reset STARTS (before the clear lands):
     * if the clear then fails, the session restarts clean in memory
     * while the saved decisions still restore on re-entry — the
     * fail-safe direction, and the failure is toasted by the reset.
     */
    val resetEpoch: StateFlow<Int> = _resetEpoch.asStateFlow()

    /** Generation snapshot for one month; see [isCurrent]. */
    class Token internal constructor(
        val monthKey: String,
        internal val monthGeneration: Int,
        internal val globalGeneration: Int
    )

    fun token(monthKey: String): Token = synchronized(lock) {
        Token(monthKey, monthGenerations[monthKey] ?: 0, globalGeneration)
    }

    /** False once [invalidate] (same month) or [invalidateAll] ran. */
    fun isCurrent(token: Token): Boolean = synchronized(lock) {
        token.globalGeneration == globalGeneration &&
            token.monthGeneration == (monthGenerations[token.monthKey] ?: 0)
    }

    /**
     * Launches [block] on the application-lifetime scope as the
     * pending write for [monthKey], cancelling the previous
     * not-yet-written job for the SAME month only (coalescing).
     * Other months' jobs are untouched.
     */
    fun launch(monthKey: String, block: suspend (Token) -> Unit): Job {
        val token = token(monthKey)
        val job = scope.launch(start = CoroutineStart.LAZY) { block(token) }
        val previous = synchronized(lock) { jobs.put(monthKey, job) }
        previous?.cancel()
        job.invokeOnCompletion {
            synchronized(lock) {
                if (jobs[monthKey] === job) jobs.remove(monthKey)
            }
        }
        job.start()
        return job
    }

    /**
     * Invalidates in-flight writes for [monthKey] only (apply/redo/
     * reset-pending of that month): bumps its generation and cancels
     * its job. Callers then clear under [withWriteLock].
     */
    fun invalidate(monthKey: String) {
        val job = synchronized(lock) {
            monthGenerations[monthKey] = (monthGenerations[monthKey] ?: 0) + 1
            jobs.remove(monthKey)
        }
        job?.cancel()
    }

    /**
     * Global reset: invalidates every month's in-flight writes and
     * bumps [resetEpoch] so a swiper alive in the back stack drops
     * its in-memory pre-reset pending/decided state (RR1).
     */
    fun invalidateAll() {
        val toCancel = synchronized(lock) {
            globalGeneration++
            val current = jobs.values.toList()
            jobs.clear()
            current
        }
        _resetEpoch.update { it + 1 }
        toCancel.forEach { it.cancel() }
    }

    /**
     * Waits for the in-flight write of [monthKey] (only that month),
     * including a replacement job scheduled while waiting, so a
     * re-entered month reads what the previous session flushed.
     */
    suspend fun join(monthKey: String) {
        while (true) {
            val job = synchronized(lock) { jobs[monthKey] } ?: return
            job.join()
            synchronized(lock) {
                if (jobs[monthKey] === job) jobs.remove(monthKey)
            }
        }
    }

    /** True while any month persist job is still in flight. */
    fun hasInFlight(): Boolean = synchronized(lock) { jobs.isNotEmpty() }

    /**
     * Waits for every in-flight month persist, including replacements
     * scheduled while waiting. Used before pending reconciliation so a
     * flush cannot land under the old month key after records moved.
     */
    suspend fun joinAll() {
        while (true) {
            val current = synchronized(lock) { jobs.values.toList() }
            if (current.isEmpty()) return
            current.forEach { it.join() }
        }
    }

    /**
     * Serializes one DataStore write against every other pending
     * write/clear/reset. NonCancellable once the lock is held: a
     * flush must land even if its caller went away; ordering against
     * a racing clear is then decided by the mutex + generation check
     * the caller performs inside [block].
     */
    suspend fun <T> withWriteLock(block: suspend () -> T): T =
        mutex.withLock { withContext(NonCancellable) { block() } }
}
