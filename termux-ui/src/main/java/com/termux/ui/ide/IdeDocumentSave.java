package com.termux.ui.ide;

import android.util.AtomicFile;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Retains the receipt for a save across Activity replacement. Only the completed writes update baselines. */
public final class IdeDocumentSave {
    private static final class Change {
        final String text;
        final String replacedBaseline;

        Change(IdeEditorSession.Document document) {
            text = document.text;
            replacedBaseline = document.wasReplaced() ? document.saved : null;
        }
    }

    private final File project;
    private final Map<String, Change> changes = new LinkedHashMap<>();
    private final Map<String, String> written = new LinkedHashMap<>();
    public volatile boolean done;
    public Exception failure;

    public IdeDocumentSave(File project, IdeEditorSession session, Collection<String> paths) {
        this.project = project;
        for (String path : paths) {
            IdeEditorSession.Document document = session.documents.get(path);
            if (document != null && document.dirty()) changes.put(path, new Change(document));
        }
    }

    public boolean isEmpty() { return changes.isEmpty(); }

    public void execute(IdeWorkspace workspace) {
        try {
            for (Map.Entry<String, Change> entry : changes.entrySet()) verify(entry);
            for (Map.Entry<String, Change> entry : changes.entrySet()) {
                verify(entry);
                File file = new File(entry.getKey());
                File checked = workspace.checked(file);
                if (entry.getValue().replacedBaseline != null && !file.equals(checked))
                    throw new IdeProjectReplacement.ChangedException();
                AtomicFile target = new AtomicFile(checked);
                byte[] expected = entry.getValue().text.getBytes(StandardCharsets.UTF_8);
                FileOutputStream output = null;
                try {
                    output = target.startWrite();
                    output.write(expected);
                    target.finishWrite(output);
                } catch (IOException failure) {
                    target.failWrite(output);
                    throw failure;
                }
                // Framework AtomicFile can log a failed rename without throwing.
                try (DataInputStream input = new DataInputStream(target.openRead())) {
                    byte[] actual = new byte[expected.length];
                    input.readFully(actual);
                    if (!Arrays.equals(expected, actual) || input.read() != -1)
                        throw new IOException("Cannot verify saved file " + file.getName());
                }
                written.put(entry.getKey(), entry.getValue().text);
            }
        } catch (Exception error) {
            failure = error;
        } finally {
            done = true;
        }
    }

    private void verify(Map.Entry<String, Change> entry) throws IOException {
        String baseline = entry.getValue().replacedBaseline;
        if (baseline != null) IdeProjectReplacement.requireUnchangedForSave(project, new File(entry.getKey()), baseline);
    }

    public void applyTo(IdeEditorSession session) {
        for (Map.Entry<String, String> entry : written.entrySet()) {
            IdeEditorSession.Document document = session.documents.get(entry.getKey());
            if (document != null) document.markSaved(entry.getValue());
        }
    }
}
