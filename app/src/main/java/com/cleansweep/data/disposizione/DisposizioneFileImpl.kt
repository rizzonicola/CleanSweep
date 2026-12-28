/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.data.disposizione

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.util.Properties
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Implementazione del gateway. Il cestino vive in `<storage primario>/.cleansweep-trash`
 * (stesso volume dei media: rename atomico, sopravvive alla disinstallazione
 * per il recupero) con un file di metadati sidecar per item; nessun DB nuovo.
 * Log senza path ne' nomi file: solo conteggi ed esiti.
 */
@Singleton
class DisposizioneFileImpl internal constructor(
    private val context: Context?,
    private val trashDirProvider: () -> File,
    private val radiciProvider: () -> List<File>,
    private val retentionGiorni: Int = RETENTION_GIORNI_DEFAULT
) : DisposizioneFile {

    @Inject
    constructor(@ApplicationContext context: Context) : this(
        context = context,
        trashDirProvider = { trashDirDiDefault(context) },
        radiciProvider = { radiciStorage(context) }
    )

    // Lock di processo, NON per istanza: Hilt (@Singleton), FileOperationsHelper
    // e FileManager possono detenere istanze diverse, ma la trash dir e' una
    // sola e purge/restore/delete devono escludersi a vicenda.
    private val lock: Any get() = LOCK_GLOBALE

    override suspend fun disponi(target: List<FileRef>, modo: Modo): List<Esito> =
        withContext(Dispatchers.IO) {
            val coroutineContext = currentCoroutineContext()
            synchronized(lock) {
                riconciliaCestino()
                purgaScaduti()
                val esiti = mutableListOf<Esito>()
                val visti = mutableMapOf<String, Esito>()
                val accettati = mutableListOf<File>()
                for (ref in target) {
                    coroutineContext.ensureActive()
                    val chiave = chiaveDi(ref)
                    val precedente = visti[chiave]
                    if (precedente != null) {
                        esiti.add(ripetiEsito(precedente, ref))
                        continue
                    }
                    val esito = disponiSingolo(ref, modo, accettati)
                    visti[chiave] = esito
                    if (esito is Esito.Fatto) {
                        pathDi(ref)?.let { accettati.add(File(it)) }
                    }
                    esiti.add(esito)
                }
                Log.i(TAG, "disponi modo=${modo.javaClass.simpleName} totale=${esiti.size} " +
                    "fatti=${esiti.count { it is Esito.Fatto }} " +
                    "rifiutati=${esiti.count { it is Esito.Rifiutato }} " +
                    "falliti=${esiti.count { it is Esito.Fallito }}")
                esiti
            }
        }

    /**
     * Variante bloccante per chiamanti sincroni legacy (FileManager).
     * Stesse invarianti di [disponi]; da chiamare solo fuori dal main thread.
     */
    internal fun disponiSync(target: List<FileRef>, modo: Modo): List<Esito> =
        synchronized(lock) {
            riconciliaCestino()
            purgaScaduti()
            val esiti = mutableListOf<Esito>()
            val visti = mutableMapOf<String, Esito>()
            val accettati = mutableListOf<File>()
            for (ref in target) {
                val chiave = chiaveDi(ref)
                val precedente = visti[chiave]
                if (precedente != null) {
                    esiti.add(ripetiEsito(precedente, ref))
                    continue
                }
                val esito = disponiSingolo(ref, modo, accettati)
                visti[chiave] = esito
                if (esito is Esito.Fatto) pathDi(ref)?.let { accettati.add(File(it)) }
                esiti.add(esito)
            }
            esiti
        }

    /** Duplicato nello stesso batch (anche alias di path): mai un GiaAssente inventato. */
    private fun ripetiEsito(precedente: Esito, ref: FileRef): Esito = when (precedente) {
        is Esito.Fatto, is Esito.GiaAssente -> Esito.GiaAssente(ref)
        is Esito.Conflitto -> Esito.Conflitto(ref, precedente.dettaglio)
        is Esito.Fallito -> Esito.Fallito(ref, precedente.motivo)
        is Esito.Rifiutato.FuoriRadici -> Esito.Rifiutato.FuoriRadici(ref)
        is Esito.Rifiutato.Symlink -> Esito.Rifiutato.Symlink(ref)
        is Esito.Rifiutato.CambiatoDopoLaScansione ->
            Esito.Rifiutato.CambiatoDopoLaScansione(ref)
        is Esito.Rifiutato.Sovrapposto -> Esito.Rifiutato.Sovrapposto(ref)
        is Esito.Rifiutato.RadiceStessa -> Esito.Rifiutato.RadiceStessa(ref)
        is Esito.Rifiutato.AlberoTroppoGrande ->
            Esito.Rifiutato.AlberoTroppoGrande(ref, precedente.file, precedente.byte)
    }

    private fun sovrapposto(path: String, giaAccettati: List<File>): Boolean {
        val normalizzato = File(path).toPath().normalize().toString()
        return giaAccettati.any { antenato ->
            normalizzato.startsWith(
                File(antenato.path).toPath().normalize().toString() + File.separator
            )
        }
    }

    private fun disponiSingolo(ref: FileRef, modo: Modo, giaAccettati: List<File>): Esito {
        // 1. Risoluzione + riverifica identita' per gli indicizzati.
        val pathAtteso = pathDi(ref) ?: return Esito.Rifiutato.FuoriRadici(ref)
        // Un genitore gia' accettato nel batch puo' aver gia' spostato il
        // figlio: la sovrapposizione va rilevata prima del controllo esistenza.
        if (sovrapposto(pathAtteso, giaAccettati)) return Esito.Rifiutato.Sovrapposto(ref)
        val grezzo = File(pathAtteso)
        // GiaAssente SOLO dopo verifica su disco: una riga MediaStore assente
        // o una query fallita non provano che il file non esista. E se la
        // riga punta a un file esistente ALTROVE (spostato dopo la scansione)
        // non e' GiaAssente: e' un'identita' cambiata, si rifiuta senza
        // toccare ne' il file ne' la riga.
        if (!grezzo.exists()) {
            if (ref is FileRef.Indicizzato) {
                val risoluzione = risolviIndice(ref.mediaId)
                if (risoluzione is RisoluzioneIndice.Riga) {
                    val pathIndice = risoluzione.path
                    if (pathIndice != null && File(pathIndice).exists() &&
                        percorsoCanonico(pathIndice) != percorsoCanonico(pathAtteso)
                    ) {
                        return Esito.Rifiutato.CambiatoDopoLaScansione(ref)
                    }
                }
            }
            return Esito.GiaAssente(ref)
        }
        var mediaId: Long? = null
        if (ref is FileRef.Indicizzato) {
            mediaId = ref.mediaId
            when (val risoluzione = risolviIndice(ref.mediaId)) {
                is RisoluzioneIndice.Riga -> {
                    val pathIndice = risoluzione.path
                    // DATA nullo con file presente: indice stale, si procede
                    // sul fisico (impronta verificata sotto), mai GiaAssente.
                    if (pathIndice != null &&
                        percorsoCanonico(pathIndice) != percorsoCanonico(pathAtteso)
                    ) {
                        // ID riusato da un altro file: non si tocca nulla.
                        return Esito.Rifiutato.CambiatoDopoLaScansione(ref)
                    }
                    if (ref.impronta.sizeBytes > 0 && risoluzione.sizeBytes > 0 &&
                        ref.impronta.sizeBytes != risoluzione.sizeBytes
                    ) {
                        return Esito.Rifiutato.CambiatoDopoLaScansione(ref)
                    }
                }
                // Riga assente o query fallita ma file presente: indice
                // stale/irraggiungibile, l'operazione fisica resta valida.
                RisoluzioneIndice.Assente, RisoluzioneIndice.Errore -> Unit
            }
        }

        // 2. Contenimento/symlink; nessuna trash dir (di qualsiasi volume)
        // e' un target valido.
        val trashDir = trashDirProvider()
        if (OperazioniSicure.pathDentro(grezzo, trashDir) ||
            OperazioniSicure.contieneSegmentoTrash(pathAtteso)
        ) {
            return Esito.Rifiutato.FuoriRadici(ref)
        }
        val file = when (val v = OperazioniSicure.validaTarget(pathAtteso, radiciProvider())) {
            is OperazioniSicure.Validazione.Ok -> v.file
            OperazioniSicure.Validazione.FuoriRadici -> return Esito.Rifiutato.FuoriRadici(ref)
            OperazioniSicure.Validazione.Symlink -> return Esito.Rifiutato.Symlink(ref)
            OperazioniSicure.Validazione.RadiceStessa -> return Esito.Rifiutato.RadiceStessa(ref)
        }

        // 3. Sovrapposizione con item gia' trattati nel batch.
        if (sovrapposto(file.path, giaAccettati)) {
            return Esito.Rifiutato.Sovrapposto(ref)
        }

        // 4. Impronta e tetti albero.
        if (!OperazioniSicure.improntaCoerente(ref.impronta, file)) {
            return Esito.Rifiutato.CambiatoDopoLaScansione(ref)
        }
        if (file.isDirectory) {
            val albero = OperazioniSicure.espandiAlbero(file)
                ?: return Esito.Rifiutato.AlberoTroppoGrande(
                    ref, OperazioniSicure.MAX_FILE_ALBERO, OperazioniSicure.MAX_BYTE_ALBERO
                )
            if (albero.size > OperazioniSicure.MAX_FILE_ALBERO) {
                return Esito.Rifiutato.AlberoTroppoGrande(ref, albero.size, 0)
            }
        }

        // 5. Esecuzione per modo.
        val avvisi = mutableListOf<Avviso>()
        val esito = when (modo) {
            is Modo.Cestino -> cestina(ref, file, modo.origine)
            is Modo.Definitiva -> {
                if (OperazioniSicure.eliminaValidato(file)) {
                    Esito.Fatto(ref)
                } else {
                    Esito.Fallito(ref, MotivoFallimento.IO)
                }
            }
            is Modo.SpostaIn -> sposta(ref, file, modo)
        }
        if (esito !is Esito.Fatto) return esito

        // 6. Pulizia indice DOPO l'operazione fisica (mai il contrario) e scansione.
        if (mediaId != null && modo !is Modo.SpostaIn) {
            if (!rimuoviRigaIndice(mediaId, file.path)) {
                avvisi.add(Avviso.RIGA_INDICE_NON_RIMOSSA)
            }
        }
        val daScansionare = listOfNotNull(file.path, esito.nuovoPath)
        if (!scansiona(daScansionare)) avvisi.add(Avviso.SCANSIONE_MEDIA_FALLITA)
        return esito.copy(avvisi = esito.avvisi + avvisi)
    }

    /**
     * Trash dir utilizzabile solo se non e' un symlink (pre-piantato su
     * storage condiviso devierebbe i payload fuori) e il suo canonicale
     * sta sotto una radice allowlisted o e' il fallback filesDir dell'app.
     * Ritorna null = gateway cestino non disponibile, mai scrivere alla cieca.
     */
    private fun trashDirSicura(): File? {
        val trashDir = trashDirProvider()
        if (java.nio.file.Files.isSymbolicLink(trashDir.toPath())) return null
        if (!trashDir.exists()) {
            if (!OperazioniSicure.creaDirectorySicura(trashDir)) return null
        }
        if (!trashDir.isDirectory ||
            java.nio.file.Files.isSymbolicLink(trashDir.toPath())
        ) {
            return null
        }
        val canonica = runCatching { trashDir.canonicalFile }.getOrNull() ?: return null
        val sottoRadice = radiciProvider().any { radice ->
            val radiceCanon = runCatching { radice.canonicalFile }.getOrNull()
                ?: return@any false
            canonica.path == radiceCanon.path ||
                canonica.path.startsWith(radiceCanon.path + File.separator) ||
                // Genitore = radice nella forma non canonicalizzata (alias FUSE).
                trashDir.parentFile?.path == radice.path
        }
        val fallbackApp = context?.let { ctx ->
            runCatching {
                canonica.path.startsWith(ctx.filesDir.canonicalFile.path + File.separator)
            }.getOrDefault(false)
        } ?: false
        return if (sottoRadice || fallbackApp) trashDir else null
    }

    private fun cestina(ref: FileRef, file: File, origine: Origine): Esito {
        val trashDir = trashDirSicura()
            ?: return Esito.Fallito(ref, MotivoFallimento.IO)
        // Payload fuori dalla galleria/indice media.
        runCatching {
            val nomedia = File(trashDir, ".nomedia")
            if (!nomedia.exists()) nomedia.createNewFile()
        }
        val id = TrashId(UUID.randomUUID().toString())
        val payload = File(trashDir, id.valore + ESTENSIONE_PAYLOAD)
        val size = if (file.isDirectory) OperazioniSicure.dimensioneAlbero(file) else file.length()
        val ora = System.currentTimeMillis()
        val meta = MetaCestino(
            id = id,
            originalPath = file.path,
            nomeFile = file.name,
            sizeBytes = size,
            isDirectory = file.isDirectory,
            eliminatoIlMillis = ora,
            scadeIlMillis = ora + retentionGiorni.toLong() * 24 * 60 * 60 * 1000,
            origine = origine,
            stato = StatoMeta.IN_TRANSITO
        )
        // Journal PRIMA dello spostamento: crash/kill in qualsiasi punto
        // successivo lascia meta+payload riconciliabili, mai un payload
        // orfano invisibile. Se il journal non si scrive, non si muove nulla.
        if (!scriviMeta(meta, sostituisci = false)) {
            return Esito.Fallito(ref, MotivoFallimento.IO)
        }
        return when (val spostamento = OperazioniSicure.spostaSenzaSovrascrivere(file, payload)) {
            is OperazioniSicure.EsitoSpostamento.Fatto -> {
                if (scriviMeta(meta.copy(stato = StatoMeta.COMPLETO), sostituisci = true)) {
                    Esito.Fatto(ref, trashId = id)
                } else {
                    // Payload nel cestino ma journal non finalizzato: la
                    // riconciliazione lo promuove a COMPLETO (payload presente).
                    // L'item e' recuperabile, quindi successo con avviso.
                    Esito.Fatto(ref, trashId = id, avvisi = listOf(Avviso.META_CESTINO_NON_RIMOSSA))
                }
            }
            OperazioniSicure.EsitoSpostamento.Conflitto -> {
                eliminaMeta(id)
                Esito.Conflitto(ref, "destinazione cestino occupata")
            }
            is OperazioniSicure.EsitoSpostamento.Fallito -> {
                // Spostamento fallito: journal rimosso solo se l'originale
                // e' davvero ancora al suo posto; altrimenti resta per la
                // riconciliazione (payload parziale/presente da recuperare).
                if (file.exists() && !payload.exists()) eliminaMeta(id)
                Esito.Fallito(ref, spostamento.motivo)
            }
        }
    }

    private fun sposta(ref: FileRef, file: File, modo: Modo.SpostaIn): Esito {
        val cartellaPath = modo.cartella.path
        if (OperazioniSicure.pathDentro(File(cartellaPath), trashDirProvider()) ||
            OperazioniSicure.contieneSegmentoTrash(cartellaPath)
        ) {
            return Esito.Rifiutato.FuoriRadici(ref)
        }
        val cartella = when (val v = OperazioniSicure.validaDestinazione(cartellaPath, radiciProvider())) {
            is OperazioniSicure.Validazione.Ok -> v.file
            OperazioniSicure.Validazione.FuoriRadici -> return Esito.Rifiutato.FuoriRadici(ref)
            OperazioniSicure.Validazione.Symlink -> return Esito.Rifiutato.Symlink(ref)
            OperazioniSicure.Validazione.RadiceStessa -> File(cartellaPath)
        }
        // Mai spostare una directory dentro se stessa o in una sua
        // discendente: controllo PRIMA di qualsiasi mkdirs, altrimenti la
        // sorgente viene mutata anche quando poi si rifiuta.
        val cartellaNormalizzata = cartella.toPath().normalize().toString()
        if (file.isDirectory &&
            (cartellaNormalizzata == file.path ||
                cartellaNormalizzata.startsWith(file.path + File.separator))
        ) {
            return Esito.Rifiutato.Sovrapposto(ref)
        }
        if (cartella.exists() && !cartella.isDirectory) {
            return Esito.Conflitto(ref, "destinazione non e' una cartella")
        }
        if (!cartella.exists() && !cartella.mkdirs()) {
            return Esito.Fallito(ref, MotivoFallimento.IO)
        }
        val destinazione = when (modo.collisione) {
            PolicyCollisione.RIFIUTA -> File(cartella, file.name)
            PolicyCollisione.RINOMINA -> OperazioniSicure.destinazioneLibera(cartella, file.name)
        }
        if (destinazione.path == file.path) return Esito.Fatto(ref, nuovoPath = file.path)
        return when (val spostamento = OperazioniSicure.spostaSenzaSovrascrivere(file, destinazione)) {
            is OperazioniSicure.EsitoSpostamento.Fatto ->
                Esito.Fatto(ref, nuovoPath = spostamento.destinazione.path)
            OperazioniSicure.EsitoSpostamento.Conflitto ->
                Esito.Conflitto(ref, "esiste gia' un file con lo stesso nome")
            is OperazioniSicure.EsitoSpostamento.Fallito ->
                Esito.Fallito(ref, spostamento.motivo)
        }
    }

    override suspend fun ripristina(ids: List<TrashId>, collisione: PolicyCollisione): List<Esito> =
        withContext(Dispatchers.IO) {
            val coroutineContext = currentCoroutineContext()
            synchronized(lock) {
                riconciliaCestino()
                ids.map { id ->
                    coroutineContext.ensureActive()
                    ripristinaSingolo(id, collisione)
                }
            }
        }

    private fun ripristinaSingolo(id: TrashId, collisione: PolicyCollisione): Esito {
        val meta = leggiMeta(id)
            ?: return Esito.GiaAssente(FileRef.SuDisco("", Impronta(0, 0, false)))
        val ref = FileRef.SuDisco(meta.originalPath, Impronta(meta.sizeBytes, 0, meta.isDirectory))
        val payload = File(trashDirProvider(), id.valore + ESTENSIONE_PAYLOAD)
        if (!OperazioniSicure.pathDentro(payload, trashDirProvider())) {
            return Esito.Rifiutato.FuoriRadici(ref)
        }
        if (!payload.exists()) {
            // Entry fantasma: meta ripulita, esito onesto GiaAssente.
            eliminaMeta(id)
            return Esito.GiaAssente(ref)
        }
        // La destinazione originale deve stare sotto una radice e mai dentro
        // una trash dir (difesa da meta manomessi).
        if (OperazioniSicure.contieneSegmentoTrash(meta.originalPath)) {
            return Esito.Rifiutato.FuoriRadici(ref)
        }
        when (val v = OperazioniSicure.validaDestinazione(meta.originalPath, radiciProvider())) {
            is OperazioniSicure.Validazione.Ok -> Unit
            OperazioniSicure.Validazione.FuoriRadici -> return Esito.Rifiutato.FuoriRadici(ref)
            OperazioniSicure.Validazione.Symlink -> return Esito.Rifiutato.Symlink(ref)
            OperazioniSicure.Validazione.RadiceStessa -> return Esito.Rifiutato.RadiceStessa(ref)
        }
        val destinazioneOriginale = File(meta.originalPath)
        val destinazione = when (collisione) {
            PolicyCollisione.RIFIUTA -> destinazioneOriginale
            PolicyCollisione.RINOMINA -> {
                val genitore = destinazioneOriginale.parentFile
                    ?: return Esito.Rifiutato.FuoriRadici(ref)
                OperazioniSicure.destinazioneLibera(genitore, destinazioneOriginale.name)
            }
        }
        return when (val spostamento = OperazioniSicure.spostaSenzaSovrascrivere(payload, destinazione)) {
            is OperazioniSicure.EsitoSpostamento.Fatto -> {
                val avvisi = mutableListOf<Avviso>()
                // Meta non rimossa = entry fantasma che ricompare: mai
                // successo pulito, avviso esplicito (riconciliazione la
                // ripulisce, payload assente).
                if (!eliminaMeta(id)) avvisi.add(Avviso.META_CESTINO_NON_RIMOSSA)
                if (!scansiona(listOf(destinazione.path))) {
                    avvisi.add(Avviso.SCANSIONE_MEDIA_FALLITA)
                }
                Esito.Fatto(ref, nuovoPath = destinazione.path, avvisi = avvisi)
            }
            OperazioniSicure.EsitoSpostamento.Conflitto ->
                Esito.Conflitto(ref, "destinazione occupata, item conservato nel cestino")
            is OperazioniSicure.EsitoSpostamento.Fallito ->
                Esito.Fallito(ref, spostamento.motivo)
        }
    }

    override suspend fun svuota(ambito: AmbitoPurge): ReportPurge = withContext(Dispatchers.IO) {
        synchronized(lock) {
            riconciliaCestino()
            purga(ambito)
        }
    }

    /**
     * Purge con esiti reali (chiamante gia' sotto [lock], cestino gia'
     * riconciliato): rimossi/byte contano solo payload davvero eliminati;
     * payload gia' assente = entry fantasma ripulita senza conteggio;
     * meta non rimossa o id inesistente = fallito esplicito.
     */
    private fun purga(ambito: AmbitoPurge): ReportPurge {
        val ora = System.currentTimeMillis()
        val tutti = elencaMeta()
        val candidati = tutti.filter { meta ->
            when (ambito) {
                AmbitoPurge.Scaduti -> meta.scadeIlMillis <= ora
                AmbitoPurge.Tutto -> true
                is AmbitoPurge.Selezionati -> meta.id in ambito.ids
            }
        }
        var rimossi = 0
        var byteLiberati = 0L
        val falliti = mutableListOf<TrashId>()
        if (ambito is AmbitoPurge.Selezionati) {
            val presenti = tutti.map { it.id }.toSet()
            falliti.addAll(ambito.ids.filter { it !in presenti })
        }
        for (meta in candidati) {
            val payload = File(trashDirProvider(), meta.id.valore + ESTENSIONE_PAYLOAD)
            if (!payload.exists()) {
                if (!eliminaMeta(meta.id)) falliti.add(meta.id)
                continue
            }
            val byteReali = if (payload.isDirectory) {
                OperazioniSicure.dimensioneAlbero(payload)
            } else {
                payload.length()
            }
            // Purge senza tetti albero: un payload cresciuto oltre
            // 10k file/8 GiB deve restare purgabile, non bloccato per sempre.
            val payloadEliminato = OperazioniSicure.pathDentro(payload, trashDirProvider()) &&
                !java.nio.file.Files.isSymbolicLink(trashDirProvider().toPath()) &&
                OperazioniSicure.eliminaAlberoSenzaTetti(payload) && !payload.exists()
            if (!payloadEliminato) {
                falliti.add(meta.id)
                continue
            }
            byteLiberati += byteReali
            if (eliminaMeta(meta.id)) {
                rimossi++
            } else {
                // Payload sparito ma entry resta: fallito, mai ricontato
                // come rimosso al giro successivo (payload assente).
                falliti.add(meta.id)
            }
        }
        return ReportPurge(rimossi, falliti, byteLiberati)
    }

    /** Scadenza applicata davvero: purge opportunistica a ogni accesso al gateway. */
    private fun purgaScaduti() {
        val report = purga(AmbitoPurge.Scaduti)
        if (report.rimossi > 0 || report.falliti.isNotEmpty()) {
            Log.i(TAG, "purge scaduti rimossi=${report.rimossi} falliti=${report.falliti.size}")
        }
    }

    override fun osservaCestino(): Flow<List<TrashItem>> = flow {
        emit(
            withContext(Dispatchers.IO) {
                synchronized(lock) {
                    riconciliaCestino()
                    purgaScaduti()
                    elencaMeta()
                        .sortedByDescending { it.eliminatoIlMillis }
                        .map { meta ->
                            TrashItem(
                                id = meta.id,
                                nomeFile = meta.nomeFile,
                                sizeBytes = meta.sizeBytes,
                                isDirectory = meta.isDirectory,
                                eliminatoIlMillis = meta.eliminatoIlMillis,
                                scadeIlMillis = meta.scadeIlMillis,
                                origine = meta.origine
                            )
                        }
                }
            }
        )
    }

    // --- Metadati sidecar -------------------------------------------------

    private enum class StatoMeta { IN_TRANSITO, COMPLETO }

    private data class MetaCestino(
        val id: TrashId,
        val originalPath: String,
        val nomeFile: String,
        val sizeBytes: Long,
        val isDirectory: Boolean,
        val eliminatoIlMillis: Long,
        val scadeIlMillis: Long,
        val origine: Origine,
        val stato: StatoMeta = StatoMeta.COMPLETO
    )

    private fun fileMeta(id: TrashId): File = File(trashDirProvider(), id.valore + ESTENSIONE_META)

    /**
     * Scrittura atomica: temp nella trash dir + fsync + rename. Con
     * [sostituisci]=false il rename e' create-new (journal iniziale); con
     * true sostituisce solo il proprio journal (finalizzazione).
     */
    private fun scriviMeta(meta: MetaCestino, sostituisci: Boolean): Boolean {
        val trashDir = trashDirProvider()
        val temporaneo = File(
            trashDir,
            meta.id.valore + ESTENSIONE_META + ".tmp-" + UUID.randomUUID().toString()
        )
        return try {
            val proprieta = Properties().apply {
                setProperty("originalPath", meta.originalPath)
                setProperty("nomeFile", meta.nomeFile)
                setProperty("sizeBytes", meta.sizeBytes.toString())
                setProperty("isDirectory", meta.isDirectory.toString())
                setProperty("eliminatoIlMillis", meta.eliminatoIlMillis.toString())
                setProperty("scadeIlMillis", meta.scadeIlMillis.toString())
                setProperty("origine", meta.origine.name)
                setProperty("stato", meta.stato.name)
            }
            val canale = java.nio.channels.FileChannel.open(
                temporaneo.toPath(),
                java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.WRITE
            )
            java.nio.channels.Channels.newOutputStream(canale).use { output ->
                proprieta.store(output, null)
                output.flush()
                canale.force(true)
            }
            if (sostituisci) {
                java.nio.file.Files.move(
                    temporaneo.toPath(), fileMeta(meta.id).toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            } else {
                java.nio.file.Files.move(temporaneo.toPath(), fileMeta(meta.id).toPath())
            }
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            runCatching { java.nio.file.Files.deleteIfExists(temporaneo.toPath()) }
            false
        }
    }

    private fun leggiMeta(id: TrashId): MetaCestino? {
        // TrashId arriva da UI/DB: mai fidarsi, deve essere un UUID.
        runCatching { UUID.fromString(id.valore) }.getOrNull() ?: return null
        val file = fileMeta(id)
        if (!file.isFile) return null
        return try {
            val proprieta = Properties()
            FileInputStream(file).use { proprieta.load(it) }
            // Campi temporali mancanti/corrottti: mai "non scade mai".
            // Fallback su mtime del meta + retention.
            val eliminato = proprieta.getProperty("eliminatoIlMillis")?.toLongOrNull()
                ?.takeIf { it > 0 } ?: file.lastModified().takeIf { it > 0 }
                ?: System.currentTimeMillis()
            val scade = proprieta.getProperty("scadeIlMillis")?.toLongOrNull()
                ?.takeIf { it > 0 }
                ?: (eliminato + retentionGiorni.toLong() * 24 * 60 * 60 * 1000)
            MetaCestino(
                id = id,
                originalPath = proprieta.getProperty("originalPath") ?: return null,
                nomeFile = proprieta.getProperty("nomeFile") ?: return null,
                sizeBytes = proprieta.getProperty("sizeBytes")?.toLongOrNull() ?: 0L,
                isDirectory = proprieta.getProperty("isDirectory")?.toBoolean() ?: false,
                eliminatoIlMillis = eliminato,
                scadeIlMillis = scade,
                origine = runCatching {
                    Origine.valueOf(proprieta.getProperty("origine") ?: Origine.MANUALE.name)
                }.getOrDefault(Origine.MANUALE),
                // Meta legacy senza stato: entry completa (vecchio ordine
                // payload->meta, se il meta esiste il payload era arrivato).
                stato = runCatching {
                    StatoMeta.valueOf(proprieta.getProperty("stato") ?: StatoMeta.COMPLETO.name)
                }.getOrDefault(StatoMeta.COMPLETO)
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
    }

    private fun elencaMeta(): List<MetaCestino> {
        val trashDir = trashDirProvider()
        val files = trashDir.listFiles { f -> f.name.endsWith(ESTENSIONE_META) } ?: return emptyList()
        return files.mapNotNull { file ->
            leggiMeta(TrashId(file.name.removeSuffix(ESTENSIONE_META)))
        }
    }

    private fun eliminaMeta(id: TrashId): Boolean = try {
        java.nio.file.Files.deleteIfExists(fileMeta(id).toPath())
        !fileMeta(id).exists()
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        false
    }

    /**
     * Riconciliazione journal/payload (chiamante gia' sotto [lock]):
     * - temp meta residui rimossi;
     * - meta corrotta: quarantena `.corrupt`, il payload diventa orfano
     *   recuperabile invece di restare invisibile per sempre;
     * - journal IN_TRANSITO con payload presente: promosso COMPLETO
     *   (spostamento avvenuto o copia parziale con originale intatto:
     *   in entrambi i casi tenere il payload e' la direzione senza perdita);
     * - meta con payload assente: entry fantasma rimossa;
     * - payload senza meta (crash legacy): meta sintetizzata, item
     *   visibile/ripristinabile/purgabile con scadenza dalla riconciliazione
     *   (mai da mtime: un file vecchio recuperato oggi non deve essere
     *   purgato nella stessa chiamata che lo rende visibile).
     */
    private fun riconciliaCestino() {
        val trashDir = trashDirProvider()
        // Trash dir symlinkata: non leggere/scrivere nulla attraverso il link.
        if (java.nio.file.Files.isSymbolicLink(trashDir.toPath())) return
        val files = trashDir.listFiles() ?: return
        for (file in files) {
            if (file.name.contains(ESTENSIONE_META + ".tmp-")) {
                runCatching { java.nio.file.Files.deleteIfExists(file.toPath()) }
            }
        }
        val metaFiles = trashDir.listFiles { f -> f.name.endsWith(ESTENSIONE_META) }
            ?: return
        for (metaFile in metaFiles) {
            val id = TrashId(metaFile.name.removeSuffix(ESTENSIONE_META))
            val meta = leggiMeta(id)
            if (meta == null) {
                val quarantena = File(
                    trashDir,
                    metaFile.name + ".corrupt-" + System.currentTimeMillis()
                )
                runCatching {
                    java.nio.file.Files.move(metaFile.toPath(), quarantena.toPath())
                }
                continue
            }
            val payload = File(trashDir, id.valore + ESTENSIONE_PAYLOAD)
            when {
                !payload.exists() -> eliminaMeta(id)
                meta.stato == StatoMeta.IN_TRANSITO ->
                    scriviMeta(meta.copy(stato = StatoMeta.COMPLETO), sostituisci = true)
            }
        }
        // Payload orfani senza meta (dopo quarantena/ghost cleanup).
        val payloads = trashDir.listFiles { f -> f.name.endsWith(ESTENSIONE_PAYLOAD) }
            ?: return
        for (payload in payloads) {
            val id = TrashId(payload.name.removeSuffix(ESTENSIONE_PAYLOAD))
            if (runCatching { UUID.fromString(id.valore) }.getOrNull() == null) continue
            if (fileMeta(id).exists()) continue
            // Scadenza da ORA (riconciliazione), non da mtime payload: il
            // mtime e' quello del file originale, potenzialmente anni fa, e
            // purgaScaduti() nella stessa chiamata cancellerebbe l'item
            // appena recuperato prima che l'utente possa vederlo.
            val eliminato = System.currentTimeMillis()
            val genitore = trashDir.parentFile ?: trashDir
            scriviMeta(
                MetaCestino(
                    id = id,
                    // Destinazione di recupero sotto la radice primaria:
                    // mai dentro la trash dir stessa.
                    originalPath = File(genitore, "cleansweep-recovered-" + id.valore).path,
                    nomeFile = "File recuperato " + id.valore.take(8),
                    sizeBytes = if (payload.isDirectory) {
                        OperazioniSicure.dimensioneAlbero(payload)
                    } else {
                        payload.length()
                    },
                    isDirectory = payload.isDirectory,
                    eliminatoIlMillis = eliminato,
                    scadeIlMillis = eliminato +
                        retentionGiorni.toLong() * 24 * 60 * 60 * 1000,
                    origine = Origine.CESTINO,
                    stato = StatoMeta.COMPLETO
                ),
                sostituisci = false
            )
        }
    }

    // --- Indice MediaStore --------------------------------------------------

    private sealed interface RisoluzioneIndice {
        data class Riga(val path: String?, val sizeBytes: Long) : RisoluzioneIndice
        data object Assente : RisoluzioneIndice
        data object Errore : RisoluzioneIndice
    }

    private fun risolviIndice(mediaId: Long): RisoluzioneIndice {
        val ctx = context ?: return RisoluzioneIndice.Errore
        return try {
            val cursore = ctx.contentResolver.query(
                MediaStore.Files.getContentUri("external"),
                arrayOf(MediaStore.Files.FileColumns.DATA, MediaStore.Files.FileColumns.SIZE),
                "${MediaStore.Files.FileColumns._ID} = ?",
                arrayOf(mediaId.toString()),
                null
            ) ?: return RisoluzioneIndice.Errore
            cursore.use {
                if (!it.moveToFirst()) {
                    RisoluzioneIndice.Assente
                } else {
                    RisoluzioneIndice.Riga(
                        path = it.getString(0),
                        sizeBytes = if (it.isNull(1)) 0L else it.getLong(1)
                    )
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            RisoluzioneIndice.Errore
        }
    }

    private fun percorsoCanonico(path: String): String =
        runCatching { File(path).canonicalPath }
            .getOrElse { File(path).toPath().normalize().toString() }

    /**
     * Pulizia della sola riga indice, dopo che il contenuto e' gia' stato
     * spostato/cancellato. Selezione per _ID **e** DATA atteso (o DATA
     * nullo): un ID riusato da un altro file non perde la sua riga.
     */
    private fun rimuoviRigaIndice(mediaId: Long, pathAtteso: String): Boolean {
        val ctx = context ?: return false
        return try {
            val data = MediaStore.Files.FileColumns.DATA
            ctx.contentResolver.delete(
                MediaStore.Files.getContentUri("external"),
                "${MediaStore.Files.FileColumns._ID} = ? AND ($data = ? OR $data IS NULL)",
                arrayOf(mediaId.toString(), pathAtteso)
            ) == 1
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            false
        }
    }

    private fun scansiona(paths: List<String>): Boolean {
        val ctx = context ?: return true
        if (paths.isEmpty()) return true
        return try {
            MediaScannerConnection.scanFile(ctx, paths.toTypedArray(), null, null)
            true
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            false
        }
    }

    /**
     * Identita' fisica per dedup batch: fileKey (device+inode) quando il
     * filesystem lo espone, cosi' anche hard link e alias bind dello stesso
     * file contano una volta sola; fallback path canonicale (alias
     * /storage/emulated/0 vs /storage/self/primary, ref indicizzato e
     * su-disco). File inesistente: nessun fileKey, resta il canonicale.
     */
    private fun chiaveDi(ref: FileRef): String {
        val path = pathDi(ref) ?: return ""
        val fileKey = runCatching {
            java.nio.file.Files.readAttributes(
                File(path).toPath(),
                java.nio.file.attribute.BasicFileAttributes::class.java
            ).fileKey()?.toString()
        }.getOrNull()
        return if (fileKey != null) "fk:$fileKey" else percorsoCanonico(path)
    }

    private fun pathDi(ref: FileRef): String? = when (ref) {
        is FileRef.SuDisco -> ref.path.takeIf { it.isNotBlank() }
        is FileRef.Indicizzato -> ref.pathAtteso.takeIf { it.isNotBlank() }
    }

    companion object {
        private const val TAG = "DisposizioneFile"
        private const val ESTENSIONE_PAYLOAD = ".payload"
        private const val ESTENSIONE_META = ".meta"
        const val RETENTION_GIORNI_DEFAULT = 30
        const val NOME_TRASH_DIR = ".cleansweep-trash"

        /** Unico lock per la trash dir, condiviso da ogni istanza del gateway. */
        private val LOCK_GLOBALE = Any()

        @Volatile
        private var istanzaCondivisa: DisposizioneFileImpl? = null

        /**
         * Istanza di processo condivisa per i chiamanti senza injection
         * dell'interfaccia (FileOperationsHelper). Il lock globale resta
         * comunque la garanzia anche verso l'istanza Hilt di TrashViewModel;
         * il @Binds DisposizioneFile in DI resta il passo pulito fuori ambito.
         */
        fun condivisa(context: Context): DisposizioneFileImpl =
            istanzaCondivisa ?: synchronized(LOCK_GLOBALE) {
                istanzaCondivisa ?: DisposizioneFileImpl(context.applicationContext)
                    .also { istanzaCondivisa = it }
            }

        fun trashDirDiDefault(context: Context): File {
            val primario = Environment.getExternalStorageDirectory()
            return if (primario != null) {
                File(primario, NOME_TRASH_DIR)
            } else {
                File(context.filesDir, "cestino")
            }
        }

        /**
         * Radici allowlisted: solo volumi storage reali. Mai "/" o /data
         * intero, e niente cacheDir: la cache app non e' un target
         * distruttivo legittimo del gateway (le copie share si ripuliscono
         * nel loro flusso dedicato).
         */
        fun radiciStorage(context: Context): List<File> {
            val radici = mutableListOf<File>()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val storageManager =
                    context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                storageManager?.storageVolumes?.forEach { volume ->
                    volume.directory?.let { radici.add(it) }
                }
            }
            if (radici.isEmpty()) {
                Environment.getExternalStorageDirectory()?.let { radici.add(it) }
            }
            return radici.distinctBy { it.path }
        }
    }
}
