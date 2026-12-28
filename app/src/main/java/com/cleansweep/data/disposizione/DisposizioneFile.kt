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

import android.content.ContentUris
import com.cleansweep.data.model.MediaItem
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * Gateway distruttivo unico (patch di bonifica n.2, adattata a CleanSweep che
 * non aveva alcun cestino).
 *
 * Invarianti:
 * 1. Il cestino e' il default: [Modo.Cestino] sposta fisicamente il file nella
 *    trash dir e solo dopo rimuove la riga indice MediaStore. La cancellazione
 *    MediaStore non e' mai il meccanismo di eliminazione del contenuto.
 * 2. La definitiva esiste solo come [Modo.Definitiva] con token
 *    [ConfermaDefinitiva] esplicito; nessun fallback la raggiunge.
 * 3. Mai sovrascrittura silenziosa: ogni destinazione e' create-new, la
 *    collisione e' un [Esito.Conflitto] (o rinomina solo se policy esplicita).
 * 4. Contenimento canonical sotto radici allowlisted, almeno un livello sotto
 *    la radice; symlink su target o antenati -> rifiuto.
 * 5. Identita' riverificata (impronta size/mtime, path atteso per gli
 *    indicizzati) immediatamente prima di agire.
 * 6. Esiti per item, mai Boolean aggregato.
 * 7. Cross-volume: copia -> fsync -> verifica SHA-256 -> solo allora
 *    eliminazione della sorgente.
 *
 * Limite dichiarato: risolvere il path e poi operare sul nome lascia una
 * finestra TOCTOU se un altro processo scambia un antenato; mitigata da
 * riverifica immediata e NOFOLLOW_LINKS dove l'API lo consente.
 */

/** Riferimento opaco a un target; [path]/[pathAtteso] sono input non fidati finche' il gateway non li valida. */
sealed interface FileRef {
    val impronta: Impronta

    data class SuDisco(val path: String, override val impronta: Impronta) : FileRef

    /** Item indicizzato: l'ID viene risolto e confrontato con path/impronta attesi, mai usato da solo. */
    data class Indicizzato(
        val mediaId: Long,
        val pathAtteso: String,
        override val impronta: Impronta
    ) : FileRef
}

/** Evidenza di identita' catturata a scansione/selezione. sizeBytes <= 0 o mtimeMillis <= 0 = non nota. */
data class Impronta(val sizeBytes: Long, val mtimeMillis: Long, val isDirectory: Boolean)

@JvmInline
value class TrashId(val valore: String)

@JvmInline
value class FolderRef(val path: String)

enum class Origine { SWIPER, DUPLICATI, CLEANER, STORAGE, MANUALE, WORKER, CESTINO }

/** Token di definitiva: costruibile solo dai punti che hanno ottenuto conferma esplicita. */
class ConfermaDefinitiva private constructor(val origine: Origine, val motivo: String) {
    companion object {
        fun daDialogoUtente(origine: Origine, motivo: String) = ConfermaDefinitiva(origine, motivo)
        fun daPolicyWorker(motivo: String) = ConfermaDefinitiva(Origine.WORKER, motivo)
    }
}

enum class PolicyCollisione { RIFIUTA, RINOMINA }

sealed interface Modo {
    data class Cestino(val origine: Origine) : Modo
    data class Definitiva(val conferma: ConfermaDefinitiva) : Modo
    data class SpostaIn(
        val cartella: FolderRef,
        val collisione: PolicyCollisione = PolicyCollisione.RIFIUTA
    ) : Modo
}

sealed interface Esito {
    val target: FileRef

    data class Fatto(
        override val target: FileRef,
        val trashId: TrashId? = null,
        val nuovoPath: String? = null,
        val avvisi: List<Avviso> = emptyList()
    ) : Esito

    data class GiaAssente(override val target: FileRef) : Esito
    data class Conflitto(override val target: FileRef, val dettaglio: String) : Esito

    sealed interface Rifiutato : Esito {
        data class FuoriRadici(override val target: FileRef) : Rifiutato
        data class Symlink(override val target: FileRef) : Rifiutato
        data class CambiatoDopoLaScansione(override val target: FileRef) : Rifiutato
        data class Sovrapposto(override val target: FileRef) : Rifiutato
        data class RadiceStessa(override val target: FileRef) : Rifiutato
        data class AlberoTroppoGrande(override val target: FileRef, val file: Int, val byte: Long) : Rifiutato
    }

    data class Fallito(override val target: FileRef, val motivo: MotivoFallimento) : Esito
}

enum class Avviso { RIGA_INDICE_NON_RIMOSSA, SCANSIONE_MEDIA_FALLITA, META_CESTINO_NON_RIMOSSA }

enum class MotivoFallimento { IO, PERMESSO_NEGATO, SPAZIO_INSUFFICIENTE, COPIA_NON_VERIFICATA, SCONOSCIUTO }

/** Vista pubblica di un item nel cestino: il path fisico nel cestino non esce mai dal gateway. */
data class TrashItem(
    val id: TrashId,
    val nomeFile: String,
    val sizeBytes: Long,
    val isDirectory: Boolean,
    val eliminatoIlMillis: Long,
    val scadeIlMillis: Long,
    val origine: Origine
)

sealed interface AmbitoPurge {
    data object Scaduti : AmbitoPurge
    data object Tutto : AmbitoPurge
    data class Selezionati(val ids: List<TrashId>) : AmbitoPurge
}

data class ReportPurge(val rimossi: Int, val falliti: List<TrashId>, val byteLiberati: Long)

interface DisposizioneFile {
    /** Un esito per target, stesso ordine dell'input. Duplicati -> [Esito.GiaAssente]. */
    suspend fun disponi(target: List<FileRef>, modo: Modo): List<Esito>

    /** Restore senza sovrascrittura salvo policy esplicita; in conflitto l'entry resta nel cestino. */
    suspend fun ripristina(
        ids: List<TrashId>,
        collisione: PolicyCollisione = PolicyCollisione.RIFIUTA
    ): List<Esito>

    /** Cancella prima il payload, poi i metadati; i falliti restano elencati e conservati. */
    suspend fun svuota(ambito: AmbitoPurge): ReportPurge

    /** Snapshot del cestino a ogni collect (niente DB: metadati sidecar nella trash dir). */
    fun osservaCestino(): Flow<List<TrashItem>>
}

/** Factory da [MediaItem]: indicizzato solo se l'URI e' content:// con ID parsabile. */
fun MediaItem.toFileRef(): FileRef {
    val impronta = Impronta(size, dateModified, isDirectory = false)
    val mediaId = if (uri.scheme == "content") {
        runCatching { ContentUris.parseId(uri) }.getOrNull()
    } else {
        null
    }
    return if (mediaId != null && id.isNotBlank()) {
        FileRef.Indicizzato(mediaId, id, impronta)
    } else {
        FileRef.SuDisco(id, impronta)
    }
}

fun File.toFileRef(): FileRef =
    FileRef.SuDisco(absolutePath, Impronta(length(), lastModified(), isDirectory))
