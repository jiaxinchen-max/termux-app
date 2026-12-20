package com.termux.ui.ide;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.text.InputType;
import android.util.TypedValue;
import android.view.KeyEvent;
import io.github.rosemoe.sora.widget.CodeEditor;
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion;

/** Host configuration for the exact Sora editor revision used by AndroidIDE. */
public final class IdeCodeEditor extends CodeEditor {
    private android.graphics.Point pendingScroll;
    private java.util.ArrayDeque<Runnable> layoutActions;
    private volatile boolean layoutReady;
    private boolean released;
    private int visibleTop, visibleBottom = Integer.MAX_VALUE;
    public int visibleTop() { return visibleTop; }
    public int visibleBottom() { return Math.min(getHeight(), visibleBottom); }
    public void visibleContent(int top, int bottom) {
        if (visibleTop == top && visibleBottom == bottom) return;
        visibleTop = top; visibleBottom = bottom;
        EditorAutoCompletion popup = getComponent(EditorAutoCompletion.class);
        if (popup.isShowing()) popup.updateCompletionWindowPosition(false);
        if (signatureWindow != null) signatureWindow.reposition();
    }
    private boolean softTabs = true;
    private IdeCompletionLanguage completionLanguage;
    private boolean deletionHadCompletion;
    private boolean committingText;
    private boolean resizing;
    private boolean commentingLines;
    private IdeEditorFolding folding;
    private boolean foldingFile;
    private String syntaxEngine = "lexical";
    public String getSyntaxEngine() { return syntaxEngine; }
    void setSyntaxEngine(String engine) { syntaxEngine = engine; }
    boolean usesTabs() { return !softTabs; }
    void setSyntaxNewlines(io.github.rosemoe.sora.lang.smartEnter.NewlineHandler[] handlers) {
        completionLanguage.newlines = handlers == null ? new io.github.rosemoe.sora.lang.smartEnter.NewlineHandler[0] : handlers;
    }
    void setSyntaxIndentation(com.termux.ide.plugin.api.IndentSyntaxPlugin plugin,String filename) {
        completionLanguage.indentation=plugin;completionLanguage.indentFilename=filename;
    }
    private final android.os.Handler colorHandler=new android.os.Handler(android.os.Looper.getMainLooper());
    private java.util.concurrent.Future<?> colorLoad;
    private int colorGeneration;
    private String appliedColorScheme="";
    private boolean colorSchemeLoading;
    private IdeEditorColors.Palette syntaxPalette;
    IdeEditorColors.Palette getSyntaxPalette(){return syntaxPalette;}
    private IdeSignatureWindow signatureWindow;
    private java.util.ArrayDeque<Runnable> pendingEdits;
    public IdeCodeEditor(Context context) { this(context, null); }
    public IdeCodeEditor(Context context, String filename) {
        super(context);
        foldingFile = IdeFoldRegions.supported(filename);
        folding = new IdeEditorFolding(this);
        setTypefaceText(Typeface.MONOSPACE);
        setLineNumberEnabled(true);
        setLineNumberMarginLeft(2 * getDpUnit());
        setDividerMargin(2 * getDpUnit(), 2 * getDpUnit());
        setUndoEnabled(true);
        // Keep code and identifiers out of keyboard fullscreen/personalized learning.
        getProps().disallowSuggestions = true;
        getProps().allowFullscreen = false;
        completionLanguage = new IdeCompletionLanguage(filename != null && filename.endsWith(".java"));
        setEditorLanguage(completionLanguage);
        replaceComponent(EditorAutoCompletion.class, new IdeEditorCompletionWindow(this,
            filename != null && IdeClangdNavigation.supports(new java.io.File(filename))));
        getComponent(io.github.rosemoe.sora.widget.component.EditorAutoCompletion.class).setAdapter(new IdeCompletionAdapter());
        clearCompletions();
        reloadSettings();
        com.termux.floatingime.AppKeyboard.bind(this,new com.termux.floatingime.AppKeyboard.Provider() {
            public android.view.inputmethod.InputConnection connect(android.view.inputmethod.EditorInfo info) {
                final Object document=getText();
                android.view.inputmethod.InputConnection delegate=onCreateInputConnection(info);
                // visiblePassword is an editor compatibility preference, never password semantics.
                info.inputType=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
                return new android.view.inputmethod.InputConnectionWrapper(delegate,false) {
                    private boolean valid(){return !released&&isEditable()&&document==getText()&&hasFocus();}
                    public boolean commitText(CharSequence text,int cursor){return valid()&&super.commitText(text,cursor);}
                    public boolean sendKeyEvent(android.view.KeyEvent event){return valid()&&super.sendKeyEvent(event);}
                    public boolean deleteSurroundingText(int before,int after){return valid()&&super.deleteSurroundingText(before,after);}
                };
            }
            public boolean current(){return !released&&isEditable();}
            public boolean automatic(){return IdeEditorSettings.load(getContext()).softKeyboard;}
            public void systemInput(boolean enabled){setSoftKeyboardEnabled(enabled&&IdeEditorSettings.load(getContext()).softKeyboard);}
        });
    }
    private java.util.Map<Integer,String> debugLines=java.util.Collections.emptyMap();
    private int executionLine=-1;
    private java.util.function.IntConsumer toggleBreakpoint;
    private final android.graphics.Paint debugPaint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    public void debugGutter(java.util.function.IntConsumer toggle) {
        toggleBreakpoint=toggle;
        subscribeEvent(io.github.rosemoe.sora.event.ClickEvent.class,(event,unsubscribe)->{
            float x=event.getX()+(isLineNumberPinned()?0:getOffsetX());
            if(toggleBreakpoint!=null&&x>=0&&x<debugGutterWidth()) {event.intercept();toggleBreakpoint.accept(event.getLine()+1);}
        });
        requestLayout();invalidate();
    }
    float debugGutterWidth(){return toggleBreakpoint==null||!isLineNumberEnabled()?0:12*getDpUnit();}
    float numberGutterWidth(){return super.measureLineNumber();}
    float foldingGutterStart(){return debugGutterWidth()+numberGutterWidth();}
    @Override public float measureLineNumber(){return isLineNumberEnabled()?foldingGutterStart()+(folding==null?0:folding.width()):0;}
    @Override protected io.github.rosemoe.sora.widget.EditorRenderer onCreateRenderer(){return new GutterRenderer(this);}
    /** Keep upstream backgrounds/divider/sticky rows, but draw digits only in their own column. */
    private static final class GutterRenderer extends io.github.rosemoe.sora.widget.EditorRenderer {
        private final IdeCodeEditor host;
        GutterRenderer(IdeCodeEditor host){super(host);this.host=host;}
        @Override protected void drawLineNumber(android.graphics.Canvas canvas,int line,int row,float offset,float width,int color){
            float breakpoint=host.debugGutterWidth(),fold=host.folding==null?0:host.folding.width();
            super.drawLineNumber(canvas,line,row,offset+breakpoint,Math.max(0,width-breakpoint-fold),color);
        }
    }
    public void debugLines(java.util.Map<Integer,String> points,int execution){debugLines=new java.util.HashMap<>(points);executionLine=execution;invalidate();}
    @Override protected void onDraw(android.graphics.Canvas canvas) {
        super.onDraw(canvas);if(!isLineNumberEnabled())return;if(folding!=null)folding.draw(canvas);if(toggleBreakpoint==null)return;
        float width=debugGutterWidth(),x=width/2-(isLineNumberPinned()?0:getOffsetX());
        if(executionLine>0&&executionLine<=getText().getLineCount()) {
            float y=getCharOffsetY(executionLine-1,0);debugPaint.setColor(0x334da6ff);canvas.drawRect(0,y-getRowHeight(),getWidth(),y,debugPaint);
        }
        for(java.util.Map.Entry<Integer,String> point:debugLines.entrySet()) {
            int line=point.getKey();if(line<1||line>getText().getLineCount())continue;
            float y=getCharOffsetY(line-1,0)-getRowHeight()/2f;if(y < -getRowHeight()||y>getHeight()+getRowHeight())continue;
            String state=point.getValue();debugPaint.setColor(state.startsWith("verified")?0xffef5350:state.equals("disabled")?0xff888888:0xffeea74b);
            debugPaint.setStyle(state.startsWith("verified")?android.graphics.Paint.Style.FILL:android.graphics.Paint.Style.STROKE);debugPaint.setStrokeWidth(2*getResources().getDisplayMetrics().density);
            canvas.drawCircle(x,y,width*.28f,debugPaint);debugPaint.setStyle(android.graphics.Paint.Style.FILL);
        }
    }
    public void reloadSettings() {
        IdeEditorSettings settings = IdeEditorSettings.load(getContext());
        if (folding != null) folding.configure(foldingFile && settings.folding, settings.collapseComments);
        setSoftKeyboardEnabled(settings.softKeyboard&&!com.termux.floatingime.KeyboardMode.builtIn(getContext()));
        int inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        if (settings.visiblePasswordInput) inputType |= InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
        if (getInputType() != inputType) setInputType(inputType);
        Typeface font = IdeEditorFont.load(getContext(), settings.customFont);
        if (!font.equals(getTypefaceText())) setTypefaceText(font);
        if (!font.equals(getTypefaceLineNumber())) setTypefaceLineNumber(font);
        softTabs = settings.softTabs;
        completionLanguage.softTabs = softTabs;
        completionLanguage.tabWidth = settings.tabWidth;
        // Keep code text at its own sp size while the IDE applies an interface-only scale.
        Context fontContext = getContext();
        float systemScale = fontContext.getApplicationContext().getResources().getConfiguration().fontScale;
        if (getResources().getConfiguration().fontScale != systemScale) {
            Configuration fontConfig = new Configuration();
            fontConfig.fontScale = systemScale;
            fontContext = fontContext.createConfigurationContext(fontConfig);
        }
        float px = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, settings.fontSize,
            fontContext.getResources().getDisplayMetrics());
        if (Math.abs(getTextSizePx() - px) > 0.01f) setTextSizePx(px);
        if (getTabWidth() != settings.tabWidth) setTabWidth(settings.tabWidth);
        setWordwrap(settings.wordwrap); setPinLineNumber(settings.pinLineNumbers);
        getProps().stickyScroll = settings.stickyScroll;
        setLigatureEnabled(settings.ligatures); setNonPrintablePaintingFlags(settings.whitespace);
        getComponent(io.github.rosemoe.sora.widget.component.Magnifier.class).setEnabled(settings.magnifier);
        getProps().useICULibToSelectWords = settings.useIcu;
        getProps().deleteEmptyLineFast = settings.deleteEmptyLines;
        getProps().deleteMultiSpaces = settings.deleteTabs ? -1 : 1;
        reloadColorScheme();
        invalidate();
    }
    public String appliedColorScheme(){return appliedColorScheme;}
    public boolean isColorSchemeLoading(){return colorSchemeLoading;}
    public void reloadColorScheme() {
        int generation=++colorGeneration;if(colorLoad!=null)colorLoad.cancel(true);
        syntaxPalette=null;setColorScheme(IdeEditorColors.defaults(getContext()));appliedColorScheme="";colorSchemeLoading=false;
        String key=IdeEditorSettings.load(getContext()).colorScheme;if(key.isEmpty())return;
        colorSchemeLoading=true;
        colorLoad=IdeEditorColors.readAsync(getContext(),key,palette->colorHandler.post(()->{
            if(!released&&generation==colorGeneration){colorSchemeLoading=false;if(palette!=null){syntaxPalette=palette;setColorScheme(palette.create());appliedColorScheme=palette.key;}}
        }));
    }
    public void clearCompletions() {
        if (getComponent(io.github.rosemoe.sora.widget.component.EditorAutoCompletion.class).isShowing())
            android.util.Log.d("IdeCompletion", "Cleared popup: editable=" + isEditable() + ", focus=" + hasFocus());
        if (completionLanguage != null) completionLanguage.clear();
        getComponent(io.github.rosemoe.sora.widget.component.EditorAutoCompletion.class).setEnabled(false);
    }
    public void applyCompletion(IdeCompletionSnapshot.Edit edit) { completionLanguage.apply(this, edit); }
    public void applyImport(IdeCompletionSnapshot.Edit edit) { completionLanguage.applyImport(this, edit); }
    public void applyImportAction(IdeImportAction.Plan plan) { completionLanguage.applyImportAction(this, plan); }
    public boolean isCommittingText() { return committingText; }
    public boolean isResizing() { return resizing; }
    public boolean isLayoutReady() { return !released && layoutReady && !resizing; }
    @Override public void commitText(CharSequence text, boolean autoIndent) {
        boolean previous = committingText; committingText = true;
        try { super.commitText(text, autoIndent); } finally { committingText = previous; }
    }
    public boolean isCompletionShowing() {
        return getComponent(io.github.rosemoe.sora.widget.component.EditorAutoCompletion.class).isShowing();
    }
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_TAB && event.hasNoModifiers() && isEditable()) {
            EditorAutoCompletion popup = getComponent(EditorAutoCompletion.class);
            if (popup.isShowing() && popup.getCurrentPosition() < 0) popup.moveDown();
        }
        return super.onKeyDown(keyCode, event);
    }
    public void showSignature(CharSequence text) {
        if (signatureWindow == null) signatureWindow = new IdeSignatureWindow(this);
        signatureWindow.display(text);
    }
    public void hideSignature() { if (signatureWindow != null) signatureWindow.dismiss(); }
    public boolean isSignatureShowing() { return signatureWindow != null && signatureWindow.isShowing(); }
    public boolean isApplyingCompletion() { return commentingLines || completionLanguage != null && completionLanguage.applying; }
    /** AndroidIDE CommentAction/UncommentAction semantics, with atomic capacity rejection. */
    public boolean commentLines(boolean remove) {
        if (!isEditable()) return false;
        io.github.rosemoe.sora.text.Content text = getText();
        int first = getCursor().getLeftLine(), last = getCursor().getRightLine();
        if (!remove && text.length() + 2 * (last - first + 1) > IdeEditorBuffer.MAX_LENGTH) return false;
        commentingLines = true;
        text.beginBatchEdit();
        try {
            for (int line = first; line <= last; line++) {
                if (!remove) text.insert(line, 0, "//");
                else {
                    String value = text.getLineString(line); int column = 0;
                    while (column < value.length() && (Character.isWhitespace(value.charAt(column))
                            || Character.isSpaceChar(value.charAt(column)))) column++;
                    if (value.startsWith("//", column)) text.delete(line, column, line, column + 2);
                }
            }
        } finally { text.endBatchEdit(); commentingLines = false; }
        return true;
    }
    public boolean deletionHadCompletion() { return deletionHadCompletion; }
    @Override public void afterDelete(io.github.rosemoe.sora.text.Content content, int startLine, int startColumn,
            int endLine, int endColumn, CharSequence deletedContent) {
        // Sora's own ContentChangeEvent listener can hide/restart the popup before
        // the host listener runs. Capture visibility before dispatching that event.
        boolean previous = deletionHadCompletion;
        deletionHadCompletion = completionLanguage != null
            && getComponent(io.github.rosemoe.sora.widget.component.EditorAutoCompletion.class).isShowing();
        try { super.afterDelete(content, startLine, startColumn, endLine, endColumn, deletedContent); }
        finally { deletionHadCompletion = previous; }
    }
    public void showCompletions(IdeCompletionSnapshot snapshot, java.util.List<IdeCompletionSnapshot.Edit> items,
            java.util.function.BooleanSupplier current) {
        clearCompletions();
        if (items.isEmpty() || !current.getAsBoolean()) return;
        completionLanguage.offer(snapshot, items, current);
        io.github.rosemoe.sora.widget.component.EditorAutoCompletion popup =
            getComponent(io.github.rosemoe.sora.widget.component.EditorAutoCompletion.class);
        // Pinned Sora clips a wide-screen cursor-following popup to zero width at
        // the right edge of a horizontally scrolled line. Use its existing centered mode.
        float dp = getDpUnit();
        boolean tight = getWidth() >= 500 * dp
            && updateCursorAnchor() + 20 * dp + Math.min(300 * dp, getWidth() / 2f) > getWidth();
        popup.setCompletionWndPositionMode(tight
            ? io.github.rosemoe.sora.widget.component.EditorAutoCompletion.WINDOW_POS_MODE_FULL_WIDTH_ALWAYS
            : io.github.rosemoe.sora.widget.component.EditorAutoCompletion.WINDOW_POS_MODE_AUTO);
        popup.setEnabledAnimation(false); popup.setEnabled(true); popup.requireCompletion();
    }
    @Override public void indentLines(boolean onlyIfSelected) {
        if (softTabs) { super.indentLines(onlyIfSelected); return; }
        if (!isEditable() || onlyIfSelected && !getCursor().isSelected()) return;
        // Pinned Sora's aligned-indent branch always inserts spaces. Adapt hard tabs here,
        // retaining its Content batch/undo handling and leaving the pinned source untouched.
        io.github.rosemoe.sora.text.Content text = getText();
        int start = getCursor().getLeftLine(), end = getCursor().getRightLine(), width = getTabWidth();
        text.beginBatchEdit();
        try {
            for (int line = start; line <= end; line++) {
                CharSequence value = text.getLine(line); int column = 0, spaces = 0;
                while (column < value.length() && (value.charAt(column) == ' ' || value.charAt(column) == '\t')) {
                    spaces += value.charAt(column) == '\t' ? width : 1; column++;
                }
                int next = (spaces / width + 1) * width;
                text.replace(line, 0, line, column, io.github.rosemoe.sora.text.TextUtils.createIndent(next, width, true));
            }
        } finally { text.endBatchEdit(); }
    }
    @Override public android.view.inputmethod.InputConnection onCreateInputConnection(
            android.view.inputmethod.EditorInfo attributes) {
        android.view.inputmethod.InputConnection connection = super.onCreateInputConnection(attributes);
        attributes.imeOptions |= android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        return connection;
    }
    @Override public void setText(CharSequence text) {
        com.termux.floatingime.AppKeyboard.invalidate(this);
        if (pendingEdits != null) pendingEdits.clear();
        if (layoutActions != null) layoutActions.clear();
        pendingScroll = null;
        if (folding != null) folding.reset();
        super.setText(text instanceof IdeEditorBuffer ? text : new IdeEditorBuffer(text));
    }
    @Override protected void createLayout(boolean clearWordwrapCache) {
        // Upstream sets its busy flag on a worker, after callers can already submit edits.
        layoutReady = false;
        io.github.rosemoe.sora.widget.IdeFoldLayout.unwrap(this);
        super.createLayout(clearWordwrapCache);
        if (folding != null && folding.width() > 0) io.github.rosemoe.sora.widget.IdeFoldLayout.attach(this,folding);
    }
    void setFoldRegions(java.util.List<IdeFoldRegions.Region> regions) { if(folding!=null)folding.regions(regions); }
    public boolean toggleFold(int line) { return folding!=null&&folding.toggle(line); }
    public boolean isLineFolded(int line) { return folding!=null&&folding.hidden(line); }
    @Override public void ensurePositionVisible(int line,int column,boolean noAnimation) {
        if(folding!=null)folding.reveal(line);super.ensurePositionVisible(line,column,noAnimation);
    }
    @Override public void setSelection(int line,int column,boolean visible,int cause) {
        if(folding!=null)folding.reveal(line);super.setSelection(line,column,visible,cause);
    }
    @Override public void setSelectionRegion(int leftLine,int leftColumn,int rightLine,int rightColumn,boolean visible,int cause) {
        if(folding!=null){folding.reveal(leftLine);folding.reveal(rightLine);}
        super.setSelectionRegion(leftLine,leftColumn,rightLine,rightColumn,visible,cause);
    }
    @Override public boolean isEditable() { return layoutReady && super.isEditable(); }
    public void whenReady(Runnable action) {
        if (released) return;
        if (isEditable()) action.run();
        else {
            if (pendingEdits == null) pendingEdits = new java.util.ArrayDeque<>();
            pendingEdits.add(action);
        }
    }
    public void whenLayoutReady(Runnable action) {
        if (released) return;
        if (viewportReady()) {
            action.run();
        } else {
            if (layoutActions == null) layoutActions = new java.util.ArrayDeque<>();
            layoutActions.add(action);
        }
    }
    @Override public void undo() { whenReady(() -> super.undo()); }
    @Override public void redo() { whenReady(() -> super.redo()); }
    @Override public void release() {
        released = true; colorGeneration++; colorSchemeLoading=false;if(colorLoad!=null)colorLoad.cancel(true);colorHandler.removeCallbacksAndMessages(null);
        if (signatureWindow != null) { signatureWindow.close(); signatureWindow = null; }
        if (pendingEdits != null) pendingEdits.clear();
        if (layoutActions != null) layoutActions.clear();
        super.release();
    }
    /** UTF16 offsets match document storage and Sora's indexer. */
    public android.graphics.Rect imeAnchor() {
        io.github.rosemoe.sora.text.CharPosition caret = getSelectingTarget();
        int line = caret.line, column = caret.column;
        int x = Math.round(getCharOffsetX(line, column)), bottom = Math.round(getCharOffsetY(line, column));
        return new android.graphics.Rect(x, bottom - getRowHeight(), x + 1, bottom);
    }
    public int getSelectionStart() { return getCursor().getLeft(); }
    public int length() { return getText().length(); }
    public void setSelection(int offset) {
        io.github.rosemoe.sora.text.CharPosition position = getText().getIndexer()
            .getCharPosition(Math.max(0, Math.min(offset, length())));
        setSelection(position.line, position.column);
    }
    public void restoreSelection(int start, int end) {
        io.github.rosemoe.sora.text.CharPosition left = getText().getIndexer().getCharPosition(Math.max(0, Math.min(start, length())));
        io.github.rosemoe.sora.text.CharPosition right = getText().getIndexer().getCharPosition(Math.max(left.index, Math.min(end, length())));
        setSelectionRegion(left.line, left.column, right.line, right.column);
    }
    public void restoreScroll(int y) {
        restoreScroll(getOffsetX(), y);
    }
    public void restoreScroll(int x, int y) {
        pendingScroll = new android.graphics.Point(x, y);
        applyPendingScroll();
    }
    public int viewportX() { return pendingScroll == null ? getOffsetX() : pendingScroll.x; }
    public int viewportY() { return pendingScroll == null ? getOffsetY() : pendingScroll.y; }
    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        boolean previous = resizing; resizing = true;
        try { super.onSizeChanged(width, height, oldWidth, oldHeight); applyPendingScroll(); drainLayoutActions(); }
        finally { resizing = previous; }
    }
    @Override public void setLayoutBusy(boolean busy) {
        if (busy) layoutReady = false;
        super.setLayoutBusy(busy);
        if (!busy) {
            layoutReady = true;
            applyPendingScroll();
            drainLayoutActions();
            while (!released && isEditable() && pendingEdits != null && !pendingEdits.isEmpty()) pendingEdits.remove().run();
        }
    }
    private void applyPendingScroll() {
        if (pendingScroll == null || !viewportReady()) return;
        int x = Math.max(0, Math.min(pendingScroll.x, getScrollMaxX()));
        int y = Math.max(0, Math.min(pendingScroll.y, getScrollMaxY()));
        pendingScroll = null;
        getScroller().forceFinished(true);
        getScroller().startScroll(x, y, 0, 0, 0);
        getScroller().abortAnimation();
        invalidate();
    }
    private boolean viewportReady() {
        return !released && layoutReady && getWidth() > 0 && getHeight() > 0;
    }
    private void drainLayoutActions() {
        while (viewportReady() && layoutActions != null && !layoutActions.isEmpty())
            layoutActions.remove().run();
    }
}
