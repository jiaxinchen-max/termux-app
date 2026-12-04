package com.termux.ui.ide;

import java.io.IOException;

/** Bounded import-action preview and one minimal UTF16-safe editor replacement. */
public final class IdeImportAction {
    private IdeImportAction() { }
    public static boolean supports(String operation) {
        return operation.equals("sort-imports") || operation.equals("remove-unused-imports");
    }
    public static Plan plan(String before, String after) throws IOException {
        if (before.length() > IdeEditorBuffer.MAX_LENGTH || after.length() > IdeEditorBuffer.MAX_LENGTH)
            throw new IOException("Import action exceeds editor capacity");
        int start = 0;
        while (start < before.length() && start < after.length() && before.charAt(start) == after.charAt(start)) start++;
        while (split(before, start) || split(after, start)) start--;
        int end = before.length(), replacementEnd = after.length();
        while (end > start && replacementEnd > start && before.charAt(end - 1) == after.charAt(replacementEnd - 1)) { end--; replacementEnd--; }
        while (split(before, end) || split(after, replacementEnd)) { end++; replacementEnd++; }
        return new Plan(before, after, start, end, replacementEnd);
    }
    private static boolean split(String value, int offset) {
        return offset > 0 && offset < value.length() && (value.charAt(offset - 1) == '\r' && value.charAt(offset) == '\n'
            || Character.isHighSurrogate(value.charAt(offset - 1)) && Character.isLowSurrogate(value.charAt(offset)));
    }
    private static int lineStart(String text, int offset) {
        while (offset > 0 && text.charAt(offset - 1) != '\n' && text.charAt(offset - 1) != '\r') offset--;
        return offset;
    }
    private static int lineEnd(String text, int offset) {
        while (offset < text.length() && text.charAt(offset) != '\n' && text.charAt(offset) != '\r') offset++;
        if (offset < text.length() && text.charAt(offset++) == '\r' && offset < text.length() && text.charAt(offset) == '\n') offset++;
        return offset;
    }
    public static final class Plan {
        public final String before, after, replacement, previewBefore, previewAfter;
        public final int start, end;
        private Plan(String before, String after, int start, int end, int replacementEnd) {
            this.before = before; this.after = after; this.start = start; this.end = end;
            replacement = after.substring(start, replacementEnd);
            previewBefore = before.substring(lineStart(before, start), lineEnd(before, end));
            previewAfter = after.substring(lineStart(after, start), lineEnd(after, replacementEnd));
        }
        public boolean changed() { return !before.equals(after); }
        public boolean matches(CharSequence current) { return before.contentEquals(current); }
        public int map(int offset) {
            if (offset <= start) return offset;
            if (offset >= end) return offset + replacement.length() - (end - start);
            return start + Math.min(offset - start, replacement.length());
        }
    }
}
