package com.termux.ui.ide;

import io.github.rosemoe.sora.text.Content;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

/** View-independent drafts: changing tabs never writes a file or loses another draft. */
public final class IdeEditorSession {
    public com.termux.ui.ide.agent.IdeAgentWorkspace agents;
    public boolean agentTabOpen, agentTabSelected;
    public String agentSelection;
    public void selectAgentTab(){agentTabOpen=true;agentTabSelected=true;}
    public void closeAgentTab(){agentTabOpen=false;agentTabSelected=false;}
    public static final int MAX_DOCUMENTS = 12;
    static final int MAX_RETAINED_DOCUMENTS = MAX_DOCUMENTS + IdeProjectSearch.MAX_RESULTS;
    static final int MAX_REPLACEMENT_CHARS = IdeProjectSearch.MAX_BYTES / 2;
    public static final class Document {
        public String text, saved;
        public final IdeDependencySource dependencySource;
        public int cursor, scroll, scrollX;
        public int selectionEnd = -1;
        public boolean revealCursor;
        public long version;
        public final IdeSearchState search = new IdeSearchState();
        private final Object identity = new Object();
        private boolean reviewOnly;
        private List<String> deferredReplacements;
        private String deferredRedo;
        private Content replacementBuffer;
        private long replacementBufferVersion;
        private boolean replaced;
        // Content owns undo history, but no Activity/View reference after editor.release().
        public Content buffer;
        public Document(String text, String saved) { this(text, saved, null); }
        public Document(String text, String saved, IdeDependencySource source) {
            dependencySource = source; this.text = source == null ? text : source.text; this.saved = source == null ? saved : source.text;
        }
        public boolean dirty() { return dependencySource == null && !text.equals(saved); }
        public boolean isReviewOnly() { return reviewOnly; }
        public boolean wasReplaced() { return replaced; }
        public void markSaved(String value) { saved = value; replaced = false; }

        /** Materialize a closed draft only when its editor is requested. */
        public CharSequence editorText() {
            if (dependencySource != null) {
                if (buffer == null) buffer = IdeEditorBuffer.forReadonlySource(dependencySource.text);
                return buffer;
            }
            if (deferredReplacements != null) {
                buffer = new IdeEditorBuffer(deferredReplacements.get(0));
                for (int i = 1; i < deferredReplacements.size(); i++)
                    replaceBuffer(deferredReplacements.get(i));
                replaceBuffer(text);
                deferredReplacements = null;
            }
            if (deferredRedo != null) {
                if (buffer == null) buffer = new IdeEditorBuffer(text);
                replaceBuffer(deferredRedo);
                buffer.undo();
                deferredRedo = null;
            }
            return buffer == null ? text : buffer;
        }
        private void replaceBuffer(String after) {
            // End any carried IME group so the project edit always records its own undo action.
            buffer.resetBatchEdit();
            buffer.beginBatchEdit();
            buffer.endBatchEdit();
            buffer.beginBatchEdit();
            try { buffer.replace(0, buffer.length(), after); }
            finally { buffer.endBatchEdit(); }
            replacementBuffer = buffer;
            replacementBufferVersion = buffer.getDocumentVersion();
        }
        private void replace(String after) {
            if (buffer == null && reviewOnly) {
                if (deferredReplacements == null) deferredReplacements = new ArrayList<>();
                deferredReplacements.add(text);
                deferredRedo = null;
            } else {
                editorText();
                if (buffer == null) buffer = new IdeEditorBuffer(text);
                replaceBuffer(after);
            }
            text = after;
            replaced = true;
        }
        private boolean canUndoReplacement() {
            if (buffer == null) return deferredReplacements != null && !deferredReplacements.isEmpty();
            return buffer == replacementBuffer && buffer.getDocumentVersion() == replacementBufferVersion
                && buffer.canUndo() && buffer.toString().equals(text);
        }
        private void undoReplacement() {
            if (buffer == null) {
                deferredRedo = text;
                text = deferredReplacements.remove(deferredReplacements.size() - 1);
                if (deferredReplacements.isEmpty()) deferredReplacements = null;
            } else {
                buffer.undo();
                text = buffer.toString();
            }
            replacementBuffer = null;
            replaced = true;
            version++;
        }
        private long replacementChars() {
            long count = replaced && dirty() ? (long)text.length() + saved.length() : 0;
            if (deferredReplacements != null) for (String previous : deferredReplacements) count += previous.length();
            if (deferredRedo != null) count += deferredRedo.length();
            return count;
        }
    }
    private static final class ReplacementUndo {
        final String path, after;
        final Object identity;
        final long expectedVersion;
        final int cursor, selectionEnd;

        ReplacementUndo(String path, Document document, String after) {
            this.path = path;
            this.after = after;
            identity = document.identity;
            expectedVersion = document.version + 1;
            cursor = document.cursor;
            selectionEnd = document.selectionEnd;
        }
    }
    public final LinkedHashMap<String, Document> documents = new LinkedHashMap<>();
    public final LinkedHashSet<String> expanded = new LinkedHashSet<>();
    public final IdeNavigationHistory navigation = new IdeNavigationHistory();
    public IdeFileMutation fileMutation;
    public IdeProjectTransferTask projectTransfer;
    public String requestedProjectExport;
    public String pendingProjectImportUri, pendingProjectImportName;
    public boolean pendingProjectImportZip;
    public String saveThenExport;
    public String confirmProjectExport;
    public boolean recoverProjectTransfers;
    public IdeDocumentSave pendingSave;
    public IdeProjectClose projectClose;
    // Retained only across configuration changes; never persisted as permission to exit.
    public boolean appExitDispatched;
    public RuntimeException appExitFailure;
    public final List<IdeProjectClose.Cleanup> pendingCloseResources = new ArrayList<>();
    public String runLogSession;
    public IdeLayoutDesigner.Pending layoutDesign;
    public IdeLinuxUiDesigner.Pending linuxUiDesign;
    public final IdeTerminalSessions terminals = new IdeTerminalSessions();
    public final IdeRunLogPanel.State runLogState = new IdeRunLogPanel.State();
    public IdeJobStore.LogPosition clearedBuildLog;
    public String active;
    public boolean treeVisible = true;
    private final List<ReplacementUndo> lastReplacement = new ArrayList<>();
    public int tabCount() {
        int count = 0;
        for (Document document : documents.values()) if (!document.isReviewOnly()) count++;
        return count;
    }
    public List<String> reviewPaths() {
        List<String> paths = new ArrayList<>();
        for (java.util.Map.Entry<String, Document> entry : documents.entrySet())
            if (entry.getValue().isReviewOnly()) paths.add(entry.getKey());
        return paths;
    }
    public void selectDocument(String path, Document document) {
        agentTabSelected=false;
        if (document.isReviewOnly() && tabCount() < MAX_DOCUMENTS) document.reviewOnly = false;
        documents.put(path, document);
        active = path;
    }
    public boolean dirty() {
        for (Document document : documents.values()) if (document.dirty()) return true;
        return false;
    }
    /** Call after releasing the editor; retained documents keep their buffers and undo history. */
    public void closeDocuments(java.util.Collection<String> paths) {
        for (String path : paths) documents.remove(path);
        if (!documents.containsKey(active)) {
            active = null;
            for (java.util.Map.Entry<String, Document> entry : documents.entrySet()) {
                if (!entry.getValue().isReviewOnly()) { active = entry.getKey(); break; }
            }
            if (active == null && !documents.isEmpty()) active = documents.keySet().iterator().next();
        }
        if (documents.isEmpty()) {
            lastReplacement.clear();
            navigation.clear();
        }
    }
    public java.util.Map<java.io.File, IdeProjectReplacement.Draft> replacementDrafts() {
        java.util.Map<java.io.File, IdeProjectReplacement.Draft> result = new LinkedHashMap<>();
        for (java.util.Map.Entry<String, Document> entry : documents.entrySet()) {
            Document value = entry.getValue();
            if (value.dependencySource != null) continue;
            result.put(new java.io.File(entry.getKey()), new IdeProjectReplacement.Draft(value.text, value.saved, value.version));
        }
        return result;
    }
    public void requireProjectReplacement(IdeProjectReplacement.Plan plan) throws java.io.IOException {
        int size = documents.size();
        long chars = 0;
        for (Document document : documents.values()) chars += document.replacementChars();
        for (IdeProjectReplacement.Entry entry : plan.entries) {
            Document current = documents.get(entry.file.getPath());
            if (entry.draft == null) {
                if (current != null) throw new IdeProjectReplacement.ChangedException();
                size++;
            } else if (current == null || current.version != entry.draft.version || !current.text.equals(entry.before)
                || !current.saved.equals(entry.draft.saved) || current.buffer != null && !current.buffer.toString().equals(entry.before))
                throw new IdeProjectReplacement.ChangedException();
            chars += (long)entry.before.length() + entry.after.length();
        }
        if (size > MAX_RETAINED_DOCUMENTS || chars > MAX_REPLACEMENT_CHARS)
            throw new IdeProjectReplacement.LimitException(true);
    }
    /** Call on the UI thread after releasing the active editor and validating all target files. */
    public void applyProjectReplacement(IdeProjectReplacement.Plan plan) throws java.io.IOException {
        applyReplacement(plan, true);
    }
    public void applySourceEdit(IdeProjectReplacement.Plan plan) throws java.io.IOException {
        applyReplacement(plan, false);
    }
    private void applyReplacement(IdeProjectReplacement.Plan plan, boolean remember) throws java.io.IOException {
        requireProjectReplacement(plan);
        if (plan.entries.isEmpty()) return;
        if (remember) lastReplacement.clear();
        int tabs = tabCount();
        for (IdeProjectReplacement.Entry entry : plan.entries) {
            Document current = documents.get(entry.file.getPath());
            if (current == null) {
                current = new Document(entry.before, entry.savedText());
                current.reviewOnly = tabs >= MAX_DOCUMENTS;
                if (!current.reviewOnly) tabs++;
                documents.put(entry.file.getPath(), current);
            }
            if (remember) lastReplacement.add(new ReplacementUndo(entry.file.getPath(), current, entry.after));
            current.replace(entry.after);
            current.version++;
            current.cursor = Math.max(0, Math.min(current.cursor, entry.after.length()));
            current.selectionEnd = current.cursor;
        }
        if (active == null) active = plan.entries.get(0).file.getPath();
    }
    public boolean hasProjectReplacementUndo() { return !lastReplacement.isEmpty(); }

    public void requireProjectReplacementUndo() throws IdeProjectReplacement.ChangedException {
        for (ReplacementUndo item : lastReplacement) {
            Document document = documents.get(item.path);
            if (document == null || document.identity != item.identity || document.version != item.expectedVersion
                    || !document.text.equals(item.after) || !document.canUndoReplacement())
                throw new IdeProjectReplacement.ChangedException();
        }
    }
    public int undoProjectReplacement() throws IdeProjectReplacement.ChangedException {
        requireProjectReplacementUndo();
        int count = lastReplacement.size();
        for (ReplacementUndo item : lastReplacement) {
            Document document = documents.get(item.path);
            document.undoReplacement();
            document.cursor = item.cursor;
            document.selectionEnd = item.selectionEnd;
        }
        lastReplacement.clear();
        return count;
    }
    public int dirtyWithin(IdeFileActions.Plan plan) {
        int count = 0;
        for (java.util.Map.Entry<String, Document> entry : documents.entrySet())
            if (plan.contains(entry.getKey()) && entry.getValue().dirty()) count++;
        return count;
    }
    public void requireRenameAvailable(IdeFileActions.Plan plan, String name) throws java.io.IOException {
        String destination = plan.target(name).getPath();
        for (String path : documents.keySet()) if (plan.contains(path)) {
            String next = destination + path.substring(plan.source.getPath().length());
            if (!next.equals(path) && documents.containsKey(next) && !plan.contains(next))
                throw new java.io.IOException("Destination has an open draft");
        }
    }
    public void applyFileMutation(IdeFileActions.Result result) {
        LinkedHashMap<String, Document> changed = new LinkedHashMap<>();
        for (java.util.Map.Entry<String, Document> entry : documents.entrySet()) {
            String next = result.map(entry.getKey());
            if (next != null) {
                if (!next.equals(entry.getKey())) entry.getValue().version++;
                changed.put(next, entry.getValue());
            }
        }
        documents.clear(); documents.putAll(changed);
        LinkedHashSet<String> folders = new LinkedHashSet<>();
        for (String path : expanded) { String next = result.map(path); if (next != null) folders.add(next); }
        expanded.clear(); expanded.addAll(folders);
        active = result.map(active);
        if (active == null && !documents.isEmpty()) active = documents.keySet().iterator().next();
        navigation.applyFileMutation(result);
    }
    public void discard() {
        lastReplacement.clear();
        for (Document document : documents.values()) {
            document.text = document.saved;
            document.buffer = null;
            document.deferredReplacements = null;
            document.deferredRedo = null;
            document.replacementBuffer = null;
            document.replaced = false;
        }
    }
}
