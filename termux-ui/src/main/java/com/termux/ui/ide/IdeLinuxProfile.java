package com.termux.ui.ide;

import java.io.IOException;

/** Creation-time presets. Dependent fields cannot be mixed independently. */
public enum IdeLinuxProfile {
    JAVA("java-console", "java", "Java", "Gradle", false),
    C("c-console", "console", "C", "CMake / Ninja", false),
    CPP("cpp-console", "cpp-console", "C++", "CMake / Ninja", false),
    GTK("gtk3", "gtk3", "C", "CMake / Ninja", true),
    QT("qt6", "qt6", "C++", "CMake / Ninja", true),
    WINDOWS("windows-x64", "win32", "C++", "CMake / Ninja", true);
    public final String type, framework, language, buildSystem;
    public final boolean graphics;
    IdeLinuxProfile(String type,String framework,String language,String buildSystem,boolean graphics) {
        this.type=type;this.framework=framework;this.language=language;this.buildSystem=buildSystem;this.graphics=graphics;
    }
    public String summary() {
        if (this == WINDOWS) return language + " · Win32 x64 · " + buildSystem;
        return language+" · "+buildSystem+" · "+(this==GTK?"GTK 3":this==QT?"Qt 6 Widgets":"CMD");
    }
    public static IdeLinuxProfile require(String type) throws IOException {
        for(IdeLinuxProfile value:values())if(value.type.equals(type))return value;
        throw new IOException("Unsupported native project type.");
    }
}
