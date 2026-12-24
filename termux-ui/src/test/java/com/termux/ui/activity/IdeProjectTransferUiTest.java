package com.termux.ui.activity;

import android.app.Activity;
import android.content.*;
import android.os.Looper;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.view.menu.MenuBuilder;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 30, qualifiers = "land")
public class IdeProjectTransferUiTest {
    private Context app;
    private IdeWorkspace workspace;
    private File project;
    @Before public void setup() throws Exception {
        app = RuntimeEnvironment.getApplication(); IdePreference.setEnabled(app, true);
        workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
        project = workspace.project("Transfer" + System.nanoTime()); assertTrue(project.mkdir());
        Files.write(new File(project, "CMakeLists.txt").toPath(), "project(example)".getBytes(StandardCharsets.UTF_8));
    }
    private static void call(Object target, String method) { ReflectionHelpers.callInstanceMethod(target, method); }
    private static void export(IdeActivity activity, File project) {
        ReflectionHelpers.callInstanceMethod(activity, "requestProjectExport", ReflectionHelpers.ClassParameter.from(File.class, project));
    }
    private static IdeEditorSession session(IdeActivity activity) { return ReflectionHelpers.getField(activity, "session"); }
    private static void drain(IdeActivity activity) throws Exception {
        ExecutorService io = ReflectionHelpers.getField(activity, "io");
        for (int i = 0; i < 3; i++) { io.submit(() -> {}).get(5, TimeUnit.SECONDS); Shadows.shadowOf(Looper.getMainLooper()).idle(); }
    }
    private static ListView list(View root) {
        if (root instanceof ListView) return (ListView)root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)root).getChildCount(); i++) {
            ListView found = list(((ViewGroup)root).getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
    private static EditText input(View root) {
        if (root instanceof EditText) return (EditText)root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)root).getChildCount(); i++) {
            EditText found = input(((ViewGroup)root).getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
    private static View described(View root, String description) {
        if (description.contentEquals(root.getContentDescription() == null ? "" : root.getContentDescription())) return root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)root).getChildCount(); i++) {
            View found = described(((ViewGroup)root).getChildAt(i), description); if (found != null) return found;
        }
        return null;
    }
    @Test public void welcomeImportUsesTwoLevelMenuAndCorrectSafIntents() throws Exception {
        try (ActivityController<IdeActivity> host = Robolectric.buildActivity(IdeActivity.class).setup().visible()) {
            IdeActivity activity = host.get(); drain(activity);
            for (int index = 0; index < 2; index++) {
                call(activity, "showProjectImportMenu");
                PopupWindow popup = ShadowApplication.getInstance().getLatestPopupWindow();
                ListView choices = list(popup.getContentView()); assertNotNull(choices); assertEquals(2, choices.getCount());
                choices.performItemClick(choices.getChildAt(index), index, choices.getAdapter().getItemId(index)); popup.dismiss();
                ShadowActivity.IntentForResult picker = Shadows.shadowOf(activity).getNextStartedActivityForResult(); assertNotNull(picker);
                assertEquals(index == 0 ? Intent.ACTION_OPEN_DOCUMENT_TREE : Intent.ACTION_OPEN_DOCUMENT, picker.intent.getAction());
                assertEquals(index == 0 ? 301 : 305, picker.requestCode);
                assertTrue((picker.intent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0);
                if (index == 1) assertArrayEquals(new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"}, picker.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES));
            }
        }
    }
    @Test public void importNameValidationKeepsDialogAndSurvivesRecreation() throws Exception {
        try (ActivityController<IdeActivity> host = Robolectric.buildActivity(IdeActivity.class).setup().visible()) {
            IdeActivity activity = host.get(); drain(activity);
            ReflectionHelpers.callInstanceMethod(activity, "acceptProjectImport", ReflectionHelpers.ClassParameter.from(Uri.class, Uri.parse("content://unavailable/document/source")),
                ReflectionHelpers.ClassParameter.from(boolean.class, true));
            AlertDialog dialog = ReflectionHelpers.getField(activity, "projectImportDialog"); assertNotNull(dialog);
            EditText name = input(dialog.getWindow().getDecorView()); assertNotNull(name);
            name.setText("../bad"); dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); assertTrue(dialog.isShowing()); assertNotNull(name.getError());
            name.setText(project.getName()); dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); assertTrue(dialog.isShowing()); assertNotNull(name.getError());
            name.setText("RenamedImport"); host.recreate(); activity = host.get(); drain(activity); call(activity, "tickProjectTransfer");
            dialog = ReflectionHelpers.getField(activity, "projectImportDialog"); assertNotNull(dialog);
            assertEquals("RenamedImport", input(dialog.getWindow().getDecorView()).getText().toString());
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertNull(session(activity).pendingProjectImportUri);
        }
    }
    @Test public void listExportAlwaysRoutesToOwningWorkspace() throws Exception {
        try (ActivityController<IdeActivity> host = Robolectric.buildActivity(IdeActivity.class).setup().visible()) {
            IdeActivity activity = host.get(); drain(activity); export(activity, project);
            Intent launch = Shadows.shadowOf(activity).getNextStartedActivity(); assertNotNull(launch);
            assertEquals(IdeWorkspaceActivity.class.getName(), launch.getComponent().getClassName());
            assertEquals(project.getName(), launch.getStringExtra("ide.exportProject"));
            assertNull(session(activity).projectTransfer);
        }
    }
    @Test public void lateImportNameCollisionRestoresSourceAndEditableName() throws Exception {
        try (ActivityController<IdeActivity> host = Robolectric.buildActivity(IdeActivity.class).setup().visible()) {
            IdeActivity activity = host.get(); drain(activity);
            Uri source = Uri.parse("content://source/document/project.zip");
            IdeProjectTransferTask task = new IdeProjectTransferTask(app, workspace, IdeProjectTransferTask.Kind.ZIP, source, project.getName(), null);
            task.failure = new IdeProjectArchive.Failure(IdeProjectArchive.Problem.EXISTS, project.getName());
            task.state = IdeProjectTransferTask.State.DONE; session(activity).projectTransfer = task;
            ReflectionHelpers.setField(activity, "busy", true); call(activity, "tickProjectTransfer");
            AlertDialog dialog = ReflectionHelpers.getField(activity, "projectImportDialog"); assertNotNull(dialog);
            assertEquals(project.getName(), input(dialog.getWindow().getDecorView()).getText().toString());
            assertEquals(source.toString(), session(activity).pendingProjectImportUri);
        }
    }
    @Test public void allProjectsMenuOffersExportForEveryListedProject() throws Exception {
        try (ActivityController<IdeActivity> host = Robolectric.buildActivity(IdeActivity.class).setup().visible()) {
            IdeActivity activity = host.get(); drain(activity); call(activity, "chooseProject"); drain(activity);
            android.app.Dialog choices = ShadowDialog.getLatestDialog(); assertNotNull(choices);
            View more = described(choices.getWindow().getDecorView(), activity.getString(R.string.ide_project_actions, project.getName()));
            assertNotNull(more); more.performClick();
            PopupWindow popup = ShadowApplication.getInstance().getLatestPopupWindow(); ListView menu = list(popup.getContentView());
            assertEquals(R.string.ide_export_project, ((MenuItem)menu.getAdapter().getItem(0)).getItemId());
            menu.performItemClick(menu.getChildAt(0), 0, menu.getAdapter().getItemId(0)); popup.dismiss();
            Intent launch = Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals(project.getName(), launch.getStringExtra("ide.exportProject"));
        }
    }
    @Test public void workspaceExportMenuCreatesZipPickerAndRotationDoesNotLaunchItTwice() throws Exception {
        try (ActivityController<IdeWorkspaceActivity> host = Robolectric.buildActivity(IdeWorkspaceActivity.class, IdeWorkspaceActivity.open(app, project.getName())).setup().visible()) {
            IdeActivity activity = host.get(); drain(activity);
            MenuBuilder menu = new MenuBuilder(activity);
            ReflectionHelpers.callInstanceMethod(activity, "addWorkspaceMenuItems", ReflectionHelpers.ClassParameter.from(Menu.class, menu));
            assertNotNull(menu.findItem(R.string.ide_export_project)); assertTrue(menu.performIdentifierAction(R.string.ide_export_project, 0));
            IdeProjectTransferTask task = session(activity).projectTransfer; assertNotNull(task);
            IdeProjectTransferTaskTest.await(task, IdeProjectTransferTask.State.READY); call(activity, "tickProjectTransfer");
            ShadowActivity.IntentForResult picker = Shadows.shadowOf(activity).getNextStartedActivityForResult(); assertNotNull(picker);
            assertEquals(306, picker.requestCode); assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.intent.getAction());
            assertEquals("application/zip", picker.intent.getType()); assertEquals(project.getName() + ".zip", picker.intent.getStringExtra(Intent.EXTRA_TITLE));
            host.recreate(); activity = host.get(); drain(activity); call(activity, "tickProjectTransfer");
            assertSame(task, session(activity).projectTransfer); assertNull(Shadows.shadowOf(activity).getNextStartedActivityForResult());
            ReflectionHelpers.callInstanceMethod(activity, "onActivityResult", ReflectionHelpers.ClassParameter.from(int.class, 306),
                ReflectionHelpers.ClassParameter.from(int.class, Activity.RESULT_CANCELED), ReflectionHelpers.ClassParameter.from(Intent.class, null));
            IdeProjectTransferTaskTest.await(task, IdeProjectTransferTask.State.DONE); call(activity, "tickProjectTransfer");
            assertNull(session(activity).projectTransfer); assertFalse(ReflectionHelpers.<Boolean>getField(activity, "busy"));
            assertFalse(task.result.exists()); assertTrue(project.isDirectory());
        }
    }
    @Test public void unsavedChangesRequireSaveAndSaveConflictPreventsExport() throws Exception {
        File file = new File(project, "source.txt"); Files.write(file.toPath(), "external".getBytes(StandardCharsets.UTF_8));
        try (ActivityController<IdeWorkspaceActivity> host = Robolectric.buildActivity(IdeWorkspaceActivity.class, IdeWorkspaceActivity.open(app, project.getName())).setup().visible()) {
            IdeActivity activity = host.get(); drain(activity);
            IdeEditorSession session = session(activity); session.documents.put(file.getPath(), new IdeEditorSession.Document("draft", "before"));
            ReflectionHelpers.setField(session.documents.get(file.getPath()), "replaced", true);
            export(activity, project); assertNull(session.projectTransfer);
            AlertDialog dialog = ReflectionHelpers.getField(activity, "projectExportDialog"); assertNotNull(dialog);
            host.recreate(); activity = host.get(); drain(activity); call(activity, "tickProjectTransfer");
            dialog = ReflectionHelpers.getField(activity, "projectExportDialog"); assertNotNull(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            session = session(activity); IdeDocumentSave save = session.pendingSave; assertNotNull(save);
            long until = System.nanoTime() + 5_000_000_000L; while (!save.done && System.nanoTime() < until) Thread.sleep(5);
            call(activity, "finishDocumentSave"); call(activity, "tickProjectTransfer");
            assertNotNull(save.failure); assertNull(session.projectTransfer); assertNull(session.requestedProjectExport); assertTrue(session.dirty());
            assertEquals("external", new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        }
    }
    @Test public void activeProjectTaskIsRejectedWithoutCancellingIt() throws Exception {
        try (ActivityController<IdeWorkspaceActivity> host = Robolectric.buildActivity(IdeWorkspaceActivity.class, IdeWorkspaceActivity.open(app, project.getName())).setup().visible()) {
            IdeActivity activity = host.get(); drain(activity);
            IdeJobStore jobs = new IdeJobStore(app); Properties running = new Properties();
            running.setProperty("id", UUID.randomUUID().toString()); running.setProperty("project", project.getName()); running.setProperty("state", "running"); jobs.write(running);
            try {
                export(activity, project); assertNull(session(activity).projectTransfer);
                assertEquals(activity.getString(R.string.ide_transfer_busy), ShadowToast.getTextOfLatestToast());
                assertEquals("running", jobs.read().getProperty("state"));
            } finally { jobs.write(new Properties()); }
        }
    }
    @Test public void saveAndExportIncludesTheDraftBytesInTheSnapshot() throws Exception {
        File file = new File(project, "source.txt"); Files.write(file.toPath(), "before".getBytes(StandardCharsets.UTF_8));
        try (ActivityController<IdeWorkspaceActivity> host = Robolectric.buildActivity(IdeWorkspaceActivity.class, IdeWorkspaceActivity.open(app, project.getName())).setup().visible()) {
            IdeActivity activity = host.get(); drain(activity);
            IdeEditorSession session = session(activity); session.documents.put(file.getPath(), new IdeEditorSession.Document("draft", "before"));
            export(activity, project);
            AlertDialog dialog = ReflectionHelpers.getField(activity, "projectExportDialog");
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle();
            IdeDocumentSave save = session.pendingSave; assertNotNull(save);
            long until = System.nanoTime() + 5_000_000_000L; while (!save.done && System.nanoTime() < until) Thread.sleep(5);
            assertTrue(save.done); call(activity, "finishDocumentSave"); call(activity, "tickProjectTransfer");
            IdeProjectTransferTask task = session.projectTransfer; assertNotNull(task);
            IdeProjectTransferTaskTest.await(task, IdeProjectTransferTask.State.READY);
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(task.result)) {
                java.util.zip.ZipEntry entry = zip.getEntry(project.getName() + "/source.txt"); assertNotNull(entry);
                try (InputStream in = zip.getInputStream(entry)) { byte[] bytes = new byte[5]; assertEquals(5, in.read(bytes)); assertArrayEquals("draft".getBytes(StandardCharsets.UTF_8), bytes); }
            } finally { task.cancel(); IdeProjectTransferTaskTest.await(task, IdeProjectTransferTask.State.DONE); call(activity, "tickProjectTransfer"); }
            assertFalse(session.dirty());
        }
    }
}
