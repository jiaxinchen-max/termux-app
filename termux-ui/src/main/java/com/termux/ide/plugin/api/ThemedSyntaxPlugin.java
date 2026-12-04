package com.termux.ide.plugin.api;

import io.github.rosemoe.sora.lang.styling.Styles;
import java.util.List;
import java.util.Map;

/** Optional capability, separate from v1 so compatibility does not rely on interface desugaring. */
public interface ThemedSyntaxPlugin extends SyntaxPlugin {
    Map<Integer, Integer> languageColors(Map<String, Integer> definitions, List<String> languageSources) throws Exception;
    Styles analyze(String filename, String text, Map<String, Integer> definitions, List<String> languageSources) throws Exception;
}
