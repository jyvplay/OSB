// SPDX-License-Identifier: Apache-2.0
package dev.fusion.backup

import dev.fusion.notes.NoteFiles
import dev.fusion.security.PasswordCrypto
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Path

// sha256 covers the complete encrypted envelope, not authorship or durable storage.
data class BackupReport(val fileCount: Int, val plainBytes: Long, val sealedBytes: Long, val sha256: String)
data class BackupVerification(val fileCount: Int, val noteBytes: Int, val archiveVersion: Int, val envelopeVersion: Int, val sha256: String)

/** Authenticated in-memory reader. No publishing, execution, link navigation or filesystem writes.
 * The bounded plaintext strings live only until the caller forgets this object. Dropping references
 * is NOT guaranteed secure erasure in a managed runtime. Do not serialize it or put it in saved state.
 */
class BackupInspection internal constructor(val verification: BackupVerification, content: Map<String, String>) {
    data class Entry(val name: String, val utf8Bytes: Int, val sha256: String, val lines: Int)
    data class Preview(val display: String, val truncated: Boolean, val originalUtf16Units: Int)
    private val texts = content.toSortedMap().toMap()
    private val inventory = texts.map { (name, text) ->
        val bytes = text.toByteArray(Charsets.UTF_8)
        try { Entry(name, bytes.size, NotesBackupArchive.sha256(bytes), if (text.isEmpty()) 0 else text.count { it == '\n' } + 1) }
        finally { bytes.fill(0) }
    }
    /** New list each time: consumers cannot mutate the verified inventory through a cast. */
    fun entries(query: String = ""): List<Entry> {
        require(query.length <= 128) { "Filter too long" }
        return inventory.filter { it.name.contains(query, ignoreCase = true) }
    }
    /** Compare complete strings, not truncated previews or hashes alone. The service supplies
     * one locked/bounded saved-note snapshot; this method never rereads storage per entry. */
    internal fun compare(saved: Map<String, String>): BackupComparison = BackupComparison.create(verification.sha256, texts, saved)

    /** Plain text only; escape control/bidi formatting so hidden characters cannot forge the UI.
     * The display is deliberately bounded; never imply a truncated preview is the whole note. */
    fun preview(name: String, maxUnits: Int = 4096): Preview {
        require(maxUnits in 1..16384)
        val text = requireNotNull(texts[name]) { "Unknown note" }
        var end = minOf(text.length, maxUnits)
        if (end < text.length && end > 0 && text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
        val display = buildString {
            for (c in text.take(end)) {
                if ((c < ' ' && c != '\n' && c != '\t') || c in '\u007f'..'\u009f' ||
                    c == '\u061c' || c == '\u200e' || c == '\u200f' || c in '\u202a'..'\u202e' || c in '\u2066'..'\u2069') {
                    append("\\u"); append(c.code.toString(16).padStart(4, '0'))
                } else append(c)
            }
        }
        return Preview(display, end < text.length, text.length)
    }
}

/** Real stream/filesystem workflow shared by Android and host tests.
 * All methods block: caller MUST use a background worker. Cooperating note writers use NoteFiles'
 * lock. Provider calls may block indefinitely; readback is not a provider durability guarantee.
 * No external stream opens until export staging/encryption succeeds. Restore authenticates and
 * validates ALL notes before NoteFiles stages/publishes any. Partial publication on I/O failure
 * is reported by ImportNotConfirmed and must be reconciled, never silently retried.
 */
class NotesBackupService(private val notes: NoteFiles, private val scratch: Path) {
    companion object { const val MAX_SEALED = NotesBackupArchive.MAX_ZIP + PasswordCrypto.OVERHEAD_BYTES }
    private fun password(password: CharArray) {
        require(password.size in 8..PasswordCrypto.MAX_PASSWORD_UNITS) { "Use 8..1024 UTF-16 units" }
    }
    @Synchronized
    fun export(password: CharArray, openOutput: () -> OutputStream, openReadback: () -> InputStream): BackupReport {
        password(password)
        val snapshot = notes.exportSaved()
        val plain = NotesBackupArchive.encode(snapshot)
        val sealed = try { PasswordCrypto.encrypt(password, plain) } finally { plain.fill(0) }
        try {
            openOutput().use { output -> output.write(sealed); output.flush() }
            val readback = openReadback().use { NotesBackupArchive.readBounded(it, MAX_SEALED) }
            try { check(readback.contentEquals(sealed)) { "Backup readback mismatch; save not confirmed" } }
            finally { readback.fill(0) }
            return BackupReport(snapshot.size, plain.size.toLong(), sealed.size.toLong(), NotesBackupArchive.sha256(sealed))
        } finally { sealed.fill(0) }
    }
    private data class Verified(val content: NotesBackupArchive.Content, val report: BackupVerification)
    private fun read(password: CharArray, openInput: () -> InputStream): Verified {
        password(password)
        val sealed = openInput().use { NotesBackupArchive.readBounded(it, MAX_SEALED) }
        try {
            val plain = PasswordCrypto.decrypt(password, sealed)
            val content = try { NotesBackupArchive.decode(plain, scratch) } finally { plain.fill(0) }
            return Verified(content, BackupVerification(content.notes.size, content.utf8Bytes, content.sourceVersion,
                if (sealed[3] == '2'.code.toByte()) 2 else 1, NotesBackupArchive.sha256(sealed)))
        } finally { sealed.fill(0) }
    }
    /** Actual decrypt + full validation, but ZERO saved-note writes. A successful local drill is
     * not proof of a future device restore or of a retained password. */
    @Synchronized
    fun verify(password: CharArray, openInput: () -> InputStream): BackupVerification = read(password, openInput).report

    /** Authenticates/validates exactly once before making ANY name or preview available. */
    @Synchronized
    fun inspect(password: CharArray, openInput: () -> InputStream): BackupInspection {
        val verified = read(password, openInput)
        return BackupInspection(verified.report, verified.content.notes)
    }

    /** Explicit user-requested local comparison. Input is already authenticated. No provider is
     * reopened, password retained or note published. Lock/read failure is a failure, never empty. */
    @Synchronized
    fun compare(inspection: BackupInspection): BackupComparison = inspection.compare(notes.exportSaved())

    @Synchronized
    fun restore(password: CharArray, openInput: () -> InputStream): NoteFiles.ImportReceipt =
        notes.importCopies(read(password, openInput).content.notes)
}
