package com.termux.ui.diagnostics;

import android.content.Context;
import com.termux.ui.R;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Minimum severity for exported logs. State/configuration snapshots are never filtered. */
public enum DiagnosticLevel {
    DEBUG, INFO, WARN, ERROR;

    private static final String PREFERENCES = "diagnostic_settings", KEY = "minimum_level";
    private static final Pattern STRUCTURED = Pattern.compile("\"level\"\\s*:\\s*\"(DEBUG|INFO|WARN|ERROR)\"");
    private static final Pattern LOGCAT = Pattern.compile("^\\s*\\d{2}-\\d{2}\\s+[\\d:.]+\\s+\\d+\\s+\\d+\\s+([VDIWEF])\\s");
    private static final Pattern PREFIX = Pattern.compile("^\\s*(?:\\[[^]\\r\\n]*\\]\\s*)?\\[?(DEBUG|INFO|WARN(?:ING)?|ERROR|FATAL|TRACE)\\]?(?:\\s|:)", Pattern.CASE_INSENSITIVE);
    private static final Pattern WINE = Pattern.compile(":(trace|fixme|warn|err):", Pattern.CASE_INSENSITIVE);

    public String label(Context context) {
        return this == DEBUG ? context.getString(R.string.diagnostics_debug_all)
            : this == INFO ? "Info" : this == WARN ? "Warn" : "Error";
    }
    public static DiagnosticLevel load(Context context) {
        return valueOf(context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).getString(KEY, DEBUG.name()));
    }
    public void save(Context context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit().putString(KEY, name()).apply();
    }
    public static DiagnosticLevel eventLevel(String phase, Throwable failure) {
        if (failure != null) return ERROR;
        String state = phase == null ? "" : phase.toLowerCase(Locale.ROOT);
        if (state.contains("fail") || state.contains("error")) return ERROR;
        if (state.contains("warn") || state.contains("partial")) return WARN;
        return INFO;
    }
    /** Unclassified text starts at DEBUG; continuation lines inherit their record's severity. */
    public String filter(String text) {
        if (this == DEBUG) return text;
        StringBuilder result = new StringBuilder();
        DiagnosticLevel current = DEBUG;
        for (String line : text.split("\n", -1)) {
            DiagnosticLevel explicit = lineLevel(line);
            if (explicit != null) current = explicit;
            if (current.ordinal() >= ordinal()) result.append(line).append('\n');
        }
        return result.toString();
    }
    private static DiagnosticLevel lineLevel(String line) {
        if (line.trim().startsWith("{")) {
            // Bounded source snapshots can truncate a long JSON record after its level field.
            Matcher structured = STRUCTURED.matcher(line);
            return structured.find() ? named(structured.group(1)) : DEBUG;
        }
        Matcher logcat = LOGCAT.matcher(line);
        if (logcat.find()) return named(logcat.group(1));
        Matcher prefix = PREFIX.matcher(line);
        if (prefix.find()) return named(prefix.group(1));
        Matcher wine = WINE.matcher(line);
        if (wine.find()) return named(wine.group(1));
        return null;
    }
    private static DiagnosticLevel named(String name) {
        switch (name.toUpperCase(Locale.ROOT)) {
            case "ERROR": case "ERR": case "E": case "FATAL": case "F": return ERROR;
            case "WARN": case "WARNING": case "W": case "FIXME": return WARN;
            case "INFO": case "I": return INFO;
            default: return DEBUG;
        }
    }
}
