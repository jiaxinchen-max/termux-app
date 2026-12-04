package com.termux.ide.treesitter

import com.itsaky.androidide.editor.language.treesitter.TreeSitterIndentProvider
import com.itsaky.androidide.treesitter.TSLanguage
import com.itsaky.androidide.treesitter.TSParser
import com.itsaky.androidide.treesitter.TSInputEdit
import com.itsaky.androidide.treesitter.TSPoint
import com.itsaky.androidide.treesitter.TSQuery
import com.itsaky.androidide.treesitter.TSTree
import com.itsaky.androidide.treesitter.string.UTF16StringFactory
import io.github.rosemoe.sora.text.TextUtils
import io.github.rosemoe.sora.util.IntPair

/** Sora requests an advance before insertion; evaluate the target in a virtual newline snapshot. */
internal object QueryIndentation {
    fun advance(
        language: TSLanguage, querySource: String, text: String, offset: Int, tabWidth: Int,
        localQuery: Boolean, baseline: TSTree?
    ): Int {
        if (text.length > 128 * 1024 || offset !in 0..text.length || tabWidth !in 2..8 || querySource.isBlank()
            || Thread.currentThread().isInterrupted) return 0
        if (offset > 0 && offset < text.length && (text[offset - 1].isHighSurrogate() && text[offset].isLowSurrogate()
            || text[offset - 1] == '\r' && text[offset] == '\n')) return 0
        return try {
            // Tree-sitter uses LF rows. Preserve the editor's text and offsets outside this request.
            val before = text.substring(0, offset).replace("\r\n", "\n").replace('\r', '\n')
            val after = text.substring(offset).replace("\r\n", "\n").replace('\r', '\n')
            val virtual = before + "\n" + after
            val content = IndentText(virtual)
            if (content.lineCount > 8192) return 0
            val row = content.lineOf(before.length)
            val leading = TextUtils.countLeadingSpaceCount(content.getLine(row), tabWidth)
            if (leading > 256) return 0
            val target = row + 1
            val whitespace = TextUtils.countLeadingSpacesAndTabs(content.getLine(target))
            val targetColumn = IntPair.getFirst(whitespace) + IntPair.getSecond(whitespace)
            val queryRange = if (localQuery || text.length > 32 * 1024 || content.lineCount > 2048) {
                // The original provider walks ancestors of the target or the previous nonblank line.
                var first = row
                while (first > 0 && android.text.TextUtils.getTrimmedLength(content.getLine(first)) == 0) first--
                val start = content.lineStart(first) * 2
                val end = if (target + 1 < content.lineCount)
                    content.lineStart(target + 1) * 2 else content.length * 2
                start until end
            } else null
            UTF16StringFactory.newString().use { source ->
                source.append(virtual)
                TSParser.create().use { parser ->
                    parser.language = language
                    TSQuery.create(language, querySource).use { query ->
                        if (baseline != null) {
                            val point = TSPoint.create(row, (offset - content.lineStart(row)) * 2)
                            baseline.edit(TSInputEdit.create(offset * 2, offset * 2, offset * 2 + 2,
                                point, point, TSPoint.create(target, 0)))
                        }
                        val deadline = System.nanoTime() + 50_000_000L
                        parser.timeout = 20_000L
                        val tree = parser.parseString(baseline, source) ?: return 0
                        tree.use {
                            if (System.nanoTime() >= deadline) return 0
                            val provider = TreeSitterIndentProvider(query, tree, tabWidth, deadline, queryRange)
                            val indent = provider.getIndentsForLines(content, longArrayOf(IntPair.pack(target, targetColumn)))[0]
                            // Original AUTO/ERR/ALIGN_ZERO sentinels never become an allocation size.
                            if (indent !in 0..256) return 0
                            (indent - leading).coerceIn(-256, 256)
                        }
                    }
                }
            }
        } catch (unavailable: Exception) {
            0
        }
    }
}
