package com.termux.ui.ide;

import java.util.*;
import java.util.regex.*;

/** Bounded lexical scan over an immutable snapshot, never an Android Editable. */
public final class IdeSyntaxTokens {
    private static final int LIMIT = 2000;
    private static final Pattern JAVA = Pattern.compile("\\b(?:abstract|assert|boolean|break|byte|case|catch|char|class|continue|default|do|double|else|enum|extends|final|finally|float|for|if|implements|import|instanceof|int|interface|long|native|new|package|private|protected|public|return|short|static|super|switch|synchronized|this|throw|throws|transient|try|void|volatile|while|true|false|null)\\b");
    private static final Pattern XML = Pattern.compile("</?[A-Za-z_:][\\w:.-]*|[A-Za-z_:][\\w:.-]*");
    public static final class Token {
        public final int start, end;
        public final boolean literal;
        Token(int start, int end, boolean literal) { this.start = start; this.end = end; this.literal = literal; }
    }
    public static List<Token> scan(String text, boolean xml) {
        List<Token> tokens = new ArrayList<>();
        Matcher matcher = (xml ? XML : JAVA).matcher(text);
        while (tokens.size() < LIMIT && matcher.find()) {
            if (Thread.currentThread().isInterrupted()) return Collections.emptyList();
            if (xml && text.charAt(matcher.start()) != '<') {
                int next = matcher.end();
                while (next < text.length() && Character.isWhitespace(text.charAt(next))) next++;
                if (next == text.length() || text.charAt(next) != '=') continue;
            }
            tokens.add(new Token(matcher.start(), matcher.end(), false));
        }
        // Avoid recursive regex backtracking on long quoted strings or incomplete comments.
        for (int i = 0; i < text.length() && tokens.size() < LIMIT; ) {
            if (Thread.currentThread().isInterrupted()) return Collections.emptyList();
            int end = literalEnd(text, i, xml, false);
            if (end > i) tokens.add(new Token(i, end, true));
            i = Math.max(i + 1, end);
        }
        return tokens;
    }

    /** Preserve line breaks and token boundaries for callers matching source expressions. */
    static String withoutLiterals(String text, boolean kotlin) {
        StringBuilder code = new StringBuilder(text);
        for (int i = 0; i < text.length(); ) {
            int end = literalEnd(text, i, false, kotlin);
            if (end == i) { i++; continue; }
            for (; i < end; i++) {
                char c = text.charAt(i);
                if (c != '\n' && c != '\r') code.setCharAt(i, ' ');
            }
        }
        return code.toString();
    }

    static int literalEnd(String text, int at, boolean xml, boolean kotlin) {
        if (!xml && !kotlin && text.startsWith("R\"", at)) {
            int open = text.indexOf('(', at + 2);
            if (open >= at + 2 && open <= at + 18) {
                String delimiter = text.substring(at + 2, open);
                if (delimiter.matches("[^\\s()\\\\]*")) {
                    String close = ")" + delimiter + "\"";
                    int end = text.indexOf(close, open + 1);
                    return end < 0 ? text.length() : end + close.length();
                }
            }
        }
        if (!xml && text.startsWith("//", at)) {
            int end = at + 2;
            while (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r') end++;
            return end;
        }
        if (!xml && text.startsWith("/*", at)) {
            if (!kotlin) {
                int end = text.indexOf("*/", at + 2);
                return end < 0 ? text.length() : end + 2;
            }
            int depth = 1;
            for (int end = at + 2; end + 1 < text.length(); end++) {
                if (text.startsWith("/*", end)) { depth++; end++; }
                else if (text.startsWith("*/", end)) {
                    if (--depth == 0) return end + 2;
                    end++;
                }
            }
            return text.length();
        }
        if (xml && text.startsWith("<!--", at)) {
            int end = text.indexOf("-->", at + 4);
            return end < 0 ? text.length() : end + 3;
        }
        char quote = text.charAt(at);
        if (quote != '"' && quote != '\'' && !(kotlin && quote == '`')) return at;
        boolean multiline = !xml && text.startsWith("\"\"\"", at);
        for (int end = at + (multiline ? 3 : 1); end < text.length(); end++) {
            if (text.charAt(end) == '\\' && !(kotlin && multiline)) end++;
            else if (multiline ? text.startsWith("\"\"\"", end) : text.charAt(end) == quote)
                return end + (multiline ? 3 : 1);
        }
        return text.length();
    }

    private IdeSyntaxTokens() { }
}
