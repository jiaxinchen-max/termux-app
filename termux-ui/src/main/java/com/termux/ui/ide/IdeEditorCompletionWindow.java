package com.termux.ui.ide;

import io.github.rosemoe.sora.widget.component.EditorAutoCompletion;

/** Fits suggestions to the visible editor area without resizing its document layout. */
final class IdeEditorCompletionWindow extends EditorAutoCompletion {
    private final IdeCodeEditor editor;
    private final boolean nativeCode;
    IdeEditorCompletionWindow(IdeCodeEditor editor, boolean nativeCode) {
        super(editor);
        this.editor = editor;
        this.nativeCode = nativeCode;
    }
    @Override public boolean checkNoCompletion() {
        // Clangd can return semantic candidates before the editor has local syntax styles.
        return (!nativeCode || getEditor().getStyles() != null) && super.checkNoCompletion();
    }
    @Override public void updateCompletionWindowPosition(boolean scrollEditor) {
        super.updateCompletionWindowPosition(scrollEditor);
        if (editor==null || editor.visibleTop()<=0 && editor.visibleBottom()>=editor.getHeight()) return;
        int inset=Math.round(4*editor.getDpUnit());
        android.graphics.Rect caret=editor.imeAnchor();
        int below=editor.visibleBottom()-caret.bottom-inset;
        int above=caret.top-editor.visibleTop()-inset;
        boolean placeBelow=below>=Math.round(100*editor.getDpUnit()) || below>=above;
        int space=Math.max(0,placeBelow?below:above);
        int height=Math.min(Math.round(200*editor.getDpUnit()),space);
        if (height<=0) { hide(); return; }
        setMaxHeight(height);
        int width=Math.min(editor.getWidth()-inset*2,Math.round(300*editor.getDpUnit()));
        int windowHeight=Math.max(1,Math.min(getHeight(),height));
        int y=placeBelow?caret.bottom+inset:caret.top-windowHeight-inset;
        setSize(Math.max(1,width),windowHeight);
        setLocationAbsolutely(inset,Math.max(editor.visibleTop(),y));
    }
}
