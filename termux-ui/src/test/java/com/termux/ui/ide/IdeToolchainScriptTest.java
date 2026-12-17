package com.termux.ui.ide;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;

/** Runs the real orchestration script with fake native tools: no network, no package changes. */
public class IdeToolchainScriptTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private File script, project, home, prefix, sdk, jdk, calls;
    private String output;
    private boolean customJava, jvmProject, algorithmProject;
    @Before public void setup() throws Exception {
        script = temp.newFile("toolchain.sh");
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("ide/toolchain.sh")) { Files.copy(in, script.toPath(), StandardCopyOption.REPLACE_EXISTING); }
        project = temp.newFolder("project with spaces"); home = temp.newFolder("home"); prefix = temp.newFolder("usr");
        sdk = temp.newFolder("sdk"); jdk = temp.newFolder("jdk"); calls = temp.newFile("calls");
        executable(new File(jdk, "bin/java"), "echo 'openjdk version \"17.0.12\"' >&2\n");
        executable(new File(jdk, "bin/javac"), "echo 'javac 17.0.12' >&2\n");
        executable(new File(prefix, "bin/bash"), "exec /bin/bash \"$@\"\n");
        executable(new File(prefix, "bin/aapt2"), "echo native-aapt2\n");
        executable(new File(prefix, "bin/curl"), "echo network-unexpected >&2; exit 97\n");
        executable(new File(prefix, "bin/unzip"), "exit 97\n");
        for (String tool : Arrays.asList("xz", "ctags", "git", "ssh", "clang", "clang++", "clangd", "cmake", "ninja", "gdb", "mkfifo")) {
            executable(new File(prefix, "bin/" + tool), "exit 0\n");
        }
        executable(new File(prefix, "bin/apt-get"), "echo apt-unexpected >&2; exit 98\n");
        // Orchestration tests must not depend on the host's fluctuating free disk space.
        executable(new File(prefix, "bin/df"), "echo 'testfs 9999999 1 9999998 1% /'\n");
        File platform = new File(sdk, "platforms/android-34"); assertTrue(platform.mkdirs()); assertTrue(new File(platform, "android.jar").createNewFile());
        Path activitySource = new File(sdk, "sources/android-34/android/app/Activity.java").toPath();
        Files.createDirectories(activitySource.getParent());
        Files.write(activitySource, "class Activity {}".getBytes(StandardCharsets.UTF_8));
        for (String version : Arrays.asList("34.0.0", "35.0.0")) {
            File buildTools = new File(sdk, "build-tools/" + version);
            assertTrue(buildTools.mkdirs());
            assertTrue(new File(buildTools, "package.xml").createNewFile());
        }
        executable(new File(project, "gradlew"), "printf '%s\\n' \"$@\" > \"$IDE_CALLS\"\nexit \"${IDE_TEST_EXIT:-0}\"\n");
    }
    private void executable(File file, String contents) throws Exception {
        file.getParentFile().mkdirs(); Files.write(file.toPath(), ("#!/bin/bash\n" + contents).getBytes(StandardCharsets.UTF_8)); assertTrue(file.setExecutable(true));
    }
    private void fullJdk(File directory) throws Exception {
        executable(new File(directory, "bin/java"), "echo 'openjdk version \"17.0.12\"' >&2\n");
        executable(new File(directory, "bin/javac"), "echo 'javac 17.0.12' >&2\n");
    }
    private void installJdkAt(String relativeDirectory) throws Exception {
        fullJdk(new File(prefix, "jdk-package"));
        executable(new File(prefix, "bin/apt-get"),
            "printf '%s\\n' \"$@\" >> \"$IDE_CALLS\"\n" +
            "if test \"$1\" = install; then\n" +
            "mkdir -p \"$PREFIX/" + relativeDirectory + "\"\n" +
            "cp -R \"$PREFIX/jdk-package/.\" \"$PREFIX/" + relativeDirectory + "\"\nfi\n");
    }
    private void successfulNativeProbes() throws Exception {
        String compiler = "while test \"$1\" != -o; do shift; done\nshift\nprintf '#!/bin/sh\\nexit 0\\n' > \"$1\"\nchmod +x \"$1\"\n";
        executable(new File(prefix, "bin/clang"), compiler);
        executable(new File(prefix, "bin/clang++"), compiler);
    }
    private void assertNotPrepared() {
        assertFalse(output, output.contains("Existing compatible SDK reused"));
        assertFalse(output, output.contains("Android Java tools ready"));
        assertFalse(output, output.contains("network-unexpected"));
    }
    private int run(String operation, String code) throws Exception {
        return runTarget(operation, code, ":app:assembleDebug");
    }
    private int runTarget(String operation, String code, String... targets) throws Exception {
        return runTargetWithInstallation(operation, code, null, targets);
    }
    private int runTargetWithInstallation(String operation, String code, File installation, String... targets) throws Exception {
        List<String> command = new ArrayList<>(Arrays.asList("bash", script.getPath(), operation));
        command.addAll(Arrays.asList(targets));
        ProcessBuilder builder = new ProcessBuilder(command).directory(project).redirectErrorStream(true);
        Map<String,String> env = builder.environment();
        env.put("HOME", home.getPath()); env.put("PREFIX", prefix.getPath()); env.put("JAVA_HOME", jdk.getPath());
        env.put("ANDROID_HOME", sdk.getPath()); env.put("IDE_AAPT2", new File(prefix, "bin/aapt2").getPath());
        env.put("PATH", prefix + "/bin:/usr/bin:/bin"); env.put("TMPDIR", temp.getRoot().getPath());
        env.put("IDE_CALLS", calls.getPath()); env.put("IDE_TEST_EXIT", code);
        env.put("IDE_CUSTOM_JAVA", customJava ? "1" : "0");
        env.put("IDE_ALGORITHM", algorithmProject ? "1" : "0");
        if (installation != null) env.put("IDE_GRADLE_INSTALLATION", installation.getPath());
        if (jvmProject) IdeProjectCapabilities.LINUX_JAVA.configureEnvironment(env);
        Process process = builder.start();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(); byte[] b = new byte[4096]; int n;
        while ((n = process.getInputStream().read(b)) != -1) bytes.write(b, 0, n);
        output = new String(bytes.toByteArray(), StandardCharsets.UTF_8); return process.waitFor();
    }
    private void assertMaintenance(String... packages) throws Exception {
        List<String> args=Files.readAllLines(calls.toPath());
        assertTrue(args.toString(),args.indexOf("update")<args.indexOf("full-upgrade"));
        assertTrue(args.toString(),args.indexOf("full-upgrade")<args.indexOf("install"));
        assertTrue(args.contains("APT::Update::Error-Mode=any"));
        assertTrue(args.contains("--no-remove"));
        assertTrue(args.contains("Dpkg::Options::=--force-confold"));
        for(String name:packages)assertTrue(args.toString(),args.contains(name));
        assertFalse(args.contains("x11-repo"));
    }

    @Test public void algorithmJavaResolvesModernJdkInstalledDuringPreparation() throws Exception {
        algorithmProject = true;
        assertTrue(new File(jdk, "bin/java").delete());
        installJdkAt("lib/jvm/java-17-openjdk");
        executable(new File(prefix, "bin/python3"), "exit 0\n");
        assertEquals(output, 0, runTarget("prepare-linux-native", "0", "java-console"));
        assertTrue(Files.readAllLines(calls.toPath()).contains("openjdk-17"));
    }
    @Test public void algorithmJavaPreservesExplicitCustomJdkSelection() throws Exception {
        algorithmProject = true; customJava = true;
        assertTrue(new File(jdk, "bin/java").delete());
        fullJdk(new File(prefix, "lib/jvm/java-17-openjdk"));
        assertEquals(1, runTarget("prepare-linux-native", "0", "java-console"));
        assertTrue(output, output.contains("custom JDK"));
        assertFalse(output, output.contains("apt-unexpected"));
    }
    @Test public void algorithmJavaPreparesPythonWithoutNativeOrAndroidDependencies() throws Exception {
        algorithmProject = true;
        executable(new File(prefix, "bin/apt-get"),
            "printf '%s\\n' \"$@\" >> \"$IDE_CALLS\"\n"
            + "if test \"$1\" = install; then\n"
            + "  printf '#!/bin/bash\\nexit 0\\n' > \"$PREFIX/bin/python3\"\n"
            + "  chmod +x \"$PREFIX/bin/python3\"\n"
            + "fi\n");
        assertEquals(1, runTarget("check-linux-native", "0", "java-console"));
        assertTrue(output.contains("Python 3"));
        assertEquals(0, runTarget("prepare-linux-native", "0", "java-console"));
        List<String> args = Files.readAllLines(calls.toPath());
        assertTrue(args.contains("python"));
        for (String unrelated : Arrays.asList("clang", "cmake", "libc++", "aapt2", "x11-repo"))
            assertFalse(args.toString(), args.contains(unrelated));
        assertEquals(0, runTarget("check-linux-native", "0", "java-console"));
        assertEquals(0, runTarget("prepare-linux-native", "0", "java-console"));
        assertEquals(args, Files.readAllLines(calls.toPath()));
    }
    @Test public void gtkPreparationInstallsOnlyProfileDependenciesAndReusesThem() throws Exception {
        executable(new File(prefix, "bin/dpkg-query"), "echo installed\n");
        executable(new File(prefix, "bin/apt-get"),
            "printf '%s\\n' \"$@\" >> \"$IDE_CALLS\"\n"
            + "if test \"$1\" = install; then\n"
            + "  for tool in pkg-config glib-compile-resources; do\n"
            + "    printf '#!/bin/bash\\nexit 0\\n' > \"$PREFIX/bin/$tool\"\n"
            + "    chmod +x \"$PREFIX/bin/$tool\"\n"
            + "  done\n"
            + "  mkdir -p \"$PREFIX/include/X11\" \"$PREFIX/lib\"\n"
            + "  echo header > \"$PREFIX/include/X11/Xlib.h\"\n"
            + "  echo library > \"$PREFIX/lib/libX11.so\"\n"
            + "fi\n");
        assertEquals(1, runTarget("check-linux-native", "0", "gtk3"));
        assertTrue(output, output.contains("Missing or unusable gtk3"));
        assertEquals(0, calls.length());
        assertEquals(0, runTarget("prepare-linux-native", "0", "gtk3"));
        List<String> args = Files.readAllLines(calls.toPath());
        assertTrue(args.containsAll(Arrays.asList("gtk3", "glib", "pkg-config", "libx11", "--no-remove")));
        assertFalse(args.contains("qt6-qtbase"));
        assertFalse(args.contains("full-upgrade"));
        assertEquals(0, runTarget("check-linux-native", "0", "gtk3"));
        assertEquals(0, runTarget("prepare-linux-native", "0", "gtk3"));
        assertEquals(args, Files.readAllLines(calls.toPath()));
    }
    @Test public void incompleteCustomDesktopQtIsNeverReplacedByRepositoryQt() throws Exception {
        executable(new File(prefix, "bin/dpkg-query"), "echo '6.12.0-1+termuxkwin1'\n");
        assertEquals(1, runTarget("prepare-linux-native", "0", "qt6"));
        assertTrue(output, output.contains("Repair it from Desktop"));
        assertEquals(0, calls.length());
        File widgets = new File(prefix, "lib/cmake/Qt6Widgets/Qt6WidgetsConfig.cmake");
        assertTrue(widgets.getParentFile().mkdirs());
        Files.write(widgets.toPath(), "# Qt Widgets config\n".getBytes(StandardCharsets.UTF_8));
        executable(new File(prefix, "lib/qt6/uic"), "exit 0\n");
        File theme = new File(prefix, "lib/qt6/plugins/platformthemes/libqgtk3.so");
        assertTrue(theme.getParentFile().mkdirs());
        Files.write(theme.toPath(), new byte[]{1});
        File vulkan = new File(prefix, "include/vulkan/vulkan.h");
        assertTrue(vulkan.getParentFile().mkdirs());
        Files.write(vulkan.toPath(), new byte[]{1});
        Path xlib = prefix.toPath().resolve("include/X11/Xlib.h");
        Files.createDirectories(xlib.getParent());
        Files.write(xlib, new byte[]{1});
        Files.write(prefix.toPath().resolve("lib/libX11.so"), new byte[]{1});
        assertEquals(0, runTarget("prepare-linux-native", "0", "qt6"));
        assertEquals(0, calls.length());
    }
    private void qtInstallationPackages(boolean x11RepoInstalled) throws Exception {
        if (x11RepoInstalled) Files.write(prefix.toPath().resolve("x11-repo-ready"), new byte[]{1});
        executable(new File(prefix, "bin/dpkg-query"),
            "test \"$3\" = x11-repo && test -f \"$PREFIX/x11-repo-ready\" && echo installed\n");
        executable(new File(prefix, "package-uic"), oldOpenSslUic());
        executable(new File(prefix, "bin/apt-get"),
            "printf '%s\\n' \"$@\" >> \"$IDE_CALLS\"\n"
            + "if test \"$1\" = install; then\n"
            + "  case \" $* \" in\n"
            + "  *' x11-repo '*) touch \"$PREFIX/x11-repo-ready\" ;;\n"
            + "  *' qt6-qtbase '*)\n"
            + "  test -f \"$PREFIX/x11-repo-ready\" || exit 43\n"
            + "  mkdir -p \"$PREFIX/lib/cmake/Qt6Widgets\" \"$PREFIX/lib/qt6/plugins/platformthemes\" \"$PREFIX/include/vulkan\" \"$PREFIX/include/X11\"\n"
            + "  echo '# Qt Widgets config' > \"$PREFIX/lib/cmake/Qt6Widgets/Qt6WidgetsConfig.cmake\"\n"
            + "  echo theme > \"$PREFIX/lib/qt6/plugins/platformthemes/libqgtk3.so\"\n"
            + "  echo header > \"$PREFIX/include/vulkan/vulkan.h\"\n"
            + "  echo header > \"$PREFIX/include/X11/Xlib.h\"\n"
            + "  echo library > \"$PREFIX/lib/libX11.so\"\n"
            + "  cp \"$PREFIX/package-uic\" \"$PREFIX/lib/qt6/uic\"\n"
            + "  case \" $* \" in *' openssl '*) touch \"$PREFIX/openssl-ready\" ;; esac\n"
            + "  ;;\n"
            + "  esac\n"
            + "fi\n");
    }
    @Test public void unprovisionedQtUsesTheRepositoryPackageForDevelopmentAndRuntime() throws Exception {
        qtInstallationPackages(true);
        assertEquals(1, runTarget("check-linux-native", "0", "qt6"));
        assertEquals(0, calls.length());
        assertEquals(0, runTarget("prepare-linux-native", "0", "qt6"));
        List<String> args = Files.readAllLines(calls.toPath());
        assertTrue(args.containsAll(Arrays.asList("qt6-qtbase", "qt6-qtbase-gtk-platformtheme", "vulkan-headers", "openssl", "libx11", "libc++")));
        assertFalse(args.contains("qt6-qtbase-cross-tools"));
        assertFalse(args.contains("gtk3"));
        assertFalse(args.contains("full-upgrade"));
        assertEquals(0, runTarget("check-linux-native", "0", "qt6"));
        assertEquals(0, runTarget("prepare-linux-native", "0", "qt6"));
        assertEquals(args, Files.readAllLines(calls.toPath()));
    }
    @Test public void qtFirstInstallationEnablesX11BeforeInstallingQtAndOpenSsl() throws Exception {
        qtInstallationPackages(false);
        assertEquals(0, runTarget("prepare-linux-native", "0", "qt6"));
        List<String> args = Files.readAllLines(calls.toPath());
        assertEquals(2, Collections.frequency(args, "update"));
        assertEquals(2, Collections.frequency(args, "install"));
        assertTrue(args.toString(), args.indexOf("x11-repo") < args.lastIndexOf("update"));
        assertTrue(args.toString(), args.lastIndexOf("update") < args.indexOf("qt6-qtbase"));
        assertTrue(args.containsAll(Arrays.asList("openssl", "--no-remove", "APT::Update::Error-Mode=any")));
        assertEquals(0, runTarget("check-linux-native", "0", "qt6"));
        assertEquals(0, runTarget("prepare-linux-native", "0", "qt6"));
        assertEquals(args, Files.readAllLines(calls.toPath()));
    }
    @Test public void qtFirstInstallationStopsIfNewX11IndexCannotBeRefreshed() throws Exception {
        executable(new File(prefix, "bin/dpkg-query"), "exit 1\n");
        executable(new File(prefix, "bin/apt-get"),
            "printf '%s\\n' \"$@\" >> \"$IDE_CALLS\"\n"
            + "if test \"$1\" = install; then touch \"$PREFIX/x11-repo-added\"; fi\n"
            + "if test \"$1\" = update && test -f \"$PREFIX/x11-repo-added\"; then\n"
            + "  echo 'X11 index refresh failed' >&2; exit 44\n"
            + "fi\n");
        assertEquals(44, runTarget("prepare-linux-native", "0", "qt6"));
        assertTrue(output, output.contains("X11 index refresh failed"));
        List<String> args = Files.readAllLines(calls.toPath());
        assertEquals(2, Collections.frequency(args, "update"));
        assertEquals(1, Collections.frequency(args, "install"));
        assertTrue(args.contains("x11-repo"));
        assertFalse(args.contains("qt6-qtbase"));
        assertFalse(args.contains("openssl"));
    }
    private void installedQt(String uic) throws Exception {
        for (String path : Arrays.asList("lib/cmake/Qt6Widgets/Qt6WidgetsConfig.cmake",
                "lib/qt6/plugins/platformthemes/libqgtk3.so", "include/vulkan/vulkan.h",
                "include/X11/Xlib.h", "lib/libX11.so")) {
            Path file = prefix.toPath().resolve(path);
            Files.createDirectories(file.getParent());
            Files.write(file, new byte[]{1});
        }
        executable(new File(prefix, "lib/qt6/uic"), uic);
        executable(new File(prefix, "bin/dpkg-query"), "echo installed\n");
    }
    private String oldOpenSslUic() {
        return "test -f \"$PREFIX/openssl-ready\" || { echo 'CANNOT LINK EXECUTABLE uic: libcrypto.so.4 not found' >&2; exit 127; }\necho 'uic 6.12.1'\n";
    }
    @Test public void qtWithOldOpenSslReportsLoaderErrorAndPreparationRepairsItOnce() throws Exception {
        installedQt(oldOpenSslUic());
        executable(new File(prefix, "bin/apt-get"),
            "printf '%s\\n' \"$@\" >> \"$IDE_CALLS\"\n"
            + "if test \"$1\" = install; then\n"
            + "  case \" $* \" in *' openssl '*) touch \"$PREFIX/openssl-ready\" ;; esac\n"
            + "fi\n");
        assertEquals(1, runTarget("check-linux-native", "0", "qt6"));
        assertTrue(output, output.contains("libcrypto.so.4 not found"));
        assertTrue(output, output.contains(new File(prefix, "lib/qt6/uic").getPath()));
        assertEquals(0, calls.length());
        assertEquals(0, runTarget("prepare-linux-native", "0", "qt6"));
        List<String> args = Files.readAllLines(calls.toPath());
        assertTrue(args.toString(), args.containsAll(Arrays.asList("openssl", "qt6-qtbase", "libc++", "--no-remove",
            "Dpkg::Options::=--force-confold", "APT::Update::Error-Mode=any")));
        assertFalse(args.contains("full-upgrade"));
        assertEquals(0, runTarget("check-linux-native", "0", "qt6"));
        assertFalse(output, output.contains("libcrypto.so.4"));
        assertEquals(0, runTarget("prepare-linux-native", "0", "qt6"));
        assertTrue(output, output.contains("Existing qt6 development tools reused"));
        assertEquals(args, Files.readAllLines(calls.toPath()));
    }
    @Test public void qtMissingOnlyVulkanDoesNotSelectQtOrOpenSsl() throws Exception {
        installedQt("exit 0\n");
        Files.delete(prefix.toPath().resolve("include/vulkan/vulkan.h"));
        executable(new File(prefix, "bin/apt-get"),
            "printf '%s\\n' \"$@\" >> \"$IDE_CALLS\"\n"
            + "if test \"$1\" = install; then echo header > \"$PREFIX/include/vulkan/vulkan.h\"; fi\n");
        assertEquals(0, runTarget("prepare-linux-native", "0", "qt6"));
        List<String> args = Files.readAllLines(calls.toPath());
        assertTrue(args.contains("vulkan-headers"));
        assertFalse(args.contains("openssl"));
        assertFalse(args.contains("qt6-qtbase"));
        assertFalse(args.contains("full-upgrade"));
    }
    @Test public void qtPackageFailuresStopPreparationWithoutReportingReady() throws Exception {
        installedQt(oldOpenSslUic());
        for (String phase : Arrays.asList("update", "install")) {
            Files.write(calls.toPath(), new byte[0]);
            executable(new File(prefix, "bin/apt-get"),
                "echo \"$1\" >> \"$IDE_CALLS\"\n"
                + "if test \"$1\" = " + phase + "; then echo 'qt package maintenance failed' >&2; exit 42; fi\n");
            assertEquals(42, runTarget("prepare-linux-native", "0", "qt6"));
            assertEquals("update".equals(phase) ? Arrays.asList("update") : Arrays.asList("update", "install"),
                Files.readAllLines(calls.toPath()));
            assertTrue(output, output.contains("qt package maintenance failed"));
            assertFalse(output, output.contains("development tools reused"));
        }
    }
    @Test public void successfulAptMustNotMaskStillUnusableQt() throws Exception {
        installedQt(oldOpenSslUic());
        executable(new File(prefix, "bin/apt-get"), "echo \"$1\" >> \"$IDE_CALLS\"\n");
        assertEquals(1, runTarget("prepare-linux-native", "0", "qt6"));
        assertTrue(output, output.contains("libcrypto.so.4 not found"));
        assertTrue(output, output.contains("Missing or unusable qt6"));
        assertEquals(Arrays.asList("update", "install"), Files.readAllLines(calls.toPath()));
    }
    @Test public void customDesktopQtWithLoaderFailureIsNotUpgradedOrReplaced() throws Exception {
        installedQt(oldOpenSslUic());
        executable(new File(prefix, "bin/dpkg-query"), "echo '6.12.0-1+termuxkwin1'\n");
        assertEquals(1, runTarget("prepare-linux-native", "0", "qt6"));
        assertTrue(output, output.contains("Repair it from Desktop"));
        assertTrue(output, output.contains("libcrypto.so.4 not found"));
        assertEquals(0, calls.length());
    }
    @Test public void unpackedButUnusableClangdRepairsTheCppRuntimeBeforeReusingTools() throws Exception {
        executable(new File(prefix, "bin/clangd"), "test -f \"$PREFIX/cpp-runtime-ready\"\n");
        executable(new File(prefix, "bin/cmake"), "test -f \"$PREFIX/expat-ready\"\n");
        executable(new File(prefix, "bin/apt-get"), "printf '%s\\n' \"$@\" >> \"$IDE_CALLS\"\n"
            + "if test \"$1\" = install; then\n"
            + "  case \" $* \" in *' libc++ '*) touch \"$PREFIX/cpp-runtime-ready\" ;; esac\n"
            + "  case \" $* \" in *' libexpat '*) touch \"$PREFIX/expat-ready\" ;; esac\n"
            + "fi\n");
        assertEquals(0, runTarget("prepare-linux-native", "0", "cpp-console"));
        List<String> args = Files.readAllLines(calls.toPath());
        assertTrue(args.containsAll(Arrays.asList("libc++", "clang", "cmake", "libexpat")));
        assertFalse(args.contains("qt6-qtbase"));
        assertFalse(args.contains("x11-repo"));
        assertEquals(0, runTarget("prepare-linux-native", "0", "cpp-console"));
        assertEquals(args, Files.readAllLines(calls.toPath()));
    }
    @Test public void existingButUnlinkableAaptRepairsBaseBeforeReusingItAndIsIdempotent() throws Exception {
        executable(new File(prefix,"bin/aapt2"),"test -f \"$PREFIX/base-repaired\" || { echo 'libexpat.so.1 missing' >&2; exit 127; }\necho aapt2-ready\n");
        executable(new File(prefix,"bin/apt-get"),"echo \"$1\" >> \"$IDE_CALLS\"\nif test \"$1\" = full-upgrade; then touch \"$PREFIX/base-repaired\"; fi\n");
        assertEquals(0,run("prepare","0"));
        assertEquals(Arrays.asList("update","full-upgrade"),Files.readAllLines(calls.toPath()));
        assertTrue(output,output.contains("Existing compatible SDK reused"));
        assertEquals(0,run("prepare","0"));
        assertEquals(Arrays.asList("update","full-upgrade"),Files.readAllLines(calls.toPath()));
    }
    @Test public void failedBaseUpgradeStopsBeforeInstallAndSdk() throws Exception {
        new File(prefix,"bin/gdb").delete();
        executable(new File(prefix,"bin/apt-get"),"echo \"$1\" >> \"$IDE_CALLS\"\nif test \"$1\" = full-upgrade; then exit 43; fi\n");
        assertEquals(43,run("prepare","0"));
        assertEquals(Arrays.asList("update","full-upgrade"),Files.readAllLines(calls.toPath()));
        assertNotPrepared();
    }
    @Test public void ordinaryJvmGradleTaskRunsWithoutAndroidEnvironment()throws Exception {
        jvmProject=true;
        assertEquals(0,runTarget("gradle","0",":classes"));
        String arguments=new String(Files.readAllBytes(calls.toPath()),StandardCharsets.UTF_8);
        assertTrue(arguments,arguments.contains(":classes"));assertFalse(arguments,arguments.contains("aapt2"));
        assertNotPrepared();
    }
    @Test public void compatibleInstalledToolsSkipAllDownloads() throws Exception {
        assertEquals(output, 0, run("prepare", "0"));
        assertTrue(output, output.contains("Existing compatible SDK reused"));
    }
    @Test public void reusingCompleteToolsDoesNotRequireAdditionalDownloadSpace() throws Exception {
        executable(new File(prefix, "bin/df"), "echo unexpected-disk-check >&2; exit 99\n");
        assertEquals(0, run("prepare", "0"));
    }
    @Test public void preparesMissingBuildToolsForNewerAgpOnly() throws Exception {
        assertTrue(new File(sdk, "build-tools/35.0.0/package.xml").delete());
        File manager = new File(sdk, "cmdline-tools/latest/bin/sdkmanager");
        assertTrue(manager.getParentFile().mkdirs());
        executable(manager, "case \"$2\" in\n"
            + "  --licenses) exit 0 ;;\n"
            + "  'build-tools;35.0.0') test \"$#\" -eq 2 && touch \"$ANDROID_HOME/build-tools/35.0.0/package.xml\" ;;\n"
            + "  *) exit 2 ;;\nesac\n");
        assertEquals(output, 0, run("prepare", "0"));
        assertTrue(new File(sdk, "build-tools/35.0.0/package.xml").isFile());
    }
    @Test public void preparesSourcesWhenThePlatformIsAlreadyInstalled() throws Exception {
        Path activitySource = new File(sdk, "sources/android-34/android/app/Activity.java").toPath();
        Files.delete(activitySource);
        File manager = new File(sdk, "cmdline-tools/latest/bin/sdkmanager");
        executable(manager, "case \"$2\" in\n"
            + "  --licenses) exit 0 ;;\n"
            + "  'sources;android-34') test \"$#\" -eq 2 && echo 'class Activity {}' > \"$ANDROID_HOME/sources/android-34/android/app/Activity.java\" ;;\n"
            + "  *) exit 2 ;;\nesac\n");
        assertEquals(output, 0, run("prepare", "0"));
        assertTrue(Files.size(activitySource) > 0);
    }
    @Test public void incompleteToolsRefuseDownloadsWhenDiskSpaceIsInsufficient() throws Exception {
        assertTrue(new File(sdk, "platforms/android-34/android.jar").delete());
        executable(new File(prefix, "bin/df"), "echo 'testfs 9999999 9999998 1 100% /'\n");
        assertNotEquals(0, run("prepare", "0"));
        assertTrue(output, output.contains("1.2 GiB free space"));
        assertFalse(output, output.contains("network-unexpected"));
    }
    @Test public void prepareFindsJdkInstalledIntoModernTermuxLayout() throws Exception {
        File installed = new File(prefix, "lib/jvm/java-17-openjdk/bin/java");
        installed.getParentFile().mkdirs();
        Files.move(new File(jdk, "bin/java").toPath(), new File(prefix, "java-package").toPath());
        executable(new File(prefix, "bin/apt-get"),
            "if test \"$1\" = install; then\n" +
            "cp \"$PREFIX/java-package\" \"$PREFIX/lib/jvm/java-17-openjdk/bin/java\"\n" +
            "cp \"$JAVA_HOME/bin/javac\" \"$PREFIX/lib/jvm/java-17-openjdk/bin/javac\"\n" +
            "chmod +x \"$PREFIX/lib/jvm/java-17-openjdk/bin/java\"\nfi\n");
        assertEquals(output, 0, run("prepare", "0"));
        assertTrue(output, output.contains("Existing compatible SDK reused"));
    }
    @Test public void prepareInstallsSeparateAapt2PackageEvenWhenAaptExists() throws Exception {
        assertTrue(new File(prefix, "bin/aapt2").delete());
        executable(new File(prefix, "bin/aapt"), "exit 0\n");
        executable(new File(prefix, "bin/apt-get"),
            "if test \"$1\" = install; then\n" +
            "printf '%s\\n' \"$@\" > \"$IDE_CALLS\"\n" +
            "case \" $* \" in *' aapt2 '*) cp \"$PREFIX/bin/aapt\" \"$PREFIX/bin/aapt2\";; esac\nfi\n");
        assertEquals(output, 0, run("prepare", "0"));
        List<String> installed = Files.readAllLines(calls.toPath());
        assertTrue(installed.toString(), installed.contains("aapt2"));
        assertFalse(installed.toString(), installed.contains("aapt"));
    }
    @Test public void preparationInstallsMissingOutlineNativeAndDebugToolsOnceAndIsIdempotent() throws Exception {
        Files.copy(new File(prefix, "bin/bash").toPath(), new File(prefix, "bash-package").toPath());
        for (String tool : Arrays.asList("ctags", "cmake", "ninja", "gdb", "bash", "mkfifo")) assertTrue(new File(prefix, "bin/" + tool).delete());
        executable(new File(prefix, "bin/apt-get"),
            "printf '%s\\n' \"$@\" >> \"$IDE_CALLS\"\n" +
            "if test \"$1\" = install; then\n" +
            "for name in \"$@\"; do case \"$name\" in\n" +
            "ctags|cmake|ninja|gdb) cp \"$PREFIX/bin/git\" \"$PREFIX/bin/$name\";;\n" +
            "bash) cp \"$PREFIX/bash-package\" \"$PREFIX/bin/bash\";;\n" +
            "coreutils) cp \"$PREFIX/bin/git\" \"$PREFIX/bin/mkfifo\";;\nesac; done\nfi\n");
        assertEquals(output, 0, run("prepare", "0"));
        assertMaintenance("ctags", "cmake", "ninja", "gdb", "bash", "coreutils");
        List<String> firstInstall = Files.readAllLines(calls.toPath());
        executable(new File(prefix, "bin/df"), "echo unexpected-disk-check >&2; exit 99\n");
        assertEquals(output, 0, run("prepare", "0"));
        assertEquals(firstInstall, Files.readAllLines(calls.toPath()));
    }
    @Test public void failedAapt2InstallStopsBeforeSdkDownload() throws Exception {
        assertTrue(new File(prefix, "bin/aapt2").delete());
        assertTrue(new File(sdk, "platforms/android-34/android.jar").delete());
        executable(new File(prefix, "bin/apt-get"), "exit 0\n");
        assertNotEquals(0, run("prepare", "0"));
        assertTrue(output, output.contains("Missing native aapt2 after package installation"));
        assertFalse(output, output.contains("network-unexpected"));
    }
    @Test public void failedDebugPackageUpdateOrInstallStopsPreparation() throws Exception {
        assertTrue(new File(prefix, "bin/gdb").delete());
        assertTrue(new File(sdk, "platforms/android-34/android.jar").delete());
        executable(new File(prefix, "bin/apt-get"), "exit 41\n");
        assertEquals(41, run("prepare", "0"));
        assertNotPrepared();
        executable(new File(prefix, "bin/apt-get"), "if test \"$1\" = install; then exit 42; fi\n");
        assertEquals(42, run("prepare", "0"));
        assertNotPrepared();
    }
    @Test public void successfulAptWithoutDebugToolsCannotReportExistingSdkReady() throws Exception {
        executable(new File(prefix, "bin/apt-get"), "exit 0\n");
        for (String tool : Arrays.asList("gdb", "bash", "mkfifo")) {
            File binary = new File(prefix, "bin/" + tool);
            byte[] saved = Files.readAllBytes(binary.toPath());
            assertTrue(binary.delete());
            assertNotEquals(0, run("prepare", "0"));
            assertTrue(output, output.contains("Missing " + tool));
            assertNotPrepared();
            Files.write(binary.toPath(), saved);
            assertTrue(binary.setExecutable(true));
        }
    }
    @Test public void debugToolLoadFailuresCannotReportPreparationOrCheckSuccess() throws Exception {
        successfulNativeProbes();
        for (String tool : Arrays.asList("gdb", "bash", "mkfifo")) {
            File binary = new File(prefix, "bin/" + tool);
            byte[] saved = Files.readAllBytes(binary.toPath());
            executable(binary, "exit 42\n");
            assertNotEquals(0, run("prepare", "0"));
            assertTrue(output, output.contains("Cannot run " + tool));
            assertNotPrepared();
            assertNotEquals(0, run("check", "0"));
            assertTrue(output, output.contains("Cannot run " + tool));
            Files.write(binary.toPath(), saved);
        }
    }
    @Test public void checkRejectsMissingDebugToolsWithoutInstalling() throws Exception {
        successfulNativeProbes();
        for (String tool : Arrays.asList("gdb", "bash", "mkfifo")) {
            File binary = new File(prefix, "bin/" + tool);
            byte[] saved = Files.readAllBytes(binary.toPath());
            assertTrue(binary.delete());
            assertNotEquals(0, run("check", "0"));
            assertTrue(output, output.contains("Missing " + tool));
            assertFalse(output, output.contains("apt-unexpected"));
            Files.write(binary.toPath(), saved);
            assertTrue(binary.setExecutable(true));
        }
    }
    @Test public void prepareReplacesAutomaticJdkMissingJavac() throws Exception {
        assertTrue(new File(jdk, "bin/javac").delete());
        installJdkAt("lib/jvm/java-17-openjdk");
        assertEquals(0, run("prepare", "0"));
        assertMaintenance("openjdk-17");
        assertTrue(output, output.contains("Existing compatible SDK reused"));
    }
    @Test public void prepareReplacesAutomaticJdkMissingJdiAndSkipsIncompleteCandidate() throws Exception {
        executable(new File(jdk, "bin/java"),
            "if test \"${1:-}\" = --add-modules; then echo 'module jdk.jdi not found' >&2; exit 1; fi\n" +
            "echo 'openjdk version \"17.0.12\"' >&2\n");
        // An executable java in the first candidate must not prevent trying a full JDK later.
        executable(new File(prefix, "lib/jvm/java-17-openjdk/bin/java"), "echo 'openjdk version \"17.0.12\"' >&2\n");
        installJdkAt("lib/jvm/java-21-openjdk");
        assertEquals(0, run("prepare", "0"));
        assertTrue(Files.readAllLines(calls.toPath()).contains("openjdk-17"));
        assertTrue(output, output.contains("Existing compatible SDK reused"));
    }
    @Test public void prepareCanResolveInstalledJdkThroughJavaSymlink() throws Exception {
        assertTrue(new File(jdk, "bin/javac").delete());
        installJdkAt("unusual-jdk");
        Files.createSymbolicLink(new File(prefix, "bin/java").toPath(),
            new File(prefix, "unusual-jdk/bin/java").toPath());
        assertEquals(0, run("prepare", "0"));
        assertTrue(output, output.contains("Existing compatible SDK reused"));
    }
    @Test public void prepareRejectsIncompleteJdkAfterSuccessfulInstallation() throws Exception {
        assertTrue(new File(jdk, "bin/javac").delete());
        executable(new File(prefix, "lib/jvm/java-17-openjdk/bin/java"), "echo 'openjdk version \"17.0.12\"' >&2\n");
        executable(new File(prefix, "bin/apt-get"), "exit 0\n");
        assertNotEquals(0, run("prepare", "0"));
        assertTrue(output, output.contains("No usable full JDK"));
        assertNotPrepared();
    }
    @Test public void incompleteCustomJdkIsRejectedWithoutInstallingOrSwitching() throws Exception {
        customJava = true;
        fullJdk(new File(prefix, "lib/jvm/java-17-openjdk"));
        assertTrue(new File(jdk, "bin/javac").delete());
        assertNotEquals(0, run("prepare", "0"));
        assertTrue(output, output.contains("selected custom JDK is incompatible or incomplete"));
        assertFalse(output, output.contains("apt-unexpected"));
        assertNotPrepared();
        fullJdk(jdk);
        executable(new File(jdk, "bin/java"),
            "if test \"${1:-}\" = --add-modules; then exit 1; fi\necho 'openjdk version \"17.0.12\"' >&2\n");
        assertNotEquals(0, run("prepare", "0"));
        assertTrue(output, output.contains("jdk.jdi"));
        assertFalse(output, output.contains("apt-unexpected"));
        assertNotPrepared();
    }
    @Test public void completeCustomJdkIsRetainedWithoutPackageDownloads() throws Exception {
        customJava = true;
        executable(new File(jdk, "bin/java"),
            "echo \"$*\" >> \"$IDE_CALLS\"\necho 'openjdk version \"21.0.3\"' >&2\n");
        assertEquals(0, run("prepare", "0"));
        assertTrue(Files.readAllLines(calls.toPath()).contains("--add-modules jdk.jdi -version"));
    }
    @Test public void checkRejectsMissingJavacOrJdiWithoutInstalling() throws Exception {
        successfulNativeProbes();
        assertTrue(new File(jdk, "bin/javac").delete());
        assertNotEquals(0, run("check", "0"));
        assertTrue(output, output.contains("Missing javac"));
        assertFalse(output, output.contains("apt-unexpected"));
        fullJdk(jdk);
        executable(new File(jdk, "bin/java"),
            "if test \"${1:-}\" = --add-modules; then exit 1; fi\necho 'openjdk version \"17.0.12\"' >&2\n");
        assertNotEquals(0, run("check", "0"));
        assertTrue(output, output.contains("Missing or unusable jdk.jdi"));
        assertFalse(output, output.contains("apt-unexpected"));
    }
    @Test public void checkRejectsUnusableJavac() throws Exception {
        successfulNativeProbes();
        executable(new File(jdk, "bin/javac"), "exit 42\n");
        assertNotEquals(0, run("check", "0"));
        assertTrue(output, output.contains("Cannot run javac"));
    }
    @Test public void ordinaryBuildAndGradleDoNotRequireDebugToolsOrJdi() throws Exception {
        for (String tool : Arrays.asList("gdb", "mkfifo")) assertTrue(new File(prefix, "bin/" + tool).delete());
        assertTrue(new File(jdk, "bin/javac").delete());
        executable(new File(jdk, "bin/java"),
            "if test \"${1:-}\" = --add-modules; then exit 42; fi\necho 'openjdk version \"17.0.12\"' >&2\n");
        for (String operation : Arrays.asList("build", "gradle", "gradle-batch")) {
            assertEquals(0, run(operation, "0"));
            assertTrue(Files.readAllLines(calls.toPath()).contains(":app:assembleDebug"));
        }
    }
    @Test public void checkCannotMaskJavaFailureWithSuccessfulAapt() throws Exception {
        // Native probes succeed, so Java is the only failure.
        successfulNativeProbes();
        assertEquals(0, run("check", "0"));
        executable(new File(jdk, "bin/java"), "echo 'openjdk version \"25.0.1\"' >&2\n");
        assertNotEquals(0, run("check", "0"));
    }
    @Test public void buildUsesProjectsWrapperAndNativeAaptWithSeparatedArguments() throws Exception {
        assertEquals(output, 0, run("build", "0"));
        List<String> args = Files.readAllLines(calls.toPath());
        assertTrue(args.contains("--no-daemon")); assertTrue(args.contains(":app:assembleDebug"));
        assertTrue(args.contains("-Pandroid.aapt2FromMavenOverride=" + prefix + "/bin/aapt2"));
        assertTrue(args.contains("-Dorg.gradle.java.home=" + jdk));
    }
    @Test public void selectedTaskIsOneArgumentAndNeverEvaluatedByShell() throws Exception {
        String target = ":module with spaces:report;$(touch SHOULD_NOT_EXIST)";
        assertEquals(0, runTarget("gradle", "0", target));
        List<String> args = Files.readAllLines(calls.toPath());
        assertEquals(target, args.get(args.size() - 1));
        assertFalse(new File(project, "SHOULD_NOT_EXIST").exists());
    }
    @Test public void customDistributionRunsTheSameTaskWithExplicitOptions() throws Exception {
        File installation = temp.newFolder("custom Gradle with spaces");
        Files.move(new File(project, "gradlew").toPath(), new File(project, "old-wrapper").toPath());
        executable(new File(installation, "bin/gradle"), "printf '%s\\n' \"$@\" > \"$IDE_CALLS\"\n");
        assertEquals(0, runTargetWithInstallation("gradle", "0", installation, ":lib:test",
            "--stacktrace", "--offline", "--warning-mode", "all", "--build-cache"));
        List<String> args = Files.readAllLines(calls.toPath());
        assertEquals(Arrays.asList("--stacktrace", "--offline", "--warning-mode", "all", "--build-cache", ":lib:test"),
            args.subList(args.size() - 6, args.size()));
    }
    @Test public void ordinaryJavaTaskDoesNotRequireAndroidTools() throws Exception {
        assertTrue(new File(prefix, "bin/aapt2").delete());
        assertTrue(new File(sdk, "platforms/android-34/android.jar").delete());
        assertEquals(0, runTarget("gradle", "0", ":library:classes"));
    }
    @Test public void missingOrOptionArgumentsAreRejectedBeforeWrapperExecution() throws Exception {
        for (String[] args : new String[][] {{}, {"--init-script=evil"}, {":one", ":two"},
                {":one", "--warning-mode", "fail"}, {":one", "--init-script=evil"}}) {
            assertEquals(2, runTarget("gradle", "0", args));
            assertEquals(0, calls.length());
        }
    }
    @Test public void gradleFailureIsNotConvertedToSuccess() throws Exception { assertEquals(23, run("build", "23")); }
    @Test public void batchRunsMultipleExactTargetsWithSupportedOptions() throws Exception {
        String unusual = ":module with spaces:report;$(touch SHOULD_NOT_EXIST)";
        assertEquals(0, runTarget("gradle-batch", "0", ":app:build", unusual, "--offline", "--warning-mode", "all"));
        List<String> args = Files.readAllLines(calls.toPath());
        assertEquals(Arrays.asList("--offline", "--warning-mode", "all", ":app:build", unusual), args.subList(args.size() - 5, args.size()));
        assertFalse(new File(project, "SHOULD_NOT_EXIST").exists());
    }
    @Test public void batchRefusesMissingTargetsOrAdditionalOptions() throws Exception {
        for (String[] args : new String[][] {{}, {"--offline"}, {":app:build", "--init-script=evil"}, {":app:build", "--offline", ":other:build"}}) {
            assertEquals(2, runTarget("gradle-batch", "0", args));
            assertEquals(0, calls.length());
        }
    }
    @Test public void batchFailureIsNotConvertedToSuccess() throws Exception {
        assertEquals(23, runTarget("gradle-batch", "23", ":app:build", ":lib:build"));
    }
    @Test public void incompatibleJdkStopsBeforeRunningProject() throws Exception {
        executable(new File(jdk, "bin/java"), "echo 'openjdk version \"25.0.1\"' >&2\n");
        assertNotEquals(0, run("build", "0")); assertEquals(0, calls.length()); assertTrue(output.contains("JDK 17–21"));
    }
    @Test public void missingWrapperOrAaptBlocksBuild() throws Exception {
        assertTrue(new File(project, "gradlew").delete()); assertNotEquals(0, run("build", "0"));
        assertTrue(output.contains("no Gradle Wrapper")); assertEquals(0, calls.length());
        assertTrue(new File(prefix, "bin/aapt2").delete()); assertNotEquals(0, run("build", "0"));
        assertTrue(output.contains("native aapt2"));
    }
}
