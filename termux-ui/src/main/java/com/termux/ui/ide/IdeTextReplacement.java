package com.termux.ui.ide;

import io.github.rosemoe.sora.util.IntPair;

/** Size-checked literal replacement shared by file and project actions. */
public final class IdeTextReplacement {
    public static String literal(String text, long[] matches, String value) {
        long size = text.length(); int end = 0;
        for (long match : matches) {
            int start = IntPair.getFirst(match), stop = IntPair.getSecond(match);
            if (start < end || stop <= start || stop > text.length()) throw new IllegalArgumentException("Invalid match");
            size += (long) value.length() - (stop - start); end = stop;
        }
        if (size > IdeEditorBuffer.MAX_LENGTH) throw new IdeRegexReplacement.SizeLimitException();
        StringBuilder result = new StringBuilder((int) size); end = 0;
        for (long match : matches) {
            int start = IntPair.getFirst(match), stop = IntPair.getSecond(match);
            result.append(text, end, start).append(value); end = stop;
        }
        return result.append(text, end, text.length()).toString();
    }
    private IdeTextReplacement() { }
}
