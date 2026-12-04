package com.termux.ide.plugin.api;

import java.io.IOException;
import org.w3c.dom.Document;

/** Render-only XML snapshots. The plugin never opens sourcePath or changes editor XML. */
public interface LayoutXmlPlugin {
    Document parse(String sourcePath, String xml) throws IOException;
}
