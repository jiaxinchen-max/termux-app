package com.termux.ui.diagnostics;

import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, shadows = DiagnosticOs.class)
public class DiagnosticBundleTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    @org.junit.Before public void filesystem() { DiagnosticOs.configure(); }
    private File files, cache;
    private void init() throws Exception { files = tmp.newFolder("files"); cache = tmp.newFolder("cache"); }
    private File write(String relative, String text) throws Exception {
        File file = new File(files, relative); file.getParentFile().mkdirs();
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8)); return file;
    }
    private DiagnosticBundle.Result bundle() throws Exception {
        return new DiagnosticBundle(files, cache, new JSONObject().put("model", "test-device"), () -> "app-logcat\n").create();
    }
    static Map<String, String> unzip(File file) throws Exception {
        Map<String, String> values = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new FileInputStream(file))) {
            ZipEntry entry; byte[] buffer = new byte[8192]; int n;
            while ((entry = zip.getNextEntry()) != null) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                while ((n = zip.read(buffer)) != -1) bytes.write(buffer, 0, n);
                values.put(entry.getName(), bytes.toString("UTF-8"));
            }
        }
        return values;
    }
    @Test public void exportThresholdFiltersLogsButKeepsTaskStateAndManifest() throws Exception {
        init();
        write("front/launches/logs/levels.log", "[DEBUG] low-detail\n[INFO] low-info\n[WARN] warning-entry\n[ERROR] render-failed\n  at renderer()\n");
        write("front/launches/tasks/one.properties", "taskId=one\nstate=RUNNING\n");
        DiagnosticBundle.Result result = new DiagnosticBundle(files, cache, new JSONObject(),
            () -> "12-28 12:34:56.001  123  456 D Game: hidden-logcat\n12-28 12:34:56.002  123  456 E Game: visible-logcat\n", DiagnosticLevel.ERROR).create();
        Map<String,String> zip = unzip(result.file);
        String all = zip.toString();
        assertFalse(all.contains("low-detail")); assertFalse(all.contains("low-info")); assertFalse(all.contains("warning-entry"));
        assertFalse(all.contains("hidden-logcat")); assertTrue(all.contains("visible-logcat"));
        assertTrue(all.contains("render-failed")); assertTrue(all.contains("at renderer()"));
        assertTrue(all.contains("taskId=one")); assertTrue(all.contains("state=RUNNING"));
        assertEquals("ERROR", new JSONObject(zip.get("manifest.json")).getString("logLevel"));
    }

    @Test public void exportsFailureChainAcrossAllModulesWithoutMutatingSource() throws Exception {
        init();
        write("front/launches/logs/launch-1.log", "hangover: failed to initialize Vulkan\n");
        write("front/launches/tasks/launch-1.properties", "taskId=launch-1\ngameId=game-1\nstate=FAILED\nerrorCode=hangover_failed\n");
        write("front/runtime/preparation/launch-1.log", "childTaskId=component-1\n");
        write("front/components/logs/component-1.log", "wine_uninstall_incomplete\n");
        File marker = write("front/runtime/wine-uninstall/rootfs_hangover_11.16.pending", "removing\n");
        marker.setLastModified(System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000);
        write("front/desktop/logs/desktop-1.log", "desktop launch failed\n");
        write("ide-jobs/current.properties", "id=ide-1\nstate=running\noperation=build\n");
        write("ide-jobs/ide-1/output.log", "qt6base dependency missing\n");
        write("home/crash_log_backup.md", "java exception\n");
        DiagnosticLog.event(files, "wine", "remove-game", "remove-1", "failed", "gameId=game-1", new IOException("private_asset_delete_failed"));
        int mode = android.system.Os.lstat(files.getPath()).st_mode;
        assertTrue("mode=" + mode + " dir=" + android.system.OsConstants.S_IFDIR + " mask=" + android.system.OsConstants.S_IFMT,
            android.system.OsConstants.S_ISDIR(mode));
        long before = marker.lastModified();
        Map<String, String> zip = unzip(bundle().file);
        String joined = zip.toString();
        for (String expected : new String[]{"hangover: failed", "launch-1", "component-1", "wine_uninstall_incomplete", "desktop launch failed", "qt6base", "state=running", "private_asset_delete_failed", "java exception"})
            assertTrue(expected + "\n" + zip.get("manifest.json"), joined.contains(expected));
        for (String category : new String[]{"wine/", "desktop/", "ide/", "settings/", "install/", "launch/", "tasks/", "state/", "app/"})
            assertTrue(category, zip.keySet().stream().anyMatch(name -> name.startsWith(category)));
        assertTrue(marker.exists()); assertEquals(before, marker.lastModified());
        assertFalse(new File(files, "front/runtime/setup/tasks").exists());
        assertTrue(zip.containsKey("manifest.json")); assertTrue(zip.containsKey("summary.txt"));
    }

    @Test public void configurationIsAllowlistedAndArmWineIsIdentified() throws Exception {
        init();
        write("front/profiles/game.properties", "id=game\nwinePackage=rootfs_hangover_11.16\nruntimeBackendType=rootfs-proot\ncontainerId=container-1\nenvironment.0.value=hidden-env-secret\npassword=private-password\n");
        write("front/components/tasks/component.properties", "taskId=component\nstate=FAILED\nurl=https://user:password@example.test/archive?token=secret-query\nerrorMessage=download failed\n");
        write("front/launches/logs/auth.log", "Authorization: Bearer abcdefgh\npassword=my-secret\nhttps://user:password@example.test/file?token=secret-query\n");
        String zip = unzip(bundle().file).toString();
        assertTrue(zip.contains("ARM64 (Hangover)")); assertTrue(zip.contains("container-1"));
        for (String secret : new String[]{"hidden-env-secret", "private-password", "secret-query", "my-secret", "abcdefgh", "user:password"}) assertFalse(secret, zip.contains(secret));
    }

    @Test public void giantLogIsTailedAndOtherModulesRemainPresent() throws Exception {
        init();
        char[] large = new char[3 * 1024 * 1024]; Arrays.fill(large, 'x');
        write("front/launches/logs/large.log", new String(large) + "\nLAST_FAILURE\n");
        write("front/desktop/logs/desktop.log", "desktop-still-collected\n");
        DiagnosticBundle.Result result = bundle(); Map<String, String> zip = unzip(result.file);
        assertTrue(result.partial); assertTrue(zip.toString().contains("LAST_FAILURE"));
        assertTrue(zip.toString().contains("desktop-still-collected"));
        assertTrue(zip.get("manifest.json").contains("\"tail\": true"));
        for (Map.Entry<String, String> entry : zip.entrySet()) if (!entry.getKey().equals("manifest.json"))
            assertTrue(entry.getKey(), entry.getValue().getBytes(StandardCharsets.UTF_8).length <= DiagnosticBundle.ENTRY_LIMIT);
    }

    @Test public void linksCannotExportExternalFilesOrEnterContainers() throws Exception {
        init();
        File outside = tmp.newFile("outside-secret"); Files.write(outside.toPath(), "OUTSIDE_SECRET".getBytes(StandardCharsets.UTF_8));
        File logs = new File(files, "front/launches/logs"); logs.mkdirs();
        Files.createSymbolicLink(new File(logs, "outside.log").toPath(), outside.toPath());
        write("front/wine/container/prefix/drive_c/passwords.txt", "DRIVE_C_SECRET");
        write("home/projects/project/source.java", "PROJECT_SOURCE_SECRET");
        Map<String, String> zip = unzip(bundle().file);
        assertFalse(zip.toString().contains("OUTSIDE_SECRET")); assertFalse(zip.toString().contains("DRIVE_C_SECRET"));
        assertFalse(zip.toString().contains("PROJECT_SOURCE_SECRET"));
        assertTrue(zip.get("manifest.json").contains("unsafe"));
    }

    @Test public void missingAndCorruptSourcesDoNotAbortOtherModules() throws Exception {
        init(); write("front/components/tasks/broken.properties", "errorMessage=\\uQQQQ");
        write("front/desktop/logs/a.log", "usable-desktop-output");
        Map<String, String> zip = unzip(bundle().file);
        assertTrue(zip.toString().contains("usable-desktop-output"));
        JSONObject manifest = new JSONObject(zip.get("manifest.json"));
        assertTrue(manifest.getBoolean("partial")); assertTrue(manifest.toString().contains("unavailable"));
        assertTrue(manifest.toString().contains("missing"));
    }

    @Test public void logcatFailureStillExportsBusinessLogs() throws Exception {
        init(); write("front/components/logs/install.log", "extraction failed\n");
        DiagnosticBundle.Result result = new DiagnosticBundle(files, cache, new JSONObject(), () -> { throw new IOException("restricted"); }).create();
        Map<String, String> zip = unzip(result.file);
        assertTrue(result.partial); assertTrue(zip.toString().contains("extraction failed"));
        assertTrue(zip.get("manifest.json").contains("restricted"));
    }

    @Test public void exportingDoesNotRecoverBackupTaskOrClearPendingMarkers() throws Exception {
        init(); File backup = write("front/components/tasks/task.properties.bak", "taskId=task\nstate=FAILED\n");
        write("front/runtime/wine-uninstall/rootfs_wine_10.0.pending", "removing\n");
        bundle(); assertTrue(backup.exists());
        assertFalse(new File(files, "front/components/tasks/task.properties").exists());
        assertTrue(new File(files, "front/runtime/wine-uninstall/rootfs_wine_10.0.pending").exists());
    }

    @Test public void snapshotsRejectTraversalAndDoNotGrowWithoutBound() throws Exception {
        init();
        try { DiagnosticBundle.snapshot(cache, "../anything.zip"); fail(); } catch (IOException expected) { }
        bundle(); bundle(); bundle();
        try { bundle(); fail(); } catch (IOException expected) { assertTrue(expected.getMessage().contains("finish_existing")); }
        assertEquals(3, DiagnosticBundle.exportDirectory(cache).list().length);
    }

    @Test public void cancelledCollectorLeavesNoArchive() throws Exception {
        init(); Thread.currentThread().interrupt();
        try { bundle(); fail(); } catch (InterruptedException expected) { }
        finally { Thread.interrupted(); }
        assertEquals(0, DiagnosticBundle.exportDirectory(cache).list().length);
    }

    @Test public void actualInstallationGateIsObservedAndMarkerRemainsUntouched() throws Exception {
        init(); File pending = write("front/runtime/wine-uninstall/rootfs_hangover_11.16.pending", "removing\n");
        try { com.termux.ui.service.RuntimeInstallationGate.requireRootfsSlot(files, "retry-1"); fail(); }
        catch (IOException error) { assertEquals("wine_uninstall_incomplete", error.getMessage()); }
        String zip = unzip(bundle().file).toString();
        assertTrue(zip.contains("wine_uninstall_incomplete")); assertTrue(zip.contains("pendingComponents="));
        assertTrue(zip.contains("rootfs_hangover_11.16")); assertTrue(pending.exists());
    }

    @Test public void specialFilesAreSkippedWithoutBlocking() throws Exception {
        init(); File directory = new File(files, "front/launches/logs"); directory.mkdirs();
        Process fifo = new ProcessBuilder("mkfifo", new File(directory, "pipe.log").getPath()).start();
        assertEquals(0, fifo.waitFor());
        write("front/launches/logs/real.log", "normal-output");
        String zip = unzip(bundle().file).toString();
        assertTrue(zip.contains("normal-output")); assertTrue(zip.contains("not a regular file"));
    }

    @Test public void moduleBudgetDoesNotExcludeLaterModules() throws Exception {
        init(); char[] data = new char[300 * 1024]; Arrays.fill(data, 'x'); String log = new String(data).replace('x', '\n');
        for (int i = 0; i < 30; i++) write("front/components/logs/task-" + i + ".log", log);
        write("front/desktop/logs/desktop.log", "later-module-still-present");
        DiagnosticBundle.Result result = bundle(); Map<String, String> zip = unzip(result.file);
        assertTrue(result.partial); assertTrue(zip.toString().contains("later-module-still-present"));
        assertTrue(zip.size() <= DiagnosticBundle.MAX_ENTRIES);
        long total = 0; for (String value : zip.values()) total += value.getBytes(StandardCharsets.UTF_8).length;
        assertTrue(total <= DiagnosticBundle.BYTE_LIMIT);
    }

    @Test public void manySmallStateFilesCannotExhaustOtherModuleEntrySlots() throws Exception {
        init();
        for (int i = 0; i < 280; i++)
            write("front/components/install/component-" + i + "/active.properties", "componentId=component-" + i + "\nversion=1\n");
        write("front/desktop/logs/desktop.log", "desktop-after-many-small-states");
        Map<String, String> zip = unzip(bundle().file);
        assertTrue(zip.toString().contains("desktop-after-many-small-states"));
        assertTrue(zip.containsKey("settings/current.txt"));
        assertTrue(zip.size() <= DiagnosticBundle.MAX_ENTRIES);
    }
    @Test public void crowdedSourcesKeepFailedTasksAndTheirEventsAndLogsAcrossModules() throws Exception {
        init();
        for (int i = 0; i < 90; i++) {
            write("front/runtime/setup/dependencies/parent-" + i + "/child-" + i, "");
            write("front/runtime/preparation/preparation-" + i + ".log", "preparation-only-" + i);
            for (String root : new String[]{"front/components", "front/runtime/setup", "front/runtime/prefix-setup", "front/launches"}) {
                File task = write(root + "/tasks/success-" + i + ".properties", "taskId=success-" + i + "\nstate=SUCCEEDED\n");
                task.setLastModified(System.currentTimeMillis());
                write(root + "/logs/success-" + i + ".log", "success output");
                write(root + "/events/success-" + i + ".jsonl", "success event");
            }
        }
        for (String root : new String[]{"front/components", "front/runtime/setup", "front/runtime/prefix-setup", "front/launches"}) {
            String failed = root.replace('/', '-') + "-failure";
            File task = write(root + "/tasks/" + failed + ".properties", "taskId=" + failed + "\nstate=FAILED\nerrorCode=important-failure\n");
            task.setLastModified(System.currentTimeMillis() - 100000);
            write(root + "/logs/" + failed + ".log", "linked-log-" + failed).setLastModified(task.lastModified());
            write(root + "/events/" + failed + ".jsonl", "linked-event-" + failed).setLastModified(task.lastModified());
        }
        Map<String, String> zip = unzip(bundle().file);
        for (String root : new String[]{"front/components", "front/runtime/setup", "front/runtime/prefix-setup", "front/launches"}) {
            String failed = root.replace('/', '-') + "-failure";
            assertTrue(failed + " task", zip.values().stream().anyMatch(v -> v.contains("taskId=" + failed)));
            assertTrue(failed + " log", zip.values().stream().anyMatch(v -> v.contains("linked-log-" + failed)));
            // Component event files are not a registered source: its console log is the event history.
            if (!root.equals("front/components"))
                assertTrue(failed + " event", zip.values().stream().anyMatch(v -> v.contains("linked-event-" + failed)));
        }
        assertTrue(zip.containsKey("tasks/dependencies.txt"));
        assertTrue(zip.get("tasks/dependencies.txt").contains("parentTaskId=parent-89 childTaskId=child-89"));
        assertFalse(zip.keySet().stream().anyMatch(k -> k.contains("dependencies/parent-")));
        assertTrue(zip.containsKey("app/logcat.txt")); assertTrue(zip.containsKey("settings/current.txt"));
        assertTrue(zip.size() <= DiagnosticBundle.MAX_ENTRIES);
    }

}
