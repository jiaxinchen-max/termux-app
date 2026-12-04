package com.termux.ide.treesitter

import com.itsaky.androidide.editor.language.newline.TSBracketsHandler
import com.itsaky.androidide.treesitter.TSLanguage
import com.itsaky.androidide.treesitter.TSNode
import com.itsaky.androidide.treesitter.TSParser
import com.itsaky.androidide.treesitter.string.UTF16StringFactory
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.StylesUtils
import io.github.rosemoe.sora.text.CharPosition
import io.github.rosemoe.sora.text.Content

/** Uses the upstream newline formatter only for pairs recognized by the active grammar. */
internal class SyntaxBracketsHandler(
    private val kind: String,
    private val language: TSLanguage,
    useTabs: () -> Boolean
) : TSBracketsHandler(useTabs) {
    override fun matchesRequirement(text: Content, position: CharPosition, style: Styles?): Boolean {
        if (text.length > 32_768 || Thread.currentThread().isInterrupted) return false
        val line = text.getLine(position.line)
        var left = position.column - 1
        var right = position.column
        while (left >= 0 && line[left].isWhitespace()) left--
        while (right < line.length && line[right].isWhitespace()) right++
        if (left < 0 || right >= line.length) return false
        val open = line[left]
        val close = line[right]
        val xml = kind == "xml"
        val types = when (kind) {
            "json" -> jsonPairs[open]
            "kt" -> kotlinPairs[open]
            else -> null
        }
        if (xml) {
            if (open != '>' || close != '<' || right + 1 >= line.length || line[right + 1] != '/') return false
        } else if (types == null || close != closing[open]) return false
        if (style != null && StylesUtils.checkNoCompletion(style, position)) return false

        // The latest highlight snapshot can predate edits that put these brackets in a string or comment.
        val start = text.indexer.getCharIndex(position.line, left) * 2
        val end = text.indexer.getCharIndex(position.line, right + if (xml) 2 else 1) * 2
        return try {
            UTF16StringFactory.newString().use { source ->
                source.append(text.toString())
                TSParser.create().use { parser ->
                    parser.language = language
                    parser.timeout = 20_000L
                    val tree = parser.parseString(source) ?: return false
                    tree.use {
                        val node = tree.rootNode?.getDescendantForByteRange(start, end)
                        if (node == null || !node.canAccess() || node.hasErrors()) return false
                        if (xml) matchesXml(node, text, start + 2, end - 4)
                        else node.type in requireNotNull(types) && node.startByte == start && node.endByte == end
                    }
                }
            }
        } catch (unavailable: Exception) {
            false
        }
    }

    private fun matchesXml(node: TSNode, text: Content, openEnd: Int, closeStart: Int): Boolean {
        if (node.type != "end_tag_element") return false
        val opening = node.getNamedChild(0) ?: return false
        val closing = node.getNamedChild(node.namedChildCount - 1) ?: return false
        if (opening.type != "tag_start" || closing.type != "tag_end" ||
            opening.endByte != openEnd || closing.startByte != closeStart) return false
        val openName = opening.getChildByFieldName("tag_name") ?: return false
        val closeName = closing.getChildByFieldName("tag_name") ?: return false
        return text.substring(openName.startByte / 2, openName.endByte / 2) ==
            text.substring(closeName.startByte / 2, closeName.endByte / 2)
    }

    private companion object {
        val closing = mapOf('{' to '}', '[' to ']', '(' to ')')
        val jsonPairs = mapOf('{' to setOf("object"), '[' to setOf("array"))
        val kotlinPairs = mapOf(
            '{' to setOf("class_body", "enum_class_body", "function_body", "control_structure_body", "lambda_literal"),
            '(' to setOf("function_value_parameters", "value_arguments", "primary_constructor")
        )
    }
}
