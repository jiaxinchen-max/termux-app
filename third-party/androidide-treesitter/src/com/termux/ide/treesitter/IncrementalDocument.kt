package com.termux.ide.treesitter

import com.itsaky.androidide.treesitter.*
import io.github.rosemoe.sora.editor.ts.TsTextDocument
import io.github.rosemoe.sora.editor.ts.TextInit
import io.github.rosemoe.sora.editor.ts.TextMod
import java.io.InterruptedIOException

/** Snapshot transport only; the original TsTextDocument owns edits, UTF16 storage and native parse. */
internal class IncrementalDocument(language: TSLanguage) : AutoCloseable {
    val document = TsTextDocument(language)
    private var previous: String? = null
    private var version = 0L
    private var fullParses = 0L
    private var incrementalParses = 0L
    private var unchanged = 0L
    init { document.parser.timeout = 500_000 }

    /** Returns dirty snapshot offsets, an empty range for identical text, or null for full queries. */
    fun update(next: String, highlightLanguage: String? = null): IntRange? {
        checkCancelled()
        val old = previous
        var dirty: IntRange? = null
        if (old == null) {
            document.doInit(TextInit(next, ++version))
            if (document.reparse() == null) throw InterruptedIOException("Tree-sitter parse timed out")
            fullParses++
        } else if (old == next) {
            unchanged++
            dirty = IntRange.EMPTY
        } else {
            var start = 0
            while (start < minOf(old.length, next.length) && old[start] == next[start]) start++
            if (boundary(old, start) || boundary(next, start)) start--
            var suffix = 0
            while (suffix < minOf(old.length, next.length) - start && old[old.lastIndex-suffix] == next[next.lastIndex-suffix]) suffix++
            while (suffix > 0 && (boundary(old, old.length-suffix) || boundary(next, next.length-suffix))) suffix--
            val oldEnd = old.length - suffix
            val newEnd = next.length - suffix
            val tree = document.tree ?: throw IllegalStateException("Missing previous syntax tree")
            val oldAnchors = if (highlightLanguage != null)
                highlightAnchors(highlightLanguage, tree, old, start, oldEnd) else emptyList()
            try {
                if (oldEnd > start) {
                    val edit = TSInputEdit.create(start shl 1, oldEnd shl 1, start shl 1,
                        point(old, start), point(old, oldEnd), point(old, start))
                    tree.edit(edit)
                    document.doMod(TextMod(start, oldEnd, edit, null, ++version))
                }
                if (newEnd > start) {
                    val edit = TSInputEdit.create(start shl 1, start shl 1, newEnd shl 1,
                        point(next, start), point(next, start), point(next, newEnd))
                    tree.edit(edit)
                    document.doMod(TextMod(start, newEnd, edit, next.substring(start, newEnd), ++version))
                }
                checkCancelled()
                val parsed = document.reparse(tree) ?: throw InterruptedIOException("Incremental Tree-sitter parse timed out")
                incrementalParses++
                if (highlightLanguage != null && oldAnchors.isNotEmpty()) {
                    val changes = parsed.getChangedRanges(tree)
                    val newAnchors = highlightAnchors(highlightLanguage, parsed, next, start, newEnd)
                    val match = newAnchors.firstOrNull { anchor ->
                        oldAnchors.any { it.type == anchor.type && it.start == anchor.start && it.end + newEnd - oldEnd == anchor.end } &&
                            changes.all { it.startByte >= anchor.start * 2 && it.endByte <= anchor.end * 2 }
                    }
                    if (match != null) dirty = match.start..match.end
                }
            } finally { tree.close() }
        }
        previous = next
        checkCancelled()
        return dirty
    }

    private data class Anchor(val type: String, val start: Int, val end: Int)

    private fun highlightAnchors(kind: String, tree: TSTree, text: String, start: Int, end: Int): List<Anchor> {
        val eligible = highlightNodes[kind] ?: return emptyList()
        val root = tree.rootNode ?: return emptyList()
        if (!root.canAccess() || root.hasErrors()) return emptyList()
        val anchors = ArrayList<Anchor>()
        var descendant = root.getNamedDescendantForByteRange(start * 2, end * 2)
        repeat(64) {
            val node = descendant ?: return anchors
            if (!node.canAccess()) return anchors
            val type = node.type
            if (type in eligible && (type != "string_literal" || isPlainString(node))) {
                val first = node.startByte / 2
                val last = node.endByte / 2
                if (first <= start && last >= end && !boundary(text, first) && !boundary(text, last)) {
                    anchors.add(Anchor(type, first, last))
                }
            }
            descendant = node.parent
        }
        return anchors
    }

    private fun isPlainString(node: TSNode): Boolean {
        val count = node.namedChildCount
        if (count > 256) return false
        return (0 until count).all { node.getNamedChild(it)?.takeIf { it.canAccess() }?.type in stringFragments }
    }

    private companion object {
        // The locked highlight and locals queries have no cross-region text predicates for these nodes.
        // Java/Kotlin name edits and interpolated strings may affect references outside the edited rows.
        val stringFragments = setOf("escape_sequence", "string_fragment", "multiline_string_fragment")
        val highlightNodes = mapOf(
            "json" to setOf("number", "string", "comment", "pair"),
            "xml" to setOf("attr_value", "char_data", "comment", "cdata_sect", "empty_element", "end_tag_element"),
            "java" to setOf("line_comment", "block_comment", "string_literal", "character_literal",
                "decimal_integer_literal", "hex_integer_literal", "octal_integer_literal", "binary_integer_literal",
                "decimal_floating_point_literal", "hex_floating_point_literal"),
            "kt" to setOf("line_comment", "multiline_comment", "string_literal", "character_literal",
                "integer_literal", "real_literal", "hex_literal", "bin_literal", "long_literal", "unsigned_literal"),
            "log" to setOf("log_line", "ide_log_line")
        )
    }
    // Tree-sitter's points count UTF16 bytes and LF rows, including when the editor accepts CR-only lines.
    private fun point(text: String, offset: Int): TSPoint {
        var row = 0
        var lineStart = 0
        for (i in 0 until offset) if (text[i] == '\n') { row++; lineStart = i+1 }
        return TSPoint.create(row, (offset-lineStart) shl 1)
    }
    private fun boundary(text: String, offset: Int): Boolean = offset > 0 && offset < text.length &&
        ((Character.isHighSurrogate(text[offset-1]) && Character.isLowSurrogate(text[offset])) || (text[offset-1] == '\r' && text[offset] == '\n'))
    fun statistics(): Map<String,Long> = mapOf("fullParses" to fullParses, "incrementalParses" to incrementalParses, "unchanged" to unchanged, "version" to version)
    override fun close() { previous = null; document.close() }
}
