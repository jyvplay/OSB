// SPDX-License-Identifier: Apache-2.0
package dev.fusion.testing

import dev.fusion.backup.*
import dev.fusion.notes.*
import dev.fusion.security.PasswordCrypto
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Actual JVM files, crypto providers, locks and fault-injected streams, not Android providers. */
object R177BackupChecks {
    private var assertions = 0
    private fun yes(value: Boolean) { check(value); assertions++ }
    private fun refuses(action: () -> Unit) {
        try { action() } catch (_: Exception) { assertions++; return }
        error("Expected refusal")
    }
    @JvmStatic fun main(args: Array<String>) {
        val root = java.nio.file.Path.of(args[1]); Files.createDirectories(root)
        when (args[0]) {
            "archives" -> {
                Files.list(root).use { paths -> paths.filter { it.toString().endsWith(".zip") }.sorted().forEach { file ->
                    val result = try {
                        val c = NotesBackupArchive.decode(Files.readAllBytes(file), root.resolve("scratch"))
                        val fingerprint = c.notes.toSortedMap().entries.joinToString("") { (name, text) ->
                            name + ":" + text.toByteArray(Charsets.UTF_8).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') } + "\n"
                        }
                        "OK\t${c.notes.size}\t${c.utf8Bytes}\t${NotesBackupArchive.sha256(fingerprint.toByteArray(Charsets.UTF_8))}"
                    } catch (_: Exception) { "REF" }
                    println("${file.fileName}\t$result")
                } }
            }
            "crypto" -> {
                val password = Files.readString(root.resolve("password.txt")).toCharArray()
                for (name in listOf("fsb1", "fsb2")) {
                    val plain = PasswordCrypto.decrypt(password, Files.readAllBytes(root.resolve("$name.bin")))
                    Files.write(root.resolve("$name.plain"), plain)
                }
                Files.write(root.resolve("kotlin-fsb2.bin"), PasswordCrypto.encrypt(password, Files.readAllBytes(root.resolve("expected.plain"))))
                password.fill('\u0000'); println("R177_CRYPTO_INTEROP_PRODUCED")
            }
            "workflow" -> workflow(root)
            else -> error("Unknown mode")
        }
    }
    private fun workflow(root: java.nio.file.Path) {
        yes(dev.fusion.model.PilotPolicy.module("backup").access == dev.fusion.model.PilotAccess.BLOCKED)
        yes(!dev.fusion.model.PilotPolicy.mayRun("backup", setOf("backup", "backup-check")))
        yes(!dev.fusion.model.PilotPolicy.mayRun("backup-check", emptySet()))
        yes(dev.fusion.model.PilotPolicy.mayRun("backup-check", setOf("backup-check")))
        val schema = dev.fusion.native.FixedWidthParser.Schema(listOf(
            dev.fusion.native.FixedWidthParser.Column("id", 2), dev.fusion.native.FixedWidthParser.Column("name", 3)))
        yes(schema.totalWidth == 5)
        yes(dev.fusion.native.FixedWidthParser.parse("12abc\n34 de\n", schema).rows.map { it.values } == listOf(listOf("12", "abc"), listOf("34", " de")))
        yes(dev.fusion.native.FixedWidthParser.parse("12 de", schema, true).rows.single().values == listOf("12", "de"))
        refuses { dev.fusion.native.FixedWidthParser.parse("shorter", schema) }
        val ordinaryZip = root.resolve("crc.zip")
        java.util.zip.ZipOutputStream(Files.newOutputStream(ordinaryZip)).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("entry")); zip.write("real ZIP bytes".toByteArray()); zip.closeEntry()
        }
        val integrity = dev.fusion.archive.ArchiveIntegrityVerifier.verify(ordinaryZip.toFile())
        yes(integrity.valid && integrity.totalEntries == 1 && integrity.totalBytes == 14L)
        refuses { dev.fusion.archive.ArchiveIntegrityVerifier.verify(ordinaryZip.toFile(), 13) }
        yes(dev.fusion.archive.ArchiveIntegrityVerifier.verify(ordinaryZip.toFile(), 14).valid)
        val damaged = Files.readAllBytes(ordinaryZip)
        val central = (0..damaged.size - 4).first { n -> damaged[n] == 0x50.toByte() && damaged[n+1] == 0x4b.toByte() && damaged[n+2] == 1.toByte() && damaged[n+3] == 2.toByte() }
        damaged[central + 16] = (damaged[central + 16].toInt() xor 1).toByte()
        Files.write(ordinaryZip, damaged)
        yes(!dev.fusion.archive.ArchiveIntegrityVerifier.verify(ordinaryZip.toFile()).valid)
        val source = NoteFiles(root.resolve("source"))
        source.save("alpha", "# Saved α\n[[beta]]\n", null)
        source.save("beta", "\u0000Binary-looking note remains UTF-8 text\n", null)
        // Export excludes recovery/trash/lock/temp files, not merely file.isFile.
        Files.writeString(root.resolve("source/.draft-secret"), "not in backup")
        val deleted = source.save("discarded", "trash secret", null)
        source.delete("discarded", deleted.revision)
        yes(source.exportSaved().keys == setOf("alpha", "beta"))
        refuses { source.exportSaved(1) }
        val before = source.exportSaved()
        val service = NotesBackupService(source, root.resolve("scratch"))
        val password = "a valid password α".toCharArray()
        val exported = root.resolve("export.fsb")
        var opens = 0
        val report = service.export(password, { opens++; Files.newOutputStream(exported) }, { Files.newInputStream(exported) })
        yes(opens == 1 && report.fileCount == 2 && report.sha256.length == 64)
        yes(Files.readAllBytes(exported).take(4) == "FSB2".toByteArray().toList())
        yes(report.sealedBytes == Files.size(exported))
        val verified = service.verify(password) { Files.newInputStream(exported) }
        yes(verified.fileCount == 2 && verified.archiveVersion == 2 && verified.envelopeVersion == 2)
        yes(verified.sha256 == report.sha256 && source.exportSaved() == before)
        yes(Files.list(root.resolve("scratch")).use { it.count() } == 0L)
        // R178: real authenticated selected-archive reader, never a restore or current-notes read.
        val inspected = service.inspect(password) { Files.newInputStream(exported) }
        yes(inspected.verification == verified)
        yes(inspected.entries().map { it.name } == listOf("alpha", "beta"))
        yes(inspected.entries("ALP").single().name == "alpha")
        yes(inspected.entries("not present").isEmpty())
        yes(inspected.entries().single { it.name == "alpha" }.utf8Bytes == before.getValue("alpha").toByteArray().size)
        yes(inspected.entries().single { it.name == "alpha" }.sha256 == NotesBackupArchive.sha256(before.getValue("alpha").toByteArray()))
        val copy = inspected.entries() as MutableList
        copy.clear()
        yes(inspected.entries().size == 2) // public list mutation cannot corrupt verified inventory
        yes(inspected.preview("alpha").display == before.getValue("alpha"))
        yes(!inspected.preview("alpha").truncated)
        yes(inspected.preview("beta").display.startsWith("\\u0000"))
        yes(inspected.preview("alpha", 1).truncated && inspected.preview("alpha", 1).display == "#")
        refuses { inspected.entries("x".repeat(129)) }
        refuses { inspected.preview("missing") }
        refuses { inspected.preview("alpha", 0) }
        refuses { inspected.preview("alpha", 16385) }
        refuses { service.inspect("wrong password".toCharArray()) { Files.newInputStream(exported) } }
        yes(source.exportSaved() == before)
        yes(Files.list(root.resolve("scratch")).use { it.count() } == 0L)
        val maliciousText = "safe\u202ehidden\u2066\u0001<https://example.invalid>\n" + "😀".repeat(3000)
        val attackSealed = dev.fusion.security.PasswordCrypto.encrypt(password, NotesBackupArchive.encode(mapOf("unicode" to maliciousText, "empty" to "")))
        val attacked = service.inspect(password) { attackSealed.inputStream() }
        yes(attacked.entries().single { it.name == "empty" }.utf8Bytes == 0)
        yes(attacked.entries().single { it.name == "empty" }.lines == 0)
        val preview = attacked.preview("unicode")
        yes(preview.truncated && preview.originalUtf16Units == maliciousText.length)
        yes("\u202e" !in preview.display && "\\u202e" in preview.display && "\\u2066" in preview.display && "\\u0001" in preview.display)
        yes(!preview.display.last().isHighSurrogate())
        yes(source.exportSaved() == before)
        val destination = NoteFiles(root.resolve("destination"))
        destination.save("alpha", "existing data", null)
        val restored = NotesBackupService(destination, root.resolve("scratch"))
        val receipt = restored.restore(password) { Files.newInputStream(exported) }
        yes(receipt.importedNames == listOf("alpha_restored_1", "beta"))
        yes(destination.load("alpha").text == "existing data")
        yes(destination.load("alpha_restored_1").text == before["alpha"])
        yes(destination.load("beta").text == before["beta"])
        yes(source.exportSaved() == before)
        val destBefore = destination.exportSaved()
        refuses { restored.restore("wrong password".toCharArray()) { Files.newInputStream(exported) } }
        yes(destination.exportSaved() == destBefore)
        val sealed = Files.readAllBytes(exported)
        for (at in listOf(0, 3, 4, 19, 20, 31, 32, sealed.lastIndex)) {
            val tampered = sealed.copyOf().also { it[at] = (it[at].toInt() xor 1).toByte() }
            refuses { restored.restore(password) { tampered.inputStream() } }
            yes(destination.exportSaved() == destBefore)
        }
        val downgraded = sealed.copyOf().also { it[3] = '1'.code.toByte() }
        refuses { restored.restore(password) { downgraded.inputStream() } }
        yes(destination.exportSaved() == destBefore)
        val authenticatedBadZip = PasswordCrypto.encrypt(password, "not a ZIP".toByteArray())
        refuses { restored.restore(password) { authenticatedBadZip.inputStream() } }
        yes(destination.exportSaved() == destBefore)
        refuses { service.verify(password) { object : InputStream() {
            override fun read() = 0
            override fun read(b: ByteArray, off: Int, len: Int) = 0
        } } }
        refuses { NotesBackupArchive.readBounded(ByteArray(11).inputStream(), 10) }
        refuses { PasswordCrypto.encrypt(charArrayOf('\ud800'), byteArrayOf()) }
        refuses { PasswordCrypto.encrypt(CharArray(1025) { 'a' }, byteArrayOf()) }
        refuses { PasswordCrypto.decrypt(password, ByteArray(47)) }
        var forbiddenOpens = 0
        refuses { service.export("short".toCharArray(), { forbiddenOpens++; ByteArrayOutputStream() }, { byteArrayOf().inputStream() }) }
        yes(forbiddenOpens == 0)
        refuses { service.export(password, { object : OutputStream() { override fun write(b: Int) { throw IOException("injected write failure") } } }, { error("readback after write failure") }) }
        var readbackAfterClose = false
        refuses { service.export(password, { object : ByteArrayOutputStream() { override fun close() { throw IOException("injected close failure") } } }, { readbackAfterClose = true; byteArrayOf().inputStream() }) }
        yes(!readbackAfterClose)
        refuses { service.export(password, { ByteArrayOutputStream() }, { "corrupt readback".byteInputStream() }) }
        yes(source.exportSaved() == before)
        // Validate whole import batch before touching any saved note.
        refuses { destination.importCopies(linkedMapOf("good" to "ok", "../escape" to "bad")) }
        refuses { destination.importCopies(linkedMapOf("good" to "ok", "bad" to "\ud800")) }
        refuses { destination.importCopies(mapOf("big" to "x".repeat(NoteFiles.MAX_BYTES + 1))) }
        yes(destination.exportSaved() == destBefore)
        val capacity = NoteFiles(root.resolve("capacity"))
        val names = (1..255).associate { "n$it" to "v" }
        yes(capacity.importCopies(names).importedNames.size == 255)
        refuses { capacity.importCopies(mapOf("extra" to "x", "another" to "y")) }
        yes(capacity.list().size == 255 && "extra" !in capacity.list())
        val collision = NoteFiles(root.resolve("collision"))
        val longName = "界".repeat(42)
        collision.save(longName, "old", null)
        val collisionReceipt = collision.importCopies(mapOf(longName to "new", "${longName.take(38)}_restored_1" to "independent"))
        yes(collisionReceipt.importedNames.size == 2)
        for (name in collisionReceipt.importedNames) { NoteFiles.validateName(name); yes(collision.load(name).text != "old") }
        yes(collision.load(longName).text == "old")
        // Derived attacker: the name allocator must reserve incoming originals before suffix allocation.
        val reserved = NoteFiles(root.resolve("reserved"))
        reserved.save("a", "old", null)
        yes(reserved.importCopies(mapOf("a" to "copy", "a_restored_1" to "other")).importedNames == listOf("a_restored_2", "a_restored_1"))
        yes(reserved.load("a_restored_1").text == "other" && reserved.load("a_restored_2").text == "copy")
        FileChannel.open(root.resolve("destination/.notes.lock"), WRITE).use { channel -> channel.lock().use {
            refuses { destination.importCopies(mapOf("locked" to "x")) }
            refuses { destination.exportSaved() }
        } }
        yes(destination.exportSaved() == destBefore)
        val symlink = root.resolve("symlink-notes")
        Files.createSymbolicLink(symlink, root.resolve("destination"))
        refuses { NoteFiles(symlink) }
        // Real contention: neither winner may overwrite the other. Busy is an explicit retry outcome.
        val gate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val tasks = (1..2).map { n -> pool.submit<Boolean> {
                gate.await()
                try { NoteFiles(root.resolve("concurrent")).importCopies(mapOf("same" to "writer$n")); true }
                catch (_: NotesBusy) { false }
            } }
            gate.countDown()
            val successes = tasks.count { it.get(10, TimeUnit.SECONDS) }
            val concurrent = NoteFiles(root.resolve("concurrent"))
            yes(successes in 1..2 && concurrent.list().size == successes)
            yes(concurrent.exportSaved().values.toSet().size == successes)
        } finally { pool.shutdownNow() }
        val randomized = PasswordCrypto.encrypt(password, byteArrayOf(1, 2, 3))
        yes(!randomized.contentEquals(PasswordCrypto.encrypt(password, byteArrayOf(1, 2, 3))))
        yes(PasswordCrypto.decrypt(password, randomized).contentEquals(byteArrayOf(1, 2, 3)))
        Files.writeString(root.resolve("observations.tsv"), "exported_notes\t${report.fileCount}\nsealed_bytes\t${report.sealedBytes}\nsha256\t${report.sha256}\nverified_without_writes\t${source.exportSaved() == before}\nrestored_copies\t${receipt.importedNames.size}\nexisting_note_preserved\t${destination.load("alpha").text == "existing data"}\nassertions\t$assertions\n")
        password.fill('\u0000')
        println("R177_BACKUP_WORKFLOW_OK assertions=$assertions actual_files=true actual_locks=true android=false")
    }
}
