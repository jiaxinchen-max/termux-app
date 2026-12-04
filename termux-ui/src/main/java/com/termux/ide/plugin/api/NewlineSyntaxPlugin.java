package com.termux.ide.plugin.api;

import io.github.rosemoe.sora.lang.smartEnter.NewlineHandler;

/** Optional synchronous editing rules; handlers must not perform IO or native parsing. */
public interface NewlineSyntaxPlugin extends ThemedSyntaxPlugin {
    NewlineHandler[] newlineHandlers(String filename, boolean useTab);
}
