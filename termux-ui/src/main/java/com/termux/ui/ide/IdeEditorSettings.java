package com.termux.ui.ide;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;

/** Persisted subset of AndroidIDE's common editor preferences, independent of project files. */
public final class IdeEditorSettings {
    public static final String PREFERENCES = "termux_ide_editor";
    public int fontSize = 14, tabWidth = 4, whitespace;
    public boolean softTabs = true, wordwrap, pinLineNumbers = true, ligatures = true;
    public boolean magnifier = true, useIcu, deleteEmptyLines = true, deleteTabs = true;
    public boolean visiblePasswordInput = true;
    public boolean googleJavaStyle;
    public boolean automaticJavaDiagnostics;
    public boolean automaticJavaCompletion = true;
    public boolean matchLowercaseJavaClasses = true;
    public boolean automaticXmlCompletion = true;
    public boolean automaticJavaSignature;
    public boolean customFont;
    public boolean stickyScroll;
    public boolean treeSitter;
    public boolean javaBracketNewlines = true, javaQueryIndentation = true;
    public String colorScheme="";
    public static final int WHITESPACE_MASK = 31;

    public static IdeEditorSettings load(Context context) {
        Map<String, ?> values = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getAll();
        IdeEditorSettings result = new IdeEditorSettings();
        result.fontSize = integer(values, "fontSize", 14);
        result.tabWidth = integer(values, "tabWidth", 4);
        result.whitespace = integer(values, "whitespace", 0);
        result.softTabs = bool(values, "softTabs", true);
        result.wordwrap = bool(values, "wordwrap", false);
        result.pinLineNumbers = bool(values, "pinLineNumbers", true);
        result.ligatures = bool(values, "ligatures", true);
        result.magnifier = bool(values, "magnifier", true);
        result.useIcu = bool(values, "useIcu", false);
        result.deleteEmptyLines = bool(values, "deleteEmptyLines", true);
        result.deleteTabs = bool(values, "deleteTabs", true);
        result.visiblePasswordInput = bool(values, "visiblePasswordInput", true);
        result.googleJavaStyle = bool(values, "googleJavaStyle", false);
        result.automaticJavaDiagnostics = bool(values, "automaticJavaDiagnostics", false);
        result.automaticJavaCompletion = bool(values, "automaticJavaCompletion", result.automaticJavaCompletion);
        result.matchLowercaseJavaClasses = bool(values, "matchLowercaseJavaClasses", true);
        result.automaticXmlCompletion = bool(values, "automaticXmlCompletion", result.automaticXmlCompletion);
        result.automaticJavaSignature = bool(values, "automaticJavaSignature", false);
        result.customFont = bool(values, "customFont", false);
        result.stickyScroll = bool(values, "stickyScroll", false);
        result.treeSitter = bool(values, "treeSitter", false);
        result.javaBracketNewlines = bool(values, "javaBracketNewlines", true);
        result.javaQueryIndentation = bool(values, "javaQueryIndentation", true);
        Object scheme=values.get("colorScheme");result.colorScheme=scheme instanceof String?(String)scheme:"";
        result.normalize(); return result;
    }
    public void save(Context context) {
        normalize();
        SharedPreferences.Editor edit = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit();
        edit.putInt("fontSize", fontSize).putInt("tabWidth", tabWidth).putInt("whitespace", whitespace)
            .putBoolean("softTabs", softTabs).putBoolean("wordwrap", wordwrap)
            .putBoolean("pinLineNumbers", pinLineNumbers).putBoolean("ligatures", ligatures)
            .putBoolean("magnifier", magnifier).putBoolean("useIcu", useIcu)
            .putBoolean("deleteEmptyLines", deleteEmptyLines).putBoolean("deleteTabs", deleteTabs)
            .putBoolean("visiblePasswordInput", visiblePasswordInput)
            .putBoolean("googleJavaStyle", googleJavaStyle)
            .putBoolean("automaticJavaDiagnostics", automaticJavaDiagnostics)
            .putBoolean("automaticJavaCompletion", automaticJavaCompletion)
            .putBoolean("matchLowercaseJavaClasses", matchLowercaseJavaClasses)
            .putBoolean("automaticXmlCompletion", automaticXmlCompletion)
            .putBoolean("automaticJavaSignature", automaticJavaSignature)
            .putBoolean("customFont", customFont).putBoolean("stickyScroll", stickyScroll)
            .putBoolean("treeSitter", treeSitter)
            .putBoolean("javaBracketNewlines", javaBracketNewlines)
            .putBoolean("javaQueryIndentation", javaQueryIndentation)
            .putString("colorScheme",colorScheme).apply();
    }
    private void normalize() {
        if (fontSize < 6 || fontSize > 32) fontSize = 14;
        if (tabWidth != 2 && tabWidth != 4 && tabWidth != 6 && tabWidth != 8) tabWidth = 4;
        whitespace &= WHITESPACE_MASK;
        if(colorScheme==null||!colorScheme.isEmpty()&&!IdeEditorColors.validKey(colorScheme))colorScheme="";
    }
    private static int integer(Map<String, ?> values, String key, int fallback) {
        Object value = values.get(key); return value instanceof Integer ? (Integer)value : fallback;
    }
    private static boolean bool(Map<String, ?> values, String key, boolean fallback) {
        Object value = values.get(key); return value instanceof Boolean ? (Boolean)value : fallback;
    }
}
