package com.termux.ide.plugin.api;

import io.github.rosemoe.sora.lang.styling.Styles;
import java.util.List;
import java.util.Map;

/** Per-editor native state stays private to the optional SDK plugin. */
public interface IncrementalSyntaxPlugin extends IndentSyntaxPlugin {
    Session openDocument(String filename)throws Exception;
    interface Session extends AutoCloseable {
        /** One owning IO worker; immutable complete snapshot, detached output. */
        Styles analyze(String text,Map<String,Integer> definitions,List<String> sources)throws Exception;
        /** Bounded diagnostic counters, without source text or native handles. */
        Map<String,Long> statistics();
        @Override void close();
    }
}
