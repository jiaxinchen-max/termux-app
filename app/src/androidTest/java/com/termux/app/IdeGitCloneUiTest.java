package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;

/** Real native Git and foreground service against a loopback dumb-HTTP repository. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class IdeGitCloneUiTest {
    private static final String CONTENT = "native 😀 clone\n";
    @Test(timeout = 240000) public void nativeCloneSurvivesRecreationThenPublishesAndOpensTheActualCommit() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        String name = "ui-git-" + UUID.randomUUID(); File target = workspace.project(name); IdeJobStore jobs = new IdeJobStore(context);
        try (Fixture fixture = new Fixture(context); ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            fixture.hold = true; String previous = jobs.read().getProperty("id");
            start(scenario, fixture.url(), name);
            assertTrue("Native Git must reach HTTP server", fixture.entered.await(60, TimeUnit.SECONDS));
            Properties running = awaitJob(jobs, previous, true); String id = running.getProperty("id");
            assertFalse(target.exists()); assertTrue(new File(workspace.root, running.getProperty("cloneStage")).isDirectory());
            scenario.recreate(); assertEquals(id, jobs.read().getProperty("id")); assertFalse(target.exists());
            fixture.release.countDown(); Properties completed = awaitJob(jobs, previous, false);
            assertEquals(completed + "\n" + jobs.log(completed), "succeeded", completed.getProperty("state"));
            assertEquals(fixture.commit, fixture.git("-C", target.getPath(), "rev-parse", "HEAD").trim());
            assertEquals(CONTENT, read(new File(target, "Hello.txt"))); assertClean(workspace, jobs, completed);
            await(scenario, activity -> clickLabel(activity.findViewById(android.R.id.content), activity.getString(R.string.ide_git_open)));
            await(scenario, activity -> clickLabel(activity.findViewById(android.R.id.content), "Hello.txt"));
            await(scenario, activity -> {
                IdeCodeEditor editor = editor(activity.findViewById(android.R.id.content));
                return editor != null && editor.isEditable() && CONTENT.equals(editor.getText().toString());
            });
        } finally { cancel(jobs, context); IdePreference.setEnabled(context, enabled); if (target.exists()) workspace.deleteProject(target); }
    }
    @Test(timeout = 240000) public void failedAndCancelledCloneLeaveNoProjectOrPrivateProcessGroup() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects")); IdeJobStore jobs = new IdeJobStore(context);
        String failed = "ui-git-failed-" + UUID.randomUUID(), cancelled = "ui-git-cancel-" + UUID.randomUUID();
        try (Fixture fixture = new Fixture(context); ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            String previous = jobs.read().getProperty("id"); start(scenario, fixture.url().replace("repo.git", "missing.git"), failed);
            Properties failure = awaitJob(jobs, previous, false); assertEquals("failed", failure.getProperty("state"));
            assertFalse(workspace.project(failed).exists()); assertClean(workspace, jobs, failure);
            await(scenario, activity -> clickLabel(activity.findViewById(android.R.id.content), activity.getString(R.string.ide_files)));
            fixture.hold = true; previous = failure.getProperty("id"); start(scenario, fixture.url(), cancelled);
            assertTrue(fixture.entered.await(60, TimeUnit.SECONDS)); awaitJob(jobs, previous, true);
            await(scenario, activity -> clickLabel(activity.findViewById(android.R.id.content), activity.getString(android.R.string.cancel)));
            Properties stopped = awaitJob(jobs, previous, false); assertEquals(stopped + "\n" + jobs.log(stopped), "cancelled", stopped.getProperty("state"));
            assertEquals(context.getString(R.string.ide_state_cancelled), stopped.getProperty("message"));
            assertFalse(workspace.project(cancelled).exists()); assertClean(workspace, jobs, stopped);
        } finally {
            cancel(jobs, context); IdePreference.setEnabled(context, enabled);
            for (String name : Arrays.asList(failed, cancelled)) if (workspace.project(name).exists()) workspace.deleteProject(workspace.project(name));
        }
    }
    static void assertClean(IdeWorkspace workspace, IdeJobStore jobs, Properties state) throws Exception {
        assertFalse(state.toString(), state.containsKey("cloneCleanup"));
        assertFalse(new File(workspace.root, state.getProperty("cloneStage")).exists());
        File pidFile = new File(jobs.directory(state.getProperty("id")), "pid");
        if (!pidFile.isFile()) return;
        int group = Integer.parseInt(read(pidFile).trim());
        for (File process : Optional.ofNullable(new File("/proc").listFiles()).orElse(new File[0])) {
            if (!process.getName().matches("[0-9]+")) continue;
            try {
                String stat = read(new File(process, "stat")); String[] fields = stat.substring(stat.lastIndexOf(')') + 2).split(" +");
                assertNotEquals("Residual clone process " + process.getName(), group, Integer.parseInt(fields[2]));
            } catch (IOException | NumberFormatException ignored) { }
        }
    }
    static Properties awaitJob(IdeJobStore jobs, String previous, boolean active) throws Exception {
        long end = SystemClock.uptimeMillis() + 90000;
        while (SystemClock.uptimeMillis() < end) {
            Properties state = jobs.read();
            if (state.getProperty("id") != null && !state.getProperty("id").equals(previous)
                && (active ? IdeJobStore.active(state) && state.containsKey("cloneStage") : !IdeJobStore.active(state) && state.containsKey("finished"))) return state;
            SystemClock.sleep(100);
        }
        throw new AssertionError("Clone task did not reach expected state: " + jobs.read());
    }
    static void cancel(IdeJobStore jobs, Context context) throws Exception {
        if (!IdeJobStore.active(jobs.read())) return; IdeBuildService.start(context, "cancel", null);
        long end = SystemClock.uptimeMillis() + 15000;
        while (IdeJobStore.active(jobs.read()) && SystemClock.uptimeMillis() < end) SystemClock.sleep(100);
        assertFalse("Test clone did not stop", IdeJobStore.active(jobs.read()));
    }
    private static void start(ActivityScenario<IdeActivity> scenario, String url, String name) {
        await(scenario, activity -> clickLabel(activity.findViewById(android.R.id.content), activity.getString(R.string.ide_git_clone)));
        onView(withId(R.id.ide_git_remote)).inRoot(isDialog()).perform(replaceText(url));
        onView(withId(R.id.ide_git_project_name)).inRoot(isDialog()).perform(replaceText(name)); closeSoftKeyboard();
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        long end = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < end) {
            AtomicBoolean done = new AtomicBoolean(); scenario.onActivity(activity -> done.set(condition.matches(activity)));
            if (done.get()) return; SystemClock.sleep(100);
        }
        fail("Git UI did not reach expected state");
    }
    private static boolean clickLabel(View view, String label) {
        if (view.isShown() && view.isEnabled() && view instanceof TextView && (label.contentEquals(((TextView) view).getText())
            || view.getContentDescription() != null && label.contentEquals(view.getContentDescription()))) {
            View target = view; while (!target.isClickable() && target.getParent() instanceof View) target = (View) target.getParent();
            return target.isEnabled() && target.performClick();
        }
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) if (clickLabel(((ViewGroup) view).getChildAt(i), label)) return true;
        return false;
    }
    private static IdeCodeEditor editor(View view) {
        if (view instanceof IdeCodeEditor) return (IdeCodeEditor) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) { IdeCodeEditor result = editor(((ViewGroup) view).getChildAt(i)); if (result != null) return result; }
        return null;
    }
    private static String read(File file) throws IOException { return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8); }
    private static final class Fixture implements AutoCloseable {
        final Context context; final File root; final ServerSocket server; final String commit;
        final CountDownLatch entered = new CountDownLatch(1), release = new CountDownLatch(1);
        final Set<Socket> sockets = Collections.synchronizedSet(new HashSet<>());
        volatile boolean hold, closed;
        Fixture(Context context) throws Exception {
            this.context = context; root = new File(context.getCacheDir(), "ide-git-fixture-" + UUID.randomUUID()); assertTrue(root.mkdir());
            File work = new File(root, "work"), bare = new File(root, "repo.git");
            git("init", work.getPath()); Files.write(new File(work, "Hello.txt").toPath(), CONTENT.getBytes(StandardCharsets.UTF_8));
            git("-C", work.getPath(), "add", "Hello.txt"); git("-C", work.getPath(), "commit", "-m", "fixture");
            commit = git("-C", work.getPath(), "rev-parse", "HEAD").trim();
            git("clone", "--bare", "--no-hardlinks", work.getPath(), bare.getPath()); git("--git-dir=" + bare.getPath(), "update-server-info");
            server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
            Thread accept = new Thread(() -> {
                while (!closed) try {
                    Socket socket = server.accept(); sockets.add(socket); Thread client = new Thread(() -> serve(socket), "git-fixture-client"); client.setDaemon(true); client.start();
                } catch (IOException ignored) { if (!closed) throw new RuntimeException(ignored); }
            }, "git-fixture-http"); accept.setDaemon(true); accept.start();
        }
        String url() { return "http://127.0.0.1:" + server.getLocalPort() + "/repo.git"; }
        String git(String... arguments) throws Exception {
            IdeToolchain tools = new IdeToolchain(context);
            List<String> command = new ArrayList<>(Arrays.asList(new File(tools.prefix, "bin/git").getPath(), "-c", "core.hooksPath=/dev/null", "-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid"));
            command.addAll(Arrays.asList(arguments)); File log = new File(root, "command.log");
            ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log);
            builder.environment().clear(); builder.environment().putAll(tools.environment(context));
            builder.environment().put("GIT_CONFIG_GLOBAL", "/dev/null"); builder.environment().put("GIT_CONFIG_NOSYSTEM", "1");
            java.lang.Process process = builder.start(); process.getOutputStream().close();
            if (!process.waitFor(30, TimeUnit.SECONDS)) { process.destroy(); throw new AssertionError("Fixture Git timed out"); }
            assertEquals(read(log), 0, process.exitValue()); return read(log);
        }
        void serve(Socket socket) {
            try (Socket connection = socket) {
                connection.setSoTimeout(10000); BufferedReader input = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.US_ASCII));
                String first = input.readLine(); if (first == null) return;
                int size = first.length(); String header;
                while ((header = input.readLine()) != null && !header.isEmpty()) { size += header.length(); if (size > 16384) return; }
                String path = new URI(first.split(" ")[1]).getPath(); File file = new File(root, path.substring(1)).getCanonicalFile();
                boolean exists = file.getPath().startsWith(new File(root, "repo.git").getPath() + "/") && file.isFile();
                if (exists && hold) { entered.countDown(); release.await(); }
                byte[] body = exists ? Files.readAllBytes(file.toPath()) : new byte[0];
                String type = path.endsWith("info/refs") || path.endsWith("HEAD") ? "text/plain" : "application/octet-stream";
                OutputStream output = connection.getOutputStream();
                output.write(((exists ? "HTTP/1.1 200 OK" : "HTTP/1.1 404 Not Found") + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                output.write(body); output.flush();
            } catch (Exception ignored) { } finally { sockets.remove(socket); }
        }
        @Override public void close() throws Exception {
            closed = true; release.countDown(); server.close();
            synchronized (sockets) { for (Socket socket : sockets) socket.close(); }
            Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
                @Override public FileVisitResult visitFile(Path path, java.nio.file.attribute.BasicFileAttributes attrs) throws IOException { Files.delete(path); return FileVisitResult.CONTINUE; }
                @Override public FileVisitResult postVisitDirectory(Path path, IOException error) throws IOException { if (error != null) throw error; Files.delete(path); return FileVisitResult.CONTINUE; }
            });
        }
    }
}
