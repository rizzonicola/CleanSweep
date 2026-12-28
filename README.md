# CleanSweep — fork bonificato

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

Fork di [CleanSweep di LoopOtto](https://github.com/loopotto/CleanSweep),
mantenuto da [Nicola Rizzo](https://github.com/rizzonicola)
(Android, Kotlin/Jetpack Compose) sottoposto a una bonifica completa di
sicurezza, stabilità, prestazioni e onestà dei testi, dopo un audit statico
approfondito del codice originale e del progetto derivato Cleanify.

> **Ultima release: [v1.0.2](https://github.com/rizzonicola/CleanSweep/releases/tag/v1.0.2)
> (28 dicembre 2026).** Build debug e release, lint release e 52 test unitari
> JVM verificati in locale e in GitHub Actions (run 52197857246); mancano ancora test strumentati e prova su device.
> Non usarla su una libreria foto reale senza un backup completo e
> indipendente. Vedi [CHANGELOG.md](CHANGELOG.md) per il dettaglio.

## Cosa fa

- **Swiper con sessioni ordinate**: scorri foto e video in ordine (per
  cartella/data), tieni o elimina, sposta nelle cartelle preferite con un
  tocco, con riepilogo e possibilità di correggere le decisioni prima di
  applicarle.
- **Ricerca duplicati**: gruppi *exact* e *similar* con livelli di
  somiglianza configurabili e strumenti "tieni il più vecchio/nuovo".
- **Estrazione fotogramma** da video.
- Tema scuro AMOLED, impostazioni ampie, italiano completo.

## Principi di sicurezza del fork

Questi sono i criteri che la bonifica deve soddisfare prima di qualsiasi
release; finché un punto non è verificato da test, va considerato un
obiettivo, non una garanzia:

1. **Niente cancellazioni silenziose o irreversibili per sorpresa.**
   Le eliminazioni passano da un unico gateway di disposizione con
   cestino: definitiva solo con conferma esplicita che dichiara cosa
   succede, quanti file e quanto spazio.
2. **"Exact" significa exact.** Un gruppo di duplicati esatti è tale solo
   dopo verifica con hash completo del contenuto (SHA-256) su file della
   stessa dimensione. Hash parziali o thumbnail possono solo pre-filtrare
   i candidati, mai autorizzare una cancellazione. Prima di eliminare si
   riverificano identità del file e sopravvivenza di almeno una copia
   (keeper).
3. **Niente sovrascritture silenziose.** Spostamenti, restore e
   conversione video→immagine non devono mai distruggere un file omonimo
   esistente; le copie tra volumi sono verificate prima di rimuovere la
   sorgente.
4. **Fail-closed.** Errori, hash invalidi, permessi negati o configurazioni
   corrotte fermano l'operazione o la rendono reversibile; non la
   trasformano in una cancellazione più ampia.
5. **Test prima dei refactor.** I flussi distruttivi devono avere test
   unitari che nascono rossi sui difetti noti e diventano verdi con la
   correzione.

## Privacy, senza claim gonfiati

- L'app **non dichiara il permesso `INTERNET`** e non contiene updater
  in-app, analytics, tracker, WebView o invio di diagnostica: nel codice
  sorgente auditato non c'è traffico di rete dell'app, e il manifest unito
  degli APK debug e release compilati non contiene `INTERNET`.
- I file restano sul device; l'elaborazione è locale. Restano però copie
  derivate locali (cache di hash/thumbnail, database Room, preferenze) e
  i log di sistema: la bonifica include esclusione dal backup cloud e
  rimozione dei log con path completi nelle build release.
- Link esterni, condivisione e apertura con altre app avvengono solo su
  azione esplicita dell'utente e passano il controllo a quelle app.

## Permessi e limiti noti

| Permesso | Perché |
|---|---|
| **Accesso a tutti i file** (`MANAGE_EXTERNAL_STORAGE`) | Trovare, spostare ed eliminare media ovunque nella memoria condivisa. È un permesso ampio: un bug qui ha raggio d'impatto su tutta la memoria. |
| **Notifiche** | Progresso di scansioni lunghe in background. |

Limiti onesti allo stato attuale:

- **Android 10+** (minSdk 29).
- Senza "Accesso a tutti i file" l'app upstream non offre un modo
  degradato MediaStore/SAF: o permesso completo o niente. Ridurre questa
  dipendenza è un obiettivo della bonifica, non ancora una funzione.
- La somiglianza visiva (*similar*) è euristica: può raggruppare file
  diversi o separare file simili. Va sempre revisionata a mano; solo gli
  *exact* verificati con hash completo sono identità di contenuto.
- Cache e risultati di scansione possono diventare obsoleti se i file
  cambiano fuori dall'app: per questo la riverifica pre-cancellazione è
  obbligatoria nel design del fork.
- Build, test unitari JVM e lint release sono verdi in locale e in CI; test
  strumentati e prova su device con dataset di test non sono ancora stati
  eseguiti: usala con backup e cautela.

## Galleria (upstream)

<p align="center">
  <img src="docs/images/01.png" width="45%" alt="Selezione cartella" />
  &nbsp;
  <img src="docs/images/02.png" width="45%" alt="Swiper" />
</p>
<p align="center">
  <img src="docs/images/03.png" width="45%" alt="Ricerca duplicati" />
  &nbsp;
  <img src="docs/images/04.png" width="45%" alt="Organizzazione rapida" />
</p>

Screenshot del progetto originale; l'interfaccia del fork può differire.

## Sviluppo

- Kotlin, Jetpack Compose + Material 3, Hilt, Room, Coil 3, Media3/ExoPlayer,
  DataStore, WorkManager. Versioni centralizzate in `gradle/libs.versions.toml`
  e bloccate da `app/gradle.lockfile` (per aggiornare: modificare il catalogo,
  poi `./gradlew :app:dependencies --write-locks --no-configuration-cache`).
- Build richiesta: JDK 17, Android SDK Platform 37.1 (compileSdk 37.1,
  targetSdk 36, minSdk 29). Comando di verifica:
  `./gradlew testDebugUnitTest assembleDebug assembleRelease`.
- Release: il workflow `.github/workflows/build-release-apks.yml` compila e
  firma i 3 APK (arm64-v8a, armeabi-v7a, universal) più `SHA256SUMS.txt` per
  il tag pubblicato come GitHub Release.
- Le modifiche della bonifica sono tracciate in
  [CHANGELOG.md](CHANGELOG.md); provenienza e attribuzioni in
  [NOTICE.md](NOTICE.md).
- Contributi e traduzioni: vedi [CONTRIBUTING.md](CONTRIBUTING.md)
  (linee guida upstream, da aggiornare per il fork).

## Crediti e licenza

- **Manutentore di questo fork:** Nicola Rizzo
  ([github.com/rizzonicola](https://github.com/rizzonicola)).
- **Progetto di partenza:** CleanSweep di LoopOtto
  ([github.com/loopotto/CleanSweep](https://github.com/loopotto/CleanSweep)),
  © 2025 LoopOtto. Questo fork ne deriva e ne conserva copyright e licenza.
- **Ispirazione:** le idee treemap e widget sono ispirate a Cleanify di
  mini-page ([github.com/mini-page/Cleanify](https://github.com/mini-page/Cleanify))
  e sono state riscritte da zero; nessun codice di Cleanify è incluso.

Dettagli e catena di provenienza in [NOTICE.md](NOTICE.md).

Licenza: **GPL-3.0-or-later** (GNU General Public License, versione 3 o
qualsiasi versione successiva) — vedi [LICENSE](LICENSE).
