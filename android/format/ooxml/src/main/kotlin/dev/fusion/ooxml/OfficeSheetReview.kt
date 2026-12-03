// SPDX-License-Identifier: Apache-2.0
package dev.fusion.ooxml

/** Read-only inventory of APPLIED cells. Never evaluates arbitrary queries or mutates a draft.
 * Ordering is row-major (A2 before A10), not lexicographic or map insertion order.
 */
object OfficeSheetReview {
    enum class Filter { ALL, FORMULAS, ERRORS, TEXT, NUMBER, BOOLEAN }
    data class Entry(val address: String, val kind: OfficeSheetDraft.Kind, val input: String, val displayed: String, val error: Boolean)
    class Report internal constructor(val revision: Long, entries: List<Entry>) {
        private val inventory = entries.toList()
        val populated: Int get() = inventory.size
        val formulas: Int = inventory.count { it.kind == OfficeSheetDraft.Kind.FORMULA }
        val errors: Int = inventory.count { it.error }
        fun entries(query: String = "", filter: Filter = Filter.ALL): List<Entry> {
            require(query.length <= 128) { "Review query exceeds 128 characters" }
            return inventory.filter { entry ->
                val accepted = when (filter) {
                    Filter.ALL -> true
                    Filter.FORMULAS -> entry.kind == OfficeSheetDraft.Kind.FORMULA
                    Filter.ERRORS -> entry.error
                    Filter.TEXT -> entry.kind == OfficeSheetDraft.Kind.TEXT
                    Filter.NUMBER -> entry.kind == OfficeSheetDraft.Kind.NUMBER
                    Filter.BOOLEAN -> entry.kind == OfficeSheetDraft.Kind.BOOLEAN
                }
                accepted && (entry.address.contains(query, true) || entry.input.contains(query, true) || entry.displayed.contains(query, true))
            }
        }
    }
    fun inspect(applied: OfficeSheetDraft.Calculated): Report {
        require(applied.values.keys == applied.draft.cells.keys) { "Calculated inventory does not match the applied draft" }
        val entries = applied.draft.cells.map { (ref, cell) ->
            val value = applied.values.getValue(ref)
            Entry(ref, cell.kind, cell.input, value.displayText(), value is FormulaEval.CellValue.Err)
        }.sortedWith(compareBy<Entry> { it.address.substring(1).toInt() }.thenBy { it.address[0] })
        return Report(applied.draft.revision, entries)
    }
}
