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

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Primitive filesystem sicure condivise da gateway, FileManager e
 * FileOperationsHelper. Nessuna di queste funzioni sovrascrive mai una
 * destinazione esistente ne' segue symlink.
 */
internal object OperazioniSicure {

    const val MAX_FILE_ALBERO = 10_000
    const val MAX_BYTE_ALBERO = 8L * 1024 * 1024 * 1024

    sealed interface Validazione {
        data class Ok(val file: File, val radice: File) : Validazione
        data object FuoriRadici : Validazione
        data object Symlink : Validazione
        data object RadiceStessa : Validazione
    }

    /**
     * Valida un target esistente: canonical sotto una radice allowlisted,
     * almeno un livello sotto, nessun symlink da radice (esclusa) a target.
     */
    fun validaTarget(path: String, radici: List<File>): Validazione {
        if (path.isBlank()) return Validazione.FuoriRadici
        val grezzo = File(path)
        if (!grezzo.isAbsolute) return Validazione.FuoriRadici
        val normalizzato = grezzo.toPath().normalize().toFile()
        for (radiceGrezza in radici) {
            val radice = runCatching { radiceGrezza.canonicalFile }.getOrNull() ?: continue
            // Confronto sul path normalizzato e sul canonical del genitore:
            // /storage/emulated/0 puo' canonicalizzare altrove, quindi si
            // accettano entrambe le forme purche' coerenti con la radice.
            val candidati = listOfNotNull(
                normalizzato,
                runCatching {
                    val genitore = normalizzato.parentFile?.canonicalFile
                    if (genitore != null) File(genitore, normalizzato.name) else null
                }.getOrNull()
            )
            for (candidato in candidati) {
                if (candidato.path == radice.path) return Validazione.RadiceStessa
                if (!candidato.path.startsWith(radice.path + File.separator)) continue
                if (haSymlinkTra(radice, candidato)) return Validazione.Symlink
                val canonical = runCatching { candidato.canonicalFile }.getOrNull()
                    ?: return Validazione.FuoriRadici
                if (canonical.path == radice.path) return Validazione.RadiceStessa
                // Il canonical deve restare sotto la radice o sotto la forma
                // non canonicalizzata della stessa radice (alias FUSE).
                val radiceNormalizzata = radiceGrezza.toPath().normalize().toFile()
                if (!canonical.path.startsWith(radice.path + File.separator) &&
                    !canonical.path.startsWith(radiceNormalizzata.path + File.separator)
                ) {
                    return Validazione.FuoriRadici
                }
                return Validazione.Ok(canonical, radice)
            }
        }
        return Validazione.FuoriRadici
    }

    /**
     * Valida una destinazione che puo' non esistere ancora (cartella di
     * arrivo, path di restore): l'antenato esistente piu' vicino deve stare
     * sotto una radice senza symlink, e i segmenti mancanti non devono
     * contenere ".." (gia' eliminati dalla normalizzazione, che pero' non
     * deve far uscire dalla radice).
     */
    fun validaDestinazione(path: String, radici: List<File>): Validazione {
        if (path.isBlank()) return Validazione.FuoriRadici
        val grezzo = File(path)
        if (!grezzo.isAbsolute) return Validazione.FuoriRadici
        val normalizzato = grezzo.toPath().normalize().toFile()
        if (normalizzato.exists()) return validaTarget(normalizzato.path, radici)
        var antenato: File? = normalizzato.parentFile
        while (antenato != null && !antenato.exists()) {
            antenato = antenato.parentFile
        }
        if (antenato == null) return Validazione.FuoriRadici
        // Ricostruzione sul canonicale dell'antenato esistente: ritornare il
        // path lessicale lascerebbe passare discendenti inesistenti via
        // alias (/storage/self/primary vs /storage/emulated/0) nei controlli
        // "destinazione dentro la sorgente" dei chiamanti, che confrontano
        // contro il canonicale della sorgente. I segmenti mancanti sono
        // nomi semplici (normalizzazione gia' applicata, niente "..").
        val relativo = normalizzato.path.removePrefix(antenato.path)
            .removePrefix(File.separator)
        fun ricostruisci(baseCanonico: File): File =
            if (relativo.isEmpty()) baseCanonico else File(baseCanonico, relativo)
        val antenatoCanonico = runCatching { antenato.canonicalFile }.getOrNull()
            ?: return Validazione.FuoriRadici
        // L'antenato puo' essere la radice stessa (destinazione un livello
        // sotto), anche in forma alias symlink: il canonicale decide.
        val radiciCanoniche = radici.mapNotNull { runCatching { it.canonicalFile }.getOrNull() }
        if (radiciCanoniche.any { it.path == antenatoCanonico.path }) {
            return Validazione.Ok(ricostruisci(antenatoCanonico), antenatoCanonico)
        }
        // Antenato symlink (non radice): mai seguire il link per una
        // destinazione da creare, coerente con validaTarget.
        if (Files.isSymbolicLink(antenato.toPath())) return Validazione.Symlink
        return when (val v = validaTarget(antenato.path, radici)) {
            is Validazione.Ok -> Validazione.Ok(ricostruisci(v.file), v.radice)
            else -> v
        }
    }

    private fun haSymlinkTra(radice: File, target: File): Boolean {
        var corrente: File? = target
        while (corrente != null && corrente.path != radice.path) {
            if (Files.isSymbolicLink(corrente.toPath())) return true
            corrente = corrente.parentFile
        }
        return false
    }

    /**
     * Espansione albero senza seguire symlink, con tetti. Ritorna null se
     * symlink interno, nodo non regolare (FIFO/socket/device: aprirlo in
     * copia puo' bloccare il lock per sempre) o tetto superato. Ogni nodo
     * e' riverificato NOFOLLOW e il suo genitore canonicale deve restare
     * dentro la radice dell'albero (mitigazione TOCTOU su storage condiviso).
     */
    fun espandiAlbero(dir: File): List<File>? {
        val radice = runCatching { dir.canonicalFile }.getOrNull() ?: return null
        val risultato = mutableListOf<File>()
        var byteTotali = 0L
        val pila = ArrayDeque<File>()
        pila.add(dir)
        while (pila.isNotEmpty()) {
            val corrente = pila.removeLast()
            val path = corrente.toPath()
            if (Files.isSymbolicLink(path)) return null
            val eDirectory = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
            val eRegolare = Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
            if (!eDirectory && !eRegolare) return null
            if (corrente.path != dir.path) {
                val genitore = corrente.parentFile ?: return null
                val genitoreCanonico =
                    runCatching { genitore.canonicalFile }.getOrNull() ?: return null
                if (genitoreCanonico.path != radice.path &&
                    !genitoreCanonico.path.startsWith(radice.path + File.separator)
                ) {
                    return null
                }
            }
            risultato.add(corrente)
            if (risultato.size > MAX_FILE_ALBERO) return null
            if (eDirectory) {
                val figli = corrente.listFiles() ?: return null
                figli.forEach { pila.add(it) }
            } else {
                byteTotali += corrente.length()
                if (byteTotali > MAX_BYTE_ALBERO) return null
            }
        }
        return risultato
    }

    fun dimensioneAlbero(dir: File): Long =
        espandiAlbero(dir)?.filter { it.isFile }?.sumOf { it.length() } ?: 0L

    sealed interface EsitoSpostamento {
        data class Fatto(val destinazione: File) : EsitoSpostamento
        data object Conflitto : EsitoSpostamento
        data class Fallito(val motivo: MotivoFallimento) : EsitoSpostamento
    }

    /**
     * Sposta [sorgente] su [destinazione] (path finale, non cartella) senza
     * mai sovrascrivere. Rename se possibile; altrimenti copia verificata
     * SHA-256 + fsync e solo dopo eliminazione della sorgente.
     */
    fun spostaSenzaSovrascrivere(sorgente: File, destinazione: File): EsitoSpostamento {
        if (destinazione.exists() || Files.isSymbolicLink(destinazione.toPath())) {
            return EsitoSpostamento.Conflitto
        }
        destinazione.parentFile?.let { genitore ->
            if (!creaDirectorySicura(genitore)) {
                return EsitoSpostamento.Fallito(MotivoFallimento.IO)
            }
        }
        if (Files.isSymbolicLink(sorgente.toPath())) {
            return EsitoSpostamento.Fallito(MotivoFallimento.IO)
        }
        // Solo ATOMIC_MOVE: un Files.move semplice cross-volume puo'
        // copiare+eliminare internamente, saltando SHA-256/fsync promessi.
        // Se l'atomico non e' supportato si passa alla copia verificata.
        try {
            Files.move(
                sorgente.toPath(), destinazione.toPath(),
                StandardCopyOption.ATOMIC_MOVE
            )
            return EsitoSpostamento.Fatto(destinazione)
        } catch (e: FileAlreadyExistsException) {
            return EsitoSpostamento.Conflitto
        } catch (e: AtomicMoveNotSupportedException) {
            if (!sorgente.exists()) return EsitoSpostamento.Fallito(MotivoFallimento.IO)
        } catch (e: IOException) {
            // FUSE o rename non possibile: copia verificata, sorgente
            // eliminata solo dopo verifica completa.
            if (!sorgente.exists()) return EsitoSpostamento.Fallito(MotivoFallimento.IO)
        } catch (e: SecurityException) {
            return EsitoSpostamento.Fallito(MotivoFallimento.PERMESSO_NEGATO)
        }
        return copiaVerificataPoiElimina(sorgente, destinazione)
    }

    /**
     * Crea [dir] e gli antenati mancanti un livello alla volta con
     * createDirectory: un livello pre-creato come symlink da terzi viene
     * rifiutato invece di essere seguito (TOCTOU su storage condiviso).
     */
    fun creaDirectorySicura(dir: File): Boolean {
        val mancanti = ArrayDeque<File>()
        var corrente: File? = dir
        while (corrente != null && !corrente.exists()) {
            if (Files.isSymbolicLink(corrente.toPath())) return false
            mancanti.addFirst(corrente)
            corrente = corrente.parentFile
        }
        if (corrente == null) return false
        if (Files.isSymbolicLink(corrente.toPath()) || !corrente.isDirectory) return false
        for (livello in mancanti) {
            try {
                Files.createDirectory(livello.toPath())
            } catch (e: FileAlreadyExistsException) {
                // Comparsa nel frattempo: accettabile solo se directory vera.
                if (Files.isSymbolicLink(livello.toPath()) || !livello.isDirectory) {
                    return false
                }
            } catch (e: IOException) {
                return false
            } catch (e: SecurityException) {
                return false
            }
        }
        return dir.isDirectory && !Files.isSymbolicLink(dir.toPath())
    }

    private fun copiaVerificataPoiElimina(sorgente: File, destinazione: File): EsitoSpostamento {
        // Cleanup solo di cio' che creiamo noi: se la destinazione esiste
        // gia' (anche symlink) e' conflitto e non si tocca nulla.
        if (destinazione.exists() || Files.isSymbolicLink(destinazione.toPath())) {
            return EsitoSpostamento.Conflitto
        }
        var creataDaNoi = false
        val copiato = try {
            if (sorgente.isDirectory) {
                val esito = copiaAlberoVerificato(sorgente, destinazione)
                creataDaNoi = esito.second
                esito.first
            } else {
                val esito = copiaFileVerificatoInterno(sorgente, destinazione)
                creataDaNoi = esito.second
                esito.first
            }
        } catch (e: FileAlreadyExistsException) {
            // Creata da terzi nella finestra TOCTOU: mai cleanup altrui.
            return EsitoSpostamento.Conflitto
        } catch (e: SecurityException) {
            if (creataDaNoi) rimuoviParziale(destinazione)
            return EsitoSpostamento.Fallito(MotivoFallimento.PERMESSO_NEGATO)
        } catch (e: IOException) {
            if (creataDaNoi) rimuoviParziale(destinazione)
            val motivo = if (e.message?.contains("space", ignoreCase = true) == true) {
                MotivoFallimento.SPAZIO_INSUFFICIENTE
            } else {
                MotivoFallimento.IO
            }
            return EsitoSpostamento.Fallito(motivo)
        }
        if (!copiato) {
            if (creataDaNoi) rimuoviParziale(destinazione)
            return EsitoSpostamento.Fallito(MotivoFallimento.COPIA_NON_VERIFICATA)
        }
        // Solo ora, a copia verificata, la sorgente puo' sparire.
        return if (eliminaValidato(sorgente)) {
            EsitoSpostamento.Fatto(destinazione)
        } else {
            // Copia buona ma sorgente non eliminabile: si tiene la copia e
            // si segnala fallimento, mai il contrario.
            EsitoSpostamento.Fallito(MotivoFallimento.IO)
        }
    }

    /** Copia create-new con SHA-256 in streaming, fsync e rilettura di verifica. */
    fun copiaFileVerificato(sorgente: File, destinazione: File): Boolean =
        copiaFileVerificatoInterno(sorgente, destinazione).first

    /**
     * Come [copiaFileVerificato], ma riporta anche se la destinazione e'
     * stata creata da noi (per un cleanup che non tocchi file altrui) e
     * riverifica la sorgente DOPO la copia: size/mtime/fileKey invariati e
     * secondo hash uguale al primo. Una sorgente mutata a pari dimensione
     * durante la copia produce una destinazione "torn": mai verificata,
     * mai sorgente eliminata.
     */
    private fun copiaFileVerificatoInterno(
        sorgente: File,
        destinazione: File
    ): Pair<Boolean, Boolean> {
        if (Files.isSymbolicLink(sorgente.toPath())) return false to false
        if (!Files.isRegularFile(sorgente.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            return false to false
        }
        val sizePrima = sorgente.length()
        val mtimePrima = sorgente.lastModified()
        val chiavePrima = fileKeyDi(sorgente)
        val digestSorgente = MessageDigest.getInstance("SHA-256")
        var creata = false
        FileInputStream(sorgente).use { input ->
            // CREATE_NEW: se la destinazione compare nel frattempo si fallisce,
            // non si tronca mai un file altrui.
            val canale = java.nio.channels.FileChannel.open(
                destinazione.toPath(),
                java.nio.file.StandardOpenOption.CREATE_NEW,
                java.nio.file.StandardOpenOption.WRITE
            )
            creata = true
            java.nio.channels.Channels.newOutputStream(canale).use { output ->
                val buffer = ByteArray(128 * 1024)
                while (true) {
                    val letti = input.read(buffer)
                    if (letti < 0) break
                    digestSorgente.update(buffer, 0, letti)
                    output.write(buffer, 0, letti)
                }
                output.flush()
                canale.force(true)
            }
        }
        val hashCopiato = digestSorgente.digest()
        // Riverifica sorgente: stessa identita', stessa size/mtime, stesso hash.
        if (Files.isSymbolicLink(sorgente.toPath()) ||
            sorgente.length() != sizePrima ||
            sorgente.lastModified() != mtimePrima ||
            (chiavePrima != null && fileKeyDi(sorgente) != chiavePrima)
        ) {
            return false to creata
        }
        val hashSorgenteDopo = sha256(sorgente) ?: return false to creata
        if (!hashCopiato.contentEquals(hashSorgenteDopo)) return false to creata
        if (destinazione.length() != sizePrima) return false to creata
        val digestDestinazione = sha256(destinazione) ?: return false to creata
        if (!hashCopiato.contentEquals(digestDestinazione)) return false to creata
        destinazione.setLastModified(mtimePrima)
        return true to creata
    }

    private fun fileKeyDi(file: File): Any? = runCatching {
        Files.readAttributes(
            file.toPath(),
            java.nio.file.attribute.BasicFileAttributes::class.java,
            LinkOption.NOFOLLOW_LINKS
        ).fileKey()
    }.getOrNull()

    /** Ritorna (successo, destinazione creata da noi). */
    private fun copiaAlberoVerificato(
        sorgente: File,
        destinazione: File
    ): Pair<Boolean, Boolean> {
        val albero = espandiAlbero(sorgente) ?: return false to false
        // Radice destinazione create-new: se esiste gia' (anche symlink
        // pre-piantato) non e' nostra e non va ne' usata ne' ripulita.
        try {
            Files.createDirectory(destinazione.toPath())
        } catch (e: FileAlreadyExistsException) {
            return false to false
        } catch (e: IOException) {
            return false to false
        }
        for (nodo in albero.sortedBy { it.path }) {
            if (nodo.path == sorgente.path) continue
            val relativo = sorgente.toPath().relativize(nodo.toPath())
            val target = destinazione.toPath().resolve(relativo).toFile()
            if (Files.isDirectory(nodo.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                if (!creaDirectorySicura(target)) return false to true
            } else {
                val genitore = target.parentFile ?: return false to true
                if (!creaDirectorySicura(genitore)) return false to true
                if (target.exists() || Files.isSymbolicLink(target.toPath())) {
                    return false to true
                }
                if (!copiaFileVerificato(nodo, target)) return false to true
            }
        }
        return true to true
    }

    fun sha256(file: File): ByteArray? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val letti = input.read(buffer)
                if (letti < 0) break
                digest.update(buffer, 0, letti)
            }
        }
        digest.digest()
    } catch (e: IOException) {
        null
    } catch (e: SecurityException) {
        null
    }

    /**
     * Eliminazione definitiva di un target gia' validato (contenimento e
     * assenza symlink verificati dal chiamante; per le directory l'albero
     * viene riespanso qui senza seguire symlink). Mai deleteRecursively.
     */
    fun eliminaValidato(target: File): Boolean {
        return try {
            if (!target.exists() && !Files.isSymbolicLink(target.toPath())) {
                true
            } else if (Files.isDirectory(target.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                val albero = espandiAlbero(target) ?: return false
                eliminaNodiBottomUp(albero)
            } else {
                // File regolare o symlink: delete rimuove il nodo/link
                // stesso, mai il contenuto puntato.
                Files.deleteIfExists(target.toPath())
                !target.exists() && !Files.isSymbolicLink(target.toPath())
            }
        } catch (e: IOException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    private fun eliminaNodiBottomUp(nodi: List<File>): Boolean =
        nodi.sortedByDescending { it.path.length }.all { nodo ->
            // Riverifica per nodo: un nodo sostituito da symlink nel
            // frattempo viene rimosso come link, senza seguire il target;
            // una directory comparsa dove c'era un file non viene svuotata.
            val path = nodo.toPath()
            when {
                Files.isSymbolicLink(path) -> {
                    Files.deleteIfExists(path)
                    !Files.isSymbolicLink(path)
                }
                Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS) -> {
                    val figli = nodo.listFiles()
                    if (figli == null || figli.isNotEmpty()) {
                        false
                    } else {
                        Files.deleteIfExists(path)
                        !nodo.exists()
                    }
                }
                else -> {
                    Files.deleteIfExists(path)
                    !nodo.exists()
                }
            }
        }

    /**
     * Eliminazione definitiva SENZA tetti albero, solo per payload gia'
     * dentro la trash dir (purge): un payload cresciuto oltre i tetti deve
     * restare purgabile per sempre. Iterativa, symlink mai seguiti (il link
     * viene rimosso, il target no), nodi non regolari rimossi senza aprirli.
     * Il chiamante deve aver verificato il contenimento nella trash dir.
     */
    internal fun eliminaAlberoSenzaTetti(target: File): Boolean {
        return try {
            if (!target.exists() && !Files.isSymbolicLink(target.toPath())) {
                return true
            }
            if (!Files.isDirectory(target.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                Files.deleteIfExists(target.toPath())
                return !target.exists() && !Files.isSymbolicLink(target.toPath())
            }
            val nodi = mutableListOf<File>()
            val pila = ArrayDeque<File>()
            pila.add(target)
            while (pila.isNotEmpty()) {
                val corrente = pila.removeLast()
                nodi.add(corrente)
                if (Files.isDirectory(corrente.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    val figli = corrente.listFiles() ?: return false
                    figli.forEach { pila.add(it) }
                }
            }
            eliminaNodiBottomUp(nodi)
        } catch (e: IOException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    /** Rimozione di una copia parziale creata da noi (mai una sorgente utente). */
    private fun rimuoviParziale(destinazione: File) {
        runCatching { eliminaValidato(destinazione) }
    }

    /** Nome libero in [cartella]: "nome.ext", "nome (1).ext", ... senza toccare nulla. */
    fun destinazioneLibera(cartella: File, nomeFile: String): File {
        val primo = File(cartella, nomeFile)
        if (!primo.exists() && !Files.isSymbolicLink(primo.toPath())) return primo
        val base = nomeFile.substringBeforeLast('.', nomeFile)
        val estensione = nomeFile.substringAfterLast('.', "")
        var indice = 1
        while (true) {
            val candidato = if (estensione.isEmpty()) {
                File(cartella, "$base ($indice)")
            } else {
                File(cartella, "$base ($indice).$estensione")
            }
            if (!candidato.exists() && !Files.isSymbolicLink(candidato.toPath())) return candidato
            indice++
        }
    }

    /**
     * Radice volume derivata da un path /storage/... (per FileManager senza
     * Context). Mai "/storage/emulated" (genitore di TUTTI gli utenti):
     * per l'emulato la radice e' /storage/emulated/<userId> numerico;
     * /storage/self/primary e' l'alias del primario e resta se stesso;
     * altri volumi devono avere un id plausibile (es. "1234-ABCD").
     */
    fun radiceStorageDi(path: String): File? {
        val nomi = File(path).toPath().normalize().map { it.toString() }
            .filter { it != "/" }
        if (nomi.size < 2 || nomi[0] != "storage") return null
        return when {
            nomi[1] == "emulated" -> {
                val utente = nomi.getOrNull(2)?.takeIf { it.all(Char::isDigit) }
                    ?: return null
                File("/storage/emulated/$utente")
            }
            nomi[1] == "self" -> {
                if (nomi.getOrNull(2) == "primary") File("/storage/self/primary") else null
            }
            nomi[1].matches(Regex("[A-Za-z0-9][A-Za-z0-9_-]*")) ->
                File("/storage/${nomi[1]}")
            else -> null
        }
    }

    /**
     * True se un segmento del path e' la trash dir riservata. Il nome e'
     * riservato su ogni volume: nessuna operazione move/rename/create puo'
     * avere sorgente o destinazione dentro (o uguale a) una trash dir,
     * altrimenti gli item cestinati diventano orfani invisibili.
     */
    fun contieneSegmentoTrash(path: String): Boolean =
        File(path).toPath().normalize().any { it.toString() == DisposizioneFileImpl.NOME_TRASH_DIR }

    fun contieneSegmentoTrash(file: File): Boolean = contieneSegmentoTrash(file.path)

    /** Nome cartella valido: singolo segmento, mai "."/".."/separatori/nome riservato. */
    fun nomeSegmentoValido(nome: String): Boolean =
        nome.isNotBlank() && nome != "." && nome != ".." &&
            nome != DisposizioneFileImpl.NOME_TRASH_DIR &&
            !nome.contains(File.separatorChar) && !nome.contains('/')

    fun pathDentro(path: File, contenitore: File): Boolean {
        val p = runCatching { path.canonicalFile.path }.getOrNull() ?: return false
        val c = runCatching { contenitore.canonicalFile.path }.getOrNull() ?: return false
        return p == c || p.startsWith(c + File.separator)
    }

    fun normalizzaMtime(millisOSecondi: Long): Long =
        if (millisOSecondi in 1 until 100_000_000_000L) millisOSecondi * 1000 else millisOSecondi

    fun improntaCoerente(impronta: Impronta, file: File): Boolean {
        if (impronta.isDirectory != file.isDirectory) return false
        if (file.isDirectory) {
            // Per le directory size/mtime del nodo non identificano il
            // contenuto: l'mtime noto viene verificato sotto, ma un'impronta
            // sconosciuta resta ammessa (chiamanti legacy/test); residuo
            // dichiarato, mitigato da contenimento e tetti albero.
        } else {
            // File non vuoto con impronta tutta sconosciuta (0/0): nessuna
            // prova di identita', rifiuto. Un solo campo noto deve combaciare.
            if (impronta.sizeBytes <= 0 && impronta.mtimeMillis <= 0 &&
                file.length() > 0
            ) {
                return false
            }
            if (impronta.sizeBytes > 0 && impronta.sizeBytes != file.length()) {
                return false
            }
        }
        if (impronta.mtimeMillis > 0) {
            val atteso = normalizzaMtime(impronta.mtimeMillis)
            val reale = normalizzaMtime(file.lastModified())
            // Tolleranza 1 s: granularita' MediaStore/FAT, non di piu'.
            if (kotlin.math.abs(atteso - reale) > 1_000) return false
        }
        return true
    }

}
