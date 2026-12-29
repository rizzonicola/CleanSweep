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
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.core.net.toUri
import com.cleansweep.data.disposizione.ConfermaDefinitiva
import com.cleansweep.data.disposizione.DisposizioneFile
import com.cleansweep.data.disposizione.DisposizioneFileImpl
import com.cleansweep.data.disposizione.Esito
import com.cleansweep.data.disposizione.Modo
import com.cleansweep.data.disposizione.OperazioniSicure
import com.cleansweep.data.disposizione.Origine
import com.cleansweep.data.disposizione.toFileRef
import com.cleansweep.data.model.MediaItem
import com.cleansweep.ui.screens.swiper.PendingChange
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FileOperationsHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {

    private val logTag = "FileOperationsHelper"

    /** Gateway distruttivo unico condiviso: ogni eliminazione passa da qui. */
    val disposizione: DisposizioneFile by lazy { DisposizioneFileImpl.condivisa(context) }

    /** Elimina nel cestino (default sicuro), esiti per item. */
    suspend fun eliminaNelCestino(items: List<MediaItem>, origine: Origine): List<Esito> =
        disposizione.disponi(items.map { it.toFileRef() }, Modo.Cestino(origine))

    /** Definitiva solo con token di conferma esplicita. */
    suspend fun eliminaDefinitiva(items: List<MediaItem>, conferma: ConfermaDefinitiva): List<Esito> =
        disposizione.disponi(items.map { it.toFileRef() }, Modo.Definitiva(conferma))

    suspend fun filterExistingFiles(changes: List<PendingChange>): List<PendingChange> =
        withContext(Dispatchers.IO) {
            changes.filter { change ->
                try {
                    File(change.item.id).exists()
                } catch (e: SecurityException) {
                    Log.w(logTag, "Security exception checking file existence")
                    false
                }
            }
        }

    /**
     * Rinomina una cartella. Nome singolo segmento, contenimento/symlink
     * verificati, destinazione esistente = fallimento (mai sovrascrittura).
     */
    suspend fun renameFolder(oldPath: String, newName: String): Result<String> =
        withContext(Dispatchers.IO) {
            if (!OperazioniSicure.nomeSegmentoValido(newName) ||
                OperazioniSicure.contieneSegmentoTrash(oldPath)
            ) {
                // Rinominare la trash dir (o una cartella dentro di essa)
                // orfanerebbe tutti gli item cestinati.
                return@withContext Result.failure(IllegalArgumentException("Invalid folder name."))
            }
            try {
                val radici = DisposizioneFileImpl.radiciStorage(context)
                val sorgente = when (val v = OperazioniSicure.validaTarget(oldPath, radici)) {
                    is OperazioniSicure.Validazione.Ok -> v.file
                    else -> return@withContext Result.failure(
                        IOException("Source folder outside allowed roots or symlink.")
                    )
                }
                if (!sorgente.isDirectory) {
                    return@withContext Result.failure(
                        IOException("Source folder does not exist or is not a directory.")
                    )
                }
                val parentDir = sorgente.parentFile
                    ?: return@withContext Result.failure(IOException("Cannot rename root directory."))
                val nuovaCartella = File(parentDir, newName)
                if (nuovaCartella.exists() || Files.isSymbolicLink(nuovaCartella.toPath())) {
                    return@withContext Result.failure(
                        IOException("A folder with that name already exists.")
                    )
                }
                // Files.move senza REPLACE_EXISTING: create-new anche in race.
                Files.move(sorgente.toPath(), nuovaCartella.toPath())
                scanPaths(listOf(sorgente.path, nuovaCartella.path))
                Result.success(nuovaCartella.absolutePath)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(logTag, "Error renaming folder")
                Result.failure(e)
            }
        }

    /**
     * Sposta i contenuti di una cartella senza mai sovrascrivere omonimi
     * (collisione = fallimento contato, sorgente intatta) e rimuove la
     * cartella sorgente solo se risulta davvero vuota a fine operazione.
     */
    suspend fun moveFolderContents(
        sourcePath: String,
        destinationPath: String
    ): Result<Pair<Int, Int>> = withContext(Dispatchers.IO) {
        try {
            if (OperazioniSicure.contieneSegmentoTrash(sourcePath) ||
                OperazioniSicure.contieneSegmentoTrash(destinationPath)
            ) {
                return@withContext Result.failure(
                    IOException("Trash folder cannot be moved or used as destination.")
                )
            }
            val radici = DisposizioneFileImpl.radiciStorage(context)
            val sorgente = when (val v = OperazioniSicure.validaTarget(sourcePath, radici)) {
                is OperazioniSicure.Validazione.Ok -> v.file
                else -> return@withContext Result.failure(
                    IOException("Source folder outside allowed roots or symlink.")
                )
            }
            if (!sorgente.isDirectory) {
                return@withContext Result.failure(IOException("Source folder does not exist."))
            }
            val destinazione = when (val v =
                OperazioniSicure.validaDestinazione(destinationPath, radici)) {
                is OperazioniSicure.Validazione.Ok -> v.file
                else -> return@withContext Result.failure(
                    IOException("Destination outside allowed roots or symlink.")
                )
            }
            // Destinazione uguale alla sorgente o sua discendente: rifiuto
            // PRIMA di mkdirs/listFiles. Uguale = falso successo senza
            // muovere nulla; discendente = annidamento nella sorgente.
            val sorgenteNorm = sorgente.toPath().normalize().toString()
            val destinazioneNorm = destinazione.toPath().normalize().toString()
            if (destinazioneNorm == sorgenteNorm ||
                destinazioneNorm.startsWith(sorgenteNorm + File.separator)
            ) {
                return@withContext Result.failure(
                    IOException("Destination is the source folder or inside it.")
                )
            }
            if (destinazione.exists() && !destinazione.isDirectory) {
                return@withContext Result.failure(
                    IOException("Destination path points to a file.")
                )
            }
            if (!destinazione.exists() && !destinazione.mkdirs()) {
                return@withContext Result.failure(IOException("Cannot create destination folder."))
            }
            // listFiles null = errore/permesso negato, NON cartella vuota.
            val filesToMove = sorgente.listFiles()
                ?: return@withContext Result.failure(IOException("Cannot list source folder."))

            var movedCount = 0
            var failedCount = 0
            val pathsToScan = mutableListOf(sourcePath, destinationPath)
            for (file in filesToMove) {
                if (file.isDirectory) {
                    // Le sottocartelle non vengono spostate in blocco da qui:
                    // conteggiate come fallite, mai cancellate ricorsivamente.
                    failedCount++
                    continue
                }
                val movedFile = FileManager.moveFile(file.absolutePath, destinazione.path)
                if (movedFile != null) {
                    movedCount++
                    pathsToScan.add(movedFile.absolutePath)
                } else {
                    failedCount++
                }
            }
            if (failedCount == 0) {
                // Rimozione solo se vuota al ricontrollo; Files.delete su
                // directory non vuota fallisce comunque.
                val rimasti = sorgente.listFiles()
                if (rimasti != null && rimasti.isEmpty()) {
                    runCatching { Files.delete(sorgente.toPath()) }
                }
            }
            scanPaths(pathsToScan)
            Result.success(Pair(movedCount, failedCount))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(logTag, "Error moving folder contents")
            Result.failure(e)
        }
    }

    /**
     * Converte un video in JPEG. NON sovrascrive mai un .jpg omonimo
     * preesistente (nome libero "nome (1).jpg"), verifica che l'output sia
     * un'immagine valida e rimuove il parziale in caso di fallimento.
     * L'originale NON viene toccato qui.
     */
    suspend fun convertVideoToImage(
        videoItem: MediaItem,
        timestampMicros: Long = -1,
        quality: Int = 90
    ): Result<MediaItem> = withContext(Dispatchers.IO) {
        val sourceFile = File(videoItem.id)
        if (!sourceFile.isFile) {
            return@withContext Result.failure(IOException("Source video file not found"))
        }
        if (sourceFile.parentFile == null) {
            return@withContext Result.failure(IOException("Source video has no parent folder"))
        }

        var bitmap: Bitmap? = null
        var outputFile: File? = null
        try {
            val retriever = MediaMetadataRetriever()
            try {
                // Frame dal file identificato da id, non dall'uri: uri e id
                // divergenti non devono produrre lo screenshot di un video
                // e il cestino di un altro.
                retriever.setDataSource(sourceFile.absolutePath)
                bitmap = if (timestampMicros >= 0) {
                    retriever.getFrameAtTime(
                        timestampMicros,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    )
                } else {
                    retriever.getFrameAtIndex(0)
                }
            } finally {
                runCatching { retriever.release() }
            }
            val frame = bitmap
                ?: return@withContext Result.failure(
                    IOException("Could not extract a frame from video")
                )

            // Destinazione create-new: mai troncare un JPEG esistente.
            // Nome libero dalla policy P0; race sul nome = retry con nome
            // successivo, mai fallimento ne' sovrascrittura.
            var destinazione: File? = null
            var canale: java.nio.channels.FileChannel? = null
            var tentativi = 0
            while (canale == null) {
                val candidata = ScreenshotDeletePolicy.uniqueOutputFile(sourceFile)
                try {
                    canale = java.nio.channels.FileChannel.open(
                        candidata.toPath(),
                        java.nio.file.StandardOpenOption.CREATE_NEW,
                        java.nio.file.StandardOpenOption.WRITE
                    )
                    destinazione = candidata
                } catch (e: java.nio.file.FileAlreadyExistsException) {
                    if (++tentativi >= 10) throw e
                }
            }
            val destinazioneFinale = destinazione
                ?: return@withContext Result.failure(IOException("No free output name"))
            val canaleFinale = canale
                ?: return@withContext Result.failure(IOException("No output channel"))
            outputFile = destinazioneFinale
            val compresso = java.nio.channels.Channels.newOutputStream(canaleFinale).use { out ->
                val ok = frame.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(0, 100), out)
                out.flush()
                if (ok) canaleFinale.force(true)
                ok
            }
            if (!compresso || destinazioneFinale.length() == 0L) {
                rimuoviParziale(destinazioneFinale)
                return@withContext Result.failure(IOException("JPEG encoding failed"))
            }
            // Verifica senza tenere due bitmap full-res insieme (C1):
            // dimensioni del frame catturate, frame rilasciato, poi
            // bounds + marcatore EOI finale + decode campionato
            // (<=1024px sul lato lungo). L'EOI è ciò che un JPEG
            // troncato oltre l'header non ha; il decode campionato
            // percorre comunque i dati di scansione. Un output non
            // valido non passa, quindi l'originale non viene mai
            // cestinato su una conversione non verificata.
            val frameWidth = frame.width
            val frameHeight = frame.height
            if (!frame.isRecycled) frame.recycle()
            bitmap = null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(destinazioneFinale.absolutePath, bounds)
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > 1024) {
                sampleSize *= 2
            }
            val decodificata = if (bounds.outWidth == frameWidth && bounds.outHeight == frameHeight) {
                BitmapFactory.decodeFile(
                    destinazioneFinale.absolutePath,
                    BitmapFactory.Options().apply { inSampleSize = sampleSize }
                )
            } else {
                null
            }
            val valida = decodificata != null &&
                bounds.outMimeType == "image/jpeg" &&
                haMarcatoreEoi(destinazioneFinale)
            decodificata?.let { if (!it.isRecycled) it.recycle() }
            if (!valida) {
                rimuoviParziale(destinazioneFinale)
                return@withContext Result.failure(IOException("Produced JPEG is not a valid image"))
            }

            scanPaths(listOf(destinazioneFinale.absolutePath))
            Result.success(createMediaItemFromFile(destinazioneFinale))
        } catch (e: CancellationException) {
            outputFile?.let { rimuoviParziale(it) }
            throw e
        } catch (e: Exception) {
            outputFile?.let { rimuoviParziale(it) }
            Log.e(logTag, "Failed to convert video to image")
            Result.failure(e)
        } finally {
            bitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    /**
     * Screenshot + cestino dell'originale, nell'ordine sicuro: prima la
     * conversione verificata, SOLO se riuscita l'originale va nel cestino
     * (mai definitiva, mai se la conversione fallisce).
     * Ritorna il nuovo item e l'esito del cestino (null se non tentato).
     */
    suspend fun convertiECestinaOriginale(
        videoItem: MediaItem,
        timestampMicros: Long = -1,
        quality: Int = 90
    ): Result<Pair<MediaItem, Esito>> {
        val convertito = convertVideoToImage(videoItem, timestampMicros, quality)
        // Gate P0: chi chiama questa funzione ha gia' l'opt-in utente;
        // resta il divieto assoluto di cestinare l'originale se la
        // conversione non e' riuscita e verificata.
        if (!ScreenshotDeletePolicy.shouldDeleteOriginal(
                conversionSucceeded = convertito.isSuccess,
                screenshotDeletesVideo = true
            )
        ) {
            return Result.failure(
                convertito.exceptionOrNull()
                    ?: IOException("Screenshot conversion failed; original kept")
            )
        }
        val nuovoItem = convertito.getOrThrow()
        val esito = disposizione.disponi(
            listOf(videoItem.toFileRef()),
            Modo.Cestino(Origine.SWIPER)
        ).first()
        return Result.success(Pair(nuovoItem, esito))
    }

    /**
     * True se il file termina col marcatore JPEG EOI (FF D9): un JPEG
     * troncato durante la scrittura non lo ha. Lettura di 2 byte, in
     * sostituzione del decode full-res di verifica (C1).
     */
    private fun haMarcatoreEoi(file: File): Boolean = try {
        java.io.RandomAccessFile(file, "r").use { raf ->
            if (raf.length() < 2) {
                false
            } else {
                raf.seek(raf.length() - 2)
                raf.read() == 0xFF && raf.read() == 0xD9
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    /** Rimozione di un parziale creato da noi nella stessa cartella sorgente. */
    private fun rimuoviParziale(file: File) {
        runCatching {
            val radici = DisposizioneFileImpl.radiciStorage(context)
            val valido = OperazioniSicure.validaTarget(file.path, radici)
            if (valido is OperazioniSicure.Validazione.Ok) {
                OperazioniSicure.eliminaValidato(valido.file)
            }
        }
    }

    suspend fun scanPaths(paths: List<String>) {
        if (paths.isEmpty()) return
        withContext(Dispatchers.Main) {
            MediaScannerConnection.scanFile(context, paths.toTypedArray(), null) { _, _ -> }
        }
    }

    private fun createMediaItemFromFile(file: File): MediaItem {
        val uri = getUriForFile(file) ?: file.toUri()
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        return MediaItem(
            id = file.absolutePath,
            uri = uri,
            displayName = file.name,
            mimeType = "image/jpeg",
            dateAdded = file.lastModified(),
            dateModified = file.lastModified(),
            size = file.length(),
            bucketId = file.parent ?: "",
            bucketName = file.parentFile?.name ?: "",
            isVideo = false,
            width = options.outWidth.coerceAtLeast(0),
            height = options.outHeight.coerceAtLeast(0)
        )
    }

    private fun getUriForFile(file: File): Uri? {
        val projection = arrayOf(MediaStore.Files.FileColumns._ID)
        val selection = "${MediaStore.Files.FileColumns.DATA} = ?"
        val selectionArgs = arrayOf(file.absolutePath)
        val queryUri = MediaStore.Files.getContentUri("external")
        return try {
            context.contentResolver.query(
                queryUri, projection, selection, selectionArgs, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                    android.content.ContentUris.withAppendedId(queryUri, cursor.getLong(idColumn))
                } else {
                    null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
    }

}
