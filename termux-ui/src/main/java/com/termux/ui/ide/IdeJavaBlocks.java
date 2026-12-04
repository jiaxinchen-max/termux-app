package com.termux.ui.ide;

import io.github.rosemoe.sora.lang.styling.CodeBlock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Lexical Java brace regions for Sora sticky scroll, independent of project analysis. */
final class IdeJavaBlocks {
    private static final int CODE = 0, LINE_COMMENT = 1, COMMENT = 2, STRING = 3, CHAR = 4, TEXT = 5;
    private IdeJavaBlocks() { }

    // Null means cancelled. Ambiguous Unicode translation or capacity exhaustion yields no regions.
    static List<CodeBlock> scan(String text) {
        List<CodeBlock> blocks = new ArrayList<>();
        ArrayDeque<CodeBlock> stack = new ArrayDeque<>();
        int state = CODE, line = 0, column = 0;
        for (int i = 0; i < text.length(); i++) {
            if (Thread.currentThread().isInterrupted()) return null;
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length() && text.charAt(i + 1) == 'u')
                return Collections.emptyList();
            if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
                line++; column = 0;
                if (state == LINE_COMMENT || state == STRING || state == CHAR) state = CODE;
                continue;
            }
            if (state == CODE) {
                if (text.startsWith("//", i)) { state = LINE_COMMENT; i++; column++; }
                else if (text.startsWith("/*", i)) { state = COMMENT; i++; column++; }
                else if (text.startsWith("\"\"\"", i)) { state = TEXT; i += 2; column += 2; }
                else if (c == '"') state = STRING;
                else if (c == '\'') state = CHAR;
                else if (c == '{') {
                    if (stack.size() >= 256) return Collections.emptyList();
                    CodeBlock block = new CodeBlock();
                    block.startLine = line; block.startColumn = column; stack.push(block);
                } else if (c == '}' && !stack.isEmpty()) {
                    CodeBlock block = stack.pop(); block.endLine = line; block.endColumn = column;
                    if (block.startLine != line) {
                        if (blocks.size() >= 1000) return Collections.emptyList();
                        blocks.add(block);
                    }
                }
            } else if (state == COMMENT && text.startsWith("*/", i)) { state = CODE; i++; column++; }
            else if (state == STRING || state == CHAR || state == TEXT) {
                if (c == '\\' && i + 1 < text.length()
                        && text.charAt(i + 1) != '\r' && text.charAt(i + 1) != '\n') { i++; column++; }
                else if (state == TEXT && text.startsWith("\"\"\"", i)) { state = CODE; i += 2; column += 2; }
                else if (state == STRING && c == '"' || state == CHAR && c == '\'') state = CODE;
            }
            column++;
        }
        // Match upstream incremental rules: completed multiline blocks only, sorted by end.
        blocks.sort(CodeBlock.COMPARATOR_END);
        return blocks;
    }
}
