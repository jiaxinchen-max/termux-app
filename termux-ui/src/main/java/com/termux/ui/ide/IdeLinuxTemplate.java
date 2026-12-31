package com.termux.ui.ide;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

/** Small offline recipes; publishing never overwrites an existing project. */
public final class IdeLinuxTemplate {
    public interface Assets { InputStream open(String path) throws IOException; }
    interface Recipe { void install(File stage) throws Exception; }
    private IdeLinuxTemplate() { }
    @androidx.annotation.RequiresApi(26)
    public static File create(IdeWorkspace workspace, String name, String framework, Assets assets) throws Exception {
        return create(workspace, name, framework, assets, stage -> {});
    }
    @androidx.annotation.RequiresApi(26)
    static File create(IdeWorkspace workspace, String name, String framework, Assets assets, Recipe recipe) throws Exception {
        IdeLinuxProfile profile=IdeLinuxProfile.require("console".equals(framework)?"c-console":framework);
        framework=profile.framework;
        File target = workspace.project(name);
        if (target.exists()) throw new IOException("Project already exists.");
        File stage = new File(workspace.root, ".create-" + UUID.randomUUID());
        if (!stage.mkdir()) throw new IOException("Cannot create native project.");
        try {
            boolean windows = profile == IdeLinuxProfile.WINDOWS;
            String template = windows ? "ide/windows/x64/" : "ide/linux/" + framework + "/";
            List<String> files = windows ? Arrays.asList("CMakeLists.txt", "main.cpp", "cmake/windows-x64.cmake", "README.md")
                : profile==IdeLinuxProfile.JAVA?Arrays.asList("settings.gradle","build.gradle","gradle.properties","src/main/java/Main.java")
                :profile==IdeLinuxProfile.C?Arrays.asList("CMakeLists.txt","main.c")
                :profile==IdeLinuxProfile.CPP?Arrays.asList("CMakeLists.txt","main.cpp")
                :framework.equals("gtk3")?Arrays.asList("CMakeLists.txt","main.c","main.ui","resources.xml")
                :Arrays.asList("CMakeLists.txt","main.cpp","main.ui");
            for (String path : files) {
                File output=workspace.checked(new File(stage,path));
                if(!output.getParentFile().isDirectory()&&!output.getParentFile().mkdirs())throw new IOException("Cannot create template directory.");
                try (InputStream input = assets.open(template + path)) {
                    if(input==null)throw new IOException("Missing native project template file.");
                    Files.copy(input, output.toPath());
                }
            }
            if(profile==IdeLinuxProfile.JAVA)javaWrapper(workspace,stage,assets);
            if (windows) {
                workspace.write(new File(stage, IdeLinuxProject.WINDOWS_MARKER),
                    "{\"version\":1,\"type\":\"" + profile.type + "\"}\n");
            } else {
                workspace.write(new File(stage, IdeLinuxProject.MARKER),
                    "{\"version\":2,\"environment\":\"termux-native\",\"type\":\"" + profile.type + "\"}\n");
            }
            workspace.write(new File(stage, ".gitignore"), windows ? "build/\n" : "build/\n.gradle/\n");
            if (!windows) workspace.write(new File(stage, "README.md"), profile==IdeLinuxProfile.JAVA
                ? "# Java / Termux CMD\n\nFixed profile: Java 17 / Gradle application / CMD. Requires a Termux JDK 17–21 and Gradle (Wrapper or selected installation). The first build may download the pinned Gradle 8.7 distribution. No Android SDK, CMake, Clang or X11 is required. Run builds installDist, then starts the distribution in a real interactive terminal floating window. Hide keeps the task alive; Stop reaps this task and its descendants. Final output is retained as bounded text. Source breakpoint debugging is not provided.\n"
                :!profile.graphics ? "# Termux console project\n\nFixed profile: "+profile.summary()+". Use Build then Run. The terminal floating window supports input, ANSI output and Ctrl-C. Hide keeps this Run alive; Stop ends and reaps it. No X11, GTK, Qt or APK installation is required. Requires the language compiler, cmake and ninja. Source breakpoint debugging is not provided.\n" : "# Linux / Termux native\n\nFixed profile: " + profile.summary()
                + "\n\nUse Build to configure/build and Run to open the application in a floating window over the IDE. Hide keeps it running; Stop ends this Run. No APK is installed.\n"
                + "Open main.ui and choose Designer to edit the UI using native Android controls (no X11 needed for design).\n"
                + "The example event code uses object names window and button; update main.c/main.cpp when renaming or deleting those controls.\n"
                + "Requires Termux clang, cmake, ninja, pkg-config and the framework's development files. "
                + "GTK uses gtk3 and glib-compile-resources; Qt uses Qt6 Widgets, uic and matching native build tools. "
                + "Keep an existing desktop's pinned Qt/GTK versions.\n"
                + "Use Preferences → Toolchain → Prepare tools to install project dependencies and the selected X11 backend before Run. Stop other desktop/game sessions before Run.\n"
                + "Binaries target this device's Termux ABI. For ordinary desktop Linux, rebuild from source in that environment.\n");
            recipe.install(stage);
            workspace.markCreated(stage);
            Files.move(stage.toPath(), target.toPath());
            return target;
        } finally { if (stage.exists()) workspace.deleteTree(stage); }
    }
    @androidx.annotation.RequiresApi(26)
    private static void javaWrapper(IdeWorkspace workspace,File stage,Assets assets)throws Exception {
        File jar=new File(stage,"gradle/wrapper/gradle-wrapper.jar");
        if(!jar.getParentFile().mkdirs())throw new IOException("Cannot create Wrapper directory.");
        try(InputStream in=assets.open("ide/gradle/wrapper/gradle-wrapper.jar")){Files.copy(in,jar.toPath());}
        StringBuilder hash=new StringBuilder();
        for(byte b:java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar.toPath())))
            hash.append(String.format(Locale.ROOT,"%02x",b&255));
        if(!hash.toString().equals("cb0da6751c2b753a16ac168bb354870ebb1e162e9083f116729cec9c781156b8"))throw new IOException("Untrusted Gradle Wrapper.");
        workspace.write(new File(stage,"gradle/wrapper/gradle-wrapper.properties"),
            "distributionBase=GRADLE_USER_HOME\ndistributionPath=wrapper/dists\ndistributionUrl=https\\://services.gradle.org/distributions/gradle-8.7-bin.zip\ndistributionSha256Sum="+IdeTemplate.GRADLE_SHA256+"\nzipStoreBase=GRADLE_USER_HOME\nzipStorePath=wrapper/dists\n");
        workspace.write(new File(stage,"gradlew"),"#!/data/data/com.termux/files/usr/bin/sh\nAPP_HOME=$(CDPATH= cd -- \"$(dirname -- \"$0\")\" && pwd)\nexec \"${JAVA_HOME}/bin/java\" -classpath \"$APP_HOME/gradle/wrapper/gradle-wrapper.jar\" org.gradle.wrapper.GradleWrapperMain \"$@\"\n");
        if(!new File(stage,"gradlew").setExecutable(true,true))throw new IOException("Cannot enable Wrapper.");
        try(InputStream in=assets.open("ide/GRADLE-LICENSE.txt")){Files.copy(in,new File(stage,"GRADLE-LICENSE.txt").toPath());}
        workspace.write(new File(stage,"GRADLE-WRAPPER-NOTICE.txt"),"Gradle Wrapper copyright Gradle, Inc.; Apache License 2.0.\nSource: https://github.com/gradle/gradle/tree/v8.7.0/gradle/wrapper\n");
    }
}
