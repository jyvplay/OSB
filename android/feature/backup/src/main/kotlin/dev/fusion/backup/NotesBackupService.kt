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

    @Synchronized
    fun restore(password: CharArray, openInput: () -> InputStream): NoteFiles.ImportReceipt =
        notes.importCopies(read(password, openInput).content.notes)
}
