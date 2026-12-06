package com.termux.ui.ide;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

/** Small offline recipes; publishing never overwrites an existing project. */
public final class IdeLinuxTemplate {
    public interface Assets { InputStream open(String path) throws IOException; }
    private IdeLinuxTemplate() { }
    @androidx.annotation.RequiresApi(26)
    public static File create(IdeWorkspace workspace, String name, String framework, Assets assets) throws Exception {
        if (!Arrays.asList("gtk3", "qt6").contains(framework)) throw new IOException("Unsupported Linux framework.");
        File target = workspace.project(name);
        if (target.exists()) throw new IOException("Project already exists.");
        File stage = new File(workspace.root, ".create-" + UUID.randomUUID());
        if (!stage.mkdir()) throw new IOException("Cannot create Linux project.");
        try {
            for (String path : (framework.equals("gtk3") ? Arrays.asList("CMakeLists.txt", "main.c", "main.ui", "resources.xml") : Arrays.asList("CMakeLists.txt", "main.cpp", "main.ui"))) {
                try (InputStream input = assets.open("ide/linux/" + framework + "/" + path)) {
                    Files.copy(input, workspace.checked(new File(stage, path)).toPath());
                }
            }
            workspace.write(new File(stage, IdeLinuxProject.MARKER), "{\"version\":1,\"environment\":\"termux-native\",\"framework\":\"" + framework + "\"}\n");
            workspace.write(new File(stage, ".gitignore"), "build/\n");
            workspace.write(new File(stage, "README.md"), "# Linux / Termux native\n\nFramework: " + framework
                + "\n\nUse Build to configure/build and Run to open the application. No APK is installed.\n"
                + "Open main.ui and choose Designer to edit the UI using native Android controls (no X11 needed for design).\n"
                + "The example event code uses object names window and button; update main.c/main.cpp when renaming or deleting those controls.\n"
                + "Requires Termux clang, cmake, ninja, pkg-config and the framework's development files. "
                + "GTK uses gtk3 and glib-compile-resources; Qt uses Qt6 Widgets, uic and matching native build tools. "
                + "Keep an existing desktop's pinned Qt/GTK versions.\n"
                + "For graphics prepare the existing X11 backend (Xlorie or termux-x11); stop other desktop/game sessions before Run.\n"
                + "Binaries target this device's Termux ABI. For ordinary desktop Linux, rebuild from source in that environment.\n");
            workspace.markCreated(stage);
            Files.move(stage.toPath(), target.toPath());
            return target;
        } finally { if (stage.exists()) workspace.deleteTree(stage); }
    }
}
