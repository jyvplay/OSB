// SPDX-License-Identifier: Apache-2.0
package dev.fusion.testing

import dev.fusion.notes.*
import dev.fusion.ooxml.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.channels.FileChannel
import java.util.Base64

/** Actual production/public entry points; no Android stubs, emulated JUnit or simulated storage. */
object R180Checks {
    private var assertions = 0
    private fun yes(condition: Boolean) { check(condition) { "R180 assertion ${assertions + 1}" }; assertions++ }
    private fun refuses(action: () -> Unit) {
        var failed = false
        try { action() } catch (_: IllegalArgumentException) { failed = true }
        yes(failed)
    }
    @JvmStatic fun main(args: Array<String>) {
        if (args[0] == "formula") {
            generateSequence(::readLine).forEach { formula ->
                val grid = FormulaEval.evaluateFormulaAsGrid(formula, emptyMap())
                println(grid.joinToString(";") { row -> row.joinToString("\t") { value ->
                    when (value) {
                        is FormulaEval.CellValue.Num -> "N:${value.value}"
                        is FormulaEval.CellValue.Err -> "E:${value.displayText()}"
                        else -> "S:" + Base64.getEncoder().encodeToString(value.displayText().toByteArray())
                    }
                } })
            }; return
        }
        val root = Path.of(args[1]); Files.createDirectories(root)
        if (args[0] == "notes") notes(root) else { check(args[0] == "review"); review(root) }
    }
    private fun notes(root: Path) {
        val files = NoteFiles(root.resolve("notes"))
        files.save("alpha", "first\nNeedle α🦊 end\nlast", null)
        files.save("Needle-name", "name only", null)
        files.save("deep", "p".repeat(9000) + "Needle🦊", null)
        files.save("empty", "", null)
        files.save("excluded", "ordinary", null)
        val before = files.exportSaved()
        val found = NoteSearch.scan(files, "Needle")
        yes(found.scanned == 5 && found.total == 3)
        yes(found.page().map { it.name } == listOf("Needle-name", "alpha", "deep"))
        yes(found.page()[0].nameMatched && found.page()[0].line == null)
        yes(found.page()[1].line == 2 && found.page()[1].snippet.contains("Needle α🦊"))
        yes(found.page()[2].snippet.contains("Needle🦊") && found.page()[2].snippet.length <= 160)
        yes(NoteSearch.scan(files, "NEEDLE", true).total == 0)
        yes(NoteSearch.scan(files, "NEEDLE").total == 3)
        yes(NoteSearch.scan(files, "α🦊").total == 1)
        yes(NoteSearch.scan(files, "Needle α🦊 end\nlast").total == 1)
        yes(NoteSearch.scan(files, "not present").total == 0)
        yes(files.exportSaved() == before)
        val mutable = found.page() as MutableList
        mutable.clear(); yes(found.total == 3 && found.page().size == 3)
        refuses { NoteSearch.scan(files, " ") }; refuses { NoteSearch.scan(files, "x".repeat(129)) }
        refuses { found.page(-1) }; refuses { found.page(0, 33) }
        val boundaryText = "x".repeat(150) + "q".repeat(128) + "🦊"
        files.save("boundary", boundaryText, null)
        val boundary = NoteSearch.scan(files, "q".repeat(128)).page().single()
        yes(boundary.snippet.contains("q".repeat(128)) && boundary.snippet.length <= 160)
        val old = files.load("alpha")!!
        files.save("alpha", "replaced", old.revision)
        yes(found.total == 3 && NoteSearch.scan(files, "Needle").total == 2)
        FileChannel.open(root.resolve("notes/.notes.lock"), StandardOpenOption.WRITE).use { channel -> channel.lock().use {
            var busy = false
            try { NoteSearch.scan(files, "Needle") } catch (_: NotesBusy) { busy = true }
            yes(busy)
        } }
        Files.write(root.resolve("notes/bad.md"), byteArrayOf(0xff.toByte()))
        var invalid = false
        try { NoteSearch.scan(files, "Needle") } catch (_: java.nio.charset.CharacterCodingException) { invalid = true }
        yes(invalid); Files.delete(root.resolve("notes/bad.md"))
        val max = NoteFiles(root.resolve("max"))
        repeat(256) { max.save("n$it", "🦊".repeat(79) + "aNeedle🦊" + "z".repeat(300), null) }
        val report = NoteSearch.scan(max, "Needle")
        yes(report.total == 256 && report.page(252).size == 4)
        yes((0..252 step 12).flatMap { report.page(it) }.map { it.name }.distinct().size == 256)
        yes(report.page().all { it.snippet.length <= 160 && !it.snippet.last().isHighSurrogate() })
        println("R180_NOTES_OK assertions=$assertions full_content=true real_files=true real_lock=true android=false")
    }
    private fun review(root: Path) {
        val cells = linkedMapOf(
            "Z100" to OfficeSheetDraft.Cell(OfficeSheetDraft.Kind.TEXT, "last"),
            "A10" to OfficeSheetDraft.Cell(OfficeSheetDraft.Kind.NUMBER, "42"),
            "B2" to OfficeSheetDraft.Cell(OfficeSheetDraft.Kind.FORMULA, "=1/0"),
            "A2" to OfficeSheetDraft.Cell(OfficeSheetDraft.Kind.TEXT, "=1/0"),
            "A1" to OfficeSheetDraft.Cell(OfficeSheetDraft.Kind.FORMULA, "=A10+1"),
            "C2" to OfficeSheetDraft.Cell(OfficeSheetDraft.Kind.BOOLEAN, "TRUE"))
        val calculated = OfficeSheetDraft.restore(7, cells)
        val report = OfficeSheetReview.inspect(calculated)
        yes(report.revision == 7L && report.populated == 6 && report.formulas == 2 && report.errors == 1)
        yes(report.entries().map { it.address } == listOf("A1", "A2", "B2", "C2", "A10", "Z100"))
        yes(report.entries(filter = OfficeSheetReview.Filter.ERRORS).single().address == "B2")
        yes(report.entries("=1/0").map { it.address } == listOf("A2", "B2"))
        yes(report.entries("43").single().address == "A1")
        yes(report.entries("last").single().address == "Z100")
        yes(report.entries(filter = OfficeSheetReview.Filter.BOOLEAN).single().address == "C2")
        yes(report.entries(filter = OfficeSheetReview.Filter.NUMBER).single().address == "A10")
        yes(report.entries(filter = OfficeSheetReview.Filter.TEXT).size == 2)
        yes(report.entries("missing").isEmpty())
        refuses { report.entries("x".repeat(129)) }
        val mutable = report.entries() as MutableList; mutable.clear(); yes(report.populated == 6 && report.entries().size == 6)
        refuses { OfficeSheetReview.inspect(calculated.copy(values = emptyMap())) }
        yes(calculated.draft.revision == 7L && calculated.draft.cells == cells)
        val encoded = java.io.ByteArrayOutputStream().also { OfficeSheetCodec.write(calculated.draft, it) }.toByteArray()
        val recovered = OfficeSheetDraft.calculate(OfficeSheetCodec.read(encoded.inputStream()))
        yes(OfficeSheetReview.inspect(recovered).entries() == report.entries())
        Files.write(root.resolve("review.xlsx"), OfficeSheetDraft.xlsx(calculated.draft))
        yes(OfficeSheetReview.inspect(OfficeSheetDraft.calculate(OfficeSheetDraft.empty())).populated == 0)
        println("R180_REVIEW_OK assertions=$assertions no_revision_change=true recovery=true actual_xlsx=true android=false")
    }
}
