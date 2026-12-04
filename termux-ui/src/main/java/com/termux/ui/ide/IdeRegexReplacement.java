package com.termux.ui.ide;

import io.github.rosemoe.sora.util.IntPair;
import java.io.InterruptedIOException;
import java.util.*;
import java.util.regex.*;

/** Detached replacement computation; never holds an editor, Activity or UI callback. */
public final class IdeRegexReplacement implements Runnable {
    public static final class Result {
        public final String text;
        public final int cursor;
        Result(String text, int cursor) { this.text = text; this.cursor = cursor; }
    }
    public static final class SizeLimitException extends IllegalArgumentException {
        SizeLimitException() { super("Replacement exceeds the document size limit"); }
    }
    public static final class MatchChangedException extends IllegalArgumentException {
        MatchChangedException() { super("Search matches changed"); }
    }
    private static final class Token {
        final String literal, name;
        final int group;
        Token(String literal, String name, int group) { this.literal = literal; this.name = name; this.group = group; }
    }
    public final String original, query, replacement;
    public final boolean matchCase;
    public final int selected, selectionStart, selectionEnd;
    private final long[] matches;
    private volatile Thread thread;
    public volatile boolean done, cancelled;
    public Result result;
    public Exception failure;

    public IdeRegexReplacement(String original, long[] matches, String query, boolean matchCase,
                               String replacement, int selected, int selectionStart, int selectionEnd) {
        this.original = original; this.matches = matches.clone(); this.query = query; this.matchCase = matchCase;
        this.replacement = replacement; this.selected = selected;
        this.selectionStart = selectionStart; this.selectionEnd = selectionEnd;
    }
    public void cancel() { cancelled = true; Thread running = thread; if (running != null) running.interrupt(); }
    private void checkCancelled() throws InterruptedIOException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Replacement cancelled");
    }
    @Override public void run() {
        thread = Thread.currentThread();
        try { result = compute(); }
        catch (Exception error) { failure = error; }
        catch (StackOverflowError tooDeep) { failure = new IllegalArgumentException("Expression nesting is too deep"); }
        finally { thread = null; done = true; }
    }
    private Result compute() throws InterruptedIOException {
        checkCancelled();
        if (original.length() > IdeEditorBuffer.MAX_LENGTH || replacement.length() > IdeEditorBuffer.MAX_LENGTH)
            throw new SizeLimitException();
        if (query.isEmpty() || query.length() > 1024 || selected < -1 || selected >= matches.length)
            throw new IllegalArgumentException("Invalid replacement request");
        Matcher matcher = Pattern.compile(query, Pattern.MULTILINE | (matchCase ? 0 : Pattern.CASE_INSENSITIVE)).matcher(original);
        List<Token> tokens = tokens(replacement, matcher.groupCount());
        StringBuilder output = new StringBuilder();
        int offset = 0, previous = 0, index = 0, cursor = selectionStart;
        while (offset < original.length() && index < matches.length) {
            checkCancelled();
            if (!matcher.find(offset)) break;
            checkCancelled();
            int start = matcher.start(), end = matcher.end();
            offset = start == end ? end + 1 : end;
            if (start == end) continue; // Same traversal as the original Sora matcher.
            if (IntPair.getFirst(matches[index]) != start || IntPair.getSecond(matches[index]) != end)
                throw new MatchChangedException();
            if (selected == -1 || index == selected) {
                append(output, original, previous, start);
                for (Token token : tokens) {
                    checkCancelled();
                    if (token.literal != null) append(output, token.literal, 0, token.literal.length());
                    else {
                        // Named-group APIs require Android 8; the host gates this mode accordingly.
                        int from = token.name == null ? matcher.start(token.group) : matcher.start(token.name);
                        int to = token.name == null ? matcher.end(token.group) : matcher.end(token.name);
                        if (from >= 0) append(output, original, from, to); // An unmatched optional group is empty.
                    }
                }
                previous = end;
                if (selected == index) cursor = output.length();
            }
            index++;
            if (selected >= 0 && index > selected) break;
        }
        if (index != (selected < 0 ? matches.length : selected + 1)) throw new MatchChangedException();
        append(output, original, previous, original.length());
        checkCancelled();
        return new Result(output.toString(), Math.min(cursor, output.length()));
    }
    private static void append(StringBuilder target, String value, int from, int to) {
        if ((long) target.length() + to - from > IdeEditorBuffer.MAX_LENGTH) throw new SizeLimitException();
        target.append(value, from, to);
    }
    private List<Token> tokens(String template, int groups) throws InterruptedIOException {
        List<Token> result = new ArrayList<>(); StringBuilder literal = new StringBuilder();
        for (int i = 0; i < template.length(); i++) {
            checkCancelled(); char c = template.charAt(i);
            if (c == '\\') {
                if (++i == template.length()) throw new IllegalArgumentException("Trailing backslash");
                literal.append(template.charAt(i));
            } else if (c != '$') literal.append(c);
            else {
                if (literal.length() > 0) { result.add(new Token(literal.toString(), null, -1)); literal.setLength(0); }
                if (++i == template.length()) throw new IllegalArgumentException("Missing group reference after $");
                c = template.charAt(i);
                if (c == '{') {
                    int end = template.indexOf('}', i + 1);
                    if (end < 0) throw new IllegalArgumentException("Missing } in group reference");
                    String name = template.substring(i + 1, end);
                    if (!name.matches("[A-Za-z][A-Za-z0-9]*")) throw new IllegalArgumentException("Invalid group name");
                    result.add(new Token(null, name, -1)); i = end;
                } else {
                    if (c < '0' || c > '9') throw new IllegalArgumentException("Expected group number or ${name}");
                    int group = c - '0';
                    if (group > groups) throw new IllegalArgumentException("Unknown group: " + group);
                    while (i + 1 < template.length()) {
                        char digit = template.charAt(i + 1);
                        if (digit < '0' || digit > '9' || (long) group * 10 + digit - '0' > groups) break;
                        group = group * 10 + digit - '0'; i++;
                    }
                    result.add(new Token(null, null, group));
                }
            }
        }
        if (literal.length() > 0) result.add(new Token(literal.toString(), null, -1));
        return result;
    }
}
