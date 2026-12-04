package com.termux.ui.ide;

import java.io.*;
import java.util.*;
import org.json.*;

/** Immutable source/version receipt; contains no retained Document, Content or View references. */
public final class IdeDiagnosticsSnapshot {
    public final File project, file;
    public final String text;
    public final long version;
    private final Map<String, String> texts = new LinkedHashMap<>();
    private final Set<String> readonly = new HashSet<>(), resourceDrafts = new HashSet<>();
    private final Map<String, Long> versions = new LinkedHashMap<>();
    public IdeDiagnosticsSnapshot(File project, File file, IdeEditorSession session) throws IOException {
        this.project = project; this.file = file.getAbsoluteFile();
        IdeEditorSession.Document active = session.documents.get(this.file.getPath());
        if (active == null) throw new IOException("No active document");
        text = active.text; version = active.version;
        for (Map.Entry<String, IdeEditorSession.Document> entry : session.documents.entrySet()) {
            if (entry.getValue().dependencySource != null) readonly.add(entry.getKey());
            else if(entry.getValue().dirty())resourceDrafts.add(entry.getKey());
            texts.put(entry.getKey(), entry.getValue().text); versions.put(entry.getKey(), entry.getValue().version);
        }
    }
    private IdeDiagnosticsSnapshot(IdeDiagnosticsSnapshot original, String replacement) {
        project = original.project;
        file = original.file;
        text = replacement;
        version = original.version;
        texts.putAll(original.texts);
        texts.put(file.getPath(), replacement);
        readonly.addAll(original.readonly);
        resourceDrafts.addAll(original.resourceDrafts);
        versions.putAll(original.versions);
    }
    IdeDiagnosticsSnapshot withActiveText(String replacement) {
        return new IdeDiagnosticsSnapshot(this, replacement);
    }
    boolean hasDraft(File file) { return resourceDrafts.contains(file.getAbsolutePath()); }
    /** Resource reads overlay only unsaved editable documents captured with this receipt. */
    String resourceText(File file)throws IOException {
        String canonical=file.getCanonicalPath();
        for(Map.Entry<String,String> entry:texts.entrySet())if(resourceDrafts.contains(entry.getKey())&&new File(entry.getKey()).getCanonicalPath().equals(canonical))return entry.getValue();
        return null;
    }
    boolean manifestDraftUnder(File directory)throws IOException{
        String root=directory.getCanonicalPath()+File.separator;
        for(String path:resourceDrafts){File file=new File(path);if(file.getName().equals("AndroidManifest.xml")&&file.getCanonicalPath().startsWith(root))return true;}
        return false;
    }
    public boolean matches(File current, IdeEditorSession session) {
        if (current == null || !file.equals(current.getAbsoluteFile()) || texts.size() != session.documents.size()) return false;
        for (Map.Entry<String, String> entry : texts.entrySet()) {
            IdeEditorSession.Document document = session.documents.get(entry.getKey());
            if (document == null || document.version != versions.get(entry.getKey()) || !document.text.equals(entry.getValue())
                    || document.buffer != null && !document.buffer.toString().equals(entry.getValue())) return false;
        }
        return true;
    }
    public JSONArray documents() throws JSONException {
        JSONArray result = new JSONArray();
        for (Map.Entry<String, String> entry : texts.entrySet()) if (!readonly.contains(entry.getKey())) result.put(new JSONObject().put("file", entry.getKey()).put("text", entry.getValue()));
        return result;
    }
}
