# Changelog

Tutte le modifiche rilevanti di questo fork sono registrate qui.
Formato ispirato a [Keep a Changelog](https://keepachangelog.com/it/1.1.0/).

## [1.0.7] — 29 dicembre 2026

I tasti volume fisici non sono più intercettati dall'app (versionCode 8):
durante un video regolano il volume multimediale di sistema mostrando il
pannello laterale Android, e Volume Su toglie anche il mute del player,
che parte muto a ogni video. Nessuno slider nell'interfaccia: il livello
è quello di sistema, l'icona resta mute/non-mute.

## [1.0.6] — 29 dicembre 2026

Navigazione swiper strettamente sequenziale dalla posizione corrente
(versionCode 7): tornando indietro, ad esempio dalla foto 90 alla 80, e
facendo uno swipe, la sessione continua da 81, 82 e così via anche se già
decise, senza saltare al punto più avanzato raggiunto prima. Solo a fine
elenco si torna al primo elemento ancora da decidere; elementi già decisi o
saltati restano tali finché non vengono esplicitamente ridecisi. Pulsante
volume/mute e velocità video ora sempre leggibili sopra il video in ogni
tema.

## [1.0.5] — 29 dicembre 2026

Esclusi dalle liste media i file di codice/testo e altri non-media che
MediaStore classifica erroneamente come immagini o video: in particolare i
file TypeScript `.ts`, scambiati per video MP2TS, entrano solo con dimensioni
o durata video reali (versionCode 6). La stessa classificazione ora copre
anche cartelle e duplicati con formati prima assenti dallo scan su
filesystem (ad esempio AVIF, JXL, RAW, M4V, M2TS), in coerenza con la vista
per mese. Swipe avviabile fuori dal riquadro dell'immagine, nome file che
svanisce dopo circa tre secondi senza bloccare lo swipe sopra la pillola,
revisita di un elemento già deciso senza azzerare la decisione precedente,
ripresa esatta di sessione e review dopo chiusura dell'app o riavvio del
telefono, pulsanti della review sempre visibili anche con molti elementi e
preservazione dei nomi file con virgole nello stato salvato.

## [1.0.4] — 29 dicembre 2026

Home month-first con temi selezionabili (Classico predefinito), flusso di
completamento/redo per mese, decisioni in sospeso ripristinabili, caricamento
lazy, francese completo, Impostazioni compatte, controlli filtri/ordinamento
centrati, swipe lento fluido e raggruppamento per data di scatto/creazione
con sezione finale per gli elementi senza data affidabile (versionCode 5).
La release v1.0.3 ha distribuito il redesign senza aggiornare la versione
interna, rimasta 1.0.2 (versionCode 4).

## [1.0.2] — 28 dicembre 2026

Redesign stile Sponge/Cleanify (versionCode 4): scelta iniziale sessione
per mese o per cartella con filtri e ordinamento, striscia miniature con
stato decisioni e salto indietro, review finale con esclusioni prima di
applicare, default cestino e definitiva solo con conferma esplicita,
tema dark teal. Audit sicurezza/prestazioni/pulizia/stabilita' applicati.

## [1.0.1] — 28 dicembre 2026

Prima release pubblicata del fork bonificato:
[v1.0.1](https://github.com/rizzonicola/CleanSweep/releases/tag/v1.0.1)
(versionCode 3, versionName 1.0.1), derivata da CleanSweep v1.0.0 upstream
(main `2af68f2`). Build debug/release, lint release e 52 test unitari JVM
verificati in locale e nel workflow GitHub Actions (28 dicembre 2026); test
strumentati e verifica su device non ancora eseguiti. Le voci sotto descrivono la bonifica inclusa
in questa release; test su device e verifica sul campo restano da fare.

### Sicurezza e perdita dati (priorità massima)

- Duplicati "exact" veri: verifica con hash completo SHA-256 sui soli
  gruppi candidati (hash parziale/thumbnail solo come pre-filtro),
  stessa dimensione obbligatoria, stream illeggibili mai trattati come
  firma valida, cache versionata, riverifica di identità e keeper prima
  di ogni cancellazione, etichette UI oneste.
- Gateway unico di disposizione file con cestino: eliminazioni
  reversibili di default, definitiva solo con conferma esplicita,
  nessun bypass via MediaStore, esiti per singolo file.
- Niente sovrascritture silenziose: spostamenti, restore e conversione
  video→immagine gestiscono le collisioni senza distruggere omonimi;
  copie tra volumi verificate prima di rimuovere la sorgente;
  screenshot-delete non elimina l'originale se la conversione fallisce.
- Similarità fail-closed: hash invalidi non contano più come "simili".
- Contenimento dei path: controlli canonical/symlink e scope senza
  prefix-match ambiguo, fallback mai verso scansioni più ampie.

### Stabilità

- Correzione dell'hang dell'EventBus quando si cancellano duplicati
  senza aver aperto lo Swiper; guardie anti doppio-tap/doppio-swipe.
- `CancellationException` mai ingoiata: scansioni e batch distruttivi si
  fermano davvero quando annullati.

### Hardening e privacy

- FileProvider ristretto alle sole cartelle cache necessarie.
- Backup cloud escluso per database/preferenze (path e hash non lasciano
  il device); log con path completi rimossi dalle build release.
- Deep link verso schermate distruttive ristretti; testi e claim
  riscritti in forma veritiera (niente "100% identici", conferme che
  dichiarano permanenza/cestino, conteggi e spazio).
- Confermato: nessun permesso `INTERNET`, nessun updater in-app,
  analytics o tracker introdotti dal fork.

### Prestazioni

- Un solo ImageLoader Coil con cache limitata; niente decode a
  risoluzione originale per sole dimensioni; preload thumbnail limitato;
  frame video scalati; indicizzazione proattiva con vincoli.
- Ottimizzazioni accettate solo con misura prima/dopo (benchmark),
  una alla volta, con revert se entro la varianza.

### Test e infrastruttura

- Suite di test unitari JVM sui flussi safety-critical (exact falsi,
  overwrite, cestino, containment, similarità), scritta come specifica
  della bonifica: 52/52 verdi.
- Schema Room `4.json` generato dalla build e committato.
- Build locale verificata con JDK 17: `testDebugUnitTest assembleDebug
  assembleRelease` verdi (lintVitalRelease e R8 inclusi) e
  `assembleDebugAndroidTest` verde. Release senza secret firmata con
  chiave debug; con `CLEANSWEEP_RELEASE_*` o `ANDROID_KEYSTORE_PATH`/
  `ANDROID_KEYSTORE_PASSWORD`/`ANDROID_KEY_ALIAS`/`ANDROID_KEY_PASSWORD`
  usa la chiave release.
- Workflow release per arm64-v8a, armeabi-v7a e universal con checksum
  e firma da secret (fallback debug dichiarato) installato in
  `.github/workflows/build-release-apks.yml`: compila i tag del fork (non
  più i tag upstream), su evento release o `workflow_dispatch` con tag.
  Prima esecuzione riuscita su GitHub Actions per la v1.0.1 (run
  52197857246): 3 APK e `SHA256SUMS.txt` allegati, firma verificata con la
  chiave release. Test e lint bloccanti in CI restano da configurare.

### Toolchain e dipendenze (aggiornamento 28 dicembre 2026)

- Toolchain: Gradle 9.8.1 con `distributionSha256Sum`, AGP 9.4.1 (Kotlin
  integrato), plugin Compose 2.4.21 (la 2.5.0 non è compatibile con Hilt
  2.61: metadata massima 2.4.0), KSP 2.3.16, Hilt plugin/lib 2.61
  allineati, compileSdk 37.1, targetSdk 36, minSdk 29.
- Compose BOM 2026.12.00 (Compose UI 1.13.1, Material3 1.5.0 senza pin);
  core-ktx 1.20.0, lifecycle 2.11.1, activity-compose 1.13.1, WorkManager
  2.12.0, hilt-work e hilt-navigation-compose 1.4.0, navigation 2.10.2,
  Room 2.8.5, Media3 1.11.2, DataStore 1.3.0, AboutLibraries 15.3.0.
- Coil 2.7.0 → Coil 3.6.3 (`io.coil-kt.coil3`, senza modulo di rete; la
  3.7.0 richiede Kotlin 2.5.0). GIF/WebP e frame video usano i decoder
  ServiceLoader di `coil-gif`/`coil-video`.
- Rimossi `appcompat` (BaseActivity ora `ComponentActivity`, tema
  `android:Theme.DeviceDefault.DayNight`, cambio lingua via
  `AppLocaleManager`), `accompanist-permissions` (import inutilizzato) e
  `material-icons-extended`: le 68 icone usate sono path vettoriali locali
  in `ui/icons/AppIcons.kt`, derivati da material-icons 1.7.8 (Apache-2.0).
- Jetifier disattivato; flag compilatore Kotlin non supportati rimossi.
- Versioni centralizzate in `gradle/libs.versions.toml` e dipendenze
  bloccate in `app/gradle.lockfile`.
- Dimensione APK dopo la rimozione delle icone: debug 52,7 MB (era
  86,3 MB), release minificata 5,9 MB.
- Non inclusi in questo aggiornamento: Kotlin 2.5.0 (bloccato da Hilt
  2.61), Navigation 3, Room 3, metadata di verifica Gradle, test
  strumentati, Baseline Profile, MediaStore/SAF, fusione BFS, taratura
  hashing e split di PreferencesRepository.

### Documentazione

- README riscritto in forma onesta (stato, limiti, permessi, principi
  di sicurezza), `NOTICE.md` con catena di provenienza
  LoopOtto → Cleanify (audit comparativo) → fork, questo changelog.

### Note

- Eventuali piccole idee riprese da Cleanify (es. cestino, analisi
  storage in sola lettura) sono reimplementate in forma sicura e
  registrate qui e in `NOTICE.md`; nessun trapianto di codice senza
  attribuzione.
- Firma: APK release firmati con la chiave release del maintainer
  configurata nei secret GitHub Actions. L'`applicationId` resta
  `com.cleansweep` come upstream, ma la firma è diversa: l'app originale
  va disinstallata prima di installare questa versione. Prima di una
  pubblicazione su store/F-Droid restano da decidere nome, icona e
  applicationId propri del fork (vedi `NOTICE.md`).

## [1.0.0] — upstream

- Release originale di CleanSweep di LoopOtto, base di questo fork.
  Vedi le note di release upstream:
  <https://github.com/LoopOtto/cleansweep/releases>
