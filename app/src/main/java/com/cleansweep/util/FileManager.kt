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

package com.cleansweep.util

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import com.cleansweep.data.disposizione.DisposizioneFileImpl
import com.cleansweep.data.disposizione.Esito
import com.cleansweep.data.disposizione.FileRef
import com.cleansweep.data.disposizione.Impronta
import com.cleansweep.data.disposizione.Modo
import com.cleansweep.data.disposizione.OperazioniSicure
import com.cleansweep.data.disposizione.Origine
import java.io.File

/**
 * Facciata legacy sincrona sopra il gateway di disposizione.
 *
 * Cambi di semantica (bonifica):
 * - [moveFile] non sovrascrive mai un omonimo esistente: in collisione
 *   ritorna null e la sorgente resta intatta. Cross-volume usa copia
 *   verificata SHA-256 prima di eliminare la sorgente.
 * - [deleteFile] NON e' piu' una cancellazione definitiva: sposta nel
 *   cestino del gateway (recuperabile). La definitiva richiede
 *   `DisposizioneFile` con `Modo.Definitiva` e conferma esplicita.
 */
object FileManager {

    fun moveFile(sourcePath: String, destinationFolderPath: String): File? =
        moveFile(sourcePath, destinationFolderPath, radiciPer(sourcePath, destinationFolderPath))

    /**
     * Stessa logica con radici allowlisted esplicite: seam per i test JVM
     * (dove Environment e' uno stub e i path temporanei non sono sotto
     * /storage) senza indebolire l'allowlist del percorso pubblico.
     */
    internal fun moveFile(
        sourcePath: String,
        destinationFolderPath: String,
        radici: List<File>
    ): File? {
        if (radici.isEmpty()) return null
        // Mai da/verso una trash dir: spostare dentro rende il file
        // invisibile senza meta, spostare fuori bypassa il gateway.
        if (OperazioniSicure.contieneSegmentoTrash(sourcePath) ||
            OperazioniSicure.contieneSegmentoTrash(destinationFolderPath)
        ) {
            return null
        }
        val sorgente = when (val v = OperazioniSicure
            .validaTarget(sourcePath, radici)) {
            is OperazioniSicure.Validazione.Ok -> v.file
            else -> return null
        }
        if (!sorgente.isFile) return null
        val cartella = when (val v = OperazioniSicure
            .validaDestinazione(destinationFolderPath, radici)) {
            is OperazioniSicure.Validazione.Ok -> v.file
            else -> return null
        }
        if (cartella.exists() && !cartella.isDirectory) return null
        if (!cartella.exists() && !cartella.mkdirs()) return null
        val destinazione = File(cartella, sorgente.name)
        if (destinazione.path == sorgente.path) return sorgente
        return when (val esito = OperazioniSicure
            .spostaSenzaSovrascrivere(sorgente, destinazione)) {
            is OperazioniSicure.EsitoSpostamento.Fatto ->
                esito.destinazione
            else -> null
        }
    }

    /**
     * Crea un album (singolo livello). [name] deve essere un singolo segmento:
     * separatori, "." e ".." sono rifiutati, niente traversal.
     */
    fun createAlbum(path: String, name: String): File? {
        if (!OperazioniSicure.nomeSegmentoValido(name) ||
            OperazioniSicure.contieneSegmentoTrash(path)
        ) {
            return null
        }
        val radici = radiciPer(path)
        if (radici.isEmpty()) return null
        val genitore = when (val v = OperazioniSicure
            .validaDestinazione(path, radici)) {
            is OperazioniSicure.Validazione.Ok -> v.file
            else -> return null
        }
        val nuovoAlbum = File(genitore, name)
        if (nuovoAlbum.exists() ||
            java.nio.file.Files.isSymbolicLink(nuovoAlbum.toPath())
        ) {
            return null
        }
        return if (OperazioniSicure.creaDirectorySicura(nuovoAlbum)) nuovoAlbum else null
    }

    /**
     * Sposta il file nel cestino (NON definitiva). Ritorna true se il file e'
     * stato cestinato o era gia' assente.
     *
     * Limiti dichiarati: l'impronta e' catturata alla chiamata, quindi non
     * protegge da sostituzioni precedenti (per quello serve il gateway con
     * impronta da scansione); senza [context] la riga MediaStore non viene
     * rimossa e l'indice si riallinea alla scansione successiva.
     */
    fun deleteFile(filePath: String, context: Context? = null): Boolean {
        val file = File(filePath)
        if (!file.exists()) return true
        if (java.nio.file.Files.isSymbolicLink(file.toPath())) return false
        val radici = radiciPer(filePath)
        if (radici.isEmpty()) return false
        val primario = Environment.getExternalStorageDirectory() ?: return false
        val gateway = if (context != null) {
            DisposizioneFileImpl.condivisa(context)
        } else {
            DisposizioneFileImpl(
                context = null,
                trashDirProvider = { File(primario, DisposizioneFileImpl.NOME_TRASH_DIR) },
                radiciProvider = { radici }
            )
        }
        val esito = gateway.disponiSync(
            listOf(FileRef.SuDisco(
                filePath,
                Impronta(file.length(), file.lastModified(), file.isDirectory)
            )),
            Modo.Cestino(
                Origine.MANUALE
            )
        ).firstOrNull()
        return esito is Esito.Fatto ||
            esito is Esito.GiaAssente
    }

    fun getFilePathFromUri(uri: Uri): String? {
        return if (uri.scheme == "file") uri.path else null
    }

    /**
     * Converte un tree URI SAF in path grezzo, solo storage primario.
     * Il risultato e' normalizzato e deve restare dentro lo storage
     * primario: segmenti ".." che escono dalla radice sono rifiutati.
     */
    fun getPathFromTreeUri(context: Context, treeUri: Uri): String? {
        val documentId = try {
            if (DocumentsContract.isDocumentUri(context, treeUri)) {
                DocumentsContract.getDocumentId(treeUri)
            } else {
                DocumentsContract.getTreeDocumentId(treeUri)
            }
        } catch (e: IllegalArgumentException) {
            return null
        }
        val split = documentId.split(":", limit = 2)
        if (split.size < 2 || !"primary".equals(split[0], ignoreCase = true)) return null
        val primario = Environment.getExternalStorageDirectory() ?: return null
        val candidato = File(primario, split[1]).toPath().normalize().toFile()
        val radice = primario.toPath().normalize().toFile()
        if (candidato.path != radice.path &&
            !candidato.path.startsWith(radice.path + File.separator)
        ) {
            return null
        }
        // La trash dir non e' una cartella selezionabile per operazioni.
        if (OperazioniSicure.contieneSegmentoTrash(candidato.path)) return null
        return candidato.path
    }

    fun fileExists(filePath: String): Boolean = try {
        File(filePath).exists()
    } catch (e: SecurityException) {
        false
    }

    /** Radici allowlisted derivate dai path stessi: volume storage + primario. */
    private fun radiciPer(vararg paths: String): List<File> {
        val radici = mutableListOf<File>()
        Environment.getExternalStorageDirectory()?.let { radici.add(it) }
        for (path in paths) {
            OperazioniSicure.radiceStorageDi(path)
                ?.let { radici.add(it) }
        }
        return radici.distinctBy { it.path }
    }
}
