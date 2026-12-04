package com.termux.ui.ide;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeJavaClassCompletionDeviceTest {
    @Test(timeout = 150000)
    public void lowercaseClassPreferenceAppliesAnUndoableImportThroughNativeWorker() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        File java = new File(project, "app/src/main/java");
        File file = new File(java, "IdeClassMatchProbe.java");
        File peer = new File(java, "RainbowMatchProbe.java");
        assertFalse(file.exists());
        assertFalse(peer.exists());
        String text = "// 😀\nclass IdeClassMatchProbe { rainbowMatchPTail value; }";
        int offset = text.indexOf("rainbowMatchP") + "rainbowMatchP".length();
        JSONArray drafts = new JSONArray().put(new JSONObject().put("file", peer.getCanonicalPath())
            .put("text", "package ide.classprobe; public class RainbowMatchProbe {}"));
        IdeEditorSession editorSession = new IdeEditorSession();
        editorSession.documents.put(file.getPath(), new IdeEditorSession.Document(text, text));
        IdeCompletionSnapshot receipt = new IdeCompletionSnapshot(project, file, editorSession, offset);
        IdeJobStore jobs = new IdeJobStore(app);
        Properties originalJob = jobs.read();
        assertFalse(IdeJobStore.active(originalJob));
        IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
        String toolchain = new IdeToolchain(app).identity();
        long syncedAt = models.readForLanguage(project, toolchain).getLong("syncedAt");

        SharedPreferences preferences = app.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        String key = "matchLowercaseJavaClasses";
        Object previous = preferences.getAll().get(key);
        try (IdeNativeLanguageClient.LanguageSession language = new IdeNativeLanguageClient.LanguageSession()) {
            assertTrue(preferences.edit().putBoolean(key, false).commit());
            JSONObject disabled = new IdeNativeLanguageClient(language).request(
                app, project, file, text, 1, offset, drafts, "complete");
            assertFalse(disabled.getBoolean("identifierClassMatchPreference"));
            assertNull(find(receipt.edits(disabled), "RainbowMatchProbe"));

            assertTrue(preferences.edit().putBoolean(key, true).commit());
            JSONObject enabled = new IdeNativeLanguageClient(language).request(
                app, project, file, text, 2, offset, drafts, "complete");
            assertTrue(enabled.getBoolean("identifierClassMatchPreference"));
            assertTrue(enabled.getBoolean("compilationCacheHit"));
            IdeCompletionSnapshot.Edit edit = find(receipt.edits(enabled), "RainbowMatchProbe");
            assertNotNull(edit);
            assertTrue(edit.importText.contains("import ide.classprobe.RainbowMatchProbe;"));
            assertEquals("rainbowMatchPTail", text.substring(edit.start, edit.end));
            verifyEditUndo(app, text, edit);
        } finally {
            SharedPreferences.Editor restore = preferences.edit();
            if (previous instanceof Boolean) restore.putBoolean(key, (Boolean)previous);
            else if (previous instanceof String) restore.putString(key, (String)previous);
            else if (previous instanceof Integer) restore.putInt(key, (Integer)previous);
            else if (previous instanceof Long) restore.putLong(key, (Long)previous);
            else if (previous instanceof Float) restore.putFloat(key, (Float)previous);
            else restore.remove(key);
            assertTrue(restore.commit());
        }
        assertEquals(originalJob, jobs.read());
        assertEquals(syncedAt, models.readForLanguage(project, toolchain).getLong("syncedAt"));
        assertFalse(file.exists());
        assertFalse(peer.exists());
    }

    private static IdeCompletionSnapshot.Edit find(List<IdeCompletionSnapshot.Edit> edits, String name) {
        return edits.stream().filter(edit -> edit.name.equals(name)).findFirst().orElse(null);
    }

    private static void verifyEditUndo(Context app, String text, IdeCompletionSnapshot.Edit edit) throws Exception {
        android.app.Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        CountDownLatch ready = new CountDownLatch(1);
        AtomicReference<IdeCodeEditor> ref = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            IdeCodeEditor editor = new IdeCodeEditor(app, "IdeClassMatchProbe.java");
            ref.set(editor);
            editor.setText(text);
            editor.whenReady(ready::countDown);
        });
        try {
            assertTrue(ready.await(8, TimeUnit.SECONDS));
            instrumentation.runOnMainSync(() -> {
                IdeCodeEditor editor = ref.get();
                editor.applyCompletion(edit);
                assertTrue(editor.getText().toString().contains(edit.importText));
                assertTrue(editor.getText().toString().contains("RainbowMatchProbe value"));
                editor.undo();
                assertEquals(text, editor.getText().toString());
            });
        } finally {
            instrumentation.runOnMainSync(() -> ref.get().release());
        }
    }
}
