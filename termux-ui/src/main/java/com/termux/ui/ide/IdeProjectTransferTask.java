package com.termux.ui.ide;

import android.content.*;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.util.AtomicFile;
import com.termux.ui.R;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Retained worker receipt. Holds application Context only; Activity polls results after rotation. */
public final class IdeProjectTransferTask implements IdeProjectArchive.Monitor {
    public enum Kind { DIRECTORY, ZIP, EXPORT, RECOVER }
    public enum State { WORKING, READY, WRITING, DONE }
    public final String id = UUID.randomUUID().toString();
    public final Kind kind;
    public final String name;
    public volatile State state = State.WORKING;
    public volatile String phase = "read";
    public volatile long entries, bytes;
    public volatile boolean cancelled;
    public volatile Exception failure;
    public volatile File result;
    public volatile int recovered;
    public boolean pickerLaunched;
    private final Context app;
    private final IdeWorkspace workspace;
    private final Uri source;
    private final File project;
    private boolean locked;
    private boolean retainRecord;
    private boolean committed;
    private final Object publication = new Object();
    private static final Set<String> ACTIVE = new HashSet<>();
    private static final Object RECORDS = new Object();

    public IdeProjectTransferTask(Context context, IdeWorkspace workspace, Kind kind, Uri source, String name, File project) {
        this.app = context.getApplicationContext(); this.workspace = workspace; this.kind = kind;
        this.source = source; this.name = name; this.project = project;
    }
    private static File records(Context context) { return new File(context.getFilesDir(), "ide-project-transfers"); }
    private File directory() { return new File(records(app), id); }
    private File staging() { return new File(workspace.root, ".import-" + id); }
    private File zip() { return new File(directory(), "project.zip"); }
    public Uri sourceUri() { return source; }
    public static boolean needsRecovery(Context context) {
        synchronized (RECORDS) {
            File[] folders = records(context).listFiles();
            if (folders != null) for (File folder : folders) if (!ACTIVE.contains(folder.getName())) return true;
            return false;
        }
    }
    private static boolean validId(String value) { return value.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"); }
    /** Only current-format, explicitly owned operation folders are eligible for cleanup. */
    public static int recover(Context context, IdeWorkspace workspace) throws IOException {
        synchronized (RECORDS) {
            File[] folders = records(context).listFiles(); int count = 0;
            if (folders == null) return 0;
            for (File folder : folders) {
                if (ACTIVE.contains(folder.getName())) continue;
                if (!validId(folder.getName()) || !folder.getAbsoluteFile().equals(folder.getCanonicalFile())
                        || !folder.isDirectory()) throw new IOException("Unrecognized project transfer record");
                Properties value = new Properties();
                File[] children = folder.listFiles();
                if (children != null && children.length == 0) { Files.delete(folder.toPath()); count++; continue; }
                try (InputStream input = new AtomicFile(new File(folder, "operation.properties")).openRead()) { value.load(input); }
                if (!"1".equals(value.getProperty("version")) || !folder.getName().equals(value.getProperty("id")))
                    throw new IOException("Invalid project transfer record");
                String destination = value.getProperty("destination");
                if (destination != null && !removeDestination(context, Uri.parse(destination)))
                    throw new IOException(context.getString(R.string.ide_transfer_partial));
                IdeProjectArchive.delete(new File(workspace.root, ".import-" + folder.getName()));
                IdeProjectArchive.delete(folder); count++;
            }
            return count;
        }
    }
    public void start() {
        synchronized (RECORDS) { ACTIVE.add(id); }
        new Thread(() -> {
            try {
                recovered = recover(app, workspace); check();
                if (kind == Kind.RECOVER) return;
                if (kind != Kind.EXPORT && (source == null || !"content".equals(source.getScheme())))
                    throw new IOException(app.getString(R.string.ide_transfer_invalid));
                if (!directory().mkdirs()) throw new IOException("Cannot create transfer record");
                record(null);
                IdeProjectArchive archive = new IdeProjectArchive(this);
                if (kind == Kind.EXPORT) {
                    IdeBuildService.beginProjectExport(app, name); locked = true;
                    archive.writeZip(project, zip());
                    check(); result = zip();
                } else {
                    File target = workspace.project(name);
                    if (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS))
                        throw new IdeProjectArchive.Failure(IdeProjectArchive.Problem.EXISTS, name);
                    File root;
                    if (kind == Kind.ZIP) {
                        try (InputStream input = app.getContentResolver().openInputStream(source)) {
                            if (input == null) throw new IOException("Cannot open ZIP document");
                            archive.copyZipInput(input, zip());
                        }
                        root = archive.readZip(zip(), staging());
                    } else {
                        Uri tree = DocumentsContract.buildDocumentUriUsingTree(source, DocumentsContract.getTreeDocumentId(source));
                        root = archive.readDirectory(document(app, tree), staging());
                    }
                    synchronized (publication) { check(); result = archive.publish(workspace, root, name); }
                }
            } catch (Exception error) { failure = error; }
            finally {
                releaseLock();
                synchronized (this) {
                    if (kind == Kind.EXPORT && failure == null && !cancelled) state = State.READY;
                    else { cleanup(); state = State.DONE; }
                }
            }
        }, "ide-project-transfer").start();
    }
    private void releaseLock() { if (locked) { IdeBuildService.endProjectExport(name); locked = false; } }
    private void record(Uri destination) throws IOException {
        Properties value = new Properties(); value.setProperty("version", "1"); value.setProperty("id", id);
        if (destination != null) value.setProperty("destination", destination.toString());
        AtomicFile record = new AtomicFile(new File(directory(), "operation.properties"));
        FileOutputStream output = null;
        try { output = record.startWrite(); value.store(output, null); record.finishWrite(output); }
        catch (IOException error) { record.failWrite(output); throw error; }
        Properties written = new Properties();
        try (InputStream input = record.openRead()) { written.load(input); }
        if (!value.equals(written)) throw new IOException("Cannot verify project transfer record");
    }
    private void cleanup() {
        try {
            synchronized (RECORDS) {
                IdeProjectArchive.delete(staging());
                if (retainRecord) IdeProjectArchive.delete(zip()); else IdeProjectArchive.delete(directory());
                ACTIVE.remove(id);
            }
        } catch (IOException error) {
            synchronized (RECORDS) { ACTIVE.remove(id); }
            if (failure == null || failure instanceof IdeProjectArchive.Failure
                    && ((IdeProjectArchive.Failure)failure).problem == IdeProjectArchive.Problem.CANCELLED)
                failure = new IOException(app.getString(R.string.ide_transfer_cleanup_failed), error);
            else failure.addSuppressed(error);
        }
    }
    public void cancel() {
        synchronized (publication) {
            if (committed) return;
            // An import already published successfully must still be reported as successful.
            if (result != null && kind != Kind.EXPORT) return;
            cancelled = true;
        }
        synchronized (this) {
            if (state == State.READY) {
                state = State.WORKING;
                new Thread(() -> { cleanup(); state = State.DONE; }, "ide-project-transfer-cancel").start();
            }
        }
    }
    public synchronized void write(Uri destination) {
        if (state != State.READY) return;
        if (destination == null || !"content".equals(destination.getScheme())) {
            failure = new IOException(app.getString(R.string.ide_transfer_invalid)); cancel(); return;
        }
        state = State.WRITING;
        new Thread(() -> {
            boolean copied = false;
            try {
                if (!"content".equals(destination.getScheme())) throw new IOException("Choose a document provider");
                check(); record(destination);
                try (OutputStream output = app.getContentResolver().openOutputStream(destination, "wt")) {
                    if (output == null) throw new IOException("Cannot open export destination");
                    new IdeProjectArchive(this).writeDestination(zip(), output);
                }
                // Commit the completion receipt before reporting success or retaining this document.
                synchronized (publication) { check(); record(null); copied = true; committed = true; }
            } catch (Exception error) {
                failure = error;
                if (!copied && !removeDestination(app, destination)) {
                    retainRecord = true;
                    failure = new IOException(app.getString(R.string.ide_transfer_partial), error);
                }
            } finally { cleanup(); state = State.DONE; }
        }, "ide-project-export-write").start();
    }
    public static boolean removeDestination(Context context, Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())) return false;
        try { return DocumentsContract.deleteDocument(context.getContentResolver(), uri); }
        catch (FileNotFoundException alreadyRemoved) { return true; }
        catch (Exception ignored) { return false; }
    }
    @Override public void check() throws IOException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new IdeProjectArchive.Failure(IdeProjectArchive.Problem.CANCELLED, "Cancelled");
    }
    @Override public void update(String phase, long entries, long bytes) { this.phase = phase; this.entries = entries; this.bytes = bytes; }
    public static IdeProjectArchive.Source document(Context app, Uri uri) { return new IdeProjectArchive.Source() {
        private String[] metadata;
        private String[] metadata() throws IOException {
            if (metadata != null) return metadata;
            try (android.database.Cursor cursor = app.getContentResolver().query(uri,
                    new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE},
                    android.os.Bundle.EMPTY, null)) {
                if (cursor == null || !cursor.moveToFirst() || cursor.isNull(0) || cursor.isNull(1))
                    throw new IOException("Cannot read project entry metadata");
                return metadata = new String[]{cursor.getString(0), cursor.getString(1)};
            } catch (IOException error) { throw error; }
            catch (RuntimeException error) { throw new IOException("Cannot read project entry metadata", error); }
        }
        public String name() throws IOException {
            return metadata()[0];
        }
        public boolean directory() throws IOException {
            return DocumentsContract.Document.MIME_TYPE_DIR.equals(metadata()[1]);
        }
        public List<IdeProjectArchive.Source> children() throws IOException {
            List<IdeProjectArchive.Source> result = new ArrayList<>();
            Uri parent = uri;
            Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent));
            // DocumentFile.listFiles() hides provider failures as an empty folder. A project import must fail instead.
            try (android.database.Cursor cursor = app.getContentResolver().query(children,
                    new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID}, android.os.Bundle.EMPTY, null)) {
                if (cursor == null) throw new IOException("Cannot list project folder");
                while (cursor.moveToNext()) {
                    if (result.size() >= IdeProjectArchive.DEFAULT_LIMITS.entries) throw new IdeProjectArchive.Failure(IdeProjectArchive.Problem.LIMIT, "Too many provider entries");
                    Uri child = DocumentsContract.buildDocumentUriUsingTree(parent, cursor.getString(0));
                    result.add(document(app, child));
                }
            } catch (IOException error) { throw error; }
            catch (RuntimeException error) { throw new IOException("Cannot list project folder", error); }
            return result;
        }
        public InputStream open() throws IOException { return app.getContentResolver().openInputStream(uri); }
    }; }
    public static String message(Context context, Exception error) {
        if (error instanceof IdeProjectArchive.Failure) {
            int resource;
            switch (((IdeProjectArchive.Failure) error).problem) {
                case CANCELLED: resource = R.string.ide_transfer_cancelled; break;
                case LIMIT: resource = R.string.ide_transfer_limit; break;
                case EXISTS: resource = R.string.ide_transfer_exists; break;
                case PROJECT: resource = R.string.ide_transfer_project; break;
                case CHANGED: resource = R.string.ide_transfer_changed; break;
                default: resource = R.string.ide_transfer_invalid;
            }
            return context.getString(resource) + (error.getMessage() == null ? "" : "\n" + error.getMessage());
        }
        return error.getMessage() == null ? context.getString(R.string.ide_io_error) : error.getMessage();
    }
}
