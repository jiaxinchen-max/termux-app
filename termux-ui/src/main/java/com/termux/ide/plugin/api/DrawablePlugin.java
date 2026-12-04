package com.termux.ide.plugin.api;

import android.graphics.drawable.Drawable;
import java.io.IOException;

/** Shared ART ABI. Implementations and their upstream engines belong in an external DEX payload. */
public interface DrawablePlugin {
    int protocol();

    /** Older drawing-only payloads remain loadable, without widget capabilities. */
    default WidgetPlugin widgets() { return null; }

    default ResourcePlugin resources() { return null; }

    default LayoutArchivePlugin layouts() { return null; }

    default LayoutXmlPlugin xml() { return null; }

    default LayoutInflaterPlugin inflater(WidgetPlugin widgets) { return null; }

    /** A new, unshared drawable. Unsupported/unresolved input must fail explicitly. */
    Drawable vector(String xml) throws IOException;

    /** Compatible extension: older vector-only plugins still fail explicitly on other XML roots. */
    default Drawable drawable(android.content.Context context, String xml) throws IOException {
        return vector(xml);
    }

    /** Per-widget immutable snapshot; implementations must return fresh, unshared child instances. */
    default Drawable drawable(android.content.Context context, String xml,
                              java.util.Map<String,String> resources) throws IOException {
        return drawable(context, xml);
    }
}
