package com.termux.ui.ide;

import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Core Gradle application tasks, with no Android toolchain or model dependency. */
public final class IdeLinuxJavaBuild {
    private IdeLinuxJavaBuild() { }
    public static void requireJdk(File home) throws Exception {
        if(!new File(home,"bin/java").canExecute()||!new File(home,"bin/javac").canExecute())
            throw new IOException("Select an installed Termux JDK 17–21 in tool paths.");
        Properties release=new Properties();
        try(InputStream input=new FileInputStream(new File(home,"release"))){release.load(input);}
        java.util.regex.Matcher version=java.util.regex.Pattern.compile("\"?([0-9]+)").matcher(release.getProperty("JAVA_VERSION",""));
        if(!version.find())throw new IOException("Cannot determine the selected JDK version.");
        int major=Integer.parseInt(version.group(1));
        if(major<17||major>21)throw new IOException("This Gradle 8.7 profile requires JDK 17–21.");
    }
    public static IdeLinuxProject.Target execute(IdeLinuxProject project, File shell, File installation, List<String> options,
            String action, IdeLinuxBuild.Runner runner, BooleanSupplier cancelled) throws Exception {
        if(project.profile!=IdeLinuxProfile.JAVA)throw new IOException("Not a Java console project.");
        String[] tasks;
        switch(action) {
            case "clean":tasks=new String[]{"clean"};break;
            case "make":tasks=new String[]{"classes"};break;
            case "build":tasks=new String[]{"build"};break;
            case "rebuild":tasks=new String[]{"clean","build"};break;
            case "run":case "debug":tasks=new String[]{"installDist"};break;
            default:throw new IOException("Unsupported Java build action.");
        }
        if(cancelled.getAsBoolean())throw new InterruptedException();
        File launcher=installation==null?new File(project.root,"gradlew"):new File(installation,"bin/gradle");
        if(!launcher.isFile())throw new IOException("Gradle launcher is missing.");
        List<String> command=new ArrayList<>(Arrays.asList(shell.getPath(),launcher.getPath(),"--no-daemon",
            "--console=plain","--max-workers=2","--no-watch-fs"));
        command.addAll(Arrays.asList(tasks));command.addAll(options);
        int exit=runner.run(command);
        if(cancelled.getAsBoolean())throw new InterruptedException();
        if(exit!=0)throw new IOException("Gradle exited with code "+exit+". See task log.");
        return "clean".equals(action)?null:project.requireTarget("application","run".equals(action)||"debug".equals(action));
    }
}
