package com.termux.ui.ide;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.provider.DocumentsProvider;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 30)
public class IdeProjectTransferTaskTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private Context app;
    private IdeWorkspace workspace;
    public static final String AUTHORITY = "ide.transfer.test";
    public static class Provider extends DocumentsProvider {
        public File root;
        public boolean failWrite, refuseDelete, failChildren;
        @Override public boolean onCreate() { root = new File(getContext().getCacheDir(), "transfer-provider"); root.mkdirs(); return true; }
        @Override public Cursor queryRoots(String[] projection) { return new MatrixCursor(new String[]{DocumentsContract.Root.COLUMN_ROOT_ID}); }
        @Override public boolean isChildDocument(String parent, String document) { return document.startsWith(parent + "/"); }
        @Override public Cursor queryDocument(String id, String[] projection) throws FileNotFoundException {
            File file = new File(root, id); if (!file.exists()) throw new FileNotFoundException(id);
            MatrixCursor result = cursor(projection); row(result, id, file); return result;
        }
        @Override public Cursor queryChildDocuments(String id, String[] projection, String sort) {
            if (failChildren) throw new IllegalStateException("simulated folder read failure");
            MatrixCursor result = cursor(projection);
            File[] children = new File(root, id).listFiles();
            if (children != null) for (File child : children) row(result, id + "/" + child.getName(), child);
            return result;
        }
        private MatrixCursor cursor(String[] projection) { return new MatrixCursor(projection != null ? projection : new String[]{
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_FLAGS, DocumentsContract.Document.COLUMN_SIZE}); }
        private void row(MatrixCursor cursor, String id, File file) {
            MatrixCursor.RowBuilder row = cursor.newRow();
            for (String column : cursor.getColumnNames()) {
                switch (column) {
                    case DocumentsContract.Document.COLUMN_DOCUMENT_ID: row.add(id); break;
                    case DocumentsContract.Document.COLUMN_DISPLAY_NAME: row.add(file.getName()); break;
                    case DocumentsContract.Document.COLUMN_MIME_TYPE: row.add(file.isDirectory() ? DocumentsContract.Document.MIME_TYPE_DIR : "application/zip"); break;
                    case DocumentsContract.Document.COLUMN_FLAGS: row.add(DocumentsContract.Document.FLAG_SUPPORTS_DELETE); break;
                    case DocumentsContract.Document.COLUMN_SIZE: row.add(file.length()); break;
                    default: row.add(null);
                }
            }
        }
        @Override public ParcelFileDescriptor openDocument(String id, String mode, CancellationSignal signal) throws FileNotFoundException {
            if (failWrite && mode.contains("w")) throw new FileNotFoundException("simulated destination failure");
            return ParcelFileDescriptor.open(new File(root, id), ParcelFileDescriptor.parseMode(mode));
        }
        @Override public void deleteDocument(String id) throws FileNotFoundException {
            if (refuseDelete) throw new UnsupportedOperationException("provider cannot delete");
            File file = new File(root, id);
            if (!file.exists()) throw new FileNotFoundException(id);
            if (!file.delete()) throw new FileNotFoundException("cannot delete " + id);
        }
    }
    private Provider provider;
    @Before public void setup() throws Exception {
        app = RuntimeEnvironment.getApplication(); workspace = new IdeWorkspace(temporary.newFolder());
        android.content.pm.ProviderInfo info = new android.content.pm.ProviderInfo();
        info.authority = AUTHORITY; info.exported = true; info.grantUriPermissions = true;
        info.readPermission = "android.permission.MANAGE_DOCUMENTS"; info.writePermission = "android.permission.MANAGE_DOCUMENTS";
        provider = Robolectric.buildContentProvider(Provider.class).create(info).get();
        ShadowContentResolver.registerProviderInternal(AUTHORITY, provider);
    }
    public static Uri uri(String id) { return DocumentsContract.buildDocumentUri(AUTHORITY, id); }
    private File project(String name) throws Exception {
        File project = workspace.project(name); assertTrue(project.mkdir());
        Files.write(new File(project, "CMakeLists.txt").toPath(), "project(example)".getBytes(StandardCharsets.UTF_8));
        return project;
    }
    private File sourceZip() throws Exception {
        File source = new File(provider.root, "source.zip");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(source))) {
            out.putNextEntry(new ZipEntry("CMakeLists.txt")); out.write("project(imported)".getBytes(StandardCharsets.UTF_8)); out.closeEntry();
        }
        return source;
    }
    public static void await(IdeProjectTransferTask task, IdeProjectTransferTask.State state) throws Exception {
        long until = System.nanoTime() + 10_000_000_000L;
        while (task.state != state && System.nanoTime() < until) Thread.sleep(5);
        assertEquals(task.failure == null ? task.kind.toString() : task.failure.toString(), state, task.state);
    }
    @Test @Config(sdk = 26) public void zipAndDirectoryImportUseSafAndCleanTemporaryResources() throws Exception {
        sourceZip();
        IdeProjectTransferTask zip = new IdeProjectTransferTask(app, workspace, IdeProjectTransferTask.Kind.ZIP, uri("source.zip"), "ImportedZip", null);
        zip.start(); await(zip, IdeProjectTransferTask.State.DONE); assertNull(zip.failure);
        assertTrue(new File(zip.result, "CMakeLists.txt").isFile());
        File directory = new File(provider.root, "folder"); directory.mkdir();
        Files.write(new File(directory, "CMakeLists.txt").toPath(), "project(folder)".getBytes(StandardCharsets.UTF_8));
        Uri tree = DocumentsContract.buildTreeDocumentUri(AUTHORITY, "folder");
        IdeProjectTransferTask folder = new IdeProjectTransferTask(app, workspace, IdeProjectTransferTask.Kind.DIRECTORY, tree, "ImportedFolder", null);
        folder.start(); await(folder, IdeProjectTransferTask.State.DONE); assertNull(folder.failure);
        assertTrue(new File(folder.result, "CMakeLists.txt").isFile());
        assertFalse(IdeProjectTransferTask.needsRecovery(app));
        assertFalse(new File(workspace.root, ".import-" + zip.id).exists());
    }
    @Test public void directoryProviderErrorsCannotSilentlyImportAnEmptySourceFolder() throws Exception {
        File directory = new File(provider.root, "broken"); directory.mkdir();
        Files.write(new File(directory, "CMakeLists.txt").toPath(), "project(folder)".getBytes(StandardCharsets.UTF_8));
        provider.failChildren = true;
        IdeProjectTransferTask task = new IdeProjectTransferTask(app, workspace, IdeProjectTransferTask.Kind.DIRECTORY,
            DocumentsContract.buildTreeDocumentUri(AUTHORITY, "broken"), "Broken", null);
        task.start(); await(task, IdeProjectTransferTask.State.DONE);
        assertNotNull(task.failure); assertNull(task.result); assertFalse(workspace.project("Broken").exists());
        assertFalse(IdeProjectTransferTask.needsRecovery(app));
    }
    @Test public void successfulExportProducesAReadableZipAndReleasesBuildGate() throws Exception {
        File project = project("Exported");
        IdeProjectTransferTask task = new IdeProjectTransferTask(app, workspace, IdeProjectTransferTask.Kind.EXPORT, null, project.getName(), project);
        task.start(); await(task, IdeProjectTransferTask.State.READY);
        assertTrue(task.result.isFile());
        // Snapshot is complete, so source tasks may resume while the save picker is open.
        IdeBuildService.beginProjectExport(app, project.getName()); IdeBuildService.endProjectExport(project.getName());
        task.write(uri("saved.zip")); await(task, IdeProjectTransferTask.State.DONE); assertNull(task.failure);
        try (ZipFile zip = new ZipFile(new File(provider.root, "saved.zip"))) { assertNotNull(zip.getEntry("Exported/CMakeLists.txt")); }
        assertFalse(IdeProjectTransferTask.needsRecovery(app)); assertFalse(task.result.exists());
    }
    @Test public void cancelledPickerAndCancelledWorkerLeaveNoArchiveOrProject() throws Exception {
        File project = project("CancelExport");
        IdeProjectTransferTask task = new IdeProjectTransferTask(app, workspace, IdeProjectTransferTask.Kind.EXPORT, null, project.getName(), project);
        task.start(); await(task, IdeProjectTransferTask.State.READY); task.cancel(); await(task, IdeProjectTransferTask.State.DONE);
        assertTrue(project.isDirectory()); assertFalse(task.result.exists()); assertFalse(IdeProjectTransferTask.needsRecovery(app));
        IdeProjectTransferTask importing = new IdeProjectTransferTask(app, workspace, IdeProjectTransferTask.Kind.ZIP, uri("absent.zip"), "Cancelled", null);
        importing.cancel(); importing.start(); await(importing, IdeProjectTransferTask.State.DONE);
        assertFalse(workspace.project("Cancelled").exists()); assertTrue(importing.failure instanceof IdeProjectArchive.Failure);
    }
    @Test public void failedProviderWriteDeletesPartialDestinationAndAllowsRetry() throws Exception {
        File project = project("WriteFailure");
        IdeProjectTransferTask task = new IdeProjectTransferTask(app, workspace, IdeProjectTransferTask.Kind.EXPORT, null, project.getName(), project);
        task.start(); await(task, IdeProjectTransferTask.State.READY);
        assertTrue(new File(provider.root, "partial.zip").createNewFile()); provider.failWrite = true;
        task.write(uri("partial.zip")); await(task, IdeProjectTransferTask.State.DONE);
        assertNotNull(task.failure); assertFalse(new File(provider.root, "partial.zip").exists()); assertFalse(IdeProjectTransferTask.needsRecovery(app));
    }
    @Test public void providerRefusingCleanupRetainsRecordUntilExplicitRecoverySucceeds() throws Exception {
        File project = project("CleanupRetry");
        IdeProjectTransferTask task = new IdeProjectTransferTask(app, workspace, IdeProjectTransferTask.Kind.EXPORT, null, project.getName(), project);
        task.start(); await(task, IdeProjectTransferTask.State.READY);
        new File(provider.root, "partial.zip").createNewFile(); provider.failWrite = true; provider.refuseDelete = true;
        task.write(uri("partial.zip")); await(task, IdeProjectTransferTask.State.DONE);
        assertNotNull(task.failure); assertTrue(IdeProjectTransferTask.needsRecovery(app)); assertFalse(task.result.exists());
        provider.refuseDelete = false;
        assertEquals(1, IdeProjectTransferTask.recover(app, workspace));
        assertFalse(new File(provider.root, "partial.zip").exists()); assertFalse(IdeProjectTransferTask.needsRecovery(app));
    }
    @Test public void recoveryDeletesOnlyRecordedStagingAndPreservesPublishedProjectsAndOtherFiles() throws Exception {
        File published = project("Published");
        String id = UUID.randomUUID().toString();
        File record = new File(app.getFilesDir(), "ide-project-transfers/" + id); record.mkdirs();
        Properties p = new Properties(); p.setProperty("version", "1"); p.setProperty("id", id);
        try (OutputStream out = new FileOutputStream(new File(record, "operation.properties"))) { p.store(out, null); }
        File staging = new File(workspace.root, ".import-" + id); staging.mkdir();
        Files.write(new File(staging, "partial").toPath(), new byte[]{1});
        File unrelated = new File(workspace.root, ".import-unrelated"); unrelated.mkdir();
        assertEquals(1, IdeProjectTransferTask.recover(app, workspace));
        assertFalse(staging.exists()); assertFalse(record.exists()); assertTrue(unrelated.exists()); assertTrue(published.isDirectory());
    }
    @Test public void buildDispatchAndSecondExportCannotCrossTheSnapshotGate() throws Exception {
        String name = "Locked"; IdeBuildService.beginProjectExport(app, name);
        try {
            try { IdeBuildService.start(app, "sync", name); fail("Build crossed export gate"); } catch (IllegalStateException expected) { }
            try { IdeBuildService.beginProjectExport(app, name); fail("Second export crossed gate"); } catch (IOException expected) { }
        } finally { IdeBuildService.endProjectExport(name); }
        IdeBuildService.beginProjectExport(app, name); IdeBuildService.endProjectExport(name);
    }
}
