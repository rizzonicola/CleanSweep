# NOTICE — provenienza, attribuzioni e licenza

## Catena di provenienza

1. **CleanSweep** — progetto originale di **LoopOtto**
   (<https://github.com/loopotto/CleanSweep>), copyright © 2025 LoopOtto,
   distribuito sotto GPL-3.0-or-later. Questa è la base del
   presente fork: codice, struttura, testi e immagini in `docs/images/`
   derivano da lì, salvo dove indicato diversamente.
2. **Cleanify** — progetto derivato da CleanSweep pubblicato da mini-page
   (<https://github.com/mini-page/Cleanify>). Cleanify è stato oggetto di
   un audit comparativo che ha guidato le scelte di questa bonifica
   (cosa evitare, cosa eventualmente reimplementare in forma sicura).
   **Nessun codice di Cleanify è stato copiato in questo fork**; le idee
   treemap e widget ispirate a Cleanify sono state riscritte da zero, non
   trapiantate.
3. **Questo fork bonificato** — modifiche di sicurezza, stabilità,
   prestazioni, test e documentazione mantenute da Nicola Rizzo
   (<https://github.com/rizzonicola>). Le modifiche sono distribuite sotto
   la stessa licenza GPL-3.0-or-later del progetto originale.

## Copyright

- Il copyright del codice originale resta dei rispettivi autori
  (LoopOtto e contributori upstream). Gli header di copyright nei file
  sorgente non vanno rimossi né sostituiti.
- Il copyright delle modifiche introdotte dal fork appartiene ai loro
  autori e va aggiunto, non sostituito a quello upstream.
- Se in futuro venissero importate porzioni di codice da altri progetti
  (incluso Cleanify o sue dipendenze adattate, es. componenti derivati da
  SD Maid SE sotto GPLv3 o da Quarry sotto Apache-2.0), vanno registrati
  qui: progetto, autore, licenza, file interessati e natura della
  modifica, prima della distribuzione.

## Licenza

Questo progetto è software libero: puoi ridistribuirlo e/o modificarlo
secondo i termini della **GNU General Public License, versione 3 o
qualsiasi versione successiva (GPL-3.0-or-later)**, pubblicata dalla Free
Software Foundation (<https://www.gnu.org/licenses/gpl-3.0.html>). Il testo
completo è in [LICENSE](LICENSE).

È distribuito nella speranza che sia utile, ma **senza alcuna garanzia**,
nemmeno la garanzia implicita di commerciabilità o idoneità a uno scopo
particolare. In particolare, trattandosi di un'app che sposta ed elimina
file: mantieni sempre un backup indipendente dei tuoi dati.

## Marchi e identità

Nome, icona e identità visiva upstream appartengono ai rispettivi
titolari. Prima di una distribuzione pubblica (store, F-Droid) il fork
deve adottare nome, icona e applicationId propri, in modo da non essere
confuso con l'app originale né poterla aggiornare in place con una firma
diversa.

## Dipendenze

Le librerie di terze parti (AndroidX/Jetpack Compose, Hilt, Room, Coil,
Media3, ecc.) restano soggette alle rispettive licenze; l'elenco generato
è disponibile tramite il plugin AboutLibraries incluso nella build.
