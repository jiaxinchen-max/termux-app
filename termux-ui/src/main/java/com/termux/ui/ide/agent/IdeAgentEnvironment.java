package com.termux.ui.ide.agent;

import android.content.Context;
import android.os.Build;
import android.os.Process;
import com.termux.ui.ide.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Small, credential-free device build guide; existing project instructions are never replaced. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentEnvironment {
    private IdeAgentEnvironment() { }

    private static byte[] guide(Context context) throws IOException {
        try(InputStream input=context.getAssets().open("ide/agent/AGENTS.md");ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buffer=new byte[4096];for(int n;(n=input.read(buffer))!=-1;)out.write(buffer,0,n);
            return out.toByteArray();
        }
    }
    public static String guideText(Context context)throws IOException {return new String(guide(context),StandardCharsets.UTF_8);}
    public static void ensureProjectInstructions(Context context,File project)throws IOException {
        Path target=project.getCanonicalFile().toPath().resolve("AGENTS.md");
        if(Files.exists(target,LinkOption.NOFOLLOW_LINKS))return;
        try{Files.write(target,guide(context),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);}
        catch(FileAlreadyExistsException existing){ /* A concurrent owner supplied project instructions. */ }
    }
    public static Map<String,String> environment(Context context,File project,IdeToolchain tools)throws Exception {
        Map<String,String> values=tools.environment(context);
        if(IdeLinuxProject.isLinux(project))IdeProjectCapabilities.LINUX_NATIVE.configureEnvironment(values);
        return values;
    }
    public static String snapshot(Context context,File project,IdeToolchain tools,Map<String,String> actual)throws Exception {
        StringBuilder text=new StringBuilder("IDE 提供的设备环境快照（引擎启动时生成，仅检查路径/存在性，不代表编译或运行已验证）\n");
        text.append("执行平台：Android API ").append(Build.VERSION.SDK_INT).append(" / Termux/Bionic / ")
            .append(System.getProperty("os.arch")).append(Process.is64Bit()?" / 64-bit":" / 32-bit").append('\n');
        text.append("项目目录：").append(project.getCanonicalPath()).append('\n');
        String kind="未识别；先检查工程构建文件";
        if(IdeLinuxProject.isLinux(project)) {
            try{kind="Linux / Termux · "+new IdeLinuxProject(project).profile.summary();}
            catch(Exception incomplete){kind="Linux / Termux（工程配置不完整，先检查构建文件和 .termux-ide-linux.json）";}
        }
        else if(new File(project,"settings.gradle").isFile()||new File(project,"settings.gradle.kts").isFile())kind="Gradle（是否为 Android 以插件和模块配置为准）";
        if(new File(project,".termux-ide-algorithm.json").isFile())kind="Algorithm · "+kind;
        text.append("工程类型：").append(kind).append('\n');
        // This explicit allowlist must not grow into a dump of environment variables or credentials.
        for(String name:Arrays.asList("HOME","PREFIX","TMPDIR","JAVA_HOME","ANDROID_HOME","ANDROID_SDK_ROOT","IDE_AAPT2","GRADLE_USER_HOME","PATH"))
            text.append(name).append('=').append(actual.getOrDefault(name,"<未设置>")).append('\n');
        IdeGradlePreferences gradle=IdeGradlePreferences.load(context);
        text.append("Gradle 启动脚本：").append(gradle.installationPath.isEmpty()?new File(project,"gradlew"):new File(gradle.installationPath,"bin/gradle")).append('\n');
        text.append("IDE 选择的 Gradle 选项：");for(IdeGradlePreferences.Option option:IdeGradlePreferences.Option.values())if(gradle.enabled(option))text.append(option.label()).append(' ');text.append('\n');
        text.append("工具可执行文件存在性（未执行版本/动态库检查）：\n");
        for(String name:Arrays.asList("java","javac"))appendTool(text,new File(tools.javaHome,"bin/"+name));
        for(String name:Arrays.asList("bash","aapt2","clang","clang++","clangd","cmake","ninja","python3","pkg-config","git","ssh","ctags","termux-x11","Xlorie"))appendTool(text,new File(tools.prefix,"bin/"+name));
        text.append("SDK 目录清单（未验证兼容性）：\n");
        for(String name:Arrays.asList("platforms","sources","build-tools","ndk")) {
            File folder=new File(tools.sdk,name);String[] installed=folder.list((parent,entry)->new File(parent,entry).isDirectory());
            if(installed!=null)Arrays.sort(installed);
            text.append(folder).append(": ").append(installed==null||installed.length==0?"<未找到>":String.join(", ",Arrays.copyOf(installed,Math.min(installed.length,40)))).append('\n');
        }
        return text.toString();
    }
    private static void appendTool(StringBuilder text,File file){text.append(file).append(file.canExecute()?" [存在]":" [缺失]").append('\n');}
}
