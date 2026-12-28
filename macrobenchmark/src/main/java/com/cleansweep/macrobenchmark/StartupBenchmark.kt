package com.cleansweep.macrobenchmark

import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.StartupMode
import androidx.benchmark.macro.StartupTimingMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StartupBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    @Test fun startupCold() = startup(StartupMode.COLD)
    @Test fun startupWarm() = startup(StartupMode.WARM)
    @Test fun startupHot() = startup(StartupMode.HOT)

    private fun startup(mode: StartupMode) {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(
                StartupTimingMetric(),
                FrameTimingMetric(),
                MemoryUsageMetric(MemoryUsageMetric.Mode.Max)
            ),
            compilationMode = CompilationMode.Partial(
                CompilationMode.Partial.WarmupMode.BaselineProfile
            ),
            startupMode = mode,
            iterations = 10,
            setupBlock = {
                // Dataset presente e onboarding fatto: lo startup misurato
                // include indicizzazione proattiva e caricamento cartelle.
                pressHome()
            }
        ) {
            startAndWaitHome()
        }
    }
}
