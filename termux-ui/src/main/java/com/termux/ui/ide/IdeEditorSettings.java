package com.termux.ui.ide;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.Map;

/** Persisted subset of AndroidIDE's common editor preferences, independent of project files. */
public final class IdeEditorSettings {
    public static final String PREFERENCES = "termux_ide_editor";
    public static final int COMPLETION_DELAY_DEFAULT = 300;
    public static final int COMPLETION_DELAY_MIN = 200, COMPLETION_DELAY_MAX = 5000, COMPLETION_DELAY_STEP = 100;
    public int completionDelayMillis = COMPLETION_DELAY_DEFAULT;
    public boolean extraKeys = true;
    public String extraKeysLayout = IdeEditorKeys.DEFAULT;
    public boolean softKeyboard = true;
    private String extraKeySchemes;
    public int fontSize = 14, tabWidth = 4, whitespace;
    public boolean softTabs = true, wordwrap, pinLineNumbers = true, ligatures = true;
    public boolean folding = true, collapseComments = true;
    public boolean magnifier = true, useIcu, deleteEmptyLines = true, deleteTabs = true;
    public boolean visiblePasswordInput = true;
    public boolean googleJavaStyle;
    public boolean automaticJavaDiagnostics;
    public boolean automaticJavaCompletion = true;
    public boolean matchLowercaseJavaClasses = true;
    public boolean automaticXmlCompletion = true;
    public boolean automaticNativeCompletion = true;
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
        result.extraKeys = bool(values, "extraKeys", true);
        Object layout = values.get("extraKeysLayout");
        result.extraKeysLayout = layout instanceof String ? (String)layout : IdeEditorKeys.DEFAULT;
        Object schemes = values.get("extraKeySchemes");
        if (schemes instanceof String) result.extraKeySchemes = (String) schemes;
        result.softKeyboard = bool(values, "softKeyboard", true);
        result.fontSize = integer(values, "fontSize", 14);
        result.tabWidth = integer(values, "tabWidth", 4);
        result.whitespace = integer(values, "whitespace", 0);
        result.softTabs = bool(values, "softTabs", true);
        result.wordwrap = bool(values, "wordwrap", false);
        result.folding = bool(values, "folding", true);
        result.collapseComments = bool(values, "collapseComments", true);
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
        result.automaticNativeCompletion = bool(values, "automaticNativeCompletion", true);
        result.automaticXmlCompletion = bool(values, "automaticXmlCompletion", result.automaticXmlCompletion);
        result.completionDelayMillis = integer(values, "completionDelayMillis", COMPLETION_DELAY_DEFAULT);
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
        writeKeySchemes(edit)
            .putBoolean("extraKeys", extraKeys).putInt("fontSize", fontSize).putInt("tabWidth", tabWidth).putInt("whitespace", whitespace)
            .putBoolean("softKeyboard", softKeyboard)
            .putBoolean("softTabs", softTabs).putBoolean("wordwrap", wordwrap)
            .putBoolean("folding", folding).putBoolean("collapseComments", collapseComments)
            .putBoolean("pinLineNumbers", pinLineNumbers).putBoolean("ligatures", ligatures)
            .putBoolean("magnifier", magnifier).putBoolean("useIcu", useIcu)
            .putBoolean("deleteEmptyLines", deleteEmptyLines).putBoolean("deleteTabs", deleteTabs)
            .putBoolean("visiblePasswordInput", visiblePasswordInput)
            .putBoolean("googleJavaStyle", googleJavaStyle)
            .putBoolean("automaticJavaDiagnostics", automaticJavaDiagnostics)
            .putBoolean("automaticJavaCompletion", automaticJavaCompletion)
            .putBoolean("matchLowercaseJavaClasses", matchLowercaseJavaClasses)
            .putBoolean("automaticXmlCompletion", automaticXmlCompletion)
            .putBoolean("automaticNativeCompletion", automaticNativeCompletion)
            .putInt("completionDelayMillis", completionDelayMillis)
            .putBoolean("automaticJavaSignature", automaticJavaSignature)
            .putBoolean("customFont", customFont).putBoolean("stickyScroll", stickyScroll)
            .putBoolean("treeSitter", treeSitter)
            .putBoolean("javaBracketNewlines", javaBracketNewlines)
            .putBoolean("javaQueryIndentation", javaQueryIndentation)
            .putString("colorScheme",colorScheme).apply();
    }
    public boolean automaticCompletion(File file) {
        return IdeClangdNavigation.supports(file) ? automaticNativeCompletion
            : IdeCompletionSnapshot.isXml(file) ? automaticXmlCompletion : automaticJavaCompletion;
    }

    private void normalize() {
        if (extraKeysLayout == null || extraKeysLayout.length() > IdeEditorKeys.MAX_LAYOUT_LENGTH
                || IdeEditorKeys.LEGACY_DEFAULT.equals(extraKeysLayout)) extraKeysLayout = IdeEditorKeys.DEFAULT;
        if (completionDelayMillis < COMPLETION_DELAY_MIN || completionDelayMillis > COMPLETION_DELAY_MAX
            || completionDelayMillis % COMPLETION_DELAY_STEP != 0) completionDelayMillis = COMPLETION_DELAY_DEFAULT;
        if (fontSize < 6 || fontSize > 32) fontSize = 14;
        if (tabWidth != 2 && tabWidth != 4 && tabWidth != 6 && tabWidth != 8) tabWidth = 4;
        whitespace &= WHITESPACE_MASK;
        if(colorScheme==null||!colorScheme.isEmpty()&&!IdeEditorColors.validKey(colorScheme))colorScheme="";
    }

    public IdeEditorKeySchemes keySchemes() {
        return new IdeEditorKeySchemes(extraKeysLayout, extraKeySchemes);
    }

    void setKeySchemes(IdeEditorKeySchemes schemes) {
        extraKeysLayout = schemes.standardLayout();
        extraKeySchemes = schemes.encode();
    }

    void saveKeySchemes(Context context, IdeEditorKeySchemes schemes) {
        setKeySchemes(schemes);
        writeKeySchemes(context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()).apply();
    }
    void saveKeySchemes(Context context, IdeEditorKeySchemes schemes, boolean visible) {
        setKeySchemes(schemes);
        writeKeySchemes(context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()).putBoolean("extraKeys",visible).apply();
    }

    private SharedPreferences.Editor writeKeySchemes(SharedPreferences.Editor edit) {
        return edit.putString("extraKeysLayout", extraKeysLayout).putString("extraKeySchemes", extraKeySchemes);
    }

    private static int integer(Map<String, ?> values, String key, int fallback) {
        Object value = values.get(key); return value instanceof Integer ? (Integer)value : fallback;
    }
    private static boolean bool(Map<String, ?> values, String key, boolean fallback) {
        Object value = values.get(key); return value instanceof Boolean ? (Boolean)value : fallback;
    }
}
