package com.termux.ide.plugin.api;

import io.github.rosemoe.sora.lang.styling.Styles;

/** Optional Android syntax engine. Returns detached Sora data; no native handles escape. */
public interface SyntaxPlugin {
    int protocol();
    boolean supports(String filename);
    /** Worker-only, immutable UTF16 snapshot. Interruption cancels this analysis. */
    Styles analyze(String filename, String text) throws Exception;
}
