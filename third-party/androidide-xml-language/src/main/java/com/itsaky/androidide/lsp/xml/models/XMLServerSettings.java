package com.itsaky.androidide.lsp.xml.models;

import org.eclipse.lemminx.dom.builder.BaseXmlFormattingOptions;

/** Native-host settings adapter; does not initialize Android preferences or Application. */
public final class XMLServerSettings {
    public static final XMLServerSettings INSTANCE = new XMLServerSettings();
    private final BaseXmlFormattingOptions options = new BaseXmlFormattingOptions() {
        // Formatting must retain comment content, including intentional line breaks.
        @Override public boolean isJoinCommentLines() { return false; }
        // The legacy formatter otherwise computes a different attribute indent
        // for an unbroken start tag and for the same tag on the next invocation.
        @Override public boolean isPreserveAttributeLineBreaks() { return false; }
    };
    public BaseXmlFormattingOptions getFormattingOptions() { return options; }
}
