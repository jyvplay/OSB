// SPDX-License-Identifier: Apache-2.0
package dev.fusion.backup

import dev.fusion.notes.NoteFiles
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Bounded saved-note backup subset, NOT a general extractor. Never copies paths from an archive.
 * Only saved .md files are represented. Draft recovery, trash, locks and SAF trees are excluded.
 * Import validates every entry before returning any note to the publisher.
 */
object NotesBackupArchive {
    const val MAX_TOTAL = 8 * 1024 * 1024
    const val MAX_ZIP = MAX_TOTAL + 256 * 1024
    const val MAX_MANIFEST = 64 * 1024
    data class Content(val notes: Map<String, String>, val sourceVersion: Int, val utf8Bytes: Int)

    fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

    fun readBounded(input: InputStream, limit: Int): ByteArray {
        require(limit in 0..MAX_ZIP + 1024)
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer, 0, minOf(buffer.size, limit - out.size() + 1))
            if (n == -1) break
            require(n > 0) { "Backup input made no progress" }
            require(out.size() + n <= limit) { "Backup size limit exceeded" }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun utf8(bytes: ByteArray): String = Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString()

    fun encode(notes: Map<String, String>): ByteArray {
        require(notes.size <= NoteFiles.MAX_NOTES) { "Too many notes" }
        var total = 0
        val encoded = notes.toSortedMap().mapValues { (name, text) ->
            NoteFiles.validateName(name)
            require(text.length <= NoteFiles.MAX_BYTES) { "Note too large" }
            val bytes = text.toByteArray(Charsets.UTF_8)
            require(utf8(bytes) == text && bytes.size <= NoteFiles.MAX_BYTES) { "Invalid or oversized UTF-8 note" }
            total += bytes.size
            require(total <= MAX_TOTAL) { "Saved notes exceed 8 MiB backup limit" }
            bytes
        }
        val manifest = buildString {
            append("fusion-backup v2\n")
            for ((name, bytes) in encoded) append("$name\t${bytes.size}\t${sha256(bytes)}\n")
        }.toByteArray(Charsets.UTF_8)
        require(manifest.size <= MAX_MANIFEST)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out, Charsets.UTF_8).use { zip ->
            fun entry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name).apply { time = 0L })
                zip.write(bytes); zip.closeEntry()
            }
            entry("fusion-manifest.txt", manifest)
            for ((name, bytes) in encoded) entry("notes/$name.md", bytes)
        }
        return out.toByteArray().also { require(it.size <= MAX_ZIP) }
    }

    /** Scratch directory must be app-private: decrypted ZIP temporarily resides there, never in notes.
     * The one fresh temporary file is deleted in finally; process death can leave a cache remnant.
     * No cleanup ever deletes an unowned destination. A hostile same-UID writer is out of scope.
     */
    fun decode(bytes: ByteArray, scratch: Path): Content {
        require(bytes.size in 22..MAX_ZIP) { "Backup ZIP size" }
        require(bytes.take(4) == listOf<Byte>(0x50, 0x4b, 3, 4)) { "ZIP prefix" }
        val end = ByteBuffer.wrap(bytes, bytes.size - 22, 22).slice().order(ByteOrder.LITTLE_ENDIAN)
        require(end.int == 0x06054b50 && end.short.toInt() == 0 && end.short.toInt() == 0) { "ZIP end/split" }
        val count = end.short.toInt() and 65535
        require(count in 1..NoteFiles.MAX_NOTES + 2 && (end.short.toInt() and 65535) == count) { "ZIP entry count" }
        val centralSize = end.int.toLong() and 0xffffffffL
        val centralAt = end.int.toLong() and 0xffffffffL
        require(centralAt > 0 && centralSize > 0 && centralAt + centralSize == bytes.size.toLong() - 22 && end.short.toInt() == 0) { "ZIP bounds/comment" }
        Files.createDirectories(scratch)
        require(Files.isDirectory(scratch, NOFOLLOW_LINKS)) { "Unsafe scratch directory" }
        val file = Files.createTempFile(scratch, ".fusion-backup-read-", ".zip")
        try {
            Files.write(file, bytes)
            ZipFile(file.toFile(), Charsets.UTF_8).use { zip ->
                require(zip.size() == count) { "ZIP count mismatch" }
                val entries = zip.entries().asSequence().toList()
                require(entries.map { it.name }.toSet().size == entries.size) { "Duplicate archive entry" }
                fun read(entry: ZipEntry, limit: Int): ByteArray {
                    require(!entry.isDirectory && entry.size in 0..limit.toLong()) { "Entry size" }
                    require(entry.method == ZipEntry.STORED || entry.method == ZipEntry.DEFLATED) { "Entry compression" }
                    val data = zip.getInputStream(entry).use { readBounded(it, limit) }
                    require(data.size.toLong() == entry.size && CRC32().apply { update(data) }.value == entry.crc) { "Entry CRC/length" }
                    return data
                }
                val manifestEntry = entries.singleOrNull { it.name == "fusion-manifest.txt" }
                    ?: throw IllegalArgumentException("Missing manifest")
                val manifest = utf8(read(manifestEntry, MAX_MANIFEST))
                val legacy = manifest.startsWith("fusion-backup v1\n")
                val expected = LinkedHashMap<String, Pair<Int, String>>()
                var legacyCount = -1
                if (legacy) {
                    val m = Regex("fusion-backup v1\nfiles=([0-9]{1,3})\ncreated=([0-9]{1,19})\n").matchEntire(manifest)
                        ?: throw IllegalArgumentException("Legacy manifest")
                    legacyCount = m.groupValues[1].toInt()
                } else {
                    require(manifest.startsWith("fusion-backup v2\n") && manifest.endsWith('\n')) { "Manifest version" }
                    var previous = ""
                    for (line in manifest.removePrefix("fusion-backup v2\n").removeSuffix("\n").split('\n').filter { it.isNotEmpty() }) {
                        val fields = line.split('\t')
                        require(fields.size == 3)
                        val (name, size, hash) = fields
                        NoteFiles.validateName(name)
                        require(name > previous && Regex("0|[1-9][0-9]{0,5}").matches(size) && Regex("[0-9a-f]{64}").matches(hash)) { "Manifest row" }
                        expected[name] = size.toInt() to hash
                        previous = name
                    }
                }
                val notes = sortedMapOf<String, String>()
                var total = 0
                var ignoredLegacyLocks = 0
                for (entry in entries) {
                    if (entry.name == "fusion-manifest.txt") continue
                    // Old exporter included the cooperative lock. Accept only an empty one,
                    // never restore it, and still account for it in its legacy manifest count.
                    if (legacy && entry.name == "notes/.notes.lock") {
                        require(read(entry, 0).isEmpty()); ignoredLegacyLocks++; continue
                    }
                    require(entry.name.startsWith("notes/") && entry.name.endsWith(".md")) { "Unknown archive entry" }
                    val name = entry.name.removePrefix("notes/").removeSuffix(".md")
                    NoteFiles.validateName(name)
                    require(!notes.containsKey(name) && notes.size < NoteFiles.MAX_NOTES) { "Duplicate/too many notes" }
                    val data = read(entry, minOf(NoteFiles.MAX_BYTES, MAX_TOTAL - total))
                    total += data.size
                    if (!legacy) require(expected[name] == (data.size to sha256(data))) { "Manifest content mismatch" }
                    notes[name] = utf8(data)
                }
                if (legacy) require(legacyCount == notes.size + ignoredLegacyLocks) { "Legacy count mismatch" }
                else require(expected.keys == notes.keys) { "Missing declared notes" }
                return Content(java.util.Collections.unmodifiableMap(notes), if (legacy) 1 else 2, total)
            }
        } finally { Files.deleteIfExists(file) }
    }
}
