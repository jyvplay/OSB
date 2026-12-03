// SPDX-License-Identifier: Apache-2.0
package dev.fusion.notes

/** Explicit literal scan of one locked saved-note snapshot; no persistent index or regex.
 * Report retains only first-match snippets, never whole texts. Not a live synchronization.
 */
object NoteSearch {
    const val MAX_QUERY = 128
    const val MAX_SNIPPET = 160
    data class Hit(val name: String, val nameMatched: Boolean, val line: Int?, val snippet: String)
    class Report internal constructor(val query: String, val caseSensitive: Boolean, val scanned: Int, hits: List<Hit>) {
        private val inventory = hits.toList()
        val total: Int get() = inventory.size
        fun page(offset: Int = 0, limit: Int = 12): List<Hit> {
            require(offset in 0..NoteFiles.MAX_NOTES && limit in 1..32) { "Invalid search page" }
            return inventory.drop(offset).take(limit)
        }
    }
    fun scan(files: NoteFiles, query: String, caseSensitive: Boolean = false): Report {
        require(query.isNotBlank() && query.length <= MAX_QUERY) { "Use 1–128 nonblank query characters" }
        // All file/size/encoding/lock failures propagate. Never substitute an empty inventory.
        val snapshot = files.exportSaved()
        val hits = snapshot.toSortedMap().mapNotNull { (name, text) ->
            val named = name.contains(query, ignoreCase = !caseSensitive)
            val at = text.indexOf(query, ignoreCase = !caseSensitive)
            if (!named && at < 0) null else {
                val start = if (at < 0) 0 else text.lastIndexOf('\n', (at - 1).coerceAtLeast(0)).let {
                    if (at == 0) 0 else it + 1
                }
                var end = minOf(text.length, start + MAX_SNIPPET)
                if (end > start && end < text.length && text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
                // A very long line must show the actual match, not only the line prefix.
                var from = if (at >= end) at else start
                if (from > 0 && from < text.length && text[from].isLowSurrogate() && text[from - 1].isHighSurrogate()) from--
                end = minOf(text.length, from + MAX_SNIPPET)
                if (end > from && end < text.length && text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
                val line = if (at < 0) null else 1 + text.take(at).count { it == '\n' }
                Hit(name, named, line, text.substring(from, end))
            }
        }
        return Report(query, caseSensitive, snapshot.size, hits)
    }
}
