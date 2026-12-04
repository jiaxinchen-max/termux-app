package com.termux.ui.ide;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** User-selected Gradle arguments and distribution shared by model sync and task execution. */
public final class IdeGradlePreferences {
    public enum Option {
        STACKTRACE("--stacktrace"),
        INFO("--info"),
        DEBUG("--debug"),
        SCAN("--scan"),
        ALL_WARNINGS("--warning-mode", "all"),
        BUILD_CACHE("--build-cache"),
        OFFLINE("--offline");

        private final String[] arguments;
        Option(String... arguments) { this.arguments = arguments; }
        public String label() { return arguments.length == 1 ? arguments[0] : arguments[0] + " " + arguments[1]; }
    }

    private final boolean[] enabled;
    public final String installationPath;

    private IdeGradlePreferences(boolean[] enabled, String installationPath) {
        this.enabled = enabled;
        this.installationPath = installationPath;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("termux_ide_gradle", Context.MODE_PRIVATE);
    }

    public static IdeGradlePreferences load(Context context) {
        SharedPreferences preferences = preferences(context);
        Option[] options = Option.values();
        boolean[] enabled = new boolean[options.length];
        for (Option option : options) enabled[option.ordinal()] = preferences.getBoolean(option.name(), false);
        return new IdeGradlePreferences(enabled, preferences.getString("installation", ""));
    }

    public static void save(Context context, boolean[] enabled, String installationPath) throws IOException {
        File installation = validateInstallation(installationPath.trim());
        SharedPreferences.Editor editor = preferences(context).edit();
        for (Option option : Option.values()) editor.putBoolean(option.name(), enabled[option.ordinal()]);
        editor.putString("installation", installation == null ? "" : installation.getPath()).apply();
    }

    public boolean enabled(Option option) {
        return enabled[option.ordinal()];
    }

    List<String> arguments() {
        List<String> arguments = new ArrayList<>();
        for (Option option : Option.values()) {
            if (!enabled(option)) continue;
            for (String argument : option.arguments) arguments.add(argument);
        }
        return arguments;
    }

    File installation() throws IOException { return validateInstallation(installationPath); }

    static File validateInstallation(String path) throws IOException {
        if (path.isEmpty()) return null;
        File directory = new File(path);
        if (!directory.isAbsolute() || path.indexOf('\n') >= 0 || path.indexOf('\r') >= 0 || path.indexOf('\0') >= 0)
            throw new IOException("Enter an absolute Gradle installation path.");
        directory = directory.getCanonicalFile();
        File executable = new File(directory, "bin/gradle");
        if (!executable.isFile() || !executable.canExecute() || !new File(directory, "lib").isDirectory())
            throw new IOException("Gradle installation is missing an executable bin/gradle or a lib directory.");
        return directory;
    }
}
