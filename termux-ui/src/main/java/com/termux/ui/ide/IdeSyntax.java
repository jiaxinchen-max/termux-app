package com.termux.ui.ide;

import android.os.Handler;
import android.os.Looper;
import java.util.List;
import java.util.concurrent.*;
import io.github.rosemoe.sora.event.ContentChangeEvent;
import io.github.rosemoe.sora.event.SubscriptionReceipt;
import io.github.rosemoe.sora.lang.styling.MappedSpans;
import io.github.rosemoe.sora.lang.styling.Styles;
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;

/** Snapshot syntax adapter. Optional native captures return detached Sora styles. */
public final class IdeSyntax {
    private final IdeCodeEditor editor;
    private final boolean xml;
    private final boolean javaScopes;
    private final String filename;
    private IdeEditorSettings settings;
    private boolean pluginFailed;
    private com.termux.ide.plugin.api.SyntaxPlugin plugin;
    private com.termux.ide.plugin.api.IncrementalSyntaxPlugin.Session nativeDocument;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable update = this::highlight;
    private SubscriptionReceipt<ContentChangeEvent> subscription;
    private SubscriptionReceipt<io.github.rosemoe.sora.event.ColorSchemeUpdateEvent> colorSubscription;
    private Future<?> pending;
    private boolean refreshRequested;
    private int revision;
    private volatile boolean detached;
    public IdeSyntax(IdeCodeEditor editor, String name) {
        this.editor = editor;
        filename = name;
        String normalized = name.toLowerCase(java.util.Locale.ROOT);
        xml = normalized.endsWith(".xml") || normalized.endsWith(".ui");
        javaScopes = normalized.endsWith(".java");
        settings = IdeEditorSettings.load(editor.getContext());
        if (xml || name.endsWith(".java") || name.endsWith(".gradle") || supported(name) || IdeFoldRegions.supported(name)) {
            subscription = editor.subscribeEvent(ContentChangeEvent.class, (event, unsubscribe) -> {
                revision++;
                // A changed delimiter must not leave an old sticky scope visible during debounce.
                Styles old = editor.getStyles();
                if (old != null) { if (old.blocks != null) old.blocks.clear(); old.blocksByStart = null; editor.invalidate(); }
                handler.removeCallbacks(update); handler.postDelayed(update, 180);
            });
            handler.post(update);
            colorSubscription=editor.subscribeEvent(io.github.rosemoe.sora.event.ColorSchemeUpdateEvent.class,(event,unsubscribe)->{
                revision++;handler.removeCallbacks(update);handler.post(update);
            });
        }
    }
    static boolean supported(String name) {
        return name.toLowerCase(java.util.Locale.ROOT).matches(".*\\.(java|xml|json|kt|kts|log)");
    }
    public void reloadSettings() {
        if(detached)return;
        editor.setSyntaxNewlines(null);
        editor.setSyntaxIndentation(null,filename);
        IdeEditorSettings previous = settings;
        settings = IdeEditorSettings.load(editor.getContext());
        pluginFailed = false; revision++;
        if (previous.treeSitter && !settings.treeSitter) worker.execute(this::closeDocument);
        handler.removeCallbacks(update); handler.post(update);
    }
    public void detach() {
        if(detached)return;
        editor.setSyntaxNewlines(null);
        editor.setSyntaxIndentation(null,filename);
        detached = true; revision++; handler.removeCallbacksAndMessages(null);
        if (subscription != null) subscription.unsubscribe();
        if (colorSubscription != null) colorSubscription.unsubscribe();
        if(pending!=null)pending.cancel(true);
        worker.execute(this::closeDocument);
        worker.shutdown();
    }
    private void closeDocument(){
        if(nativeDocument==null)return;
        try{nativeDocument.close();}catch(RuntimeException error){android.util.Log.w("IdeSyntax","Cannot close syntax document",error);}finally{nativeDocument=null;}
    }
    private void highlight() {
        if (detached) return;
        if (pending != null) {
            // Preserve the owning document while analysis runs. The next pass takes
            // the latest snapshot, skipping all intermediate text and palette states.
            refreshRequested = true;
            return;
        }
        String snapshot = editor.getText().toString(); int version = revision;
        IdeEditorSettings options = settings;
        boolean nativeSyntax = options.treeSitter && supported(filename) && snapshot.length() <= 128 * 1024 && !pluginFailed;
        IdeEditorColors.Palette palette=editor.getSyntaxPalette();
        boolean useTabs=editor.usesTabs();
        pending = worker.submit(() -> {
            try { analyzeSnapshot(snapshot, version, nativeSyntax, palette, useTabs, options); }
            finally { if (!detached) handler.post(this::finishAnalysis); }
        });
    }
    private void finishAnalysis() {
        pending = null;
        if (refreshRequested && !detached) {
            refreshRequested = false;
            handler.removeCallbacks(update);
            highlight();
        }
    }
    private void analyzeSnapshot(String snapshot, int version, boolean nativeSyntax,
                                 IdeEditorColors.Palette palette, boolean useTabs, IdeEditorSettings options) {
        Styles styles = null; String engine = "lexical";
        io.github.rosemoe.sora.lang.smartEnter.NewlineHandler[] newlines = null;
        com.termux.ide.plugin.api.IndentSyntaxPlugin indentation = null;
        if (nativeSyntax) {
            try {
                if (plugin == null) plugin = IdeSyntaxPlugins.prepare(editor.getContext().getApplicationContext(),
                    () -> detached || Thread.currentThread().isInterrupted()
                        ? com.termux.ui.components.DownloadControl.Decision.CANCEL
                        : com.termux.ui.components.DownloadControl.Decision.CONTINUE, (n,t) -> {});
                if(plugin instanceof com.termux.ide.plugin.api.IncrementalSyntaxPlugin){
                    if(nativeDocument==null)nativeDocument=((com.termux.ide.plugin.api.IncrementalSyntaxPlugin)plugin).openDocument(filename);
                    styles=nativeDocument.analyze(snapshot,palette==null?java.util.Collections.emptyMap():palette.definitions,palette==null?java.util.Collections.emptyList():palette.languageSources);
                }else styles = palette!=null&&!palette.languageSources.isEmpty()&&plugin instanceof com.termux.ide.plugin.api.ThemedSyntaxPlugin
                    ?((com.termux.ide.plugin.api.ThemedSyntaxPlugin)plugin).analyze(filename,snapshot,palette.definitions,palette.languageSources)
                    :plugin.analyze(filename,snapshot);
                if((!javaScopes || options.javaBracketNewlines) && plugin instanceof com.termux.ide.plugin.api.NewlineSyntaxPlugin)
                    newlines=((com.termux.ide.plugin.api.NewlineSyntaxPlugin)plugin).newlineHandlers(filename,useTabs);
                if((!javaScopes||options.javaQueryIndentation) && plugin instanceof com.termux.ide.plugin.api.IndentSyntaxPlugin
                        && ((com.termux.ide.plugin.api.IndentSyntaxPlugin)plugin).supportsIndentation(filename))
                    indentation=(com.termux.ide.plugin.api.IndentSyntaxPlugin)plugin;
                engine = "tree-sitter";
            } catch (Exception | LinkageError error) {
                closeDocument();
                styles = null;
                newlines = null;
                if (detached || Thread.currentThread().isInterrupted()) return;
                android.util.Log.w("IdeSyntax", "Tree-sitter unavailable", error);
                handler.post(() -> {
                    if (!detached && version == revision) {
                        pluginFailed = true;
                        android.widget.Toast.makeText(editor.getContext(), com.termux.ui.R.string.ide_editor_treesitter_failed,
                            android.widget.Toast.LENGTH_LONG).show();
                    }
                });
            }
        }
        if(!nativeSyntax)closeDocument();
        if (Thread.currentThread().isInterrupted()) return;
        if (styles == null) styles = analyze(snapshot, xml, javaScopes);
        if (styles == null) return;
        Styles result = styles; String usedEngine = engine;
        List<IdeFoldRegions.Region> folds = IdeFoldRegions.scan(snapshot,filename);
        io.github.rosemoe.sora.lang.smartEnter.NewlineHandler[] resultNewlines = newlines;
        com.termux.ide.plugin.api.IndentSyntaxPlugin indentEngine = indentation;
        handler.post(() -> {
            if (!detached && version == revision) { editor.setStyles(result); editor.setSyntaxEngine(usedEngine); editor.setSyntaxNewlines(resultNewlines); editor.setSyntaxIndentation(indentEngine,filename); editor.setFoldRegions(folds); }
        });
    }
    static Styles analyze(String snapshot, boolean xml) {
        return analyze(snapshot, xml, false);
    }
    static Styles analyze(String snapshot, boolean xml, boolean javaScopes) {
        List<IdeSyntaxTokens.Token> tokens = IdeSyntaxTokens.scan(snapshot, xml);
        int[] colors = new int[snapshot.length()];
        java.util.Arrays.fill(colors, EditorColorScheme.TEXT_NORMAL);
        // Scanner emits literals last; quoted/commented keywords must stay literal-colored.
        for (IdeSyntaxTokens.Token token : tokens)
            java.util.Arrays.fill(colors, token.start, token.end,
                token.literal ? EditorColorScheme.LITERAL : EditorColorScheme.KEYWORD);
        MappedSpans.Builder spans = new MappedSpans.Builder();
        int line = 0, column = 0;
        spans.addIfNeeded(0, 0, colors.length == 0 ? EditorColorScheme.TEXT_NORMAL : colors[0]);
        for (int i = 0; i < snapshot.length(); i++) {
            if (Thread.currentThread().isInterrupted()) return null;
            if (snapshot.charAt(i) == '\r' || snapshot.charAt(i) == '\n') {
                if (snapshot.charAt(i) == '\r' && i + 1 < snapshot.length()
                        && snapshot.charAt(i + 1) == '\n') i++;
                line++; column = 0;
            }
            else { spans.addIfNeeded(line, column, colors[i]); column++; }
    }
    spans.determine(line);
    Styles styles = new Styles(spans.build());
    if (javaScopes) {
        List<io.github.rosemoe.sora.lang.styling.CodeBlock> blocks = IdeJavaBlocks.scan(snapshot);
        if (blocks == null) return null;
        styles.blocks.addAll(blocks);
    }
    styles.finishBuilding();
    return styles;
    }

}
