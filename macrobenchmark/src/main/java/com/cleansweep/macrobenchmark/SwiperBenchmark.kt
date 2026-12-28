package com.cleansweep.macrobenchmark

import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SwiperBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    /**
     * Prerequisito manuale una tantum: sessione swiper configurata sulla
     * cartella CleanSweepBench e salvata, così "Start Session" entra
     * subito nella pila. Le decisioni NON vengono applicate: a fine
     * benchmark abbandonare la sessione, mai confermare cancellazioni.
     */
    @Test
    fun swiperSwipeFrames() {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(
                FrameTimingMetric(),
                MemoryUsageMetric(MemoryUsageMetric.Mode.Max)
            ),
            iterations = 5,
            setupBlock = { pressHome() }
        ) {
            startAndWaitHome()
            clickText("Start Session")
            device.waitForIdle()
            val w = device.displayWidth
            val h = device.displayHeight
            // 30 swipe orizzontali alternati sulla card centrale.
            repeat(30) { i ->
                val y = h / 2
                if (i % 2 == 0) {
                    device.swipe((w * 0.8).toInt(), y, (w * 0.2).toInt(), y, 12)
                } else {
                    device.swipe((w * 0.2).toInt(), y, (w * 0.8).toInt(), y, 12)
                }
                device.waitForIdle(2_000)
            }
            device.pressBack()
            device.waitForIdle()
            val scrollable = device.findObject(By.scrollable(true))
            scrollable?.let {
                it.setGestureMargin(device.displayWidth / 5)
                repeat(5) { _ -> it.scroll(Direction.DOWN, 0.8f) }
                repeat(5) { _ -> it.scroll(Direction.UP, 0.8f) }
            }
            device.waitForIdle()
        }
    }
}
