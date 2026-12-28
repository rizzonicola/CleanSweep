# PERF — harness benchmark e log prestazioni

Stato: harness **preparato, non eseguito**. Nessun numero in questo file
è misurato; le soglie sono budget da ritarare sulla prima baseline reale.
Metodo: misurare prima, un bottleneck alla volta, tenere solo ciò che
supera la varianza tra run, revert altrimenti, loggare ogni tentativo.

Grounding (bonifica CleanSweep): `applicationId = "com.cleansweep"`,
compileSdk/targetSdk 36, minSdk 29, activity
`com.cleansweep.ui.MainActivity`, deep link duplicati
`app://com.cleansweep/duplicates_graph` (non-BROWSABLE, package
esplicito), DB Room `cleansweep_db`, testi EN "Duplicate Finder" /
"Start Scan" / "Scan Result (N groups)" / "Start Session".
Nessun `testTag` in UI: selettori testuali EN, device in locale en-US.

## 0. Regole di misura

- **Device**: uno medio reale (classe Pixel 7a / Galaxy A54), mai solo
  emulatore; dichiarare modello, SoC, RAM, Android, refresh rate,
  batteria > 50%, non in carica per le misure energia, luminosità fissa.
- **Build**: tipo `benchmark` (release + minify/shrink, firma debug,
  `debuggable = true` solo per profiling; mai distribuita). Stesso APK
  per baseline e confronto, salvo la singola modifica sotto test.
- **Dataset**: sintetico deterministico (§2), taglie 1k / 10k / 50k;
  scenario principale **10.000 foto**. Identico tra run: hash del
  manifest registrato nel log.
- **Cache**: ogni misura dichiara fredda (DB + cache Coil svuotate, §3)
  o calda. Mai confrontare fredda contro calda.
- **Ripetizioni**: startup ≥ 10, scansioni ≥ 5, scroll ≥ 5. Riportare
  **mediana e MAD/IQR**. Un miglioramento conta solo se
  `|Δ mediana| > 2 × MAD baseline` **e** sopra la soglia minima (§6).
- **Condizioni**: airplane mode, animazioni scala 1.0, onboarding con
  All Files Access concesso una volta (§3), dataset già indicizzato da
  MediaStore prima della prima misura.
- **Correttezza prima del numero**: ogni scansione verifica i gruppi
  attesi dal manifest. Più veloce con gruppi diversi = **fallimento**.
- **Sicurezza**: gli scenari non toccano mai delete/apply; device
  dedicato o profilo secondario, mai la libreria reale. A fine swiper
  abbandonare la sessione senza confermare.

## 1. Integrazione richiesta (non ancora applicata)

Il modulo `macrobenchmark/` esiste ma **non** è incluso nella build.
Per attivarlo servono, in commit separati e dichiarati:

1. `settings.gradle.kts`: aggiungere `include(":macrobenchmark")`.
2. `app/build.gradle.kts`: build type dedicato e profileinstaller:

   ```kotlin
   // dentro android { buildTypes { ... } }
   create("benchmark") {
       initWith(getByName("release"))
       signingConfig = signingConfigs.getByName("debug")
       isDebuggable = true // solo profiling locale, mai distribuire
       matchingFallbacks += listOf("release")
   }
   // dependencies { implementation("androidx.profileinstaller:profileinstaller:1.4.1") }
   ```

3. Verificare/pinnare le versioni in `macrobenchmark/build.gradle.kts`
   (benchmark-macro-junit4, uiautomator, junit ext) al momento
   dell'adozione: sono esempi noti, non "ultime".
4. Trace section nell'app (`androidx.tracing:tracing-ktx`,
   `trace("nome") { ... }`), in commit separato **prima** della
   baseline, così baseline e confronto le contengono entrambe:

   | Sezione | Dove |
   |---|---|
   | `scan.inventory` | inventario MediaStore/filesystem |
   | `scan.hashExact` | `DuplicateFinderUseCase` hashing |
   | `scan.groupSimilar` | `SimilarFinderUseCase` grouping |
   | `cache.loadHashes` | caricamento cache Room |
   | `thumb.decode` | decode thumbnail Coil |
   | `indexer.run` | `ProactiveIndexer` |
   | `swiper.decide` | applicazione decisione swipe |

Comandi futuri (solo con approvazione, su device dedicato):

```bash
./gradlew :macrobenchmark:connectedBenchmarkAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.cleansweep.macrobenchmark.StartupBenchmark
# output JSON + trace in macrobenchmark/build/outputs/connected_android_test_additional_output/
```

Opzionale dopo le baseline: Baseline Profile
(`androidx.baselineprofile`) sui percorsi startup → session setup →
swiper e duplicati. È un'ottimizzazione come le altre: baseline prima,
misura dopo, revert se entro la varianza.

## 2. Dataset sintetico

Generatore solo-stdlib: `macrobenchmark/tools/gen_dataset.py`
(PNG scritti a mano, seme fisso, manifest JSON con ground truth).

```bash
python3 macrobenchmark/tools/gen_dataset.py --count 10000 --out ./bench-dataset --seed 42
adb push bench-dataset/CleanSweepBench /sdcard/Pictures/
adb shell cmd content call --uri content://media \
  --method scan_volume --arg external_primary   # verificare sul device
adb shell 'ls /sdcard/Pictures/CleanSweepBench | wc -l'  # = manifest count
```

Composizione 10k: 7.000 uniche (1024×768…4000×3000), 1.500 copie
esatte in gruppi da 2–4, 1.000 simili, 300 stessa-size, 100 grandi
8000×6000, 50 corrotte, resto WAV/txt. Onestà: PNG sintetici ≠ JPEG
reali; confronti tra run validi, numeri assoluti da confermare con un
dataset JPEG reale anonimizzato. Video fuori dal dataset stdlib:
eventuale dataset separato dichiarato (ffmpeg, clip 4K).

## 3. Preparazione stato app e reset

```bash
adb shell setprop persist.sys.locale en-US && adb reboot
adb install -r app/build/outputs/apk/benchmark/app-benchmark.apk
adb shell appops set --uid com.cleansweep MANAGE_EXTERNAL_STORAGE allow
```

Poi **una volta a mano**: onboarding, scansione duplicati su sole
immagini con cartella dataset in scope, sessione swiper salvata sulla
cartella dataset. Da qui in poi **mai** `pm clear` tra le iterazioni.

Reset cache fredda (build debuggable, `run-as`; non tocca
DataStore/prefs; azzera anche cestino e folder cache: solo device
benchmark, da dichiarare nel log):

```bash
adb shell run-as com.cleansweep rm -rf cache/image_cache \
  databases/cleansweep_db databases/cleansweep_db-journal \
  databases/cleansweep_db-wal databases/cleansweep_db-shm
adb shell am force-stop com.cleansweep
```

## 4. Scenari

| Scenario | Classe | Note |
|---|---|---|
| Startup cold/warm/hot | `StartupBenchmark` | 10 iterazioni, TTID/TTFD, frame, memoria |
| Scansione duplicati 10k fredda/calda | `DuplicateScanBenchmark` | deep link, trace section, PowerMetric, timeout 10 min |
| Swiper swipe + scroll | `SwiperBenchmark` | 30 swipe alternati, mai applicare decisioni |

Micro-benchmark separati (macro è lo strumento sbagliato): grouping
similarità JVM con pHash sintetici 10k/50k; query Room strumentate con
50k righe + `EXPLAIN QUERY PLAN`; hashing strumentato 1k con worker
1/2/4/8. Dipendenze nuove (kotlinx-benchmark/JMH) da decidere a parte.

## 5. Metriche baseline da registrare

| Metrica | Strumento |
|---|---|
| TTID/TTFD mediana+MAD | StartupTimingMetric |
| Frame p50/p90/p95/p99, jank % | FrameTimingMetric |
| Tempo scansione fredda/calda + fasi | wall clock + TraceSectionMetric |
| Picco memoria | MemoryUsageMetric (Max) |
| Energia scansione, durata WakeLock | PowerMetric o `dumpsys batterystats` |
| Cache Coil su disco | `run-as com.cleansweep du -sh cache/image_cache` |
| APK per ABI + breakdown | APK Analyzer / `apkanalyzer apk summary` |
| Gruppi exact/similar vs manifest | verifica a ogni baseline (gate) |
| Run worker indicizzazione per avvio | `dumpsys jobscheduler` / log |

Scheda baseline obbligatoria: data, commit, device, Android, dataset
count + manifest SHA-256, stato cache, iterazioni, mediana/MAD, link a
JSON/trace grezzi. Senza scheda, il numero non esiste.

## 6. Soglie di accettazione (budget provvisori)

Budget assoluto = regressione oltre blocca; guadagno minimo = sotto si
reverta anche se "positivo". Da ritarare sulla prima baseline.

| Scenario | Budget (device medio, 10k) | Guadagno minimo |
|---|---|---|
| Startup cold TTID | mediana ≤ 1.500 ms | ≥ 5% e > 2×MAD |
| Startup warm TTID | mediana ≤ 700 ms | ≥ 5% e > 2×MAD |
| Scansione fredda 10k | da baseline; regressione max +3% | ≥ 10% totale o ≥ 20% fase |
| Scansione calda 10k | ≤ 25% del tempo freddo | ≥ 10% |
| Swiper frame | p95 ≤ 16,7 ms (60 Hz), jank < 5% | p95 −10% o jank −2 punti |
| Picco memoria scansione | nessun OOM; regressione max +5% | −10% se obiettivo |
| Cache Coil disco | ≤ 256 MB (tetto unico) | gate |
| WakeLock scansione | ≤ 5 min/run, rilascio su stallo | gate |
| APK arm64-v8a | regressione max +1% | −2% se obiettivo |
| Energia scansione fredda | da baseline; regressione max +5% | ≥ 10% |

Regole: correttezza è un gate, non una metrica; neutro = revert; una
modifica per misura; stesse condizioni o si rifà la baseline.

## 7. Ordine ottimizzazioni e protocollo revert

Ordine consigliato (dalla bonifica già applicata, da verificare a
misura): hashing exact parallelo → loader Coil unico/tetto cache →
decode bounds-only → query cache scoped/indici → grouping similarità
→ indicizzazione con vincoli → WakeLock con tetto → inventario
streaming → filtri fuori da composizione → APK/dipendenze → log e
dispatcher. Molte sono già nel codice bonificato: la prima baseline
decide se restano (keep) o si revertano, una alla volta.

Protocollo: commit singolo isolato → stessa misura della baseline →
confronto mediana/MAD e soglie §6 → keep con numeri nel log, oppure
`git revert` e riga nel log con motivo. Un'idea morta non si riprova
senza nuovi dati. Cambio di comportamento visibile = serve anche
decisione esplicita sul trade-off, non solo il numero.

## 8. Limiti noti

- Selettori testuali fragili (nessun `testTag`): aggiungere
  `Modifier.testTag` ai CTA critici in commit separato e aggiornare
  `BenchCommon.kt`.
- Stato iniziale manuale: un `pm clear` accidentale invalida la
  sessione; dichiararlo nella scheda.
- PNG ≠ foto reali; le 48 MP PNG sono un limite superiore di memoria.
- PowerMetric richiede device supportato e batteria non in carica.
- Niente è stato eseguito: versioni, deep link, `run-as`, scan
  MediaStore e selettori vanno verificati alla prima esecuzione
  supervisionata, correggendo questo file con l'esito.

## Log

Device: <modello, SoC, RAM, Android> · Dataset: <count, manifest sha256>
Build: benchmark (release+minify, firma debug) · Locale en-US

| Data | Commit | Modifica | Scenario | Baseline med±MAD | Dopo med±MAD | Δ | Verdetto | Note |
|---|---|---|---|---|---|---|---|---|
| | | baseline | scan10kCold | | — | — | baseline | gruppi = manifest ☐ |
