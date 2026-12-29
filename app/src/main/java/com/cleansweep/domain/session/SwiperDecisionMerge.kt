package com.cleansweep.domain.session

/** Decision families that can be pending for one swiper item. */
enum class SwiperDecisionKind {
    KEEP,
    DELETE,
    MOVE,
    SCREENSHOT,
    SCREENSHOT_DELETE
}

/**
 * Pure replacement rules for an explicit new decision on an item that
 * may already have one (for example after revisiting it from the
 * thumbnail strip). Merely revisiting never calls this: navigation
 * preserves every pending decision and skip. Only a new swipe, button,
 * folder choice or screenshot action replaces the conflicting family:
 *
 * - Keep/Delete are the latest primary verdict, so they replace an
 *   earlier Keep/Delete/Move and cancel a screenshot-and-delete.
 *   A plain screenshot conversion is independent and survives.
 * - Move replaces Keep/Delete/Move, while a screenshot conversion or
 *   screenshot-and-delete survives (the converted image is moved).
 * - Screenshot replaces an earlier conversion choice and preserves
 *   the primary verdict.
 * - Screenshot-and-delete replaces Keep/Delete and an earlier
 *   conversion, while a move survives for the converted image.
 *
 * Exact repeats are handled by the caller before merging, so repeating
 * the same verdict advances without rewriting its timestamp/order.
 */
object SwiperDecisionMerge {
    fun retainedExistingKinds(
        existingKinds: List<SwiperDecisionKind>,
        newKind: SwiperDecisionKind
    ): List<SwiperDecisionKind> = existingKinds.filter { existing ->
        when (newKind) {
            SwiperDecisionKind.KEEP,
            SwiperDecisionKind.DELETE ->
                existing == SwiperDecisionKind.SCREENSHOT

            SwiperDecisionKind.MOVE ->
                existing == SwiperDecisionKind.SCREENSHOT ||
                    existing == SwiperDecisionKind.SCREENSHOT_DELETE

            SwiperDecisionKind.SCREENSHOT ->
                existing == SwiperDecisionKind.KEEP ||
                    existing == SwiperDecisionKind.DELETE ||
                    existing == SwiperDecisionKind.MOVE

            SwiperDecisionKind.SCREENSHOT_DELETE ->
                existing == SwiperDecisionKind.MOVE
        }
    }
}
