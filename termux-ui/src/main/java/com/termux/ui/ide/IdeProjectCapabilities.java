package com.termux.ui.ide;

import java.io.File;
import java.util.Map;

/** Creation-time project kind, shared by navigation and task preparation. */
public enum IdeProjectCapabilities {
    ANDROID(false, true), LINUX_JAVA(true, true), LINUX_NATIVE(true, false), WINDOWS_NATIVE(false, false);

    public final boolean linux, gradle;
    IdeProjectCapabilities(boolean linux, boolean gradle) { this.linux = linux; this.gradle = gradle; }
    public boolean android() { return this == ANDROID; }
    public boolean usesNativeTasks() { return linux || this == WINDOWS_NATIVE; }
    public static IdeProjectCapabilities read(File project) throws Exception {
        if (!IdeLinuxProject.isNative(project)) return ANDROID;
        switch (new IdeLinuxProject(project).profile) {
            case JAVA: return LINUX_JAVA;
            case WINDOWS: return WINDOWS_NATIVE;
            default: return LINUX_NATIVE;
        }
    }
    public void configureEnvironment(Map<String, String> environment) {
        if (!android()) {
            environment.remove("ANDROID_HOME"); environment.remove("ANDROID_SDK_ROOT"); environment.remove("IDE_AAPT2");
        }
    }
}
