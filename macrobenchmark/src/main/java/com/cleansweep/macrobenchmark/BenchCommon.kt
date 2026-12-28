package com.cleansweep.macrobenchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

const val TARGET_PACKAGE = "com.cleansweep"
const val TIMEOUT_MS = 30_000L
const val SCAN_TIMEOUT_MS = 600_000L // 10 min: scansione 10k a cache fredda

// Titolo risultati reale (plurals scan_result_title):
// "Scan Result (1 group)" / "Scan Result (N groups)".
val SCAN_RESULT_TITLE: Pattern = Pattern.compile("Scan Result \\(\\d+ groups?\\)")

/** Attende un testo visibile; fallisce con contesto azionabile. */
fun MacrobenchmarkScope.waitForText(text: String, timeoutMs: Long = TIMEOUT_MS) {
    check(device.wait(Until.hasObject(By.text(text)), timeoutMs)) {
        "Testo '$text' non apparso entro ${timeoutMs}ms. " +
            "Controllare: locale en-US, onboarding completato, dataset presente."
    }
}

fun MacrobenchmarkScope.clickText(text: String, timeoutMs: Long = TIMEOUT_MS) {
    waitForText(text, timeoutMs)
    device.findObject(By.text(text)).click()
    device.waitForIdle()
}

/**
 * Reset cache fredda senza perdere onboarding/configurazione.
 * Richiede build benchmark debuggable (run-as). Cancella cache hash/pHash/
 * risultati (DB cleansweep_db) e cache Coil; NON tocca DataStore/prefs.
 * Nota: azzera anche cestino e folder cache — solo su device benchmark.
 */
fun MacrobenchmarkScope.resetColdCaches() {
    device.executeShellCommand("am force-stop $TARGET_PACKAGE")
    device.executeShellCommand(
        "run-as $TARGET_PACKAGE rm -rf cache/image_cache " +
            "databases/cleansweep_db databases/cleansweep_db-journal " +
            "databases/cleansweep_db-wal databases/cleansweep_db-shm"
    )
}

/** Avvia MainActivity e attende la session setup ("Start Session"). */
fun MacrobenchmarkScope.startAndWaitHome() {
    startActivityAndWait()
    waitForText("Start Session")
}
