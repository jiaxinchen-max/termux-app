package com.termux.ide.plugin.api;

/** Optional UI-thread indentation. No IO; bounded native work falls back to zero. */
public interface IndentSyntaxPlugin extends NewlineSyntaxPlugin {
    boolean supportsIndentation(String filename);
    int indentAdvance(String filename, String text, int offset, int tabWidth);
}
