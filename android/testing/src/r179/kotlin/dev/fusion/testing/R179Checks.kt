// SPDX-License-Identifier: Apache-2.0
package dev.fusion.testing

import dev.fusion.backup.*
import dev.fusion.notes.NoteFiles
import dev.fusion.security.PasswordCrypto
import dev.fusion.ooxml.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.channels.FileChannel
import java.util.Base64

/** Actual public service/formula/workbook entry points, no JUnit emulation or Android stubs. */
object R179Checks {
    private var assertions = 0
    private fun yes(value: Boolean) { check(value) { "R179 assertion ${assertions + 1}" }; assertions++ }
    private fun refuses(action: () -> Unit) {
        var refused = false
        try { action() } catch (_: IllegalArgumentException) { refused = true } catch (_: IllegalStateException) { refused = true } catch (_: NoSuchElementException) { refused = true }
        yes(refused)
    }
    private fun b64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())
    @JvmStatic fun main(args: Array<String>) {
        if (args[0] == "formula") {
            generateSequence(::readLine).forEach { formula ->
                val got = FormulaEval.evaluateFormulaAsGrid(formula, emptyMap())[0][0]
                println(when (got) {
                    is FormulaEval.CellValue.Num -> "N\t${got.value}"
                    is FormulaEval.CellValue.Err -> "E\t${got.displayText()}"
                    else -> "S\t${b64(got.displayText())}"
                })
            }; return
        }
        val root = Path.of(args[1]); Files.createDirectories(root)
        if (args[0] == "sheet") { sheet(root); return }
        check(args[0] == "comparison")
        val notes = NoteFiles(root.resolve("notes"))
        val service = NotesBackupService(notes, root.resolve("scratch"))
        val archive = linkedMapOf("identical" to "α exact\n", "different" to "AAA", "missing" to "archive only", "empty" to "", "prefix" to "p".repeat(5000) + "A")
        val sealed = PasswordCrypto.encrypt("test password".toCharArray(), NotesBackupArchive.encode(archive))
        val inspection = service.inspect("test password".toCharArray()) { sealed.inputStream() }
        for ((name, text) in mapOf("identical" to "α exact\n", "different" to "BBB", "new" to "device only", "empty" to "", "prefix" to "p".repeat(5000) + "B")) notes.save(name, text, null)
        val before = notes.exportSaved()
        val report = service.compare(inspection)
        yes(report.total == 6 && report.identical == 2 && report.different == 2 && report.archiveOnly == 1 && report.deviceOnly == 1)
        yes(report.entries().map { it.name } == listOf("different", "empty", "identical", "missing", "new", "prefix"))
        yes(report.entries("IDENT").single().status == BackupComparison.Status.IDENTICAL)
        yes(report.entries(status = BackupComparison.Status.DIFFERENT).map { it.name } == listOf("different", "prefix"))
        yes(report.entries("absent").isEmpty())
        val mutable = report.entries() as MutableList
        mutable.clear(); yes(report.total == 6 && report.entries().size == 6)
        yes(report.entries().single { it.name == "different" }.let { it.archive!!.utf8Bytes == it.saved!!.utf8Bytes && it.archive.sha256 != it.saved.sha256 })
        yes(report.entries().single { it.name == "prefix" }.status == BackupComparison.Status.DIFFERENT)
        yes(inspection.preview("prefix").display == "p".repeat(4096))
        yes(service.compare(inspection).savedSnapshotSha256 == report.savedSnapshotSha256)
        yes(report.archiveSha256 == inspection.verification.sha256)
        refuses { report.entries("x".repeat(129)) }
        yes(notes.exportSaved() == before)
        for (entry in report.entries()) {
            println("ENTRY\t${entry.name}\t${entry.status}\t${entry.archive?.utf8Bytes ?: -1}\t${entry.archive?.sha256 ?: "-"}\t${entry.saved?.utf8Bytes ?: -1}\t${entry.saved?.sha256 ?: "-"}")
        }
        println("SNAPSHOT\t${report.savedSnapshotSha256}")
        // Fingerprint must include names and contents, not just sizes, count, unordered concatenation.
        val old = notes.load("different")!!
        notes.save("different", "CCC", old.revision)
        yes(service.compare(inspection).savedSnapshotSha256 != report.savedSnapshotSha256)
        yes(report.entries().single { it.name == "different" }.saved!!.sha256 == NotesBackupArchive.sha256("BBB".toByteArray()))
        // Cooperating lock contention refuses; it cannot create an all-archive-only report.
        FileChannel.open(root.resolve("notes/.notes.lock"), StandardOpenOption.WRITE).use { ch ->
            ch.lock().use {
                var failed = false
                try { service.compare(inspection) } catch (_: dev.fusion.notes.NotesBusy) { failed = true }
                yes(failed)
            }
        }
        // Malformed UTF-8 refuses even for an unrelated saved-only note.
        Files.write(root.resolve("notes/bad.md"), byteArrayOf(0xc3.toByte(), 0x28))
        var failed = false
        try { service.compare(inspection) } catch (_: java.nio.charset.CharacterCodingException) { failed = true }
        yes(failed); Files.delete(root.resolve("notes/bad.md"))
        // Empty is a genuine snapshot, not a catch-all fallback.
        val emptyService = NotesBackupService(NoteFiles(root.resolve("empty-notes")), root.resolve("empty-scratch"))
        val emptyBytes = PasswordCrypto.encrypt("test password".toCharArray(), NotesBackupArchive.encode(emptyMap()))
        val empty = emptyService.inspect("test password".toCharArray()) { emptyBytes.inputStream() }
        val emptyReport = emptyService.compare(empty)
        yes(emptyReport.total == 0 && emptyReport.entries().isEmpty() && emptyReport.identical == 0)
        yes(emptyReport.savedSnapshotSha256 != report.savedSnapshotSha256)
        yes(service.compare(empty).deviceOnly == 5)
        yes(emptyService.compare(inspection).archiveOnly == 5)
        // Maximum disjoint inventory: 256+256 names. No truncation to one side's note limit.
        val maxSaved = NoteFiles(root.resolve("max-notes"))
        repeat(256) { i -> maxSaved.save("saved_$i", "value $i", null) }
        val maxService = NotesBackupService(maxSaved, root.resolve("max-scratch"))
        val maxArchive = (0 until 256).associate { "archive_$it" to "value $it" }
        val maxSealed = PasswordCrypto.encrypt("test password".toCharArray(), NotesBackupArchive.encode(maxArchive))
        val maxInspection = maxService.inspect("test password".toCharArray()) { maxSealed.inputStream() }
        val maxReport = maxService.compare(maxInspection)
        yes(maxReport.total == 512 && maxReport.archiveOnly == 256 && maxReport.deviceOnly == 256)
        yes(maxReport.entries().map { it.name }.distinct().size == 512)
        yes(maxSaved.list().size == 256)
        println("R179_COMPARISON_OK assertions=$assertions real_files=true real_crypto=true android=false")
    }
    private fun sheet(root: Path) {
        val help = OfficeSheetDraft.functionHelp()
        yes(help.size == 19 && help.map { it.name }.distinct().size == help.size)
        val values = help.mapIndexed { i, h -> "A${i + 1}" to OfficeSheetDraft.Cell(OfficeSheetDraft.Kind.FORMULA, h.example) }.toMap()
        val calculated = OfficeSheetDraft.restore(1, values)
        yes(calculated.values.values.none { it is FormulaEval.CellValue.Err })
        yes(OfficeSheetDraft.functionHelp("density").single().name == "PHI")
        val mutable = OfficeSheetDraft.functionHelp() as MutableList
        mutable.clear(); yes(OfficeSheetDraft.functionHelp().size == 19)
        refuses { OfficeSheetDraft.functionHelp("x".repeat(129)) }
        refuses { OfficeSheetDraft.exampleFor("WEBSERVICE") }
        refuses { OfficeSheetDraft.replace(calculated.draft, "B1", OfficeSheetDraft.Cell(OfficeSheetDraft.Kind.FORMULA, "=BESSELK(1,0)")) }
        refuses { OfficeSheetDraft.replace(calculated.draft, "B1", OfficeSheetDraft.Cell(OfficeSheetDraft.Kind.FORMULA, "=HYPERLINK(1)")) }
        val encoded = java.io.ByteArrayOutputStream().also { OfficeSheetCodec.write(calculated.draft, it) }.toByteArray()
        val reopened = OfficeSheetCodec.read(encoded.inputStream())
        yes(reopened == calculated.draft)
        val file = root.resolve("function-guide.xlsx")
        Files.write(file, OfficeSheetDraft.xlsx(reopened))
        for (h in help) println("GUIDE\t${h.name}\t${b64(h.example)}")
        println("R179_SHEET_OK assertions=$assertions actual_workbook=${file.fileName} android=false")
    }
}
