/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 */

package com.cleansweep.ui.screens.swiper

/** Decisione semantica di uno swipe orizzontale, indipendente dal lato. */
enum class SwiperDecision { KEEP, DELETE }

/** Lato fisico dello swipe. */
enum class SwipeDirection { LEFT, RIGHT }

/**
 * Unica fonte di verita' per il significato di uno swipe.
 *
 * Senza inversione: sinistra = DELETE, destra = KEEP (comportamento
 * storico di CleanSweep). Con [invertSwipe] i due lati si scambiano.
 * Overlay, colori e azioni di accessibilita' devono derivare da qui,
 * mai reinterpretare il booleano in proprio: e' la classe di bug che in
 * Cleanify invertiva i pulsanti Keep/Delete rispetto all'icona mostrata.
 */
object SwipeMapping {

    fun swipeAction(direction: SwipeDirection, invertSwipe: Boolean): SwiperDecision =
        when (direction) {
            SwipeDirection.LEFT ->
                if (invertSwipe) SwiperDecision.KEEP else SwiperDecision.DELETE
            SwipeDirection.RIGHT ->
                if (invertSwipe) SwiperDecision.DELETE else SwiperDecision.KEEP
        }
}
