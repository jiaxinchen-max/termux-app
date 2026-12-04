package com.itsaky.androidide.preferences.internal;

/** Fixed native formatter defaults, matching BaseXmlFormattingOptions. */
public final class EditorPreferences {
    public static final EditorPreferences INSTANCE = new EditorPreferences();
    public boolean getUseSoftTab() { return true; }
    public int getTabSize() { return 4; }
}
