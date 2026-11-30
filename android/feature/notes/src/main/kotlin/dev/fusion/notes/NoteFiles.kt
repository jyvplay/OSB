package dev.fusion.notes

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.*
import java.security.MessageDigest

/** A revision is an optimistic concurrency token, not authentication or encryption. */
data class NoteRevision(val name: String, val sha256: String)
data class NoteSnapshot(val name: String, val text: String, val revision: NoteRevision)
/** Persisted identity: name, unique token and saved revision are encoded with the bytes in one trash filename. */
data class TrashedNote(val name: String, val token: String, val revision: NoteRevision)
class NoteConflict(message: String) : IllegalStateException(message)
class NotesBusy : IllegalStateException("Another notes operation is active. Retry explicitly.")

/**
 * PR-02 bounded UTF-8 Markdown files in a trusted app-private directory.
 * All cooperating writers take the same OS file lock; stale edits are refused.
 * File force -> atomic rename (no non-atomic fallback) -> exact readback -> directory force.
 * Not a backup, encryption, arbitrary-writer CAS, or a physical-power-loss proof.
 * // [U] verify on API 34/36/37: Android filesystem atomic move, locks and directory force.
 */
class NoteFiles(directory: Path) {
    companion object {
        const val MAX_BYTES = 256 * 1024
        const val MAX_NOTES = 256
        const val MAX_TRASH = 256
        fun validateName(name: String) {
            require(name.length in 1..64 && name.toByteArray(Charsets.UTF_8).size <= 128 &&
                name.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
                "Use 1–64 letters/digits, - or _ (at most 128 UTF-8 bytes). No paths."
            }
        }
        private fun digest(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        private fun encode(text: String): ByteArray {
            require(text.length <= MAX_BYTES) { "Note exceeds 256 KiB" }
            val encoded = Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(text))
            require(encoded.remaining() <= MAX_BYTES) { "Note exceeds 256 KiB UTF-8" }
            return ByteArray(encoded.remaining()).also(encoded::get)
        }
        private fun decode(bytes: ByteArray): String = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }
    private val root: Path
    init {
        Files.createDirectories(directory)
        require(Files.isDirectory(directory, NOFOLLOW_LINKS)) { "Notes directory must not be a symbolic link" }
        root = directory.toRealPath()
    }
    private fun path(name: String): Path { validateName(name); return root.resolve("$name.md") }
    private fun <T> locked(operation: () -> T): T {
        FileChannel.open(root.resolve(".notes.lock"), CREATE, WRITE, NOFOLLOW_LINKS).use { channel ->
            val lock = try { channel.tryLock() } catch (_: OverlappingFileLockException) { throw NotesBusy() }
            if (lock == null) throw NotesBusy()
            lock.use { return operation() }
        }
    }
    private fun namesUnlocked(): List<String> {
        val names = ArrayList<String>()
        Files.newDirectoryStream(root, "*.md").use { entries ->
            for (entry in entries) {
                require(names.size < MAX_NOTES) { "Notes inventory exceeds 256; nothing was removed" }
                require(Files.isRegularFile(entry, NOFOLLOW_LINKS)) { "Non-regular note refused" }
                val name = entry.fileName.toString().removeSuffix(".md")
                validateName(name)
                names.add(name)
            }
        }
        return names.sorted()
    }
    fun list(): List<String> = locked { namesUnlocked() }
    /** Saved-note graph under the same cooperative writer lock; unsaved drafts are deliberately excluded. */
    fun links(): NoteLinkGraph = locked {
        NoteLinks.build(namesUnlocked().asSequence().map { name -> snapshot(name,bytesUnlocked(path(name))) })
    }
    private fun bytesUnlocked(file: Path): ByteArray {
        require(Files.isRegularFile(file, NOFOLLOW_LINKS)) { "Note is missing or not a regular file" }
        FileChannel.open(file, READ, NOFOLLOW_LINKS).use { channel ->
            require(channel.size() <= MAX_BYTES) { "Note exceeds 256 KiB" }
            val result = ByteArrayOutputStream()
            val buffer = ByteBuffer.allocate(8192)
            while (true) {
                buffer.clear()
                val count = channel.read(buffer)
                if (count == -1) break
                require(result.size() + count <= MAX_BYTES) { "Note grew beyond 256 KiB" }
                result.write(buffer.array(), 0, count)
            }
            return result.toByteArray()
        }
    }
    private fun snapshot(name: String, bytes: ByteArray) = NoteSnapshot(name, decode(bytes), NoteRevision(name, digest(bytes)))
    fun load(name: String): NoteSnapshot { val file = path(name); return locked { snapshot(name, bytesUnlocked(file)) } }
    private fun checkRevision(name: String, file: Path, expected: NoteRevision?) {
        require(expected == null || expected.name == name) { "Revision belongs to another note" }
        if (Files.exists(file, NOFOLLOW_LINKS)) {
            val bytes = bytesUnlocked(file)
            if (expected == null || expected.sha256 != digest(bytes)) throw NoteConflict("Note already exists or changed; reopen before saving/deleting.")
        } else if (expected != null) throw NoteConflict("Note was removed; save under a new name explicitly.")
    }
    fun save(name: String, text: String, expected: NoteRevision?): NoteSnapshot {
        val file = path(name)
        val bytes = encode(text) // Validate everything before creating a temporary file.
        return locked {
            checkRevision(name, file, expected)
            if (expected == null) require(namesUnlocked().size < MAX_NOTES) { "256-note limit reached" }
            // The JDK returns an already-created fresh file. A failed exclusive create
            // must never make our cleanup delete someone else's pre-existing path.
            val temporary = Files.createTempFile(root, ".note-write-", ".tmp")
            var published = false
            try {
                FileChannel.open(temporary, WRITE, NOFOLLOW_LINKS).use { channel ->
                    val buffer = ByteBuffer.wrap(bytes)
                    while (buffer.hasRemaining()) channel.write(buffer)
                    channel.force(true)
                }
                // No fallback to a truncating write if atomic publication is unsupported.
                Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING)
                published = true
                check(bytesUnlocked(file).contentEquals(bytes)) { "Published note failed exact readback" }
                FileChannel.open(root, READ).use { it.force(true) }
                snapshot(name, bytes)
            } catch (e: Exception) {
                throw java.io.IOException("Save not confirmed; ${if (published) "new bytes may be published" else "inspect the note before retrying"}. Reopen to reconcile.", e)
            } finally {
                // Only our fresh temporary path; never the note or an unrelated document.
                Files.deleteIfExists(temporary)
            }
        }
    }
    /** Consistent saved-note snapshot under the same lock as editor saves. No drafts/trash/locks.
     * The aggregate bound is checked before retaining each decoded note.
     */
    fun exportSaved(maxTotalBytes: Int = 8 * 1024 * 1024): Map<String, String> = locked {
        require(maxTotalBytes in 0..8 * 1024 * 1024)
        val result = sortedMapOf<String, String>()
        var total = 0
        for (name in namesUnlocked()) {
            val bytes = bytesUnlocked(path(name))
            require(bytes.size <= maxTotalBytes - total) { "Saved notes exceed backup size limit" }
            total += bytes.size
            result[name] = decode(bytes)
        }
        java.util.Collections.unmodifiableMap(result)
    }

    data class ImportReceipt(val importedNames: List<String>)
    class ImportNotConfirmed(val publishedNames: List<String>, val uncertainName: String?, cause: Exception) :
        java.io.IOException("Restore not confirmed: ${publishedNames.size} note(s) published; inspect saved notes before retrying. No existing note was intentionally overwritten.", cause)

    /** Validate and stage the entire batch before publication; refuse all known capacity/name/input
     * failures before touching saved notes. Publication is atomic PER NOTE, not for the batch.
     * I/O failure or process death may leave a prefix published; never roll back by deleting notes.
     * All cooperating owners share the lock. Arbitrary same-UID writers are outside this contract.
     */
    fun importCopies(notes: Map<String, String>): ImportReceipt {
        require(notes.size <= MAX_NOTES) { "Too many notes" }
        var total = 0
        val encoded = notes.toSortedMap().mapValues { (name, text) ->
            validateName(name)
            encode(text).also { bytes ->
                require(bytes.size <= 8 * 1024 * 1024 - total) { "Restore exceeds 8 MiB" }
                total += bytes.size
            }
        }
        return locked {
            val used = namesUnlocked().toMutableSet()
            require(used.size + encoded.size <= MAX_NOTES) { "Restore would exceed 256 saved notes; nothing published" }
            // Reserve every incoming original name before allocating collision names, so a
            // renamed a never steals an unrelated incoming a_restored_1.
            val reserved = used.toMutableSet().apply { addAll(encoded.keys) }
            val planned = linkedMapOf<String, ByteArray>()
            for ((name, bytes) in encoded) {
                val target = if (name !in used) name else {
                    var n = 1
                    var candidate: String
                    do {
                        val suffix = "_restored_${n++}"
                        var base = name
                        while (base.length + suffix.length > 64 || (base + suffix).toByteArray(Charsets.UTF_8).size > 128) base = base.dropLast(1)
                        candidate = base + suffix
                    } while (candidate in reserved)
                    candidate
                }
                validateName(target)
                require(!Files.exists(path(target), NOFOLLOW_LINKS)) { "Restore destination exists" }
                reserved.add(target)
                planned[target] = bytes
            }
            val staged = linkedMapOf<String, Path>()
            val published = arrayListOf<String>()
            var uncertain: String? = null
            try {
                for ((name, bytes) in planned) {
                    val temporary = Files.createTempFile(root, ".note-import-", ".tmp")
                    staged[name] = temporary
                    FileChannel.open(temporary, WRITE, NOFOLLOW_LINKS).use { channel ->
                        val buffer = ByteBuffer.wrap(bytes)
                        while (buffer.hasRemaining()) check(channel.write(buffer) > 0) { "No write progress" }
                        channel.force(true)
                    }
                }
                for ((name, temporary) in staged) {
                    uncertain = name
                    require(!Files.exists(path(name), NOFOLLOW_LINKS)) { "Restore destination appeared" }
                    Files.move(temporary, path(name), ATOMIC_MOVE)
                    published.add(name)
                    check(bytesUnlocked(path(name)).contentEquals(planned.getValue(name))) { "Restore readback mismatch" }
                    uncertain = null
                }
                FileChannel.open(root, READ).use { it.force(true) }
                ImportReceipt(java.util.Collections.unmodifiableList(published.toList()))
            } catch (e: Exception) {
                throw ImportNotConfirmed(published.toList(), uncertain, e)
            } finally {
                for (temporary in staged.values) Files.deleteIfExists(temporary)
            }
        }
    }

    private fun trashDirectory(create: Boolean): Path? {
        val directory=root.resolve(".trash-v1")
        if(!Files.exists(directory,NOFOLLOW_LINKS)) {
            if(!create) return null
            Files.createDirectory(directory)
        }
        require(Files.isDirectory(directory,NOFOLLOW_LINKS)) { "Trash must be a real directory" }
        return directory
    }
    private fun trashName(entry: TrashedNote): String {
        validateName(entry.name)
        require(entry.revision.name==entry.name && entry.token.matches(Regex("[0-9a-f]{32}")) &&
            entry.revision.sha256.matches(Regex("[0-9a-f]{64}"))) { "Invalid trash identity" }
        return "${entry.name}--${entry.token}_${entry.revision.sha256}.md"
    }
    private fun trashUnlocked(): List<TrashedNote> {
        val directory=trashDirectory(false) ?: return emptyList()
        val result=ArrayList<TrashedNote>()
        Files.newDirectoryStream(directory).use { entries ->
            for(file in entries) {
                require(result.size<MAX_TRASH) { "Trash inventory exceeds 256; nothing was removed" }
                val match=Regex("(.+)--([0-9a-f]{32})_([0-9a-f]{64})\\.md").matchEntire(file.fileName.toString())
                    ?: throw IllegalStateException("Unrecognized trash entry; nothing was removed")
                val (name,token,sha)=match.destructured
                val entry=TrashedNote(name,token,NoteRevision(name,sha))
                require(trashName(entry)==file.fileName.toString())
                val note=snapshot(name,bytesUnlocked(file))
                require(note.revision==entry.revision) { "Trashed revision changed; restore refused" }
                result.add(entry)
            }
        }
        return java.util.Collections.unmodifiableList(result.sortedWith(compareBy({ it.name },{ it.token })))
    }
    /** No automatic expiry or purge. At capacity, deletion refuses and preserves the live note. */
    fun trash(): List<TrashedNote> = locked { trashUnlocked() }
    private fun forceDirectories(trash: Path) {
        FileChannel.open(trash,READ).use { it.force(true) }
        FileChannel.open(root,READ).use { it.force(true) }
    }
    /** Moves the SAVED revision, not an unsaved UI draft. One atomic same-filesystem rename, no unlink/copy fallback. */
    fun delete(name: String, expected: NoteRevision): TrashedNote {
        val file=path(name)
        return locked {
            checkRevision(name,file,expected)
            require(trashUnlocked().size<MAX_TRASH) { "Trash full; saved note retained" }
            val bytes=bytesUnlocked(file)
            val entry=TrashedNote(name,java.util.UUID.randomUUID().toString().replace("-",""),expected)
            val directory=requireNotNull(trashDirectory(true))
            val target=directory.resolve(trashName(entry))
            require(!Files.exists(target,NOFOLLOW_LINKS)) { "Trash identity collision" }
            try {
                Files.move(file,target,ATOMIC_MOVE)
                check(bytesUnlocked(target).contentEquals(bytes)) { "Trash readback mismatch" }
                forceDirectories(directory)
            } catch(error: Exception) {
                throw java.io.IOException("Trash move not confirmed; inspect saved notes and trash before retrying. No cleanup deletion performed.",error)
            }
            entry
        }
    }
    /** Never overwrites even an identical current note. Receipt must still identify the saved bytes. */
    fun restore(entry: TrashedNote): NoteSnapshot = locked {
        val filename=trashName(entry)
        val directory=requireNotNull(trashDirectory(false)) { "Trash entry is missing" }
        val source=directory.resolve(filename)
        val bytes=bytesUnlocked(source)
        val note=snapshot(entry.name,bytes)
        require(note.revision==entry.revision) { "Trashed revision changed; restore refused" }
        val target=path(entry.name)
        require(!Files.exists(target,NOFOLLOW_LINKS)) { "A saved note already uses this name; neither version was changed" }
        require(namesUnlocked().size<MAX_NOTES) { "256-note limit reached; trash retained" }
        try {
            Files.move(source,target,ATOMIC_MOVE)
            check(bytesUnlocked(target).contentEquals(bytes)) { "Restore readback mismatch" }
            forceDirectories(directory)
        } catch(error: Exception) {
            throw java.io.IOException("Restore not confirmed; inspect saved notes and trash before retrying. No cleanup deletion performed.",error)
        }
        note
    }
}
