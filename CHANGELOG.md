# Changelog

Tutte le modifiche rilevanti di questo fork sono registrate qui.
Formato ispirato a [Keep a Changelog](https://keepachangelog.com/it/1.1.0/).

## [Unreleased] — bonifica in corso

> Stato: copia locale di lavoro derivata da CleanSweep v1.0.0 upstream.
> Nessuna release pubblicata, nessuna build ancora verificata.
> Le voci sotto descrivono il lavoro di bonifica in corso e i suoi
> criteri di accettazione: una voce va considerata "fatta" solo quando
> codice, test e verifica su device la confermano.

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
  della bonifica.
- CI con test e lint bloccanti; build release per arm64-v8a,
  armeabi-v7a e universal con checksum e firma da secret, senza
  fallback silenzioso a firma debug.

### Documentazione

- README riscritto in forma onesta (stato, limiti, permessi, principi
  di sicurezza), `NOTICE.md` con catena di provenienza
  LoopOtto → Cleanify (audit comparativo) → fork, questo changelog.

### Note

- Eventuali piccole idee riprese da Cleanify (es. cestino, analisi
  storage in sola lettura) sono reimplementate in forma sicura e
  registrate qui e in `NOTICE.md`; nessun trapianto di codice senza
  attribuzione.
- Prima di una release: decidere nome, icona, applicationId e strategia
  di firma propri del fork (vedi `NOTICE.md`).

## [1.0.0] — upstream

- Release originale di CleanSweep di LoopOtto, base di questo fork.
  Vedi le note di release upstream:
  <https://github.com/LoopOtto/cleansweep/releases>
