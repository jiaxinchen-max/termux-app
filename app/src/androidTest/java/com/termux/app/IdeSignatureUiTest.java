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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 29)
public class IdeSignatureUiTest {
    @Test(timeout = 1200000) public void overloadDialogsUseOtherDraftsAndCancelNativeRequestOnRecreation() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeJobStore jobs = new IdeJobStore(context); Properties previousTask = jobs.read(); assertFalse(IdeJobStore.active(previousTask));
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        SharedPreferences preferences = context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        Map<String, ?> previous = preferences.getAll();
        IdeEditorSettings settings = IdeEditorSettings.load(context); settings.automaticJavaCompletion = false;
        settings.automaticJavaDiagnostics = false; settings.automaticXmlCompletion = false; settings.automaticJavaSignature = false; settings.save(context);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        String reuse = InstrumentationRegistry.getArguments().getString("ideSignatureFixture");
        boolean keep = "true".equals(InstrumentationRegistry.getArguments().getString("ideSignatureKeep"));
        File project;
        if (reuse != null) { assertTrue(reuse.startsWith("ui-signature-") || reuse.startsWith("ui-auto-completion-")); project = workspace.project(reuse); }
        else try (InputStream wrapper = context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
                  InputStream license = context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "ui-signature-" + UUID.randomUUID(), "test.ide.signature", wrapper, license);
        }
        File code = new File(project, "app/code/Demo.java"), helper = new File(project, "app/code/Helper.java");
        File properties = new File(project, "gradle.properties"); String originalProperties = read(properties);
        String disk = "class Demo {}\n", helperDisk = "class Helper {int pick(int a){return a;}}\n";
        String helperDraft = "class Helper {Helper(){} Helper(int n){} private Helper(String s){} int pick(int a){return a;} "
            + "String pick(String s){return s;} void flags(int n,String... values){} void pair(int n,String value){}}\n";
        File language = new File(context.getFilesDir(), "ide-language-tasks"); Set<String> baseline = ids(language);
        Set<String> observed = Collections.synchronizedSet(new HashSet<>()), jobIds = new HashSet<>();
        AtomicInteger peak = new AtomicInteger(); AtomicBoolean watching = new AtomicBoolean(true);
        Thread observer = new Thread(() -> {
            while (watching.get()) { Set<String> current = ids(language); current.removeAll(baseline);
                observed.addAll(current); peak.accumulateAndGet(current.size(), Math::max); SystemClock.sleep(20); }
        }, "signature-native-observer"); observer.start();
        JSONObject metrics = new JSONObject();
        try {
            workspace.write(code, disk); workspace.write(helper, helperDisk);
            if (reuse == null || "true".equals(InstrumentationRegistry.getArguments().getString("ideSignatureSync"))) {
                if (reuse == null) {
                    File script = new File(project, "app/build.gradle"); workspace.write(script, read(script) + "\nandroid.sourceSets.main.java.srcDir 'code'\n");
                }
                // Fixture-only JVM configuration: real Gradle sync, without C2 cold-start compilation.
                if (!read(properties).contains("-XX:TieredStopAtLevel=1"))
                    workspace.write(properties, read(properties) + "\norg.gradle.jvmargs=-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8\n");
                originalProperties = read(properties);
                metrics.put("fixture_gradle_c1", true);
                String before = jobs.read().getProperty("id"); long start = SystemClock.uptimeMillis();
                phase("sync " + project.getName());
                IdeBuildService.start(context, "sync", project.getName());
                while (SystemClock.uptimeMillis() - start < 600000) {
                    Properties task = jobs.read();
                    if (task.getProperty("id") != null && !task.getProperty("id").equals(before) && !IdeJobStore.active(task)) {
                        jobIds.add(task.getProperty("id")); assertEquals(jobs.log(task), "succeeded", task.getProperty("state")); break;
                    }
                    SystemClock.sleep(200);
                }
                assertFalse("Real native sync did not finish", jobIds.isEmpty()); metrics.put("sync_ms", SystemClock.uptimeMillis() - start);
            }
            JSONObject model = new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project, new IdeToolchain(context).identity());
            assertTrue(new IdeModuleContexts(model).forFile(code).sources.contains(code.getParentFile().getCanonicalFile()));
            metrics.put("synced_at", model.getLong("syncedAt"));
            phase("real model ready " + project.getName());
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                openProject(scenario, project);
                for (String name : new String[]{"app", "code"}) await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), name, false));
                open(scenario, helper, helperDisk); edit(scenario, helperDraft, helperDraft.length());
                open(scenario, code, disk);
                String method = doc("int n=h.pick(1¦);"); prepare(scenario, method);
                long start = SystemClock.uptimeMillis(); menu(scenario, context, R.string.ide_java_signature);
                String methodLabel = context.getString(R.string.ide_java_resolved_signature, "pick(int a)int") + "\n" + context.getString(R.string.ide_java_parameter, 1);
                dialog(scenario, context, methodLabel, "pick(java.lang.String s)java.lang.String\n" + context.getString(R.string.ide_java_parameter, 1));
                metrics.put("first_signature_ms", SystemClock.uptimeMillis() - start); dismiss();
                assertEquals(helperDisk, read(helper));
                prepare(scenario, doc("Helper item=new Helper(1¦);")); menu(scenario, context, R.string.ide_java_signature);
                dialog(scenario, context, context.getString(R.string.ide_java_resolved_signature, "Helper(int n)") + "\n" + context.getString(R.string.ide_java_parameter, 1), "Helper()");
                onView(withText(containsString("Helper(java.lang.String"))).inRoot(isDialog()).check(doesNotExist()); dismiss();
                prepare(scenario, doc("h.flags(1,\"x\",¦ \"y\");")); menu(scenario, context, R.string.ide_java_signature);
                dialog(scenario, context, context.getString(R.string.ide_java_resolved_signature, "flags(int n,java.lang.String... values)void") + "\n" + context.getString(R.string.ide_java_parameter, 2)); dismiss();
                String pair = doc("h.pair(h.pick(1), /* comma, */ ¦\"value\");"); prepare(scenario, pair);
                menu(scenario, context, R.string.ide_java_signature);
                dialog(scenario, context, context.getString(R.string.ide_java_resolved_signature, "pair(int n,java.lang.String value)void") + "\n" + context.getString(R.string.ide_java_parameter, 2)); dismiss();
                String empty = doc("Helper item=new Helper(¦);"); prepare(scenario, empty);
                menu(scenario, context, R.string.ide_java_signature);
                dialog(scenario, context, context.getString(R.string.ide_java_resolved_signature, "Helper()"), "Helper(int)\n" + context.getString(R.string.ide_java_parameter, 1)); dismiss();
                scenario.recreate(); await(scenario, IdeSignatureUiTest::ready);
                assertTextAndCursor(scenario, empty); menu(scenario, context, R.string.ide_undo);
                await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(pair.replace("¦", "")));
                // Sora restores the edit cursor on redo; the fixture's later cursor move is not an edit.
                menu(scenario, context, R.string.ide_redo);
                await(scenario, a -> ready(a) && editor(a.findViewById(android.R.id.content)).getText().toString().equals(empty.replace("¦", "")));
                prepare(scenario, method); menu(scenario, context, R.string.ide_java_signature);
                Group running = awaitGroup(language, baseline); scenario.recreate();
                long deadline = SystemClock.uptimeMillis() + 20000;
                while (SystemClock.uptimeMillis() < deadline && running.alive()) SystemClock.sleep(50);
                assertFalse("Recreated Activity left a native process group", running.alive());
                await(scenario, a -> ready(a) && a.hasWindowFocus()); assertTextAndCursor(scenario, method);
                automatic(scenario, context, language, baseline, observed, metrics);
                assertEquals(disk, read(code)); assertEquals(helperDisk, read(helper));
            }
            long deadline = SystemClock.uptimeMillis() + 20000;
            while (SystemClock.uptimeMillis() < deadline && !ids(language).equals(baseline)) SystemClock.sleep(100);
            assertEquals(baseline, ids(language)); assertTrue("Parallel requests", peak.get() <= 1);
            metrics.put("project", project.getName()); metrics.put("real_model_reused", reuse != null);
            metrics.put("maximum_new_task_directories", peak.get()); metrics.put("native_requests_observed", observed.size());
            metrics.put("other_unsaved_draft_overload", true); metrics.put("constructors_varargs_and_nested_parameter", true);
            metrics.put("drafts_not_saved_and_undo_preserved", true); metrics.put("native_group_cancelled_on_recreation", true);
            try (OutputStream output = new FileOutputStream(new File(context.getCacheDir(), "ide-signature-metrics.json"))) {
                output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));
            }
        } finally {
            watching.set(false); observer.join(2000); restore(preferences, previous); IdePreference.setEnabled(context, enabled);
            Properties current = jobs.read();
            if (project.getName().equals(current.getProperty("project")) && IdeJobStore.active(current)) {
                IdeBuildService.start(context, "cancel", null); long end = SystemClock.uptimeMillis() + 20000;
                while (IdeJobStore.active(jobs.read()) && SystemClock.uptimeMillis() < end) SystemClock.sleep(100);
            }
            current = jobs.read();
            if (project.getName().equals(current.getProperty("project")) && !IdeJobStore.active(current)) { jobIds.add(current.getProperty("id")); jobs.write(previousTask); }
            for (String id : jobIds) delete(jobs.directory(id));
            if (keep) workspace.write(properties, originalProperties);
            else if (!IdeJobStore.active(jobs.read())) {
                StringBuilder key = new StringBuilder(); for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8))) key.append(String.format(Locale.ROOT, "%02x", b & 255));
                for (String suffix : new String[]{".json", ".json.bak", ".json.new"}) new File(context.getFilesDir(), "ide-project-models/" + key + suffix).delete();
                workspace.deleteProject(project);
            }
        }
    }
    private static void automatic(ActivityScenario<IdeActivity> scenario, Context context, File language,
                                  Set<String> baseline, Set<String> observed, JSONObject metrics) throws Exception {
        phase("enable automatic signature");
        menu(scenario, context, R.string.ide_editor_settings);
        onView(withText(R.string.ide_java_signature_enable)).inRoot(isDialog()).perform(scrollTo()).check(matches(isNotChecked())).perform(click());
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
        assertTrue(IdeEditorSettings.load(context).automaticJavaSignature);
        prepare(scenario, doc("Object result=h.pick¦;"));
        long started = SystemClock.uptimeMillis(); commit(scenario, "(");
        String paired = doc("Object result=h.pick(¦);"); assertTextAndCursor(scenario, paired);
        signature(scenario, "pick(int a)int", "pick(java.lang.String s)java.lang.String", context.getString(R.string.ide_java_parameter, 1));
        metrics.put("first_automatic_signature_ms", SystemClock.uptimeMillis() - started);
        commit(scenario, "1");
        signature(scenario, context.getString(R.string.ide_java_resolved_signature, "pick(int a)int"));
        assertHighlighted(scenario, "int");
        scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));int at=e.getSelectionStart();e.getText().delete(at-1,at);});
        signature(scenario, "pick(int a)int", "pick(java.lang.String s)java.lang.String");
        assertTextAndCursor(scenario, paired);
        phase("automatic comma and nested arguments");
        prepare(scenario, doc("h.flags(1¦);")); commit(scenario, ",");
        signature(scenario, "flags(int n,java.lang.String... values)void", context.getString(R.string.ide_java_parameter, 2));
        assertHighlighted(scenario, "java.lang.String... values");
        prepare(scenario, doc("h.flags(1,\"x¦\");")); commit(scenario, ",");
        signature(scenario, "flags(int n,java.lang.String... values)void", context.getString(R.string.ide_java_parameter, 2));
        String beforeComma = doc("h.pair(h.pick(1)¦ \"value\");"); prepare(scenario, beforeComma); commit(scenario, ",");
        signature(scenario, "pair(int n,java.lang.String value)void", context.getString(R.string.ide_java_parameter, 2));
        assertHighlighted(scenario, "java.lang.String value");
        String afterComma = beforeComma.replace("¦", ",");
        scenario.recreate(); await(scenario, a->ready(a)&&!editor(a.findViewById(android.R.id.content)).isSignatureShowing());
        menu(scenario, context, R.string.ide_undo);
        await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(beforeComma.replace("¦","")));
        menu(scenario, context, R.string.ide_redo);
        await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(afterComma));
        phase("automatic native cancellation");
        prepare(scenario, doc("int n=h.pick¦;")); commit(scenario, "(");
        Group running = awaitGroup(language,baseline); scenario.recreate();
        long end=SystemClock.uptimeMillis()+20000;while(running.alive()&&SystemClock.uptimeMillis()<end)SystemClock.sleep(50);
        assertFalse("Automatic signature native group survived recreation",running.alive());
        await(scenario,a->ready(a)&&a.hasWindowFocus());
        scenario.onActivity(a->assertFalse(editor(a.findViewById(android.R.id.content)).isSignatureShowing()));
        prepare(scenario, doc("int n=1; /* ¦ */")); commit(scenario, "(");
        awaitGroup(language,baseline);
        long emptyEnd=SystemClock.uptimeMillis()+120000;
        AtomicBoolean requested=new AtomicBoolean(true);
        while(SystemClock.uptimeMillis()<emptyEnd) {
            scenario.onActivity(a->{try{java.lang.reflect.Field f=IdeActivity.class.getDeclaredField("automaticSignatureRequested");f.setAccessible(true);requested.set(f.getBoolean(a));}catch(Exception error){throw new AssertionError(error);}});
            if(!requested.get()&&ids(language).equals(baseline))break;SystemClock.sleep(100);
        }
        assertFalse("Empty native result did not end the automatic session",requested.get());
        assertEquals("Empty signature query did not finish",baseline,ids(language));
        scenario.onActivity(a->assertFalse(editor(a.findViewById(android.R.id.content)).isSignatureShowing()));
        menu(scenario,context,R.string.ide_editor_settings);
        onView(withText(R.string.ide_java_signature_enable)).inRoot(isDialog()).perform(scrollTo()).check(matches(isChecked())).perform(click());
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
        assertFalse(IdeEditorSettings.load(context).automaticJavaSignature);
        int requestsBeforeDisabled=observed.size();
        prepare(scenario,doc("h.flags(1¦);"));commit(scenario,",");SystemClock.sleep(3500);
        assertEquals("Disabled hints started a native request",baseline,ids(language));
        assertEquals("Disabled hints launched a short-lived request",requestsBeforeDisabled,observed.size());
        scenario.onActivity(a->assertFalse(editor(a.findViewById(android.R.id.content)).isSignatureShowing()));
        metrics.put("automatic_paired_call_other_draft_overloads",true).put("automatic_parameter_highlight_and_delete",true)
            .put("automatic_varargs_literal_comma_and_nested_arguments",true).put("automatic_undo_retained_on_recreation",true)
            .put("automatic_native_group_cancelled_on_recreation",true).put("automatic_empty_and_disabled_no_popup",true)
            .put("automatic_preference_confirmed_in_ui",true);
    }
    private static void commit(ActivityScenario<IdeActivity> scenario,String text) {
        scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.requestFocus();e.commitText(text,false);});
    }
    private static void signature(ActivityScenario<IdeActivity> scenario,String... required) {
        long end=SystemClock.uptimeMillis()+120000;
        while(SystemClock.uptimeMillis()<end) {
            AtomicBoolean shown=new AtomicBoolean();
            scenario.onActivity(a->{
                if(!editor(a.findViewById(android.R.id.content)).isSignatureShowing())return;
                for(View view:android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                    TextView text=view.findViewById(R.id.ide_signature_text);if(text==null||!text.isShown())continue;
                    boolean all=true;for(String value:required)all&=text.getText().toString().contains(value);if(all)shown.set(true);
                }
            });
            if(shown.get())return;SystemClock.sleep(100);
        }
        AtomicReference<String> error=new AtomicReference<>("");
        scenario.onActivity(a->{TextView status=a.findViewById(R.id.ide_java_signature_status);error.set(status==null?"":status.getText().toString());
            try{java.lang.reflect.Field f=IdeActivity.class.getDeclaredField("automaticSignatureError");f.setAccessible(true);Object failure=f.get(a);if(failure instanceof Throwable)error.set(error.get()+"\n"+android.util.Log.getStackTraceString((Throwable)failure));}catch(Exception ignored){}});
        fail("Automatic signatures missing "+Arrays.toString(required)+": "+error.get());
    }
    private static void assertHighlighted(ActivityScenario<IdeActivity> scenario,String expected) {
        AtomicBoolean found=new AtomicBoolean();scenario.onActivity(a->{
            for(View view:android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                TextView text=view.findViewById(R.id.ide_signature_text);if(text==null||!(text.getText() instanceof android.text.Spanned))continue;
                android.text.Spanned styled=(android.text.Spanned)text.getText();
                for(android.text.style.StyleSpan span:styled.getSpans(0,styled.length(),android.text.style.StyleSpan.class))
                    if(expected.contentEquals(styled.subSequence(styled.getSpanStart(span),styled.getSpanEnd(span))))found.set(true);
            }
        });assertTrue("Active parameter not highlighted: "+expected,found.get());
    }
    private static void phase(String text) {
        android.os.Bundle status=new android.os.Bundle();status.putString("stream","\nSIGNATURE_PHASE "+text+"\n");
        InstrumentationRegistry.getInstrumentation().sendStatus(2,status);
    }
    private static String doc(String statement) { return "// 😀\nclass Demo { void run(){Helper h=new Helper(); " + statement + "} }\n"; }
    private static void prepare(ActivityScenario<IdeActivity> scenario, String marked) { edit(scenario, marked.replace("¦", ""), marked.indexOf('¦')); }
    private static void edit(ActivityScenario<IdeActivity> scenario, String text, int cursor) {
        await(scenario, IdeSignatureUiTest::ready); scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.getText().replace(0, e.length(), text); e.setSelection(cursor); });
    }
    private static void assertTextAndCursor(ActivityScenario<IdeActivity> scenario, String marked) {
        await(scenario, a -> ready(a) && editor(a.findViewById(android.R.id.content)).getText().toString().equals(marked.replace("¦", "")));
        scenario.onActivity(a -> assertEquals(marked.indexOf('¦'), editor(a.findViewById(android.R.id.content)).getCursor().getLeft()));
    }
    private static void dialog(ActivityScenario<IdeActivity> scenario, Context context, String... rows) {
        // Espresso waits for UI work, but native requests are intentionally not idling resources.
        long end = SystemClock.uptimeMillis() + 180000;
        while (SystemClock.uptimeMillis() < end) {
            AtomicBoolean shown = new AtomicBoolean();
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
                for (View decor : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                    java.util.ArrayList<View> found = new java.util.ArrayList<>(); decor.findViewsWithText(found, rows[0], View.FIND_VIEWS_WITH_TEXT);
                    if (!found.isEmpty()) shown.set(true);
                }
            });
            if (shown.get()) { for (String row : rows) onView(withText(row)).inRoot(isDialog()).check(matches(isDisplayed())); return; }
            SystemClock.sleep(100);
        }
        fail("Signature dialog did not show " + Arrays.toString(rows));
    }
    private static void dismiss() { onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click()); }
    private static Set<String> ids(File directory) { Set<String> result = new HashSet<>(); for (File file : Optional.ofNullable(directory.listFiles()).orElse(new File[0])) if (file.isDirectory()) result.add(file.getName()); return result; }
    private static final class Group {
        final int pid; Group(int pid) { this.pid = pid; }
        boolean alive() { try { android.system.Os.kill(-pid, 0); return true; } catch (android.system.ErrnoException error) { return error.errno != android.system.OsConstants.ESRCH; } }
    }
    private static Group awaitGroup(File root, Set<String> baseline) throws Exception {
        long end = SystemClock.uptimeMillis() + 90000;
        while (SystemClock.uptimeMillis() < end) {
            for (String id : ids(root)) if (!baseline.contains(id)) {
                File pid = new File(root, id + "/pid"); if (pid.isFile()) {
                    try { Group group = new Group(Integer.parseInt(read(pid).trim())); if (group.alive()) return group; } catch (NumberFormatException ignored) { }
                }
            }
            SystemClock.sleep(20);
        }
        throw new AssertionError("No native signature process group");
    }
    private static String read(File file) throws IOException { return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8); }
    private static void delete(File file) { if (file.isDirectory()) for (File child : Optional.ofNullable(file.listFiles()).orElse(new File[0])) delete(child); file.delete(); }
    private static void restore(SharedPreferences preferences, Map<String, ?> values) {
        SharedPreferences.Editor edit = preferences.edit().clear();
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            Object v = entry.getValue(); String k = entry.getKey();
            if (v instanceof Boolean) edit.putBoolean(k, (Boolean)v);
            else if (v instanceof Integer) edit.putInt(k, (Integer)v);
            else if (v instanceof Long) edit.putLong(k, (Long)v);
            else if (v instanceof Float) edit.putFloat(k, (Float)v);
            else if (v instanceof String) edit.putString(k, (String)v);
            else if (v instanceof Set) edit.putStringSet(k, new HashSet<>((Set<String>)v));
        }
        assertTrue(edit.commit());
    }
    private static boolean ready(IdeActivity a) {
        IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); return e != null && e.isEditable();
    }
    private static void openProject(ActivityScenario<IdeActivity> scenario, File project) {
        await(scenario, a -> {
            java.util.ArrayList<View> loading = new java.util.ArrayList<>();
            a.findViewById(android.R.id.content).findViewsWithText(loading, a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
            return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project), false);
        });
        onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
    }
    private static void open(ActivityScenario<IdeActivity> scenario, File file, String text) {
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), file.getName(), false));
        await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
            && editor(a.findViewById(android.R.id.content)).getText().toString().equals(text));
    }
    private static void menu(ActivityScenario<IdeActivity> scenario, Context context, int action) {
        closeSoftKeyboard();
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_editor_actions), false));
        choosePopup(context.getString(action));
    }
    private static void choosePopup(String title) {
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object value) { return value instanceof MenuItem && title.contentEquals(((MenuItem)value).getTitle()); }
            @Override public void describeTo(Description description) { description.appendText(title); }
        }).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction() {
            @Override public org.hamcrest.Matcher<View> getConstraints() { return isAssignableFrom(View.class); }
            @Override public String getDescription() { return "center the menu row before the normal visibility-checked click"; }
            @Override public void perform(androidx.test.espresso.UiController controller, View view) {
                android.view.ViewParent parent = view.getParent();
                while (parent instanceof View && !(parent instanceof ListView)) parent = parent.getParent();
                assertTrue("Menu row must belong to a ListView", parent instanceof ListView);
                ListView list = (ListView)parent;
                list.setSelectionFromTop(list.getPositionForView(view), Math.max(0, (list.getHeight() - view.getHeight()) / 2));
                controller.loopMainThreadForAtLeast(250);
            }
        }, click());
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(a -> result.set(condition.matches(a)));
            if (result.get()) return; SystemClock.sleep(100);
        }
        fail("Close files UI did not reach expected state");
    }
    private static boolean clickLabel(View view, String label, boolean held) {
        if (view.isShown() && view instanceof TextView && (label.contentEquals(((TextView)view).getText())
            || view.getContentDescription() != null && label.contentEquals(view.getContentDescription()))) {
            if (held) { if (view.isLongClickable()) return view.performLongClick(); }
            else {
                View target = view;
                while (!target.isClickable() && target.getParent() instanceof View) target = (View)target.getParent();
                return target.performClick();
            }
        }
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++)
            if (clickLabel(((ViewGroup)view).getChildAt(i), label, held)) return true;
        return false;
    }
    private static IdeCodeEditor editor(View view) {
        if (view instanceof IdeCodeEditor) return (IdeCodeEditor)view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            IdeCodeEditor found = editor(((ViewGroup)view).getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
}
