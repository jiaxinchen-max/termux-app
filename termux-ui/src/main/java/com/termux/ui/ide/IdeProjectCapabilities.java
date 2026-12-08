package com.termux.ui.ide;

import java.io.File;
import java.util.Map;

/** Creation-time project kind, shared by navigation and task preparation. */
public enum IdeProjectCapabilities {
    ANDROID(false, true), LINUX_JAVA(true, true), LINUX_NATIVE(true, false);

    public final boolean linux, gradle;
    IdeProjectCapabilities(boolean linux, boolean gradle) { this.linux = linux; this.gradle = gradle; }
    public boolean android() { return this == ANDROID; }
    public static IdeProjectCapabilities read(File project) throws Exception {
        if (!IdeLinuxProject.isLinux(project)) return ANDROID;
        return new IdeLinuxProject(project).profile == IdeLinuxProfile.JAVA ? LINUX_JAVA : LINUX_NATIVE;
    }
    public void configureEnvironment(Map<String, String> environment) {
        if (!android()) {
            environment.remove("ANDROID_HOME"); environment.remove("ANDROID_SDK_ROOT"); environment.remove("IDE_AAPT2");
        }
    }
}
