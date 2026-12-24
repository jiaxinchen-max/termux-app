package com.termux.ui.ide;

import android.content.*;
import android.content.res.Configuration;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.PopupMenu;
import androidx.appcompat.widget.TooltipCompat;
import com.termux.ui.R;
import com.termux.ui.activity.FrostedDialogBuilder;
import com.termux.ide.plugin.api.DrawablePlugin;
import com.termux.ide.plugin.api.LayoutArchivePlugin;
import com.termux.ide.plugin.api.ResourcePlugin;
import com.termux.ide.plugin.api.WidgetPlugin;
import com.termux.ui.components.DownloadControl;
import io.github.rosemoe.sora.event.ContentChangeEvent;
import java.io.*;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** View binding for a retained, isolated designer draft. All project writes stay with the editor. */
public final class IdeLayoutDesigner {
    public static final class Pending {
        public final IdeDiagnosticsSnapshot receipt;public final IdeLayoutDocument model;
        public IdeLayoutResources resources;public String previewTheme,previewThemeSource;public DrawablePlugin drawablePlugin;
        IdeEditableImages images;boolean imagePreviewPrepared,drawablePluginRequested;
        IdeLayoutSourceSets sourceSets;boolean sourceSetsPrepared,resourcesDirty;String sourceWarning="";
        private Mode mode = Mode.SPLIT;
        private boolean showHierarchy;
        private boolean previewAtActualSize;
        private int previewScrollX, previewScrollY;
        private String codeDraft;
        List<File> packageRoots=Collections.emptyList(),packageManifests=Collections.emptyList();
        private boolean automaticTheme = true;
        private String automaticActivity;
        private String automaticRuntimeTheme = "";
        private List<String> runtimeChoices = Collections.emptyList();
        private List<File> activityInputs = Collections.emptyList();
        private IdeLayoutConfigurations.Appearance appearance = IdeLayoutConfigurations.Appearance.LIGHT;
        private IdeLayoutConfigurations.Direction direction = IdeLayoutConfigurations.Direction.LOCALE;

        public Pending(IdeDiagnosticsSnapshot receipt, IdeLayoutDocument model, IdeLayoutResources resources) {
            this.receipt = receipt;
            this.model = model;
            this.resources = resources;
            automaticActivity = IdeLayoutActivity.declaredContext(contextHint(model), resources.manifest, resources.styles.namespace);
            useAutomaticTheme();
        }

        private String automaticSource() {
            if (!automaticActivity.isEmpty()) return "activity:" + automaticActivity;
            return resources.manifest.source.isEmpty() ? "" : "application";
        }

        private String automaticReference() {
            return automaticRuntimeTheme.isEmpty()
                ? resources.manifest.activityThemes.getOrDefault(automaticActivity, resources.manifest.applicationTheme)
                : automaticRuntimeTheme;
        }

        private void useAutomaticTheme() {
            previewThemeSource = automaticSource();
            previewTheme = automaticReference();
        }

        private void associateActivity(IdeLayoutResources selected) throws IOException {
            associateActivity(selected, null, null);
        }

        private void associateActivity(IdeLayoutResources selected, IdeLayoutOwnership.ReferenceLookup references,
                                       IdeLayoutOwnership.ThemedLookup themedReferences) throws IOException {
            IdeLayoutActivity owner = IdeLayoutActivity.resolve(
                receipt, selected, sourceSets, contextHint(model), references, themedReferences);
            resources = selected;
            automaticActivity = owner.name;
            automaticRuntimeTheme = owner.runtimeTheme;
            runtimeChoices = owner.runtimeChoices;
            activityInputs = owner.inputs;
            useAutomaticTheme();
        }

        Configuration profile(Context context) {
            return IdeLayoutConfigurations.profile(context, appearance, direction);
        }
    }
    public static Pending prepare(Context context,IdeDiagnosticsSnapshot receipt)throws Exception{
        Pending pending = prepareInputs(context, receipt, receipt.text);
        pending.associateActivity(pending.resources);
        return pending;
    }
    private static Pending prepareInputs(Context context, IdeDiagnosticsSnapshot receipt, String xml) throws Exception {
        IdeLayoutResources resources=IdeLayoutResources.read(receipt.project,receipt.file,null,null,receipt);
        IdeLayoutManifest manifest=IdeMergedManifest.detect(context,receipt);
        if(manifest!=null)resources=resources.withManifest(manifest);
        IdeLayoutDocument model = new IdeLayoutDocument(xml, receipt.file.getPath());
        Pending pending=new Pending(receipt,model,resources);
        try{pending.sourceSets=IdeLayoutSourceSets.detect(context,receipt.project,receipt.file);}
        catch(IdeProjectModelStore.StaleModelException stale){pending.sourceWarning=context.getString(R.string.ide_designer_variant_sync);}
        catch(Exception error){pending.sourceWarning=context.getString(R.string.ide_designer_variant_error,error.getMessage()==null?error.getClass().getSimpleName():error.getMessage());}
        return pending;
    }
    private static String contextHint(IdeLayoutDocument model) {
        return model.element("").getAttributeNS(IdeLayoutActivity.TOOLS, "context").trim();
    }
    private final Pending pending;private final Context context;private final IdeLayoutDocument model;private IdeLayoutResources resources;
    private final Consumer<String> apply;private final Runnable cancel;
    private final IdeNativeLanguageClient.LanguageSession languageSession;
    private IdeNativeLanguageClient propertyClient;
    private Thread propertyWorker;
    private enum Mode { CODE, SPLIT, PREVIEW }
    private final LinearLayout hierarchy, panes, previewPane, modes;
    private final ScrollView tree;
    private final View paneDivider, toolbarSpace;
    private final FrameLayout canvas;
    private final PreviewViewport viewport;
    private final TextView status, themeInfo, resourceInfo;
    private final ImageButton undo, redo, applyButton, hierarchyButton, drawings, systemPreviewButton;
    private final Map<Mode, Button> modeButtons = new EnumMap<>(Mode.class);
    private final IdeCodeEditor code;
    private final IdeSyntax codeSyntax;
    private final Spinner palette;
    private boolean updatingCode;
    private String codeError = "", previewWarning = "";
    private final Runnable validateCode = this::validateCodeDraft;
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private Thread drawingWorker;private volatile boolean drawingCancelled,dismissed;private String drawingError="";
    private final java.util.concurrent.atomic.AtomicReference<IdeEditableImages> preparingImages=new java.util.concurrent.atomic.AtomicReference<>();
    private IdeSystemLayoutPreview systemPreview;
    private ResourcePlugin.TableRegistry resourceRegistry;
    private IdeLayoutResourceWatch resourceWatch;private boolean resourceReloadPending;
    private final Runnable resourceRefresh=this::resourceInputsChanged;
    private void resourceInputsChanged(){
        if(dismissed)return;armResourceWatch();pending.resourcesDirty=true;resourceReloadPending=true;
        if(drawingWorker!=null){drawingCancelled=true;drawingWorker.interrupt();return;}
        prepareResources(false);
    }
    private DrawablePlugin paletteOwner;private WidgetPlugin palettePlugin;
    private final Map<String,WidgetPlugin.PaletteItem> paletteItems=new LinkedHashMap<>();
    private AlertDialog dialog,childDialog,resourceDialog;private String dragSource,dragXml;
    public IdeLayoutDesigner(Context context,Pending pending,Consumer<String> apply,Runnable cancel,
                             IdeNativeLanguageClient.LanguageSession languageSession){
        this.pending=pending;this.context=context;model=pending.model;resources=pending.resources;this.apply=apply;this.cancel=cancel;
        this.languageSession=languageSession;
        LinearLayout body = column();
        body.setBackgroundColor(color(R.color.local_games_dialog_surface) | 0xff000000);
        LinearLayout toolbar = row();
        icon(toolbar, android.R.string.cancel, R.drawable.ide_ic_close, this::close).setId(android.R.id.button2);
        modes = row();
        modes.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.addView(modes, new LinearLayout.LayoutParams(0, -1, 1));
        mode(modes, Mode.CODE, R.string.ide_designer_code_mode);
        mode(modes, Mode.SPLIT, R.string.ide_designer_split_mode);
        mode(modes, Mode.PREVIEW, R.string.ide_designer_preview_mode);
        toolbarSpace = new View(context);
        toolbar.addView(toolbarSpace, new LinearLayout.LayoutParams(0, 1, 1));
        undo = icon(toolbar, R.string.ide_undo, R.drawable.ide_ic_undo, this::undo);
        redo = icon(toolbar, R.string.ide_redo, R.drawable.ide_ic_redo, () -> run(model::redo));
        ImageButton more = icon(toolbar, R.string.ide_designer_options, R.drawable.ide_ic_more_horizontal, null);
        more.setOnClickListener(v -> showOptions(v));
        applyButton = icon(toolbar, R.string.ide_designer_apply, R.drawable.local_games_ic_check, this::apply);
        applyButton.setId(android.R.id.button1);
        body.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(42)));
        body.addView(rule(), new LinearLayout.LayoutParams(-1, dp(1)));

        panes = column();
        panes.setId(R.id.ide_designer_panes);
        code = new IdeCodeEditor(context, pending.receipt.file.getName());
        code.setId(R.id.ide_designer_code);
        code.setUndoEnabled(false);
        code.setText(pending.codeDraft == null ? model.xml() : pending.codeDraft);
        codeSyntax = new IdeSyntax(code, pending.receipt.file.getName());
        code.subscribeEvent(ContentChangeEvent.class, (event, unsubscribe) -> onCodeChanged());
        panes.addView(code);
        paneDivider = rule();
        panes.addView(paneDivider);
        previewPane = column();
        previewPane.setId(R.id.ide_designer_preview_pane);
        LinearLayout edit = row();
        edit.setGravity(Gravity.CENTER_VERTICAL);
        hierarchyButton = icon(edit, R.string.ide_designer_hierarchy, R.drawable.local_games_ic_view_list, () -> {
            pending.showHierarchy = !pending.showHierarchy;
            updateHierarchy();
        });
        hierarchyButton.setId(R.id.ide_designer_toggle_tree);
        icon(edit, R.string.ide_designer_properties, R.drawable.local_games_ic_edit, this::properties);
        palette = new Spinner(context);
        palette.setId(R.id.ide_designer_palette);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, IdeLayoutDocument.WIDGETS);
        palette.setAdapter(adapter);
        palette.setSelection(IdeLayoutDocument.WIDGETS.indexOf("TextView"));
        edit.addView(palette, new LinearLayout.LayoutParams(0, dp(40), 1));
        ImageButton add = icon(edit, R.string.ide_designer_add, R.drawable.local_games_ic_add, () -> {
            if (!acceptCodeDraft()) return;
            String parent = parentForAdd();
            addWidget(parent, String.valueOf(palette.getSelectedItem()), IdeLayoutDocument.children(model.element(parent)).size());
        });
        add.setId(R.id.ide_designer_add);
        add.setOnLongClickListener(v -> { startDrag("+" + palette.getSelectedItem(), v); return true; });
        systemPreviewButton = icon(edit, R.string.ide_designer_system_preview, R.drawable.local_games_ic_play, this::showSystemPreview);
        drawings = icon(edit, R.string.ide_designer_drawings, R.drawable.local_games_ic_refresh, this::drawings);
        drawings.setId(R.id.ide_designer_drawings);
        previewPane.addView(edit, new LinearLayout.LayoutParams(-1, dp(40)));
        previewPane.addView(rule(), new LinearLayout.LayoutParams(-1, dp(1)));
        LinearLayout previewBody = row();
        hierarchy = column();
        hierarchy.setId(R.id.ide_designer_tree);
        tree = new ScrollView(context);
        tree.setBackgroundColor(color(R.color.local_games_surface));
        tree.addView(hierarchy);
        previewBody.addView(tree, new LinearLayout.LayoutParams(dp(120), -1));
        viewport = new PreviewViewport(context);
        canvas = new FrameLayout(IdeLayoutPreview.previewContext(context));
        canvas.setBackgroundColor(android.graphics.Color.WHITE);
        canvas.setId(R.id.ide_designer_canvas);
        viewport.addView(canvas);
        previewBody.addView(viewport, new LinearLayout.LayoutParams(0, -1, 1));
        previewPane.addView(previewBody, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout info = row();
        info.setPadding(dp(8), 0, dp(8), 0);
        themeInfo = metadata(info, R.id.ide_designer_theme_source);
        resourceInfo = metadata(info, R.id.ide_designer_resource_source);
        previewPane.addView(info);
        panes.addView(previewPane);
        body.addView(panes, new LinearLayout.LayoutParams(-1, 0, 1));

        status = new TextView(context);
        status.setId(R.id.ide_designer_status);
        status.setTextSize(11);
        status.setSingleLine(true);
        status.setEllipsize(TextUtils.TruncateAt.END);
        status.setTextColor(color(R.color.local_games_on_surface_secondary));
        status.setPadding(dp(8), dp(2), dp(8), dp(4));
        status.setOnClickListener(v -> childDialog = builder().setMessage(status.getText()).setPositiveButton(android.R.string.ok, null).show());
        body.addView(status);
        dialog=builder().create();
        dialog.setCancelable(false);dialog.setOnKeyListener((d,key,event)->{if(key==KeyEvent.KEYCODE_BACK){if(event.getAction()==KeyEvent.ACTION_UP)close();return true;}return false;});
        body.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (right - left != oldRight - oldLeft) layoutPanes(right - left);
        });
        dialog.setOnShowListener(d -> {
            Window window = dialog.getWindow();
            dialog.setContentView(body);
            window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(color(R.color.local_games_dialog_surface) | 0xff000000));
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
            layoutPanes(dp(context.getResources().getConfiguration().screenWidthDp));
            updateHierarchy();
            refresh();
            if (pending.codeDraft != null) handler.post(validateCode);
        });
        dialog.show();
        armResourceWatch();
        if(pending.resourcesDirty||pending.drawablePluginRequested||pending.drawablePlugin!=null||pending.imagePreviewPrepared&&pending.images==null)prepareResources(false);
    }
    private FrostedDialogBuilder builder(){return new FrostedDialogBuilder(context,R.style.ThemeOverlay_TermuxLocalGames_Dialog);}
    public void dismiss(){if(dismissed)return;dismissed=true;cancelPropertyCompletion();codeSyntax.detach();code.release();if(resourceWatch!=null){resourceWatch.close();resourceWatch=null;}drawingCancelled=true;if(drawingWorker!=null)drawingWorker.interrupt();closeResourceRegistry();if(systemPreview!=null)systemPreview.close();try{IdeLayoutPreview.clear(canvas,pending.drawablePlugin);}catch(RuntimeException cleanup){android.util.Log.w("IdeLayoutDesigner","Cannot release preview",cleanup);}if(pending.images!=null){pending.images.close();pending.images=null;}IdeEditableImages preparing=preparingImages.getAndSet(null);if(preparing!=null)preparing.close();handler.removeCallbacksAndMessages(null);if(resourceDialog!=null)resourceDialog.dismiss();if(childDialog!=null)childDialog.dismiss();dialog.dismiss();}

    private void layoutPanes(int width) {
        boolean wide = width >= dp(620);
        boolean split = pending.mode == Mode.SPLIT;
        panes.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        code.setVisibility(pending.mode == Mode.PREVIEW ? View.GONE : View.VISIBLE);
        previewPane.setVisibility(pending.mode == Mode.CODE ? View.GONE : View.VISIBLE);
        paneDivider.setVisibility(split ? View.VISIBLE : View.GONE);
        paneDivider.setLayoutParams(new LinearLayout.LayoutParams(wide ? dp(1) : -1, wide ? -1 : dp(1)));
        code.setLayoutParams(paneSize(wide, split));
        previewPane.setLayoutParams(paneSize(wide, split));
        undo.setVisibility(width >= dp(424) ? View.VISIBLE : View.GONE);
        redo.setVisibility(undo.getVisibility());
        modes.setLayoutParams(wide ? new LinearLayout.LayoutParams(dp(180), -1)
            : new LinearLayout.LayoutParams(0, -1, 1));
        toolbarSpace.setVisibility(wide ? View.VISIBLE : View.GONE);
        modeButtons.forEach((mode, button) -> {
            boolean selected = pending.mode == mode;
            button.setSelected(selected);
            button.setTextColor(color(selected ? R.color.local_games_primary_text : R.color.local_games_on_surface_secondary));
            button.setBackground(controlBackground(selected));
        });
    }

    private static LinearLayout.LayoutParams paneSize(boolean wide, boolean split) {
        if (!split) return new LinearLayout.LayoutParams(-1, -1);
        return new LinearLayout.LayoutParams(wide ? 0 : -1, wide ? -1 : 0, 1);
    }

    private void updateHierarchy() {
        tree.setVisibility(pending.showHierarchy ? View.VISIBLE : View.GONE);
        hierarchyButton.setSelected(pending.showHierarchy);
        hierarchyButton.setBackground(controlBackground(pending.showHierarchy));
    }

    private void onCodeChanged() {
        if (updatingCode || dismissed) return;
        String text = code.getText().toString();
        pending.codeDraft = text.equals(model.xml()) ? null : text;
        codeError = "";
        refreshStatus();
        refreshHistory();
        handler.removeCallbacks(validateCode);
        if (pending.codeDraft != null) handler.postDelayed(validateCode, 300);
    }

    private void validateCodeDraft() {
        if (!dismissed && acceptCodeDraft()) refresh();
    }

    private boolean acceptCodeDraft() {
        if (pending.codeDraft == null) return true;
        handler.removeCallbacks(validateCode);
        try {
            model.replaceXml(pending.codeDraft);
            pending.codeDraft = null;
            codeError = "";
            return true;
        } catch (Exception error) {
            codeError = context.getString(R.string.ide_designer_invalid_xml, error.getMessage());
            refreshStatus();
            refreshHistory();
            return false;
        }
    }

    private void syncCode() {
        String text = pending.codeDraft == null ? model.xml() : pending.codeDraft;
        if (TextUtils.equals(text, code.getText())) return;
        int caret = Math.min(code.getSelectionStart(), text.length());
        updatingCode = true;
        try {
            code.setText(text);
            code.whenLayoutReady(() -> code.setSelection(caret));
        } finally {
            updatingCode = false;
        }
    }

    private void undo() {
        if (!acceptCodeDraft()) {
            pending.codeDraft = null;
            codeError = "";
            refresh();
        } else run(model::undo);
    }

    private void apply() {
        if (acceptCodeDraft() && model.changed()) apply.accept(model.xml());
    }

    private void showSystemPreview() {
        if (!acceptCodeDraft() || drawingWorker != null) return;
        if (systemPreview != null) systemPreview.close();
        systemPreview = new IdeSystemLayoutPreview(context, pending);
    }

    private void showOptions(View anchor) {
        Context popupContext = new androidx.appcompat.view.ContextThemeWrapper(context, R.style.ThemeOverlay_TermuxLocalGames_IdePopup);
        PopupMenu popup = new PopupMenu(popupContext, anchor);
        Menu menu = popup.getMenu();
        if (undo.getVisibility() == View.GONE) {
            menuAction(menu, R.string.ide_undo, undo.isEnabled(), this::undo);
            menuAction(menu, R.string.ide_redo, redo.isEnabled(), () -> run(model::redo));
        }
        boolean preview = pending.mode != Mode.CODE;
        if (preview) {
            SubMenu sizing = menu.addSubMenu(R.string.ide_designer_preview_scale);
            sizing.add(Menu.NONE, R.string.ide_designer_preview_fit, Menu.NONE, R.string.ide_designer_preview_fit)
                .setOnMenuItemClickListener(item -> setActualPreviewSize(false));
            sizing.add(Menu.NONE, R.string.ide_designer_preview_actual, Menu.NONE, R.string.ide_designer_preview_actual)
                .setOnMenuItemClickListener(item -> setActualPreviewSize(true));
            sizing.setGroupCheckable(Menu.NONE, true, true);
            sizing.findItem(pending.previewAtActualSize ? R.string.ide_designer_preview_actual
                : R.string.ide_designer_preview_fit).setChecked(true);
        }
        menuAction(menu, R.string.ide_designer_theme, preview, this::themes);
        menuAction(menu, R.string.ide_designer_configuration, preview, this::configuration);
        menuAction(menu, R.string.ide_designer_xml, true, this::showXml);
        String selection = model.selected();
        boolean child = preview && pending.codeDraft == null && !selection.isEmpty();
        menuAction(menu, R.string.ide_designer_up, child && index(selection) > 0, () -> shift(-1));
        menuAction(menu, R.string.ide_designer_down, child && index(selection) + 1 <
            IdeLayoutDocument.children(model.element(parentForSelected(selection))).size(), () -> shift(1));
        menuAction(menu, R.string.ide_designer_remove, child, this::removeSelectedView);
        popup.show();
    }

    private boolean setActualPreviewSize(boolean actualSize) {
        pending.previewAtActualSize = actualSize;
        viewport.requestLayout();
        return true;
    }

    private static void menuAction(Menu menu, int title, boolean enabled, Runnable action) {
        if (!enabled) return;
        menu.add(title).setOnMenuItemClickListener(item -> { action.run(); return true; });
    }

    private void removeSelectedView() {
        childDialog = builder().setMessage(R.string.ide_designer_remove_confirm)
            .setPositiveButton(android.R.string.ok, (d, w) -> run(() -> model.remove(model.selected())))
            .setNegativeButton(android.R.string.cancel, null).show();
    }
    private synchronized ResourcePlugin.TableRegistry resourceRegistry(DrawablePlugin plugin) throws IOException {
        if (dismissed) throw new InterruptedIOException("Layout designer closed");
        if (resourceRegistry == null && plugin.resources() instanceof ResourcePlugin.RegistryCompiler)
            resourceRegistry = ((ResourcePlugin.RegistryCompiler) plugin.resources()).openRegistry();
        return resourceRegistry;
    }

    private synchronized void closeResourceRegistry() {
        if (resourceRegistry == null) return;
        resourceRegistry.close();
        resourceRegistry = null;
    }

    private static String registryScope(Pending snapshot) {
        String root = snapshot.receipt.project.getPath() + "\n" + snapshot.receipt.file.getParentFile().getParent();
        IdeLayoutSourceSets sets = snapshot.sourceSets;
        return sets == null ? root : root + "\n" + sets.identity + "\n" + sets.syncedAt + "\n" + sets.variant;
    }

    private void armResourceWatch(){
        if(resourceWatch!=null){resourceWatch.close();resourceWatch=null;}
        try{
            List<File> roots=new ArrayList<>(pending.sourceSets==null?Collections.singletonList(pending.receipt.file.getParentFile().getParentFile()):pending.sourceSets.watchRoots());
            for(File root:pending.packageRoots)if(!roots.contains(root))roots.add(root);
            Collection<File> manifests=new ArrayList<>(resources.manifest.inputFiles.isEmpty()?IdeMergedManifest.watchFiles(context,pending.receipt.project,pending.receipt.file):resources.manifest.inputFiles);manifests.addAll(pending.packageManifests);
            manifests.addAll(pending.activityInputs);
            if(pending.sourceSets!=null&&pending.sourceSets.linkedIds!=null)manifests.add(pending.sourceSets.linkedIds.file);
            resourceWatch=IdeLayoutResourceWatch.start(pending.receipt.project,pending.receipt.file,roots,manifests,()->handler.post(()->{
                if(dismissed)return;handler.removeCallbacks(resourceRefresh);handler.postDelayed(resourceRefresh,250);
            }));
        }catch(IOException|RuntimeException error){drawingError=context.getString(R.string.ide_designer_resource_watch_error);}
    }
    private void drawings(){
        if(drawingWorker!=null){drawingCancelled=true;drawingWorker.interrupt();return;}
        prepareResources(true);
    }
    private void prepareResources(boolean enablePlugin){
        if(enablePlugin)pending.drawablePluginRequested=true;
        if(dismissed||drawingWorker!=null)return;
        systemPreviewButton.setEnabled(false);
        boolean pluginRequested=pending.drawablePluginRequested;
        resourceReloadPending=false;drawingCancelled=false;drawingError="";
        Context app=context.getApplicationContext();Configuration profile=pending.profile(context);
        String chosenTheme=pending.previewTheme,themeSource=pending.previewThemeSource;DrawablePlugin retained=pending.drawablePlugin;
        boolean automaticTheme = pending.automaticTheme;
        String editedXml=model.xml();
        drawingWorker=new Thread(()->{
            DrawablePlugin plugin=retained;Pending fresh=null;IdeLayoutResources prepared=pending.resources;String selectedTheme=chosenTheme;
            Exception failure=null;IdeEditableImages preparedImages=null;org.json.JSONObject nativeFiles=null;Exception imageFailure=null;
            try{
                fresh=prepareInputs(app,pending.receipt,editedXml);prepared=fresh.resources;
                if(plugin==null&&pluginRequested)plugin=IdeDrawablePlugins.prepare(app,()->drawingCancelled?DownloadControl.Decision.CANCEL:DownloadControl.Decision.CONTINUE,(done,total)->{
                    if(drawingCancelled)throw new InterruptedIOException("Cancelled");
                    int percent=(int)(100*done/Math.max(1,total));handler.post(()->{if(!dismissed&&drawingWorker!=null)label(drawings,context.getString(R.string.ide_designer_drawings_progress,percent));});
                });
                if(drawingCancelled)throw new InterruptedIOException("Cancelled");
                ResourcePlugin selector = plugin == null ? null : IdeResourceArchives.selector(
                    app, plugin, resourceRegistry(plugin), registryScope(fresh));
                List<com.termux.ide.plugin.api.ResourcePlugin.PackageValues> packageValues=Collections.emptyList();
                IdeResourcePackageInputs packageInputs=null;org.json.JSONObject packageSnapshot=null;
                boolean archiveFiles=plugin!=null&&plugin.layouts() instanceof com.termux.ide.plugin.api.LayoutArchivePlugin.FilePackageResources;
                if(selector instanceof com.termux.ide.plugin.api.ResourcePlugin.PackageCompiler&&fresh.sourceSets!=null){
                    fresh.sourceSets.assertCurrent(app);
                    org.json.JSONObject packageModel=new IdeProjectModelStore(app.getFilesDir()).readForLanguage(pending.receipt.project,new IdeToolchain(app).identity());
                    IdeResourcePackageInputs packages=IdeResourcePackageInputs.fromModel(pending.receipt.project,pending.receipt.file,packageModel,new File(new IdeToolchain(app).home,".gradle/caches"));
                    packageInputs=packages;packageSnapshot=packages.snapshot(pending.receipt,archiveFiles);
                    packageValues=packages.compile(app,pending.receipt,packageSnapshot,selector,profile,archiveFiles);
                    selector=IdeResourceArchives.withPackages(selector,packageValues);
                    fresh.packageRoots=packages.watchRoots();fresh.packageManifests=packages.watchManifests();
                    fresh.sourceSets.assertCurrent(app);
                }
                if(plugin!=null&&fresh.sourceSets!=null&&fresh.sourceSets.needed){
                    fresh.sourceSets.assertCurrent(app);org.json.JSONArray input=fresh.sourceSets.snapshot(pending.receipt);
                    org.json.JSONObject merged=new IdeNativeLanguageClient().mergeResources(app,pending.receipt,input);
                    fresh.sourceSets.assertCurrent(app);if(!input.toString().equals(fresh.sourceSets.snapshot(pending.receipt).toString()))throw new IOException("Resources changed while preparing preview");
                    if(!"agp-sdk-common-31.6.1".equals(merged.optString("engine")))throw new IOException("Invalid resource merge engine");
                    nativeFiles=merged.getJSONObject("files");prepared=IdeLayoutResources.merged(prepared,nativeFiles,selector,profile,fresh.sourceSets.namespace);
                }else if(selector!=null)prepared=IdeLayoutResources.read(pending.receipt.project,pending.receipt.file,selector,profile,pending.receipt,fresh.sourceSets==null?"":fresh.sourceSets.namespace).withManifest(prepared.manifest);
                IdeLayoutResources associatedResources = archiveFiles ? prepared.withPackageLayouts(packageValues,selector,profile) : prepared;
                fresh.associateActivity(associatedResources);
                if(automaticTheme)selectedTheme=fresh.previewTheme;
                else if(themeSource.equals("application"))selectedTheme=prepared.manifest.applicationTheme;
                else if(themeSource.startsWith("activity:"))selectedTheme=prepared.manifest.activityThemes.getOrDefault(themeSource.substring(9),"");
                if(plugin!=null)try{
                    IdeLinkedResourceIds linkedIds=fresh.sourceSets==null?null:fresh.sourceSets.linkedIds;
                    Pending association = fresh;
                    String initialTheme = selectedTheme;
                    preparedImages = IdeEditableImages.prepare(app, pending.receipt, plugin.layouts(), nativeFiles,
                        initialTheme, profile, prepared.styles.namespace, editedXml, packageValues, linkedIds, images -> {
                            if (images instanceof LayoutArchivePlugin.LayoutReferences) {
                                LayoutArchivePlugin.LayoutReferences references = (LayoutArchivePlugin.LayoutReferences) images;
                                LayoutArchivePlugin.LayoutOwnership ownership = images instanceof LayoutArchivePlugin.LayoutOwnership
                                    ? (LayoutArchivePlugin.LayoutOwnership) images : null;
                                association.associateActivity(associatedResources, references::layoutReference,
                                    ownership == null ? null : ownership::containsLayout);
                            }
                            return automaticTheme ? association.previewTheme : initialTheme;
                        });
                    selectedTheme = preparedImages.theme();
                    if(archiveFiles&&preparedImages.images instanceof com.termux.ide.plugin.api.LayoutArchivePlugin.PackageWidgetResources)
                        prepared=associatedResources;
                }catch(InterruptedIOException cancelled){throw cancelled;}catch(Exception error){
                    imageFailure=error;
                    if (automaticTheme) selectedTheme=fresh.previewTheme;
                }
                if(packageInputs!=null){
                    fresh.sourceSets.assertCurrent(app);
                    if(!packageSnapshot.toString().equals(packageInputs.snapshot(pending.receipt,archiveFiles).toString()))throw new IOException("Resource package inputs changed during native preparation");
                }
                if(drawingCancelled)throw new InterruptedIOException("Cancelled");
            }catch(Exception error){failure=error;}catch(LinkageError error){failure=new IOException("Incompatible designer runtime: "+error.getMessage(),error);}
            DrawablePlugin ready=plugin;Pending snapshot=fresh;IdeLayoutResources selectedResources=prepared;String readyTheme=selectedTheme;
            Exception error=failure,imageError=imageFailure;IdeEditableImages loadedImages=preparedImages;
            preparingImages.set(loadedImages);
            if(drawingCancelled&&loadedImages!=null&&preparingImages.compareAndSet(loadedImages,null))loadedImages.close();
            handler.post(()->{preparingImages.compareAndSet(loadedImages,null);if(dismissed){if(loadedImages!=null)loadedImages.close();return;}drawingWorker=null;
                if(!drawingCancelled&&error==null){
                    pending.drawablePlugin=ready;pending.resources=selectedResources;resources=selectedResources;pending.previewTheme=readyTheme;
                    pending.automaticActivity=snapshot.automaticActivity;pending.activityInputs=snapshot.activityInputs;
                    pending.automaticRuntimeTheme=snapshot.automaticRuntimeTheme;
                    pending.runtimeChoices=snapshot.runtimeChoices;
                    if (automaticTheme) pending.previewThemeSource=snapshot.previewThemeSource;
                    pending.sourceSets=snapshot.sourceSets;pending.sourceWarning=snapshot.sourceWarning;pending.sourceSetsPrepared=ready!=null&&snapshot.sourceSets!=null&&snapshot.sourceSets.needed;pending.resourcesDirty=false;
                    pending.packageRoots=snapshot.packageRoots;pending.packageManifests=snapshot.packageManifests;
                    if(pending.images!=null)pending.images.close();pending.images=loadedImages;
                    if(loadedImages!=null)pending.imagePreviewPrepared=true;
                    if(imageError!=null){drawingError=context.getString(R.string.ide_designer_drawings_error,imageError.getMessage());Toast.makeText(context,drawingError,Toast.LENGTH_LONG).show();}
                    armResourceWatch();
                }else if(loadedImages!=null)loadedImages.close();
                if(!drawingCancelled&&error!=null){pending.resourcesDirty=true;drawingError=context.getString(R.string.ide_designer_drawings_error,error.getMessage());Toast.makeText(context,drawingError,Toast.LENGTH_LONG).show();}
                systemPreviewButton.setEnabled(!resourceReloadPending);
                refresh();if(resourceReloadPending)handler.post(resourceRefresh);
            });
        },"ide-designer-resources");drawingWorker.start();label(drawings,context.getString(R.string.ide_designer_resources_preparing));
    }
    private void close(){if(!model.changed()&&pending.codeDraft==null){cancel.run();return;}childDialog=builder().setMessage(R.string.ide_designer_discard).setPositiveButton(android.R.string.ok,(d,w)->cancel.run()).setNegativeButton(android.R.string.cancel,null).show();}
    private interface Edit{void run()throws Exception;}
    private void run(Edit edit){if(!acceptCodeDraft())return;try{edit.run();refresh();}catch(Exception error){Toast.makeText(context,error.getMessage(),Toast.LENGTH_LONG).show();}}
    private String parentForAdd(){String selected=model.selected();if(IdeLayoutDocument.container(model.element(selected).getTagName()))return selected;int slash=selected.lastIndexOf('/');return slash<0?"":selected.substring(0,slash);}
    private void shift(int delta){String selected=model.selected();if(selected.isEmpty())return;String parent=parentForSelected(selected);int index=index(selected);run(()->model.move(selected,parent,index+delta));}
    private static int index(String path){return Integer.parseInt(path.substring(path.lastIndexOf('/')+1));}
    private static String parentForSelected(String path){int slash=path.lastIndexOf('/');return slash<0?"":path.substring(0,slash);}
    private void startDrag(String source,View view){if(!acceptCodeDraft())return;dragSource=source;dragXml=model.xml();view.startDragAndDrop(ClipData.newPlainText("layout",source),new View.DragShadowBuilder(view),source,0);}
    private void drop(String parent,int at){if(dragSource==null||!model.xml().equals(dragXml)){dragSource=null;return;}String source=dragSource;dragSource=null;
        int position=!source.startsWith("+")&&parentForSelected(source).equals(parent)&&index(source)<at?at-1:at;
        if(source.startsWith("+"))addWidget(parent,source.substring(1),position);else run(()->model.move(source,parent,position));
    }
    private void addWidget(String parent,String tag,int position){
        if(!tag.equals("include")){run(()->{
            WidgetPlugin.PaletteItem item=paletteItems.get(tag);
            if(item==null)model.add(parent,tag,position);else model.add(parent,item.tag,position,palettePlugin.template(context,item.key));
        });return;}
        List<String> references=new ArrayList<>(resources.layouts.keySet());references.remove(resources.currentLayout);
        if(references.isEmpty()){Toast.makeText(context,R.string.ide_designer_no_layouts,Toast.LENGTH_LONG).show();return;}
        String before=model.xml();
        resourceDialog=builder().setTitle(R.string.ide_designer_include_layout).setItems(references.toArray(new String[0]),(d,which)->{
            if(model.xml().equals(before))run(()->model.addInclude(parent,references.get(which),position));
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void refreshPalette(){
        if(paletteOwner==pending.drawablePlugin)return;
        paletteOwner=pending.drawablePlugin;palettePlugin=paletteOwner==null?null:paletteOwner.widgets();paletteItems.clear();
        if(palettePlugin!=null)for(WidgetPlugin.PaletteItem item:palettePlugin.palette(context)){
            if(!IdeLayoutDocument.WIDGETS.contains(item.tag)||item.key.length()>128||paletteItems.put(item.key,item)!=null)throw new IllegalArgumentException("Invalid original widget catalog");
        }
        String selected=String.valueOf(palette.getSelectedItem());List<String> keys=new ArrayList<>(paletteItems.keySet());
        for(String key:IdeLayoutDocument.WIDGETS)if(!keys.contains(key))keys.add(key);
        ArrayAdapter<String> adapter=new ArrayAdapter<String>(context,android.R.layout.simple_spinner_dropdown_item,keys){
            private View bind(View row,int position){
                TextView label=(TextView)row;WidgetPlugin.PaletteItem item=paletteItems.get(getItem(position));
                label.setText(item==null?getItem(position):item.label);label.setCompoundDrawablePadding(dp(8));
                android.graphics.drawable.Drawable icon=item==null?null:item.icon;if(icon!=null)icon.setBounds(0,0,dp(24),dp(24));
                label.setCompoundDrawablesRelative(icon,null,null,null);label.setContentDescription(item==null?getItem(position):item.group+":"+item.key);return label;
            }
            @Override public View getView(int p,View v,ViewGroup parent){return bind(super.getView(p,v,parent),p);}
            @Override public View getDropDownView(int p,View v,ViewGroup parent){return bind(super.getDropDownView(p,v,parent),p);}
        };
        palette.setAdapter(adapter);int index=keys.indexOf(selected);if(index>=0)palette.setSelection(index);
    }
    private void refresh(){
        syncCode();
        refreshPalette();
        themeInfo.setText(themeLabel());
        boolean variant=pending.sourceSets!=null&&pending.sourceSets.needed;
        resourceInfo.setVisibility(variant||!pending.sourceWarning.isEmpty()?View.VISIBLE:View.GONE);
        resourceInfo.setText(!pending.sourceWarning.isEmpty()?pending.sourceWarning:variant?context.getString(pending.sourceSetsPrepared?R.string.ide_designer_variant_ready:R.string.ide_designer_variant_needed,pending.sourceSets.variant):"");
        hierarchy.removeAllViews();String selected=model.selected();
        for(IdeLayoutDocument.Item item:model.items()){
            TextView label = new TextView(context);
            label.setTextSize(12);
            label.setSingleLine(true);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setGravity(Gravity.CENTER_VERTICAL);
            label.setPaddingRelative(dp(8 + item.depth * 8), 0, dp(4), 0);
            label.setText(item.tag);
            label.setTextColor(color(R.color.local_games_on_surface));
            label.setContentDescription("layout-node:" + item.path);
            label.setSelected(item.path.equals(selected));
            label.setBackground(controlBackground(label.isSelected()));
            label.setTag(item.path);
            label.setOnClickListener(v -> run(() -> model.select(item.path)));
            label.setOnLongClickListener(v -> { if (item.path.isEmpty()) return false; startDrag(item.path, v); return true; });
            hierarchy.addView(label, new LinearLayout.LayoutParams(-1, dp(36)));
        }
        Configuration profile=resources.configuration();
        if(profile==null)profile=pending.profile(context);
        canvas.setLayoutDirection(profile.getLayoutDirection());
        Context previewBase=context.createConfigurationContext(profile);
        boolean widgetXmlChanged=pending.images!=null&&pending.images.images instanceof com.termux.ide.plugin.api.LayoutArchivePlugin.WidgetResources&&!pending.images.matchesXml(model.xml());
        boolean archiveScopeChanged=pending.images!=null&&!pending.images.matches(pending.previewTheme,profile);
        if(archiveScopeChanged||widgetXmlChanged){pending.images.close();pending.images=null;}
        boolean dark=(profile.uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        Context previewContext=new android.view.ContextThemeWrapper(previewBase,dark?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        viewport.setPreviewSize(profile, previewContext.getResources().getDisplayMetrics().density);
        IdeLayoutPreview preview=new IdeLayoutPreview(previewContext,resources,pending.previewTheme,pending.drawablePlugin,pending.images==null?null:pending.images.images,path->run(()->model.select(path)),this::startDrag,this::drop);
        try{IdeLayoutPreview.clear(canvas,pending.drawablePlugin);canvas.addView(preview.render(model),new FrameLayout.LayoutParams(-1,-1));}catch(RuntimeException error){TextView message=new TextView(context);message.setText(error.getMessage());canvas.addView(message);preview.warnings.add("preview");}
        IdeLayoutPreview.setCanvasBackground(canvas,preview.canvasBackground());
        if(drawingWorker==null)label(drawings,context.getString(pending.drawablePlugin==null?R.string.ide_designer_drawings:R.string.ide_designer_refresh_resources));
        if(!drawingError.isEmpty())preview.warnings.add(drawingError);
        previewWarning = preview.warnings.isEmpty() ? "" : context.getString(R.string.ide_designer_unsupported, TextUtils.join(", ", preview.warnings));
        refreshStatus();
        if((widgetXmlChanged||archiveScopeChanged)&&drawingWorker==null)handler.post(()->prepareResources(false));
        refreshHistory();
    }

    private void refreshStatus() {
        String message = codeError.isEmpty() ? previewWarning : codeError;
        status.setText(message);
        status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void refreshHistory() {
        undo.setEnabled(pending.codeDraft != null || model.canUndo());
        redo.setEnabled(pending.codeDraft == null && model.canRedo());
        applyButton.setEnabled(pending.codeDraft == null && model.changed());
    }
    private List<String> nativeSiblingChoices(String path,boolean radioButtons){
        if(pending.images==null||!(pending.images.images instanceof LayoutArchivePlugin.ResourceIdentifiers)
                ||canvas.getChildCount()!=1)return null;
        String parentPath=radioButtons?path:parentForSelected(path);
        View group=canvas.getChildAt(0).findViewWithTag(parentPath);
        if(radioButtons?!(group instanceof RadioGroup):!(group instanceof RelativeLayout))return null;
        return IdePreviewIdReferences.siblingReferences((ViewGroup)group,radioButtons?null:path,radioButtons,resources.styles.namespace);
    }
    private List<String> checkedButtonChoices(){
        List<String> result=new ArrayList<>();result.add("@null");
        if(!IdeLayoutDocument.shortTag(model.element(model.selected()).getTagName()).equals("RadioGroup"))return result;
        List<String> nativeChoices=nativeSiblingChoices(model.selected(),true);
        if(nativeChoices!=null){result.addAll(nativeChoices);return result;}
        try{
            IdeLayoutExpansion expansion=new IdeLayoutExpansion(resources,pending.previewTheme,warning->{},Collections.emptyMap(),pending.drawablePlugin==null?null:pending.drawablePlugin.xml());
            ArrayDeque<IdeLayoutExpansion.Item> nodes=new ArrayDeque<>();nodes.add(expansion.expand(model.element("")));
            while(!nodes.isEmpty()){
                IdeLayoutExpansion.Item item=nodes.removeFirst();
                if(item.editable&&item.path.equals(model.selected())){
                    Map<String,Integer> counts=new LinkedHashMap<>();Map<String,String> radios=new LinkedHashMap<>();
                    IdePreviewIdReferences references=new IdePreviewIdReferences(pending.images==null?null:pending.images.images,pending.drawablePlugin==null?null:pending.drawablePlugin.widgets().ids());
                    for(IdeLayoutExpansion.Item child:item.children){String raw=child.element.getAttributeNS(IdeLayoutDocument.ANDROID,"id"),key=references.name(raw);if(key==null)continue;String ref=raw.startsWith("@+")?"@"+raw.substring(2):raw;counts.put(key,counts.getOrDefault(key,0)+1);if(IdeLayoutDocument.shortTag(child.element.getTagName()).equals("RadioButton"))radios.put(key,ref);}
                    for(Map.Entry<String,String> radio:radios.entrySet())if(counts.get(radio.getKey())==1)result.add(radio.getValue());return result;
                }
                nodes.addAll(item.children);
            }
        }catch(Exception failure){android.util.Log.w("IdeLayoutDesigner","Cannot enumerate checkedButton references",failure);}
        return result;
    }
    private void properties(){
        String selected = model.selected();
        String tag = IdeLayoutDocument.shortTag(model.element(selected).getTagName());
        WidgetPlugin widgets = pending.drawablePlugin == null ? null : pending.drawablePlugin.widgets();
        String[] metadata = widgets == null || !IdeLayoutDocument.WIDGETS.contains(tag)
            ? new String[0] : widgets.attributes(tag);
        LinearLayout fields=column();EditText name=new EditText(context),value=new EditText(context);name.setId(R.id.ide_designer_attribute);value.setId(R.id.ide_designer_value);name.setSingleLine(true);name.setHint("android:text");value.setHint(R.string.ide_designer_value);value.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4096)});
        Spinner properties=new Spinner(context);List<String> names=model.suggestedAttributes(selected, metadata);
        ArrayAdapter<String> propertyAdapter=new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,names);
        properties.setAdapter(propertyAdapter);properties.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> p){}public void onItemSelected(AdapterView<?> p,View view,int at,long id){name.setText(names.get(at));value.setText(model.attributes(model.selected()).get(names.get(at)));}});
        fields.addView(properties);
        Button add = new Button(context);
        add.setText(R.string.ide_designer_add_attribute);
        fields.addView(add);
        fields.addView(name);fields.addView(value);Button resource=new Button(context);resource.setText(R.string.ide_designer_choose_value);fields.addView(resource);
        childDialog=builder().setTitle(R.string.ide_designer_properties).setView(fields).setPositiveButton(android.R.string.ok,null).setNeutralButton(R.string.ide_designer_remove,null).setNegativeButton(android.R.string.cancel,null).create();
        AlertDialog propertiesWindow = childDialog;
        add.setOnClickListener(view -> chooseAttribute(propertiesWindow, selected, add, names, (attribute, suggestions) -> {
            names.addAll(suggestions);
            propertyAdapter.notifyDataSetChanged();
            properties.setSelection(names.indexOf(attribute));
            name.setText(attribute);
            value.setText("");
            value.requestFocus();
        }));
        resource.setOnClickListener(v->{
            if(propertyClient!=null)return;
            List<String> choices=model.attributeChoices(model.selected(),name.getText().toString().trim());
            if(IdeLayoutExpansion.plain(model.element(model.selected()),"include")&&name.getText().toString().trim().equals("layout")){choices=new ArrayList<>(resources.layouts.keySet());choices.remove(resources.currentLayout);}
            String attribute=name.getText().toString().trim();int colon=attribute.indexOf(':');
            boolean androidNamespace = model.androidAttribute(selected, attribute);
            if(model.relativeAnchor(selected,attribute)){
                List<String> nativeChoices=nativeSiblingChoices(selected,false);
                if(nativeChoices!=null)choices=nativeChoices;
            }
            if(androidNamespace&&attribute.substring(colon+1).equals("checkedButton"))choices=checkedButtonChoices();
            if(androidNamespace){
                String local=attribute.substring(colon+1);
                boolean drawable=Arrays.asList("src","background","foreground","checkMark","progressDrawable",
                    "indeterminateDrawable","thumb","tickMark","divider","popupBackground","button").contains(local)
                    ||IdeLayoutWidgets.COMPOUND_DRAWABLES.contains(local);
                boolean color=local.equals("tint")||local.endsWith("Tint")||Arrays.asList("textColor","textColorHint",
                    "textColorLink","textColorHighlight","shadowColor","cacheColorHint").contains(local);
                if(drawable||color)choices=resources.colorChoices(drawable);
            }
            if(androidNamespace&&attribute.substring(colon+1).equals("fontFamily")){LinkedHashSet<String> references=new LinkedHashSet<>(resources.nativeFonts);references.addAll(Arrays.asList("sans-serif","serif","monospace","@null"));choices=new ArrayList<>(references);}
            boolean theme=androidNamespace&&Arrays.asList("theme","textAppearance").contains(attribute.substring(colon+1));
            if(attribute.equals("style")||theme){
                choices=new ArrayList<>(resources.styles.names);
                if(attribute.equals("style"))choices.addAll(IdeLayoutProgress.styles(IdeLayoutDocument.shortTag(model.element(model.selected()).getTagName())));
                if(attribute.equals("style")&&pending.drawablePlugin!=null&&pending.drawablePlugin.widgets()!=null)choices.addAll(Arrays.asList(pending.drawablePlugin.widgets().styles(IdeLayoutDocument.shortTag(model.element(model.selected()).getTagName()))));
                if(choices.isEmpty()){Toast.makeText(context,R.string.ide_designer_no_styles,Toast.LENGTH_LONG).show();return;}
            }
            if(choices!=null)showValueChoices(value,choices,true);
            else chooseTypedValue(propertiesWindow,selected,name,value,resource);
        });
        Button suggest = new Button(context);
        suggest.setText(R.string.ide_designer_suggest_value);
        suggest.setOnClickListener(view -> completeValue(propertiesWindow, selected, name, value, suggest));
        fields.addView(suggest);
        propertiesWindow.setOnDismissListener(dialog -> cancelPropertyCompletion());
        childDialog.setOnShowListener(d->{childDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{model.setAttribute(model.selected(),name.getText().toString().trim(),value.getText().toString());childDialog.dismiss();refresh();}catch(Exception error){value.setError(error.getMessage());}});childDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{try{model.setAttribute(model.selected(),name.getText().toString().trim(),null);childDialog.dismiss();refresh();}catch(Exception error){name.setError(error.getMessage());}});});childDialog.show();
    }
    private void chooseAttribute(AlertDialog window, String selected, Button button, List<String> names,
                                 BiConsumer<String,List<String>> choose) {
        if(propertyClient!=null)return;
        try {
            IdeLayoutDocument.AttributeProbe probe = model.attributeProbe(selected);
            requestPropertyCompletion(window, selected, probe.text, probe.offset, button, (edits, error) -> {
                List<String> suggestions = model.attributeSuggestions(selected, probe, edits);
                suggestions.removeAll(names);
                showAttributeChoices(selected, names, suggestions, choose);
            });
        } catch (Exception error) {
            showAttributeChoices(selected, names, Collections.emptyList(), choose);
        }
    }
    private void showAttributeChoices(String selected, List<String> names, List<String> suggestions,
                                      BiConsumer<String,List<String>> choose) {
        LinkedHashSet<String> candidates = new LinkedHashSet<>(suggestions);
        candidates.addAll(names);
        List<String> available = model.availableAttributes(selected, new ArrayList<>(candidates));
        if(available.isEmpty())return;
        resourceDialog = builder().setTitle(R.string.ide_designer_add_attribute)
            .setItems(available.toArray(new String[0]), (dialog, index) -> choose.accept(available.get(index), suggestions))
            .setNegativeButton(android.R.string.cancel, null).show();
    }
    private void showValueChoices(EditText value, List<String> choices, boolean contextual) {
        if(choices.isEmpty()){
            Toast.makeText(context, contextual ? R.string.ide_designer_no_values : R.string.ide_designer_no_resources,
                Toast.LENGTH_LONG).show();
            return;
        }
        resourceDialog = builder().setTitle(R.string.ide_designer_choose_value)
            .setItems(choices.toArray(new String[0]), (dialog, index) -> value.setText(choices.get(index)))
            .setNegativeButton(android.R.string.cancel, null).show();
    }
    private void chooseTypedValue(AlertDialog window, String selected, EditText name, EditText value, Button button) {
        String attribute = name.getText().toString().trim(), input = value.getText().toString();
        try {
            IdeLayoutDocument.ValueProbe probe = model.valueProbe(selected, attribute, "");
            requestPropertyCompletion(window, selected, probe.text, probe.offset, button, (edits, error) -> {
                if(!attribute.equals(name.getText().toString().trim())||!input.equals(value.getText().toString()))return;
                List<String> choices = Collections.emptyList();
                try { choices = probe.values(edits); } catch (Exception invalid) { value.setError(invalid.getMessage()); }
                boolean typed = !choices.isEmpty();
                showValueChoices(value, typed ? choices : new ArrayList<>(resources.values.keySet()), typed);
            });
        } catch (Exception error) {
            showValueChoices(value, new ArrayList<>(resources.values.keySet()), false);
        }
    }
    private void completeValue(AlertDialog propertiesWindow, String selected, EditText name, EditText value, Button suggest) {
        if (propertyClient != null || dismissed) return;
        String attribute = name.getText().toString().trim();
        String input = value.getText().toString();
        try {
            IdeLayoutDocument.ValueProbe probe = model.valueProbe(selected, attribute, input);
            requestPropertyCompletion(propertiesWindow, selected, probe.text, probe.offset, suggest, (edits, error) -> {
                if (!attribute.equals(name.getText().toString().trim()) || !input.equals(value.getText().toString())) return;
                try {
                    if (error != null) throw error;
                    List<String> suggestions = probe.values(edits);
                    if (suggestions.isEmpty()) value.setError(context.getString(R.string.ide_designer_no_suggestions));
                    else resourceDialog = builder().setTitle(R.string.ide_designer_suggest_value)
                        .setItems(suggestions.toArray(new String[0]), (dialog, index) -> value.setText(suggestions.get(index)))
                        .setNegativeButton(android.R.string.cancel, null).show();
                } catch(Exception failure) {
                    value.setError(failure instanceof IdeProjectModelStore.StaleModelException
                        ? context.getString(R.string.ide_designer_variant_sync) : failure.getMessage());
                }
            });
        } catch (Exception error) {
            value.setError(error.getMessage());
        }
    }
    private void requestPropertyCompletion(AlertDialog window, String selected, String text, int offset, Button button,
                                           BiConsumer<List<IdeCompletionSnapshot.Edit>,Exception> receive) throws IOException {
        String layout = model.xml();
        IdeCompletionSnapshot completion = new IdeCompletionSnapshot(pending.receipt.withActiveText(text), offset, false);
        IdeNativeLanguageClient client = new IdeNativeLanguageClient(languageSession);
        propertyClient = client;
        button.setEnabled(false);
        Context application = context.getApplicationContext();
        propertyWorker = new Thread(() -> {
            List<IdeCompletionSnapshot.Edit> edits = Collections.emptyList();
            Exception error = null;
            try {
                IdeDiagnosticsSnapshot sources = completion.sources;
                org.json.JSONObject result = client.request(application, sources.project, sources.file, sources.text,
                    sources.version, completion.offset, sources.documents(), "xml-complete");
                edits = completion.edits(result);
            } catch (Exception failure) {
                error = failure;
            }
            List<IdeCompletionSnapshot.Edit> result = edits;
            Exception failure = error;
            handler.post(() -> {
                if(propertyClient!=client)return;
                propertyClient=null;
                propertyWorker=null;
                button.setEnabled(true);
                if(!dismissed&&window.isShowing()&&layout.equals(model.xml())&&selected.equals(model.selected()))
                    receive.accept(result,failure);
            });
        }, "ide-designer-properties");
        propertyWorker.start();
    }
    private void cancelPropertyCompletion() {
        IdeNativeLanguageClient client = propertyClient;
        propertyClient = null;
        if (propertyWorker != null) propertyWorker.interrupt();
        propertyWorker = null;
        if (client != null) client.cancel();
    }
    private String declaredTheme(String reference){return reference.isEmpty()?context.getString(R.string.ide_designer_theme_undeclared):reference;}
    private String themeLabel(){
        if(pending.previewThemeSource.equals("application"))return context.getString(R.string.ide_designer_theme_application,declaredTheme(pending.previewTheme));
        if(pending.previewThemeSource.startsWith("activity:"))return context.getString(
            pending.automaticTheme?R.string.ide_designer_theme_automatic_activity:R.string.ide_designer_theme_activity,
            pending.previewThemeSource.substring(9),declaredTheme(pending.previewTheme));
        if(pending.previewThemeSource.startsWith("runtime:"))
            return context.getString(R.string.ide_designer_runtime_theme,pending.previewTheme);
        return pending.previewThemeSource.isEmpty()?context.getString(R.string.ide_designer_theme_none):pending.previewTheme;
    }
    private void themes(){
        List<String> choices=new ArrayList<>(),keys=new ArrayList<>(),labels=new ArrayList<>();
        choices.add(pending.automaticReference());keys.add("automatic");labels.add(context.getString(R.string.ide_designer_theme_automatic));
        choices.add("");keys.add("");labels.add(context.getString(R.string.ide_designer_theme_none));
        for(String theme:pending.runtimeChoices){
            choices.add(theme);keys.add("runtime:"+theme);labels.add(context.getString(R.string.ide_designer_runtime_theme,theme));
        }
        if(!resources.manifest.source.isEmpty()){
            choices.add(resources.manifest.applicationTheme);keys.add("application");labels.add(context.getString(R.string.ide_designer_theme_application,declaredTheme(resources.manifest.applicationTheme)));
            for(Map.Entry<String,String> activity:resources.manifest.activityThemes.entrySet()){
                choices.add(activity.getValue());keys.add("activity:"+activity.getKey());labels.add(context.getString(R.string.ide_designer_theme_activity,activity.getKey(),declaredTheme(activity.getValue())));
            }
        }
        choices.addAll(resources.styles.names);keys.addAll(resources.styles.names);labels.addAll(resources.styles.names);
        resourceDialog=builder().setTitle(R.string.ide_designer_theme).setSingleChoiceItems(labels.toArray(new String[0]),Math.max(0,keys.indexOf(pending.automaticTheme?"automatic":pending.previewThemeSource)),(d,which)->{
            pending.automaticTheme=keys.get(which).equals("automatic");
            if (pending.automaticTheme) pending.useAutomaticTheme();
            else {pending.previewTheme=choices.get(which);pending.previewThemeSource=keys.get(which);}
            if(drawingWorker!=null){resourceReloadPending=true;drawingCancelled=true;drawingWorker.interrupt();}
            d.dismiss();refresh();
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void configuration(){
        LinearLayout fields=column();fields.setPadding(dp(20),dp(8),dp(20),0);
        Spinner appearance=previewOption(fields,R.string.ide_designer_appearance,pending.appearance.ordinal(),
            R.string.ide_designer_light,R.string.ide_designer_dark,R.string.ide_designer_follow_ide);
        Spinner direction=previewOption(fields,R.string.ide_designer_direction,pending.direction.ordinal(),
            R.string.ide_designer_follow_locale,R.string.ide_designer_ltr,R.string.ide_designer_rtl);
        resourceDialog=builder().setTitle(R.string.ide_designer_configuration).setView(fields)
            .setPositiveButton(android.R.string.ok,(dialog,which)->{
                IdeLayoutConfigurations.Appearance selectedAppearance=IdeLayoutConfigurations.Appearance.values()[appearance.getSelectedItemPosition()];
                IdeLayoutConfigurations.Direction selectedDirection=IdeLayoutConfigurations.Direction.values()[direction.getSelectedItemPosition()];
                if(selectedAppearance==pending.appearance&&selectedDirection==pending.direction)return;
                pending.appearance=selectedAppearance;pending.direction=selectedDirection;
                if(drawingWorker!=null){
                    pending.drawablePluginRequested=true;resourceReloadPending=true;drawingCancelled=true;drawingWorker.interrupt();
                }else prepareResources(true);
            }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private Spinner previewOption(LinearLayout fields,int label,int selected,int... options){
        String[] values=new String[options.length];
        for(int i=0;i<options.length;i++)values[i]=context.getString(options[i]);
        TextView title=new TextView(context);title.setText(label);fields.addView(title);
        Spinner spinner=new Spinner(context);spinner.setContentDescription(context.getString(label));
        spinner.setAdapter(new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,values));
        spinner.setSelection(selected);fields.addView(spinner,new LinearLayout.LayoutParams(-1,-2));
        return spinner;
    }
    private void showXml() {
        String xml = model.xml();
        IdeCodeEditor editor = new IdeCodeEditor(context, "layout.xml");
        editor.setEditable(false);
        editor.setUndoEnabled(false);
        editor.setText(xml);
        editor.setMinimumHeight(dp(320));
        IdeSyntax syntax = new IdeSyntax(editor, "layout.xml");
        AlertDialog viewer = builder().setTitle(R.string.ide_designer_xml)
            .setView(editor)
            .setNeutralButton(R.string.ide_designer_copy_xml, (dialog, which) -> {
                ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
                clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.ide_designer_xml), xml));
                if (android.os.Build.VERSION.SDK_INT < 33)
                    Toast.makeText(context, R.string.ide_designer_xml_copied, Toast.LENGTH_SHORT).show();
            })
            .setPositiveButton(android.R.string.ok, null)
            .create();
        childDialog = viewer;
        viewer.setOnDismissListener(dialog -> {
            syntax.detach();
            editor.release();
            if (childDialog == viewer) childDialog = null;
        });
        viewer.show();
    }
    private LinearLayout column(){LinearLayout v=new LinearLayout(context);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(context);v.setOrientation(LinearLayout.HORIZONTAL);return v;}
    private TextView metadata(LinearLayout parent, int id) {
        TextView text = new TextView(context);
        text.setId(id);
        text.setSingleLine(true);
        text.setTextSize(10);
        text.setGravity(Gravity.CENTER_VERTICAL);
        text.setTextColor(color(R.color.local_games_on_surface_secondary));
        text.setEllipsize(TextUtils.TruncateAt.END);
        parent.addView(text, new LinearLayout.LayoutParams(0, dp(22), 1));
        return text;
    }

    private void mode(LinearLayout parent, Mode mode, int title) {
        Button button = new Button(context, null, android.R.attr.borderlessButtonStyle);
        button.setText(title);
        button.setTextSize(12);
        button.setAllCaps(false);
        button.setSingleLine(true);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(dp(2), 0, dp(2), 0);
        button.setOnClickListener(v -> {
            pending.mode = mode;
            if (mode == Mode.PREVIEW) {
                code.clearFocus();
                android.view.inputmethod.InputMethodManager keyboard = context.getSystemService(android.view.inputmethod.InputMethodManager.class);
                if (keyboard != null) keyboard.hideSoftInputFromWindow(code.getWindowToken(), 0);
            }
            layoutPanes(panes.getWidth());
        });
        parent.addView(button, new LinearLayout.LayoutParams(0, dp(34), 1));
        modeButtons.put(mode, button);
    }

    private ImageButton icon(LinearLayout parent, int label, int drawable, Runnable click) {
        ImageButton button = new ImageButton(context);
        button.setImageResource(drawable);
        button.setImageTintList(new ColorStateList(
            new int[][] {new int[] {-android.R.attr.state_enabled}, new int[0]},
            new int[] {color(R.color.local_games_outline) | 0x47000000, color(R.color.local_games_on_surface)}));
        button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        button.setPadding(dp(10), dp(10), dp(10), dp(10));
        button.setBackground(controlBackground(false));
        label(button, context.getString(label));
        if (click != null) button.setOnClickListener(v -> click.run());
        parent.addView(button, new LinearLayout.LayoutParams(dp(40), -1));
        return button;
    }

    private void label(View control, CharSequence text) {
        control.setContentDescription(text);
        TooltipCompat.setTooltipText(control, text);
    }

    private RippleDrawable controlBackground(boolean selected) {
        GradientDrawable surface = new GradientDrawable();
        surface.setCornerRadius(context.getResources().getDimension(R.dimen.ui_corner_radius_control));
        surface.setColor(selected ? color(R.color.local_games_selected_surface) : android.graphics.Color.TRANSPARENT);
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(context.getResources().getDimension(R.dimen.ui_corner_radius_control));
        mask.setColor(android.graphics.Color.WHITE);
        return new RippleDrawable(ColorStateList.valueOf(color(R.color.local_games_surface_pressed)), surface, mask);
    }

    private View rule() {
        View divider = new View(context);
        divider.setBackgroundColor(color(R.color.local_games_outline));
        return divider;
    }

    private int color(int id) { return androidx.core.content.ContextCompat.getColor(context, id); }
    private int dp(int n){return Math.round(n*context.getResources().getDisplayMetrics().density);}
    private final class PreviewViewport extends FrameLayout {
        private final int inset, touchSlop;
        private int previewWidth = 1, previewHeight = 1;
        private int startScrollX, startScrollY, pointerId = MotionEvent.INVALID_POINTER_ID;
        private float downX, downY;
        private boolean panning;

        PreviewViewport(Context context) {
            super(context);
            inset = dp(6);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            setBackgroundColor(androidx.core.content.ContextCompat.getColor(context, R.color.local_games_background));
        }

        void setPreviewSize(Configuration profile, float density) {
            int width = Math.max(1, Math.round(profile.screenWidthDp * density));
            int height = Math.max(1, Math.round(profile.screenHeightDp * density));
            if (width == previewWidth && height == previewHeight) return;
            previewWidth = width;
            previewHeight = height;
            requestLayout();
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
            canvas.measure(MeasureSpec.makeMeasureSpec(previewWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(previewHeight, MeasureSpec.EXACTLY));
            float scale = pending.previewAtActualSize ? 1f : Math.max(0f, Math.min(1f,
                Math.min((width - 2f * inset) / previewWidth, (height - 2f * inset) / previewHeight)));
            canvas.setPivotX(0);
            canvas.setPivotY(0);
            canvas.setScaleX(scale);
            canvas.setScaleY(scale);
            setMeasuredDimension(width, height);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int x = Math.max(inset, Math.round((r - l - previewWidth * canvas.getScaleX()) / 2));
            int y = Math.max(inset, Math.round((b - t - previewHeight * canvas.getScaleY()) / 2));
            canvas.layout(x, y, x + previewWidth, y + previewHeight);
            scrollTo(pending.previewScrollX, pending.previewScrollY);
        }

        private int scrollRange(int contentSize, int viewportSize) {
            return pending.previewAtActualSize ? Math.max(0, contentSize + 2 * inset - viewportSize) : 0;
        }

        @Override public void scrollTo(int x, int y) {
            x = Math.max(0, Math.min(x, scrollRange(previewWidth, getWidth())));
            y = Math.max(0, Math.min(y, scrollRange(previewHeight, getHeight())));
            super.scrollTo(x, y);
            if (pending.previewAtActualSize) {
                pending.previewScrollX = x;
                pending.previewScrollY = y;
            }
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    beginTouch(event);
                    return false;
                case MotionEvent.ACTION_MOVE:
                    int pointer = event.findPointerIndex(pointerId);
                    if (!canStartPan(event, pointer)) return false;
                    panning = true;
                    pan(event, pointer);
                    return true;
                default:
                    return super.onInterceptTouchEvent(event);
            }
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    beginTouch(event);
                    return scrollRange(previewWidth, getWidth()) > 0 || scrollRange(previewHeight, getHeight()) > 0;
                case MotionEvent.ACTION_MOVE:
                    int pointer = event.findPointerIndex(pointerId);
                    if (pointer >= 0 && (panning || canStartPan(event, pointer))) {
                        panning = true;
                        pan(event, pointer);
                    }
                    return true;
                default:
                    return true;
            }
        }

        private void beginTouch(MotionEvent event) {
            pointerId = event.getPointerId(0);
            downX = event.getX();
            downY = event.getY();
            startScrollX = getScrollX();
            startScrollY = getScrollY();
            panning = false;
        }

        private boolean canStartPan(MotionEvent event, int pointer) {
            // Let the preview's long-press gesture continue to pick up editable widgets.
            if (pointer < 0 || event.getEventTime() - event.getDownTime() > IdeLayoutPreview.DRAG_HOLD_MS) return false;
            return (scrollRange(previewWidth, getWidth()) > 0 && Math.abs(event.getX(pointer) - downX) > touchSlop)
                || (scrollRange(previewHeight, getHeight()) > 0 && Math.abs(event.getY(pointer) - downY) > touchSlop);
        }

        private void pan(MotionEvent event, int pointer) {
            scrollTo(startScrollX + Math.round(downX - event.getX(pointer)),
                startScrollY + Math.round(downY - event.getY(pointer)));
        }
    }
}
