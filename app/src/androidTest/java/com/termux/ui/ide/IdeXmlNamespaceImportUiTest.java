package com.termux.ui.ide;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.view.inspector.WindowInspector;
import android.widget.ListView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.platform.IdePreference;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeXmlNamespaceImportUiTest {
    @Test(timeout = 150000)
    public void complexAttributeValueCompletionAppliesAndUndoesInTheEditor() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        File directory = new File(project, "app/src/main/res/anim");
        boolean created = directory.mkdir();
        assertTrue(directory.isDirectory());
        File file = File.createTempFile("ide_value_probe_", ".xml", directory);
        String ns = "<translate xmlns:a='http://schemas.android.com/apk/res/android' ";
        String disk = ns + "a:fromXDelta='0%' />";
        SharedPreferences prefs = app.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        SharedPreferences recent = app.getSharedPreferences("termux_ide_recent_projects", 0);
        Map<String, ?> previous = prefs.getAll(), previousRecent = recent.getAll();
        boolean enabled = IdePreference.isEnabled(app);
        IdeJobStore jobs = new IdeJobStore(app);
        Properties job = jobs.read();
        try {
            assertFalse(IdeJobStore.active(job));
            java.nio.file.Files.write(file.toPath(), disk.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            IdePreference.setEnabled(app, true);
            IdeEditorSettings settings = IdeEditorSettings.load(app);
            settings.automaticXmlCompletion = false;
            settings.treeSitter = false;
            settings.save(app);
            String[][] cases = {
                {"a:fromXDelta='12.5|'", "12.5%p"},
                {"a:fromXDelta='?android:attr/textColorPrim|Tail'", "?android:attr/textColorPrimary"}
            };
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
                openProject(scenario, project);
                IdeManifestSourcesUiTest.openPath(scenario, file, disk);
                for (String[] testCase : cases) {
                    String marked = ns + testCase[0] + " />";
                    String draft = marked.replace("|", "");
                    String candidate = testCase[1];
                    scenario.onActivity(activity -> {
                        IdeCodeEditor target = editor(activity.findViewById(android.R.id.content));
                        target.getText().replace(0, target.length(), draft);
                        target.setSelection(marked.indexOf('|'));
                    });
                    menu(scenario, app, R.string.ide_xml_complete);
                    await(scenario, a -> WindowInspector.getGlobalWindowViews().stream()
                        .anyMatch(view -> hasCandidate(view, candidate + "\n")));
                    if (candidate.endsWith("%p")) scenario.onActivity(a -> assertTrue(
                        WindowInspector.getGlobalWindowViews().stream().anyMatch(view -> hasCandidate(view, "12.5dp\n"))));
                    onData(new TypeSafeMatcher<Object>() {
                        public boolean matchesSafely(Object item) { return item.toString().startsWith(candidate + "\n"); }
                        public void describeTo(Description description) { description.appendText(candidate); }
                    }).inRoot(isDialog()).perform(click());
                    String expected = ns + "a:fromXDelta='" + candidate + "' />";
                    await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(expected));
                    menu(scenario, app, R.string.ide_undo);
                    await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
                }
            }
            assertEquals(disk, IdeManifestSourcesUiTest.read(file));
            assertEquals(job, jobs.read());
        } finally {
            restore(prefs, previous);
            restore(recent, previousRecent);
            IdePreference.setEnabled(app, enabled);
            java.nio.file.Files.deleteIfExists(file.toPath());
            if (created) directory.delete();
        }
    }

    @Test(timeout = 150000)
    public void permissionCompletionShowsSdkApiLevelAndKeepsTheManifestDraft() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        File manifest = new File(project, "app/src/main/AndroidManifest.xml");
        String disk = IdeManifestSourcesUiTest.read(manifest);
        String marked = "<manifest xmlns:a='http://schemas.android.com/apk/res/android'>"
            + "<uses-permission a:name='POST_NOTIF|'/></manifest>";
        String draft = marked.replace("|", ""), permission = "android.permission.POST_NOTIFICATIONS";
        String changed = draft.replace("POST_NOTIF", permission);
        int offset = marked.indexOf('|');
        IdeJobStore jobs = new IdeJobStore(app);
        Properties original = jobs.read();
        assertFalse(IdeJobStore.active(original));
        SharedPreferences prefs = app.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        SharedPreferences recent = app.getSharedPreferences("termux_ide_recent_projects", 0);
        Map<String, ?> oldPrefs = prefs.getAll(), oldRecent = recent.getAll();
        boolean enabled = IdePreference.isEnabled(app);
        String hint = app.getString(R.string.ide_completion_api_since, 33);
        try {
            IdePreference.setEnabled(app, true);
            assertTrue(prefs.edit().putBoolean("treeSitter", false).putBoolean("automaticXmlCompletion", false).commit());
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
                openProject(scenario, project);
                IdeManifestSourcesUiTest.openPath(scenario, manifest, disk);
                scenario.onActivity(activity -> {
                    IdeCodeEditor editor = editor(activity.findViewById(android.R.id.content));
                    editor.getText().replace(0, editor.length(), draft);
                    editor.setSelection(offset);
                });
                menu(scenario, app, R.string.ide_xml_complete);
                String expected = permission + "\nPermission\n" + hint;
                await(scenario, activity -> WindowInspector.getGlobalWindowViews().stream()
                    .anyMatch(view -> hasCandidate(view, expected)));
                onData(org.hamcrest.Matchers.is(expected)).inRoot(isDialog()).perform(click());
                await(scenario, activity -> changed.contentEquals(editor(activity.findViewById(android.R.id.content)).getText()));
                scenario.onActivity(activity -> editor(activity.findViewById(android.R.id.content)).undo());
                await(scenario, activity -> draft.contentEquals(editor(activity.findViewById(android.R.id.content)).getText()));
            }
            assertEquals(disk, IdeManifestSourcesUiTest.read(manifest));
            assertEquals(original, jobs.read());
            IdeManifestSourcesUiTest.cache(app, "ide-xml-manifest-permission-api.json", new JSONObject().put("status", "passed")
                .put("platform_permission", permission).put("since", 33).put("manual_hint_visible", hint)
                .put("undo_restored_draft", true).put("disk_unchanged", true).put("gradle_jobs", 0).toString(2));
        } finally {
            restore(prefs, oldPrefs);
            restore(recent, oldRecent);
            IdePreference.setEnabled(app, enabled);
        }
    }

    @Test(timeout = 230000)
    public void manifestLiteralsUseTheRealPlatformAndKeepOtherManifestAttributesIsolated() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        File manifest = new File(project, "app/src/main/AndroidManifest.xml");
        String disk = IdeManifestSourcesUiTest.read(manifest);
        IdeJobStore jobs = new IdeJobStore(app);
        Properties before = jobs.read();
        assertFalse(IdeJobStore.active(before));
        String[][] cases = {
            {"<uses-permission a:name='CAMRA|'/>", "android.permission.CAMERA"},
            {"<uses-feature a:name='camera|'/>", "android.hardware.camera"},
            {"<activity><intent-filter><action a:name='VIEW|'/></intent-filter></activity>", "android.intent.action.VIEW"},
            {"<receiver><intent-filter><action a:name='BOOT_COM|'/></intent-filter></receiver>", "android.intent.action.BOOT_COMPLETED"},
            {"<service><intent-filter><action a:name='LOAD_DA|'/></intent-filter></service>", "android.intent.action.LOAD_DATA"},
            {"<activity><intent-filter><category a:name='LAUNCHER|'/></intent-filter></activity>", "android.intent.category.LAUNCHER"},
            {"<uses-permission xmlns:a='urn:foreign' a:name='CAMRA|'/>", ""}
        };
        JSONArray matched = new JSONArray();
        try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
            IdeNativeLanguageClient client = new IdeNativeLanguageClient(session);
            for (String[] testCase : cases) {
                String marked = "<manifest xmlns:a='http://schemas.android.com/apk/res/android'>" + testCase[0] + "</manifest>";
                String draft = marked.replace("|", "");
                int offset = marked.indexOf('|');
                JSONObject result = client.request(app, project, manifest, draft, 1, offset, new JSONArray(), "xml-complete");
                IdeEditorSession editor = new IdeEditorSession();
                editor.documents.put(manifest.getCanonicalPath(), new IdeEditorSession.Document(draft, disk));
                java.util.List<IdeCompletionSnapshot.Edit> edits = new IdeCompletionSnapshot(project, manifest, editor, offset).edits(result);
                String expected = testCase[1];
                if (expected.isEmpty()) assertTrue(edits.isEmpty());
                else {
                    IdeCompletionSnapshot.Edit edit = edits.stream().filter(item -> item.name.equals(expected)).findFirst().orElse(null);
                    assertNotNull(result.toString(), edit);
                    String applied = draft.substring(0, edit.start) + edit.name + draft.substring(edit.end);
                    assertTrue(applied, applied.contains("a:name='" + expected + "'"));
                    matched.put(expected);
                }
            }
        }
        assertEquals(disk, IdeManifestSourcesUiTest.read(manifest));
        assertEquals(before, jobs.read());
        IdeManifestSourcesUiTest.cache(app, "ide-xml-manifest-values.json", new JSONObject().put("status", "passed")
            .put("actual_platform_values", matched).put("foreign_namespace_isolated", true)
            .put("fuzzy_permission_insertion_preserves_quote", true).put("gradle_jobs", 0).put("disk_writes", 0).toString(2));
    }

    @Test(timeout = 125000)
    public void realPlatformResourcesCompleteAcrossAndroidXmlSchemasWithoutSync() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        File resources = new File(project, "app/src/main/res");
        IdeBuildService.recover(app);
        IdeJobStore jobs = new IdeJobStore(app);
        Properties before = jobs.read();
        assertFalse(IdeJobStore.active(before));
        String android = "xmlns:a='http://schemas.android.com/apk/res/android'";
        Map<String, String[]> cases = new LinkedHashMap<>();
        cases.put("anim", new String[]{"<alpha " + android + " a:fromA|/>", "a:fromAlpha"});
        cases.put("animator-v21", new String[]{"<objectAnimator " + android + " a:propertyN|/>", "a:propertyName"});
        cases.put("drawable-night", new String[]{"<shape " + android + "><gradient a:startC|/></shape>", "a:startColor"});
        cases.put("menu", new String[]{"<menu " + android + "><item a:checka|/></menu>", "a:checkable"});
        cases.put("transition", new String[]{"<slide " + android + " a:dura|/>", "a:duration"});
        JSONObject matched = new JSONObject();
        try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
            IdeNativeLanguageClient client = new IdeNativeLanguageClient(session);
            for (Map.Entry<String, String[]> entry : cases.entrySet()) {
                File draftFile = new File(resources, entry.getKey() + "/ide_schema_probe.xml");
                assertFalse(draftFile.exists());
                assertTrue(IdeCompletionSnapshot.supports(draftFile));
                String marked = entry.getValue()[0];
                String expected = entry.getValue()[1];
                String draft = marked.replace("|", "");
                int offset = marked.indexOf('|');
                JSONObject result = client.request(app, project, draftFile, draft, 1, offset, new JSONArray(), "xml-complete");
                IdeEditorSession editor = new IdeEditorSession();
                editor.documents.put(draftFile.getCanonicalPath(), new IdeEditorSession.Document(draft, ""));
                IdeCompletionSnapshot snapshot = new IdeCompletionSnapshot(project, draftFile, editor, offset);
                assertTrue(result.toString(), snapshot.edits(result).stream().anyMatch(edit -> edit.name.equals(expected)));
                assertFalse(draftFile.exists());
                matched.put(entry.getKey(), expected);
            }
        }
        assertEquals(before, jobs.read());
        IdeManifestSourcesUiTest.cache(app, "ide-xml-resource-schemas.json", new JSONObject().put("status", "passed")
            .put("actual_platform_candidates", matched).put("gradle_jobs", 0).put("disk_writes", 0).toString(2));
    }

    @Test(timeout = 160000)
    public void selectingManifestAttributeAddsTheRootDeclarationAndUndoesBothEdits() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        File file = new File(project, "app/src/main/AndroidManifest.xml");
        String disk = IdeManifestSourcesUiTest.read(file);
        String draft = "<!-- 😀 -->\r\n<manifest package='com.termux.cache'>\r\n"
            + "    <application labTail='test'/>\r\n</manifest>\r\n";
        int cursor = draft.indexOf("labTail") + 3;
        String declaration = "xmlns:android=\"http://schemas.android.com/apk/res/android\"";
        String applied = draft.replace("<manifest ", "<manifest " + declaration + " ").replace("labTail", "android:label");
        IdeJobStore jobs = new IdeJobStore(app);
        Properties job = jobs.read();
        assertFalse(IdeJobStore.active(job));
        IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
        String toolchain = new IdeToolchain(app).identity();
        long syncedAt = models.readForLanguage(project, toolchain).getLong("syncedAt");
        SharedPreferences prefs = app.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        SharedPreferences recent = app.getSharedPreferences("termux_ide_recent_projects", 0);
        Map<String, ?> old = prefs.getAll(), oldRecent = recent.getAll();
        boolean enabled = IdePreference.isEnabled(app);
        try {
            IdePreference.setEnabled(app, true);
            IdeEditorSettings settings = IdeEditorSettings.load(app);
            settings.automaticXmlCompletion = false;
            settings.treeSitter = false;
            settings.save(app);
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
                openProject(scenario, project);
                IdeManifestSourcesUiTest.openPath(scenario, file, disk);
                scenario.onActivity(activity -> {
                    IdeCodeEditor editor = editor(activity.findViewById(android.R.id.content));
                    editor.getText().replace(0, editor.length(), draft);
                    editor.setSelection(cursor);
                });
                menu(scenario, app, R.string.ide_xml_complete);
                await(scenario, activity -> WindowInspector.getGlobalWindowViews().stream().anyMatch(IdeXmlNamespaceImportUiTest::hasCandidate));
                onData(new TypeSafeMatcher<Object>() {
                    @Override public boolean matchesSafely(Object value) {
                        return value instanceof String && ((String)value).startsWith("android:label\n");
                    }
                    @Override public void describeTo(Description d) { d.appendText("android:label"); }
                }).inRoot(isDialog()).perform(click());
                await(scenario, activity -> applied.contentEquals(editor(activity.findViewById(android.R.id.content)).getText()));
                scenario.onActivity(activity -> assertEquals(applied.indexOf("android:label") + "android:label".length(),
                    editor(activity.findViewById(android.R.id.content)).getSelectionStart()));
                scenario.recreate();
                await(scenario, activity -> {
                    IdeCodeEditor editor = editor(activity.findViewById(android.R.id.content));
                    return editor != null && applied.contentEquals(editor.getText());
                });
                scenario.onActivity(activity -> editor(activity.findViewById(android.R.id.content)).undo());
                await(scenario, activity -> draft.contentEquals(editor(activity.findViewById(android.R.id.content)).getText()));
            }
            assertEquals(disk, IdeManifestSourcesUiTest.read(file));
            assertEquals(job, jobs.read());
            assertEquals(syncedAt, models.readForLanguage(project, toolchain).getLong("syncedAt"));
            IdeManifestSourcesUiTest.cache(app, "ide-xml-namespace-import.json", new JSONObject().put("status", "passed")
                .put("manual_attribute_added_root_namespace", true).put("utf16_caret_and_suffix", true)
                .put("single_undo_after_recreation", true).put("disk_unchanged", true).put("gradle_jobs", 0).toString(2));
        } finally {
            restore(prefs, old);
            restore(recent, oldRecent);
            IdePreference.setEnabled(app, enabled);
        }
    }

    private static boolean hasCandidate(View view) {
        return hasCandidate(view, "android:label\n");
    }
    private static boolean hasCandidate(View view, String prefix) {
        if (view instanceof ListView) {
            ListView list = (ListView)view;
            for (int i = 0; i < list.getCount(); i++) {
                if (String.valueOf(list.getItemAtPosition(i)).startsWith(prefix)) return true;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) if (hasCandidate(group.getChildAt(i), prefix)) return true;
        }
        return false;
    }
}
