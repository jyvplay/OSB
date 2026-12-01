// SPDX-License-Identifier: Apache-2.0
package dev.fusion.backup

import java.nio.ByteBuffer
import java.security.MessageDigest

/** One read-only, point-in-time comparison, not a sync/restore plan or health certificate.
 * Only names, sizes and fingerprints survive construction; no note text is retained here.
 * Callers must forget this metadata along with the inspected archive, never persist/log it.
 */
class BackupComparison private constructor(
    val archiveSha256: String,
    val savedSnapshotSha256: String,
    entries: List<Entry>,
) {
    enum class Status { IDENTICAL, DIFFERENT, ARCHIVE_ONLY, DEVICE_ONLY }
    data class Fingerprint(val utf8Bytes: Int, val sha256: String)
    data class Entry(val name: String, val status: Status, val archive: Fingerprint?, val saved: Fingerprint?)
    private val inventory = entries.toList()
    val total: Int get() = inventory.size
    val identical: Int = inventory.count { it.status == Status.IDENTICAL }
    val different: Int = inventory.count { it.status == Status.DIFFERENT }
    val archiveOnly: Int = inventory.count { it.status == Status.ARCHIVE_ONLY }
    val deviceOnly: Int = inventory.count { it.status == Status.DEVICE_ONLY }

    /** Copy on return; a caller cast/mutation cannot alter a prior report. */
    fun entries(query: String = "", status: Status? = null): List<Entry> {
        require(query.length <= 128) { "Filter too long" }
        return inventory.filter { it.name.contains(query, ignoreCase = true) && (status == null || it.status == status) }
    }

    internal companion object {
        private fun fingerprint(text: String): Fingerprint {
            val bytes = text.toByteArray(Charsets.UTF_8)
            try { return Fingerprint(bytes.size, NotesBackupArchive.sha256(bytes)) }
            finally { bytes.fill(0) }
        }
        private fun hex(bytes: ByteArray): String = bytes.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

        /** Canonical length-delimited UTF-8 snapshot identity (names AND contents, sorted names).
         * The count/domain prefix prevents empty, renamed, or concatenation-ambiguous snapshots
         * from being treated as identical. Fingerprints are NOT signature/authorship claims. */
        private fun snapshot(saved: Map<String, String>): String {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update("fusion-note-comparison-v1\u0000".toByteArray(Charsets.UTF_8))
            fun length(n: Int) { digest.update(ByteBuffer.allocate(4).putInt(n).array()) }
            length(saved.size)
            for ((name, text) in saved.toSortedMap()) {
                for (value in listOf(name, text)) {
                    val bytes = value.toByteArray(Charsets.UTF_8)
                    try { length(bytes.size); digest.update(bytes) } finally { bytes.fill(0) }
                }
            }
            return hex(digest.digest())
        }
        fun create(archiveSha256: String, archive: Map<String, String>, saved: Map<String, String>): BackupComparison {
            // Both originate from bounded validated archive / locked NoteFiles.exportSaved.
            // Do not replace exact string equality with SHA-only or prefix equality.
            val entries = (archive.keys + saved.keys).toSortedSet().map { name ->
                val a = archive[name]
                val b = saved[name]
                val status = when {
                    a == null -> Status.DEVICE_ONLY
                    b == null -> Status.ARCHIVE_ONLY
                    a == b -> Status.IDENTICAL
                    else -> Status.DIFFERENT
                }
                Entry(name, status, a?.let(::fingerprint), b?.let(::fingerprint))
            }
            return BackupComparison(archiveSha256, snapshot(saved), entries)
        }
    }
}
