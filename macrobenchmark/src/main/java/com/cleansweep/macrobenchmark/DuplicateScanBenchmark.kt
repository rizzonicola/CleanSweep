package com.cleansweep.macrobenchmark

import android.content.Intent
import android.net.Uri
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MemoryUsageMetric
import androidx.benchmark.macro.PowerMetric
import androidx.benchmark.macro.TraceSectionMetric
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DuplicateScanBenchmark {
    @get:Rule val rule = MacrobenchmarkRule()

    /** Cache fredda: hash/pHash/Coil vuoti a ogni iterazione. */
    @Test fun scan10kCold() = scan(cold = true)

    /** Cache calda: nessuna pulizia, la scansione deve riusare la cache. */
    @Test fun scan10kWarm() = scan(cold = false)

    private fun scan(cold: Boolean) {
        rule.measureRepeated(
            packageName = TARGET_PACKAGE,
            metrics = listOf(
                // Richiedono trace section nell'app (docs/PERF.md §1);
                // se assenti, la metrica lo segnala: prerequisito non fatto.
                TraceSectionMetric("scan.inventory"),
                TraceSectionMetric("scan.hashExact"),
                TraceSectionMetric("scan.groupSimilar"),
                TraceSectionMetric("cache.loadHashes"),
                FrameTimingMetric(),
                MemoryUsageMetric(MemoryUsageMetric.Mode.Max),
                // Se non disponibile sulla versione pinnata/device:
                // rimuovere e misurare con dumpsys batterystats (PERF.md §5).
                PowerMetric(PowerMetric.Type.Battery())
            ),
            iterations = 5,
            setupBlock = {
                if (cold) resetColdCaches()
                pressHome()
            }
        ) {
            // Deep link reale: app://com.cleansweep/duplicates_graph
            // (manifest non-BROWSABLE, package esplicito).
            startActivityAndWait(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("app://com.cleansweep/duplicates_graph")
                ).setPackage(TARGET_PACKAGE)
            )
            waitForText("Duplicate Finder")
            clickText("Start Scan")
            check(
                device.wait(
                    Until.hasObject(By.text(SCAN_RESULT_TITLE)),
                    SCAN_TIMEOUT_MS
                )
            ) { "Scansione non completata entro timeout" }
            // Gate correttezza: gruppi trovati vs manifest del dataset,
            // da verificare a ogni baseline (docs/PERF.md §0/§5).
            // Qui si registra solo il raggiungimento dei risultati.
            // MAI toccare delete/apply in questo scenario.
            device.waitForIdle()
        }
    }
}
