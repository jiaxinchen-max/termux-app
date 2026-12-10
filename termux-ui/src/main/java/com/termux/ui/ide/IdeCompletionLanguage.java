package com.termux.ui.ide;

import android.os.Bundle;
import io.github.rosemoe.sora.lang.EmptyLanguage;
import io.github.rosemoe.sora.lang.completion.*;
import io.github.rosemoe.sora.text.*;
import io.github.rosemoe.sora.widget.CodeEditor;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Native work finishes before Sora's short publisher thread is started. */
final class IdeCompletionLanguage extends EmptyLanguage {
    private final io.github.rosemoe.sora.widget.SymbolPairMatch symbolPairs;
    IdeCompletionLanguage(boolean java) {
        symbolPairs = java ? new io.github.rosemoe.sora.widget.SymbolPairMatch.DefaultSymbolPairs()
            : new io.github.rosemoe.sora.widget.SymbolPairMatch();
        // Pinned Sora requires an explicit hook for bracket completion. Use the same
        // pairs for shortcut keys and IME input, including C/C++; keep comparisons literal.
        for (String pair : new String[]{"()", "{}", "[]"})
            symbolPairs.putPair(pair.charAt(0), new io.github.rosemoe.sora.widget.SymbolPairMatch.SymbolPair(
                pair.substring(0, 1), pair.substring(1), new io.github.rosemoe.sora.widget.SymbolPairMatch.SymbolPair.SymbolPairEx() {
                    @Override public boolean shouldDoAutoSurround(Content content) {
                        return content.getCursor().isSelected();
                    }
                }));
    }
    @Override public io.github.rosemoe.sora.widget.SymbolPairMatch getSymbolPairs() { return symbolPairs; }
    boolean softTabs = true;
    boolean applying;
    com.termux.ide.plugin.api.IndentSyntaxPlugin indentation;
    String indentFilename;
    int tabWidth = 4;
    @Override public int getIndentAdvance(ContentReference content, int line, int column) { return queryIndent(content,line,column); }
    @Override public int getIndentAdvance(ContentReference content, int line, int column, int spaces, int tabs) { return queryIndent(content,line,column); }
    private int queryIndent(ContentReference content,int line,int column) {
        if(indentation==null || content.length()>128 * 1024)return 0;
        try { return indentation.indentAdvance(indentFilename,content.toString(),content.getCharIndex(line,column),tabWidth); }
        catch(Exception|LinkageError unavailable) { indentation=null;return 0; }
    }
    io.github.rosemoe.sora.lang.smartEnter.NewlineHandler[] newlines = new io.github.rosemoe.sora.lang.smartEnter.NewlineHandler[0];
    @Override public io.github.rosemoe.sora.lang.smartEnter.NewlineHandler[] getNewlineHandlers() { return newlines; }
    private volatile List<CompletionItem> items = Collections.emptyList();
    private volatile int offset = -1;
    @Override public boolean useTab() { return !softTabs; }
    void clear() { offset = -1; items = Collections.emptyList(); }
    void offer(IdeCompletionSnapshot snapshot, List<IdeCompletionSnapshot.Edit> edits, BooleanSupplier current) {
        List<CompletionItem> next = new ArrayList<>();
        for (IdeCompletionSnapshot.Edit edit : edits) next.add(new IdeCompletionItem(edit) {
            @Override public void performCompletion(CodeEditor editor, Content content, int line, int column) {
                // Sora calls on the UI thread. Recheck the complete workspace receipt at selection time.
                boolean valid = current.getAsBoolean();
                if (!editor.isEditable() || editor.getCursor().isSelected() || !valid
                        || editor.getCursor().getLeft() != snapshot.offset || !content.toString().equals(snapshot.sources.text)) {
                    android.util.Log.d("IdeCompletion", "Skipped stale completion: editable=" + editor.isEditable()
                        + ", selected=" + editor.getCursor().isSelected() + ", current=" + valid
                        + ", sameOffset=" + (editor.getCursor().getLeft() == snapshot.offset)
                        + ", sameText=" + content.toString().equals(snapshot.sources.text));
                    return;
                }
                apply(editor, edit);
            }
        });
        items = Collections.unmodifiableList(next); offset = snapshot.offset;
    }
    void apply(CodeEditor editor, IdeCompletionSnapshot.Edit edit) {
        applying = true; Content content = editor.getText(); content.beginBatchEdit();
        try {
            clear(); content.replace(edit.start, edit.end, edit.name);
            if (edit.importOffset >= 0) {
                CharPosition imported = content.getIndexer().getCharPosition(edit.importOffset);
                content.insert(imported.line, imported.column, edit.importText);
            }
            if (edit.call != null) {
                editor.getSnippetController().startSnippet(edit.caret(), edit.call.snippet(), "");
            } else {
                CharPosition cursor = content.getIndexer().getCharPosition(edit.caret());
                editor.setSelection(cursor.line, cursor.column);
            }
        } finally { content.endBatchEdit(); applying = false; }
    }
    void applyImport(IdeCodeEditor editor, IdeCompletionSnapshot.Edit edit) {
        if (edit.importOffset < 0) throw new IllegalArgumentException("Missing import edit");
        int left = editor.getSelectionStart(), right = editor.getCursor().getRight();
        applying = true; Content content = editor.getText(); content.beginBatchEdit();
        try {
            clear();
            CharPosition position = content.getIndexer().getCharPosition(edit.importOffset);
            content.insert(position.line, position.column, edit.importText);
            editor.restoreSelection(left + (left >= edit.importOffset ? edit.importText.length() : 0),
                right + (right >= edit.importOffset ? edit.importText.length() : 0));
        } finally { content.endBatchEdit(); applying = false; }
    }
    void applyImportAction(IdeCodeEditor editor, IdeImportAction.Plan plan) {
        if (!plan.matches(editor.getText())) throw new IllegalStateException("Import action document changed");
        if (!plan.changed()) return;
        int left = editor.getSelectionStart(), right = editor.getCursor().getRight();
        applying = true; Content content = editor.getText(); content.beginBatchEdit();
        try {
            clear(); content.replace(plan.start, plan.end, plan.replacement);
            editor.restoreSelection(plan.map(left), plan.map(right));
        } finally { content.endBatchEdit(); applying = false; }
    }
    @Override public void requireAutoComplete(ContentReference content, CharPosition position,
            CompletionPublisher publisher, Bundle arguments) {
        if (position.index != offset) return;
        publisher.addItems(items);
    }
    @Override public void destroy() { clear(); indentation=null; newlines = new io.github.rosemoe.sora.lang.smartEnter.NewlineHandler[0]; }
}
