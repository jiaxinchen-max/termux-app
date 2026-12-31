package com.termux.ui.activity;

import com.termux.ui.keyboard.*;
import android.content.*;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.*;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.annotation.Nullable;
import androidx.activity.OnBackPressedCallback;
import androidx.documentfile.provider.DocumentFile;
import com.termux.ui.R;
import com.termux.ui.activity.IdeWorkspaceToolbar.Action;
import com.termux.ui.api.LocalGames;
import com.termux.ui.platform.IdePreference;
import com.termux.ui.ide.*;
import com.termux.ui.ide.agent.*;
import io.github.rosemoe.sora.event.ContentChangeEvent;
import io.github.rosemoe.sora.event.SelectionChangeEvent;
import io.github.rosemoe.sora.widget.component.EditorTextActionWindow;
import io.github.rosemoe.sora.event.ScrollEvent;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import java.util.concurrent.*;

/** IDE welcome page and shared lifecycle for the project workbench. */
public class IdeActivity extends AppUiActivity implements IdeTemplateWizard.Listener, IdeLinuxProjectWizard.Listener {
    static final String EXTRA_EMBEDDED_RUN = "ide.embedded.run";
    public static final String EXTRA_SHOW_TASK = "ide.showTask";
    private static final String EXTRA_RETURN_TO_WELCOME = "ide.returnToWelcome";
    private static final String EXTRA_EXPORT_PROJECT = "ide.exportProject";
    private static final int IMPORT_ZIP = 305, EXPORT_PROJECT = 306;
    private static final int MAX_EDITOR_SIZE = IdeEditorBuffer.MAX_LENGTH, IMPORT = 301, EXPORT = 302, EXPORT_LOG = 303, EXPORT_RUN_LOG = 304;
    private static final String UI_FONT_PERCENT = "ui_font_percent";
    private static final int MIN_UI_FONT_PERCENT = 50, MAX_UI_FONT_PERCENT = 150;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private IdeWorkspace workspace;
    private boolean linuxWorkspace, nativeLinuxTask, observedProgramActive;
    private IdeProjectCapabilities projectCapabilities = IdeProjectCapabilities.ANDROID;
    private TextView programEmpty;
    private File directory, editing, exportFile;
    private String exportRunLog;
    private Uri exportRunLogDestination;
    private IdeRunLogExport.Pending preparingRunLogExport;
    private String exportLog;
    private Uri exportLogDestination;
    private IdeTaskLogExport.Pending preparingLogExport;
    private androidx.appcompat.app.AlertDialog projectImportDialog, projectTransferDialog, projectExportDialog;
    private TextView projectTransferProgress;
    private LinearLayout content;
    private Button taskMenuButton;
    private android.view.MenuItem taskMenuAction;
    private PopupMenu taskMenu;
    private IdeTaskLogFollower taskLogFollower;
    private TextView title, status, logView;
    private TextView automaticDiagnosticStatus;
    private IdeAutoDiagnostics<IdeDiagnosticsSnapshot, org.json.JSONObject> automaticDiagnostics;
    private boolean automaticResumed, nativeBuildActive, automaticOwnsMarkers;
    private int automaticDiagnosticCount;
    private Exception automaticDiagnosticError;
    private IdeAutoDiagnostics<IdeCompletionSnapshot, org.json.JSONObject> automaticCompletion;
    private TextView automaticCompletionStatus;
    private boolean automaticCompletionRequested;
    private boolean automaticCompletionDeleting;
    private int automaticCompletionCount;
    private Exception automaticCompletionError;
    private String automaticCompletionWarning;
    private long automaticCompletionWakeupAt = -1;
    private String automaticCompletionCandidateKey;
    private int automaticCompletionRefinementDelay = 300;
    private final Runnable automaticCompletionFinished = () -> tickAutomaticCompletion();
    private final Runnable automaticCompletionRefinement = () -> {
        if (automaticCompletionAllowed() && automaticCompletion != null) {
            automaticCompletion.changed();
            scheduleAutomaticCompletionWakeup();
        }
    };
    private final Runnable automaticCompletionWakeup = () -> {
        automaticCompletionWakeupAt = -1;
        tickAutomaticCompletion();
    };
    private IdeAutoDiagnostics<IdeSignatureSnapshot, org.json.JSONObject> automaticSignature;
    private TextView automaticSignatureStatus;
    private boolean automaticSignatureRequested;
    private int automaticSignatureCount;
    private Exception automaticSignatureError;
    private IdeSignatureSnapshot automaticSignatureReceipt;
    private CharSequence automaticSignatureText;
    private IdeCodeEditor editor;
    private IdeEditorKeysBar editorKeys;
    private IdeDebugEditorBinding debugEditor;
    private IdeDebugPanel debugPanel;
    private String lastDebugLocation="", shownDebugPause="";
    private long debugBreakpointRevision=-1;
    private IdeSyntax syntax;
    private IdeLayoutDesigner layoutDesigner;
    private IdeLinuxUiDesigner linuxUiDesigner;
    private IdeRunLogPanel runLogWindow;
    private IdeEditorSearch editorSearch;
    private LinearLayout searchPanel;
    private IdeProjectSearchPanel projectSearch;
    private IdeNativeLanguageClient languageClient;
    private IdeNativeLanguageClient.LanguageSession languageSession = new IdeNativeLanguageClient.LanguageSession();
    private IdeTemplateClient templateClient;
    private androidx.appcompat.app.AlertDialog templateProgress;
    private androidx.appcompat.app.AlertDialog languageProgress, closeFilesDialog, settingsDialog, launchDialog, completionDetailsDialog, codeActionsDialog, deleteProjectDialog;
    private String savedText;
    private Runnable afterSave;
    private boolean busy, refreshingTask;
    private long linuxBuildLoadSequence;
    private final IdeLinuxTargetRefresh linuxTargetRefresh = new IdeLinuxTargetRefresh();
    private FrameLayout pageHost, editorHost;
    private ScrollView pageScroll, treeScroll, logScroll;
    private LinearLayout workbench, treeRows, tabs, logPanel;
    private IdeLogDock logDock;
    private IdeLinuxRunPanel linuxRunPanel;
    private Bundle restoredLinuxRun;
    private IdeImeController imeController;
    private IdeTerminalPanel projectTerminal;
    private LinearLayout statusBar;
    private Button toggleSidebar, toggleBottomPane;
    private EditText buildLogFilter;
    private String buildLogQuery = "", buildLogOutput = "";
    private IdeJobStore.LogPosition buildLogEnd;
    private boolean logFiltersExpanded, restoredLogMaximized, restoredProgramMaximized;
    private float restoredLogHeight;
    private IdeWorkspaceToolbar workspaceToolbar;
    private IdeEditorToolbar editorToolbar;
    private UiNavigation navigation;
    private androidx.appcompat.widget.Toolbar rootToolbar;
    private View sidebarDivider, searchOverlay;
    private boolean editorFullscreen, fullscreenApplied, editorActionsExpanded, sidebarHidden, sidebarPinned;
    private int previousSystemBarsBehavior;
    private static final long SIDEBAR_HIDE_MS = 4000;
    private final Runnable hideIdleSidebar = this::hideIdleSidebar;
    private IdeEditorSession session = new IdeEditorSession();
    private boolean inWorkspace;
    private boolean offerLastProject;
    private androidx.appcompat.app.AlertDialog reopenProjectDialog;
    private androidx.appcompat.app.AlertDialog projectCloseDialog;
    private IdeProjectClose.State shownCloseState;
    private final BackExitConfirmation exitConfirmation = new BackExitConfirmation();
    private Toast exitToast;
    private androidx.appcompat.app.AlertDialog appExitDialog;
    private enum ProjectPane {
        SHORTCUTS(R.string.ide_customize_sidebar), TOOLS(R.string.ide_preferences), SEARCH(R.string.ide_project_search),
        INDEX(R.string.ide_project_index), TASKS(R.string.ide_gradle_tasks), VARIANTS(R.string.ide_gradle_variants),
        BUILD(R.string.ide_build), OUTLINE(R.string.ide_symbol_outline), PRACTICE(R.string.ide_practice_notebook), AGENT(R.string.ide_agent);
        final int title;
        ProjectPane(int title) { this.title = title; }
    }
    private final EnumMap<ProjectPane, View> projectPanes = new EnumMap<>(ProjectPane.class);
    private ProjectPane activePane;
    private IdeSymbolOutlinePanel symbolOutline;
    private IdePracticePanel practicePanel;
    private IdeAgentPanel agentPanel;
    private IdeAgentHistoryPanel agentHistory;
    private Runnable cancelCodeNavigation;
    private enum PreferenceCategory {
        APPEARANCE(R.string.ide_preferences_appearance), GRADLE(R.string.ide_preferences_gradle),
        TOOLCHAIN(R.string.ide_preferences_toolchain), PROJECT(R.string.ide_preferences_project),
        ABOUT(R.string.ide_preferences_about);

        final int title;
        PreferenceCategory(int title) { this.title = title; }
    }
    private PreferenceCategory preferenceCategory;
    private LinearLayout preferenceRows;
    private enum BottomPane { BUILD, RUN, TERMINAL, PROGRAM, DEBUG }
    private BottomPane activeBottomPane, lastBottomPane = BottomPane.TERMINAL;
    private FrameLayout projectPanelHost;
    private LinearLayout projectPanel;
    private LinearLayout portraitWorkspaceSurface;
    private TextView projectPanelTitle;
    private File toolProject, resourceProject;
    private enum Page { DIRECTORY, TOOLS, TASK }
    private Page page = Page.DIRECTORY;
    private int treeGeneration, treeLimit = 500;
    private LinearLayout treeToolbar, treeTools;
    private Button treeRefresh, treeLocate, treeExpand, treeCollapse;
    private int treeScrollInteraction;
    private boolean treeExpandAll, treeCollapsed;
    private String treeReveal;
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (session.appExitDispatched || session.appExitFailure != null) return;
            finishFileMutation(); finishDocumentSave(); refreshProjectClose(); tickProjectTransfer();
            if (session.appExitDispatched || session.appExitFailure != null) return;
            copyPendingLogExport(); copyPendingRunLogExport(); tickAutomaticCompletion(); tickAutomaticSignature(); tickAutomaticDiagnostics(); refreshTask(); refreshDebug(); handler.postDelayed(this, 500); }
    };

    @Override protected void attachBaseContext(Context base) {
        int percent = uiFontPercent(base);
        if (percent != 100) {
            Configuration font = new Configuration();
            font.fontScale = base.getResources().getConfiguration().fontScale * (percent / 100f);
            base = base.createConfigurationContext(font);
        }
        super.attachBaseContext(base);
    }

    private static int uiFontPercent(Context context) {
        Object saved = context.getSharedPreferences("termux_ide", MODE_PRIVATE).getAll().get(UI_FONT_PERCENT);
        int percent = saved instanceof Integer ? (int) saved : 100;
        return percent >= MIN_UI_FONT_PERCENT && percent <= MAX_UI_FONT_PERCENT ? percent : 100;
    }

    protected boolean isProjectActivity() { return false; }

    @Override protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        Object retained = getLastCustomNonConfigurationInstance();
        if (retained instanceof IdeEditorSession) session = (IdeEditorSession) retained;
        if (session.appExitDispatched) return;
        if (state == null) session.requestedProjectExport = getIntent().getStringExtra(EXTRA_EXPORT_PROJECT);
        getIntent().removeExtra(EXTRA_EXPORT_PROJECT);
        if (session.projectTransfer != null) busy = true;
        restoredLinuxRun = state == null ? null : state.getBundle("embeddedLinuxRun");
        offerLastProject = !isProjectActivity() && !getIntent().getBooleanExtra(EXTRA_RETURN_TO_WELCOME, false)
            && (state == null || state.getBoolean("offerLastProject"));
        editorFullscreen = state != null && state.getBoolean("editorFullscreen");
        editorActionsExpanded = state != null && state.getBoolean("editorActionsExpanded");
        sidebarHidden = state != null && state.getBoolean("sidebarHidden");
        treeExpandAll = state != null && state.getBoolean("treeExpandAll");
        treeCollapsed = state != null && state.getBoolean("treeCollapsed");
        sidebarPinned = getSharedPreferences("termux_ide", MODE_PRIVATE).getBoolean("workspace_sidebar_pinned", true);
        try {
            workspace = new IdeWorkspace(new File(getFilesDir(), "home/projects"));
            directory = workspace.root;
            io.execute(() -> {
                try { IdeBuildService.recover(getApplicationContext()); IdeBuildService.cleanupClone(getApplicationContext()); }
                catch (IOException e) { handler.post(() -> { if (!isFinishing() && !isDestroyed()) fail(e); }); }
            });
            if (state != null) {
                String saved = state.getString("directory");
                if (saved != null && workspace.checked(new File(saved)).isDirectory()) directory = new File(saved);
                String export = state.getString("export");
                if (export != null) exportFile = checkedArtifact(export);
                String runtimeLog = state.getString("exportRunLog");
                if (runtimeLog != null) {
                    try {
                        exportRunLog = new IdeRunLogExport(getCacheDir()).checked(runtimeLog).getPath();
                        exportRunLogDestination = state.getParcelable("exportRunLogDestination");
                    } catch (IOException ignored) { }
                }
                String log = state.getString("exportLog");
                if (log != null) {
                    try {
                        exportLog = new IdeTaskLogExport(getCacheDir()).checked(log).getPath();
                        exportLogDestination = state.getParcelable("exportLogDestination");
                    }
                    catch (IOException ignored) { }
                }
            }
            if (isProjectActivity() && directory.equals(workspace.root)) {
                String name = getIntent().getStringExtra(IdeWorkspaceActivity.EXTRA_PROJECT);
                if (name == null || !(directory = workspace.project(name)).isDirectory())
                    throw new IOException(getString(R.string.ide_reopen_project_unavailable));
            }
        } catch (IOException e) { fail(e); finish(); return; }
        if (state != null) {
            String category = state.getString("preferenceCategory");
            if (category != null && !"AGENT".equals(category)) preferenceCategory = PreferenceCategory.valueOf(category);
            String sidebarPane = state.getString("activePane");
            String bottomPane = state.getString("activeBottomPane", state.getString("activeLog"));
            if ("TERMINAL".equals(sidebarPane) || "DEBUG".equals(sidebarPane)) {
                if (bottomPane == null) bottomPane = sidebarPane;
            } else restoreProjectPane(sidebarPane);
            if (bottomPane != null) activeBottomPane = BottomPane.valueOf(bottomPane);
            lastBottomPane = BottomPane.valueOf(state.getString("lastBottomPane",
                activeBottomPane == null ? BottomPane.TERMINAL.name() : activeBottomPane.name()));
            shownDebugPause = state.getString("shownDebugPause", "");
            lastDebugLocation = state.getString("lastDebugLocation", "");
            logFiltersExpanded = state.getBoolean("logFiltersExpanded");
            restoredLogMaximized = state.getBoolean("logMaximized");
            restoredProgramMaximized = state.getBoolean("programMaximized");
            restoredLogHeight = state.getFloat("logHeight");
            buildLogQuery = state.getString("buildLogQuery", "");
        }
        if (session.fileMutation != null) { busy = true; directory = session.fileMutation.plan.project; }
        if (session.projectClose == null && state != null && state.containsKey("closingProject")) {
            try {
                File previous = workspace.project(state.getString("closingProject"));
                File target = workspace.checked(new File(state.getString("closingDirectory", workspace.root.getPath())));
                session.projectClose = new IdeProjectClose(previous, target, state.getInt("closingDestination"),
                    state.getBoolean("closingDelete"));
                session.projectClose.failure = new IOException(getString(R.string.ide_project_close_interrupted));
                session.projectClose.state = IdeProjectClose.State.FAILED;
            } catch (IOException error) { fail(error); }
        }
        if (session.projectClose != null) directory = session.projectClose.project;
        if (session.pendingSave != null || session.projectClose != null) busy = true;
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.color.local_games_background);
        com.google.android.material.appbar.MaterialToolbar heading =
            new com.google.android.material.appbar.MaterialToolbar(this);
        rootToolbar = heading;
        heading.setId(R.id.ide_root_toolbar);
        heading.setContentInsetsRelative(0, 0);
        heading.setMinimumHeight(0);
        title = text(16); title.setSingleLine(); title.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        heading.addView(title, new androidx.appcompat.widget.Toolbar.LayoutParams(-1, -2,
            Gravity.START | Gravity.CENTER_VERTICAL));
        taskMenuButton = IdeWorkspaceToolbar.iconButton(this, R.string.ide_more, R.drawable.ide_ic_more_horizontal);
        taskMenuButton.setVisibility(View.GONE); taskMenuButton.setOnClickListener(view -> showTaskMenu());
        taskMenuAction = heading.getMenu().add(getString(R.string.ide_more));
        taskMenuAction.setActionView(taskMenuButton).setShowAsAction(android.view.MenuItem.SHOW_AS_ACTION_ALWAYS);
        taskMenuAction.setVisible(false);
        root.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        pageHost = new FrameLayout(this);
        pageScroll = new ScrollView(this); pageScroll.setFillViewport(true);
        content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(8), dp(12), dp(8)); pageScroll.addView(content);
        pageHost.addView(pageScroll);
        root.addView(pageHost, new LinearLayout.LayoutParams(-1, 0, 1));
        status = text(12); status.setSingleLine(); status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status.setOnClickListener(v -> {
            if (inWorkspace && activeBottomPane == BottomPane.BUILD) showBottomPane(null);
            else showTask();
        });
        statusBar = new LinearLayout(this);
        statusBar.setGravity(Gravity.CENTER_VERTICAL);
        statusBar.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        toggleSidebar = panelToggle(R.id.ide_reveal_sidebar, R.string.ide_hide_sidebar, R.drawable.ide_ic_sidebar, () -> {
            boolean hidden = !sidebarHidden;
            if (!hidden) session.treeVisible = true;
            setSidebarHidden(hidden);
        });
        toggleBottomPane = panelToggle(R.id.ide_toggle_bottom_panel, R.string.ide_show_bottom_panel, R.drawable.ide_ic_bottom_panel,
            () -> showBottomPane(activeBottomPane == null ? lastBottomPane : null));
        root.addView(statusBar);
        setContentView(root);
        imeController = new IdeImeController(this, root, focus -> Build.VERSION.SDK_INT < 26 || linuxRunPanel == null ? null : linuxRunPanel.inputAnchor(focus));
        initializeAutomaticDiagnostics();
        initializeAutomaticCompletion();
        initializeAutomaticSignature();
        if (isProjectActivity()) {
            WindowInsetsPadding.apply(root, true, true, true, true);
        } else {
            navigation = UiNavigation.install(this, R.id.local_games_navigation_ide, destination -> {
                resetExitConfirmation();
                if (destination != R.id.local_games_navigation_ide) requestWorkspaceClose(directory, destination);
                return false;
            });
            navigation.setLandscapeToolbar(heading);
        }
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (busy || page != Page.DIRECTORY || inWorkspace || editing != null || logView != null
                        || !directory.equals(workspace.root)) resetExitConfirmation();
                if (busy || session.appExitDispatched) return;
                if (editorSearch != null && editorSearch.hide()) { resetExitConfirmation(); return; }
                if (editorFullscreen) { toggleEditorFullscreen(); return; }
                if (preferenceCategory != null && (page == Page.TOOLS || inWorkspace && activePane == ProjectPane.TOOLS)) {
                    selectPreferenceCategory(null);
                    return;
                }
                if (page != Page.DIRECTORY) { showDirectory(); return; }
                if (inWorkspace && closeProjectOverlay()) return;
                if (inWorkspace && activeBottomPane != null) {
                    if (!logDock.restoreHeight()) showBottomPane(null);
                    return;
                }
                if (inWorkspace && activePane != null) { showFileTree(); return; }
                if (inWorkspace && treeScroll.getVisibility() == View.VISIBLE
                    && getResources().getConfiguration().screenWidthDp < 600) { toggleTree(); return; }
                if (inWorkspace) { requestWorkspaceClose(workspace.root, 0); return; }
                afterDiscard(() -> {
                    if (inWorkspace) { directory = workspace.root; showDirectory(); }
                    else if (editing != null || logView != null) showDirectory();
                    else if (!directory.equals(workspace.root)) { directory = directory.getParentFile(); showDirectory(); }
                    else confirmExitFromBack();
                });
            }
        });
        boolean requestedTask = session.projectClose == null && getIntent().getBooleanExtra(EXTRA_SHOW_TASK, false);
        if (requestedTask && !isProjectActivity()) {
            showRequestedTask();
        } else if (session.projectClose != null || session.fileMutation != null || session.pendingSave != null) {
            showWorkspace();
        } else if (state != null && Page.TOOLS.name().equals(state.getString("page"))) {
            showPreferences();
        } else if (state != null && Page.TASK.name().equals(state.getString("page"))) {
            showTask();
        } else if (state != null && state.getString("editing") != null) {
            restoreEditor(state);
        } else showDirectory();
        if (requestedTask && isProjectActivity()) showRequestedTask();
        Bundle legacy = getIntent().getBundleExtra(EXTRA_EMBEDDED_RUN);
        if (legacy != null && session.projectClose == null) acceptLegacyRun(legacy);
        refreshProjectClose();
        if (session.appExitFailure != null) showAppExitFailure();
        if (Build.VERSION.SDK_INT >= 26 && session.projectTransfer == null && IdeProjectTransferTask.needsRecovery(this)) {
            session.recoverProjectTransfers = true;
        }
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        resetExitConfirmation();
        if (intent.hasExtra(EXTRA_EXPORT_PROJECT)) {
            if (busy) { fail(new IOException(getString(R.string.ide_transfer_busy))); return; }
            session.requestedProjectExport = intent.getStringExtra(EXTRA_EXPORT_PROJECT);
        }
        if (intent.getBooleanExtra(EXTRA_RETURN_TO_WELCOME, false)) {
            offerLastProject = false;
            directory = workspace.root;
            showDirectory();
        }
        Bundle legacy = intent.getBundleExtra(EXTRA_EMBEDDED_RUN);
        if (legacy != null) {
            acceptLegacyRun(legacy);
            return;
        }
        String project = intent.getStringExtra(IdeWorkspaceActivity.EXTRA_PROJECT);
        if (isProjectActivity() && resourceProject != null && project != null && !resourceProject.getName().equals(project)) {
            try {
                File target = workspace.project(project);
                if (!target.isDirectory()) throw new IOException(getString(R.string.ide_reopen_project_unavailable));
                requestWorkspaceClose(target, 0);
            } catch (IOException error) { fail(error); }
            return;
        }
        if (intent.getBooleanExtra(EXTRA_SHOW_TASK, false) && session.projectClose == null) showRequestedTask();
    }
    private void acceptLegacyRun(Bundle launch) {
        if(Build.VERSION.SDK_INT<26 || busy || session.projectClose != null)return;
        try {
            File requested=workspace.project(launch.getString("project"));
            if(!requested.isDirectory()||!IdeLinuxProject.isNative(requested))return;
            if (!isProjectActivity() && !inWorkspace) {
                openProject(requested, IdeWorkspaceActivity.open(this, requested.getName())
                    .putExtra(EXTRA_EMBEDDED_RUN, launch));
                return;
            }
            File current=currentProject();
            if(current!=null&&!current.equals(requested))throw new IOException(getString(R.string.ide_already_running));
            directory=requested;showDirectory();showLinuxRun(launch);
        }catch(Exception error){fail(error);}
    }

    private void showRequestedTask() {
        getIntent().removeExtra(EXTRA_SHOW_TASK);
        offerLastProject = false;
        if (isProjectActivity() && !inWorkspace) {
            activeBottomPane = BottomPane.BUILD;
            return;
        }
        if (!isProjectActivity() && !inWorkspace) {
            try {
                Properties task = new IdeJobStore(this).read();
                String name = task.getProperty("project");
                if (name != null && !"clone".equals(task.getProperty("operation"))) {
                    File project = workspace.project(name);
                    if (project.isDirectory()) {
                        openProject(project, IdeWorkspaceActivity.open(this, name).putExtra(EXTRA_SHOW_TASK, true));
                        return;
                    }
                }
            } catch (IOException error) { fail(error); }
        }
        showTask();
    }

    private void restoreEditor(Bundle state) {
        File file = new File(state.getString("editing"));
        NavigationCommit restorePosition = (origin, target) -> {
            target.cursor = state.getInt("editorCursor", target.cursor);
            target.selectionEnd = state.getInt("editorSelectionEnd", target.selectionEnd);
            target.scrollX = state.getInt("editorScrollX", target.scrollX);
            target.scroll = state.getInt("editorScrollY", target.scroll);
            return true;
        };
        String archive = state.getString("dependencyArchive");
        if (archive == null || session.documents.containsKey(file.getPath())) {
            openDocument(file, state.getString("text"), state.getString("saved"), null, restorePosition, null);
            return;
        }
        background(() -> IdeDependencySource.restore(archive, state.getString("dependencyEntry"), getFilesDir(), file),
            source -> openDocument(file, null, null, null, restorePosition, source), error -> {
                showDirectory();
                fail(error);
            });
    }

    @Override public Object onRetainCustomNonConfigurationInstance() { captureDocument(); return session; }

    @Override protected void onResume() {
        super.onResume();
        if (session.appExitDispatched || session.appExitFailure != null) return;
        resumeIde();
    }
    private void resumeIde() {
        if(agentPanel!=null)agentPanel.presented(session.agentTabSelected);
        languageSession.setPaused(false);
        if (!IdePreference.isEnabled(this)) { UiNavigation.openDestination(this, R.id.local_games_navigation_library); finish(); return; }
        automaticResumed = true;
        if(imeController!=null)imeController.active(true);
        if(editorKeys!=null)editorKeys.active(true);
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null)linuxRunPanel.show(inWorkspace&&!editorFullscreen&&activeBottomPane==BottomPane.PROGRAM);
        configureAutomaticDiagnostics(); configureAutomaticCompletion(); configureAutomaticSignature();
        handler.post(poll);
        scheduleSidebarHide();
        if (runLogWindow != null) runLogWindow.setVisible(inWorkspace && !editorFullscreen && activeBottomPane == BottomPane.RUN);
    }
    @Override protected void onPause() {
        if(agentPanel!=null)agentPanel.presented(false);
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null)linuxRunPanel.abandonPresentation();
        resetExitConfirmation();
        languageSession.setPaused(true);
        if(imeController!=null)imeController.active(false);
        if(editorKeys!=null)editorKeys.active(false);
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null)linuxRunPanel.show(false);
        automaticResumed = false;
        if (editor != null) editor.getComponent(EditorTextActionWindow.class).dismiss();
        cancelAutomaticCompletion();
        cancelAutomaticSignature();
        if (automaticDiagnostics != null) automaticDiagnostics.paused(true);
        handler.removeCallbacks(poll);
        if (runLogWindow != null) runLogWindow.setVisible(false);
        handler.removeCallbacks(hideIdleSidebar);
        super.onPause();
    }
    @Override protected void onDestroy() {
        if (projectImportDialog != null) projectImportDialog.dismiss();
        if (projectExportDialog != null) projectExportDialog.dismiss();
        if (projectTransferDialog != null) projectTransferDialog.dismiss();
        if (!isChangingConfigurations() && session.projectTransfer != null) session.projectTransfer.cancel();
        if (agentPanel != null) agentPanel.detach();
        if(agentHistory!=null)agentHistory.close();
        if(session.agents!=null){session.agents.detach();if(!isChangingConfigurations()){session.agents.close();session.agents=null;}}
        resetExitConfirmation();
        if (appExitDialog != null) appExitDialog.dismiss();
        cancelAutomaticCompletionWakeup();
        if(imeController!=null)imeController.close();
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null){linuxRunPanel.close();linuxRunPanel=null;}
        if (automaticCompletion != null) automaticCompletion.close();
        if (automaticSignature != null) automaticSignature.close();
        if (automaticDiagnostics != null) automaticDiagnostics.close();
        if (projectSearch != null) projectSearch.close();
        if (symbolOutline != null) symbolOutline.close();
        if (practicePanel != null) practicePanel.close();
        if (cancelCodeNavigation != null) cancelCodeNavigation.run();
        if (languageClient != null) languageClient.cancel();
        languageSession.close();
        if (templateClient != null) templateClient.cancel();
        if (templateProgress != null) templateProgress.dismiss();
        if (languageProgress != null) languageProgress.dismiss();
        if (closeFilesDialog != null) closeFilesDialog.dismiss();
        if (settingsDialog != null) settingsDialog.dismiss();
        if (launchDialog != null) launchDialog.dismiss();
        if (reopenProjectDialog != null) reopenProjectDialog.dismiss();
        if (projectCloseDialog != null) projectCloseDialog.dismiss();
        if (completionDetailsDialog != null) completionDetailsDialog.dismiss();
        if (codeActionsDialog != null) codeActionsDialog.dismiss();
        if (deleteProjectDialog != null) deleteProjectDialog.dismiss();
        if (layoutDesigner != null) {layoutDesigner.dismiss();layoutDesigner=null;}
        if (Build.VERSION.SDK_INT>=26 && linuxUiDesigner != null) {linuxUiDesigner.dismiss();linuxUiDesigner=null;}
        if (runLogWindow != null) runLogWindow.close();
        if (isChangingConfigurations()) session.terminals.detachViews();
        else {
            session.terminals.clear();
            if(resourceProject!=null && session.projectClose == null) {
                Context app=getApplicationContext();String leaving=resourceProject.getName();
                new Thread(()->{try{IdeBuildService.finishWorkspace(app,leaving);}catch(Exception ignored){ }},"ide-workspace-close").start();
            }
        }
        if (isFinishing() && (isProjectActivity() || resourceProject != null)) {
            session.layoutDesign = null; session.linuxUiDesign = null; IdeRunLogs.stop();
        }
        if (preparingRunLogExport != null) preparingRunLogExport.cancel();
        if (isFinishing()) clearRunLogExport();
        if (preparingLogExport != null) preparingLogExport.cancel();
        if (isFinishing()) clearLogExport();
        clearStandaloneTask();
        handler.removeCallbacksAndMessages(null); releaseEditor(); io.shutdownNow(); super.onDestroy();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        captureDocument();
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null)state.putBundle("embeddedLinuxRun",linuxRunPanel.save());
        else if(restoredLinuxRun!=null)state.putBundle("embeddedLinuxRun",restoredLinuxRun);
        if (session.projectClose != null) {
            state.putString("closingProject", session.projectClose.project.getName());
            state.putString("closingDirectory", session.projectClose.directory.getPath());
            state.putInt("closingDestination", session.projectClose.destination);
            state.putBoolean("closingDelete", session.projectClose.deleteProject);
        }
        state.putString("page", page.name());
        state.putBoolean("offerLastProject", offerLastProject);
        state.putBoolean("editorFullscreen", editorFullscreen);
        state.putBoolean("editorActionsExpanded", editorActionsExpanded);
        state.putBoolean("sidebarHidden", sidebarHidden);
        state.putBoolean("treeExpandAll", treeExpandAll);
        state.putBoolean("treeCollapsed", treeCollapsed);
        if (activePane != null) state.putString("activePane", activePane.name());
        if (preferenceCategory != null) state.putString("preferenceCategory", preferenceCategory.name());
        if (activeBottomPane != null) state.putString("activeBottomPane", activeBottomPane.name());
        state.putString("lastBottomPane", lastBottomPane.name());
        state.putString("shownDebugPause", shownDebugPause);
        state.putString("lastDebugLocation", lastDebugLocation);
        state.putBoolean("logFiltersExpanded", logFiltersExpanded);
        state.putBoolean("logMaximized", logDock == null ? restoredLogMaximized : logDock.savedLogMaximized());
        state.putBoolean("programMaximized", logDock == null ? restoredProgramMaximized : logDock.savedProgramMaximized());
        state.putFloat("logHeight", logDock == null ? restoredLogHeight : logDock.savedHeight());
        state.putString("buildLogQuery", buildLogQuery);
        if (directory != null) state.putString("directory", directory.getPath());
        if (editing != null && editor != null) {
            state.putString("editing", editing.getPath());
            state.putInt("editorCursor", editor.getSelectionStart());
            state.putInt("editorSelectionEnd", editor.getCursor().getRight());
            state.putInt("editorScrollX", editor.viewportX());
            state.putInt("editorScrollY", editor.viewportY());
            IdeEditorSession.Document active = session.documents.get(editing.getAbsolutePath());
            if (active != null && active.dependencySource != null) {
                state.putString("dependencyArchive", active.dependencySource.archive);
                state.putString("dependencyEntry", active.dependencySource.entry);
            } else {
                state.putString("text", editor.getText().toString()); state.putString("saved", savedText);
            }
        }
        if (exportFile != null) state.putString("export", exportFile.getPath());
        if (exportRunLog != null) state.putString("exportRunLog", exportRunLog);
        if (exportRunLogDestination != null) state.putParcelable("exportRunLogDestination", exportRunLogDestination);
        if (exportLog != null) state.putString("exportLog", exportLog);
        if (exportLogDestination != null) state.putParcelable("exportLogDestination", exportLogDestination);
        super.onSaveInstanceState(state);
    }
    private void reset(String heading) {
        resetExitConfirmation();
        clearStandaloneTask();
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null)linuxRunPanel.abandonPresentation();
        captureDocument(); inWorkspace = false; treeGeneration++;
        clearProjectPanes();
        if (editorFullscreen) {
            editorFullscreen = false;
            applyFullscreen();
        }
        if (navigation != null) navigation.setVisible(false);
        handler.removeCallbacks(hideIdleSidebar);
        if (workbench != null) workbench.setVisibility(View.GONE);
        pageScroll.setVisibility(View.VISIBLE);
        statusBar.setVisibility(View.VISIBLE);
        updatePanelToggles();
        releaseEditor();
        editor = null; editing = null; logView = null;
        content.removeAllViews(); title.setText(heading);
        content.setPadding(dp(12), dp(8), dp(12), dp(8));
        title.setVisibility(View.VISIBLE);
        rootToolbar.setVisibility(View.VISIBLE);
    }
    private File currentProject() throws IOException { return workspace.owner(directory); }
    private void clearStandaloneTask() {
        if (taskLogFollower != null) { taskLogFollower.close(); taskLogFollower = null; }
        if (taskMenu != null) { taskMenu.dismiss(); taskMenu = null; }
        if (taskMenuButton != null) taskMenuButton.setVisibility(View.GONE);
        if (taskMenuAction != null) taskMenuAction.setVisible(false);
    }
    private void requestWorkspaceClose(File target, int destination) {
        resetExitConfirmation();
        if (busy || session.projectClose != null) return;
        if (resourceProject == null) {
            if (destination != 0) UiNavigation.openDestination(this, destination);
            else { directory = target; showDirectory(); }
            return;
        }
        captureDocument();
        session.projectClose = new IdeProjectClose(resourceProject, target, destination);
        refreshProjectClose();
    }
    private void resetExitConfirmation() {
        exitConfirmation.reset();
        if (exitToast != null) exitToast.cancel();
        exitToast = null;
    }
    private void confirmExitFromBack() {
        if (exitConfirmation.onBack(SystemClock.elapsedRealtime())) dispatchAppExit();
        else {
            if (exitToast != null) exitToast.cancel();
            exitToast = Toast.makeText(this, R.string.local_games_back_again_exit, Toast.LENGTH_SHORT);
            exitToast.show();
        }
    }
    private void dispatchAppExit() {
        if (session.appExitDispatched) return;
        resetExitConfirmation(); offerLastProject = false; busy = true; automaticResumed = false;
        if (appExitDialog != null) { appExitDialog.dismiss(); appExitDialog = null; }
        handler.removeCallbacks(poll); handler.removeCallbacks(hideIdleSidebar);
        cancelAutomaticCompletionWakeup();
        if (automaticDiagnostics != null) automaticDiagnostics.close();
        if (automaticCompletion != null) automaticCompletion.close();
        if (automaticSignature != null) automaticSignature.close();
        languageSession.close();
        // Keep this in the retained session, but never save it as cold-start exit permission.
        session.appExitDispatched = true; session.appExitFailure = null;
        try { LocalGames.requireHost(this).exitApp(); }
        catch (RuntimeException error) {
            session.appExitDispatched = false; session.appExitFailure = error;
            showAppExitFailure();
        }
    }
    private void showAppExitFailure() {
        if (appExitDialog != null || isFinishing() || isDestroyed()) return;
        busy = true;
        appExitDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_exit_app_failed).setMessage(failureMessage(session.appExitFailure))
            .setPositiveButton(R.string.ide_project_close_retry, (d, w) -> dispatchAppExit())
            .setNegativeButton(R.string.ide_exit_app_return, (d, w) -> {
                appExitDialog = null; session.appExitFailure = null; busy = false;
                restoreProjectServices(); directory = workspace.root; showDirectory();
                if (!isFinishing() && getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
                    resumeIde();
            }).setCancelable(false).show();
    }
    private void dismissProjectClose() {
        if (projectCloseDialog != null) { projectCloseDialog.dismiss(); projectCloseDialog = null; }
        shownCloseState = null;
    }
    private void refreshProjectClose() {
        IdeProjectClose close = session.projectClose;
        if (close == null || isFinishing() || isDestroyed()) return;
        if (close.state == IdeProjectClose.State.COMPLETE && close.consume()) {
            dismissProjectClose(); captureDocument(); clearProjectPanes(); releaseEditor(); editing = null;
            session.closeDocuments(new ArrayList<>(session.documents.keySet())); session.expanded.clear();
            session.pendingCloseResources.clear();
            session.layoutDesign = null; session.linuxUiDesign = null; session.runLogSession = null;
            session.projectClose = null; restoredLinuxRun = null; resourceProject = null; inWorkspace = false; busy = false;
            restoreProjectServices();
            if (close.deleteProject) deleteProjectFiles(close.project);
            else if (close.destination != 0) {
                directory = workspace.root; showDirectory();
                UiNavigation.openDestination(this, close.destination);
            }
            else { directory = close.directory; showDirectory(); }
            return;
        }
        if (shownCloseState == close.state && projectCloseDialog != null) return;
        dismissProjectClose(); shownCloseState = close.state;
        if (close.state == IdeProjectClose.State.CONFIRM) {
            boolean dirty = session.dirty();
            androidx.appcompat.app.AlertDialog.Builder dialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(getString(R.string.ide_project_close_title, close.project.getName()))
                .setMessage(dirty ? R.string.ide_project_close_unsaved : R.string.ide_project_close_confirm);
            if (dirty) {
                dialog.setPositiveButton(R.string.ide_save_and_close, (d, w) -> {
                    close.state = IdeProjectClose.State.SAVING; busy = false;
                    save(null);
                    if (session.pendingSave == null) {
                        if (!session.dirty()) startWorkspaceClose();
                        else { session.projectClose = null; dismissProjectClose(); }
                    }
                    refreshProjectClose();
                });
                dialog.setNeutralButton(R.string.ide_discard_and_close, (d, w) -> startWorkspaceClose());
            } else dialog.setPositiveButton(R.string.ide_project_close, (d, w) -> startWorkspaceClose());
            dialog.setNegativeButton(android.R.string.cancel, (d, w) -> cancelProjectClose());
            projectCloseDialog = dialog.show();
            projectCloseDialog.setOnCancelListener(d -> cancelProjectClose());
        } else if (close.state == IdeProjectClose.State.FAILED) {
            busy = true;
            projectCloseDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_project_close_failed)
                .setMessage(close.failure == null ? getString(R.string.ide_project_close_interrupted) : failureMessage(close.failure))
                .setPositiveButton(R.string.ide_project_close_retry, (d, w) -> startWorkspaceClose())
                .setNegativeButton(R.string.ide_project_close_return, (d, w) -> {
                    if (close.hasCleanup()) {
                        session.pendingCloseResources.clear(); session.pendingCloseResources.add(close.cleanup());
                    }
                    session.projectClose = null; restoredLinuxRun = null; busy = false; dismissProjectClose();
                    IdeBuildService.openWorkspace(close.project.getName()); restoreProjectServices();
                    clearProjectPanes(); showWorkspace();
                }).setCancelable(false).show();
        } else {
            busy = true;
            LinearLayout body = new LinearLayout(this); body.setGravity(Gravity.CENTER_VERTICAL);
            body.setPadding(dp(24), dp(16), dp(24), dp(16));
            ProgressBar spinner = new ProgressBar(this); body.addView(spinner, new LinearLayout.LayoutParams(dp(28), dp(28)));
            TextView label = text(14); label.setText(close.state == IdeProjectClose.State.SAVING
                ? R.string.ide_project_close_saving : R.string.ide_project_closing);
            body.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            projectCloseDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setView(body).setCancelable(false).show();
            if (editor != null) editor.setEditable(false);
        }
    }
    private void restoreProjectServices() {
        cancelAutomaticCompletionWakeup();
        if (automaticDiagnostics != null) automaticDiagnostics.close();
        if (automaticCompletion != null) automaticCompletion.close();
        if (automaticSignature != null) automaticSignature.close();
        languageSession.close();
        languageSession = new IdeNativeLanguageClient.LanguageSession();
        initializeAutomaticDiagnostics(); initializeAutomaticCompletion(); initializeAutomaticSignature();
        if (editor != null) {
            IdeEditorSession.Document active = session.documents.get(session.active);
            editor.setEditable(active != null && active.dependencySource == null && !agentRunning());
            configureAutomaticDiagnostics(); configureAutomaticCompletion(); configureAutomaticSignature();
        }
    }
    private void cancelProjectClose() {
        session.projectClose = null; busy = false; dismissProjectClose();
        configureAutomaticDiagnostics(); configureAutomaticCompletion(); configureAutomaticSignature();
    }
    private void startWorkspaceClose() {
        if (session.agents != null) session.agents.close();
        IdeProjectClose close = session.projectClose;
        if (close == null) return;
        if (close.state == IdeProjectClose.State.FAILED && close.hasCleanup()) {
            busy = true; close.retry(); refreshProjectClose(); return;
        }
        cancelAutomaticCompletionWakeup();
        busy = true; captureDocument(); treeGeneration++; restoredLinuxRun = null;
        IdeBuildService.beginWorkspaceClose(close.project.getName());
        if (editor != null) editor.setEditable(false);
        if (cancelCodeNavigation != null) { cancelCodeNavigation.run(); cancelCodeNavigation = null; }
        if (languageClient != null) { languageClient.cancel(); languageClient = null; }
        if (layoutDesigner != null) { layoutDesigner.dismiss(); layoutDesigner = null; }
        if (Build.VERSION.SDK_INT >= 26 && linuxUiDesigner != null) { linuxUiDesigner.dismiss(); linuxUiDesigner = null; }
        if (Build.VERSION.SDK_INT >= 26 && linuxRunPanel != null) { linuxRunPanel.close(); linuxRunPanel = null; }
        final IdeNativeLanguageClient.LanguageSession language = languageSession; language.close();
        final IdeAutoDiagnostics<?, ?> diagnostics = automaticDiagnostics, completion = automaticCompletion, signature = automaticSignature;
        if (diagnostics != null) diagnostics.close(); if (completion != null) completion.close(); if (signature != null) signature.close();
        final List<ExecutorService> panels = new ArrayList<>();
        if (projectSearch != null) panels.add(projectSearch.closeWorker());
        if (symbolOutline != null) panels.add(symbolOutline.closeWorker());
        final IdeTerminalSessions terminals = session.terminals;
        final IdeProjectClose.Cleanup logs = IdeRunLogs.closeSession(session.runLogSession);
        if (runLogWindow != null) runLogWindow.close();
        final Context application = getApplicationContext();
        final List<IdeProjectClose.Cleanup> pending = new ArrayList<>(session.pendingCloseResources);
        final Collection<IdeAgentClient> closingAgents=session.agents==null?Collections.emptyList():session.agents.clients();
        close.start(deadline -> {
            // Start all terminal stops before waiting for the service. Retry can collect fresh receipts.
            IdeTerminalSessions.Cleanup result = new IdeTerminalSessions.Cleanup();
            new Handler(Looper.getMainLooper()).post(() -> terminals.clear().whenComplete((v, error) -> {
                if (error == null) result.complete(null); else result.completeExceptionally(error);
            }));
            List<IdeProjectClose.Cleanup> waits = new ArrayList<>();
            waits.add(until -> IdeBuildService.finishWorkspace(application, close.project.getName(), until));
            waits.add(until -> result.get(IdeProjectClose.remaining(until), TimeUnit.NANOSECONDS));
            waits.add(language::awaitClosed);
            if (diagnostics != null) waits.add(diagnostics::awaitClosed);
            if (completion != null) waits.add(completion::awaitClosed);
            if (signature != null) waits.add(signature::awaitClosed);
            waits.add(logs);
            waits.addAll(pending);
            for(IdeAgentClient client:closingAgents)waits.add(until->{if(!client.awaitClosed(TimeUnit.NANOSECONDS.toMillis(IdeProjectClose.remaining(until))))throw new TimeoutException("Agent 仍在停止");});
            for (ExecutorService panel : panels) waits.add(until -> {
                if (!panel.awaitTermination(IdeProjectClose.remaining(until), TimeUnit.NANOSECONDS)) throw new TimeoutException();
            });
            IdeProjectClose.awaitAll(waits, deadline);
        });
        refreshProjectClose();
    }
    private void showDirectory() {
        if (resourceProject != null) try {
            if (!resourceProject.equals(workspace.owner(directory))) {
                File target = directory; directory = resourceProject;
                requestWorkspaceClose(target, 0); return;
            }
        } catch (IOException error) { fail(error); return; }
        page = Page.DIRECTORY;
        if (!directory.equals(workspace.root)) { showWorkspace(); return; }
        if (isProjectActivity()) {
            startActivity(new Intent(this, IdeActivity.class).putExtra(EXTRA_RETURN_TO_WELCOME, true)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
            return;
        }
        preferenceCategory = null;
        reset(getString(R.string.ide_projects));
        navigation.setVisible(true);
        session.closeDocuments(new ArrayList<>(session.documents.keySet()));
        session.expanded.clear(); treeLimit = 500; treeExpandAll = false; treeCollapsed = false; treeReveal = null;
        title.setVisibility(View.GONE);
        content.setPadding(0, 0, 0, 0);
        IdeWelcomeView welcome = new IdeWelcomeView(this, new IdeWelcomeView.Actions() {
            @Override public void onAction(int label) {
                resetExitConfirmation();
                if (busy) return;
                if (label == R.string.ide_new_project) createProject();
                else if (label == R.string.ide_open_project || label == R.string.ide_all_projects) chooseProject();
                else if (label == R.string.ide_import_project) showProjectImportMenu();
                else if (label == R.string.ide_git_clone) cloneProject();
                else if (label == R.string.ide_preferences) showPreferences();
            }
            @Override public void onProject(File project) {
                if (!busy) openProject(project);
            }
            @Override public void onProjectAction(File project, int label) {
                resetExitConfirmation();
                if (busy) return;
                if (label == R.string.ide_remove_from_workspace) {
                    background(() -> { new IdeRecentProjects(IdeActivity.this, workspace).remove(project); return true; },
                        done -> showDirectory());
                } else if (label == R.string.ide_delete_project) deleteProject(project);
                else if (label == R.string.ide_export_project) requestProjectExport(project);
            }
        });
        content.addView(welcome, new LinearLayout.LayoutParams(-1, -2));
        background(this::recentProjects, projects -> {
            if (welcome.getParent() == content) {
                welcome.setProjects(projects);
                offerLastProject(projects);
            }
        });
    }
    private void openProject(File project) {
        openProject(project, IdeWorkspaceActivity.open(this, project.getName()));
    }
    private void openProject(File project, Intent intent) {
        try {
            if (!project.equals(workspace.project(project.getName())) || !project.isDirectory())
                throw new IOException(getString(R.string.ide_reopen_project_unavailable));
            offerLastProject = false;
            startActivity(intent);
        } catch (IOException error) { fail(error); }
    }
    private void offerLastProject(List<File> projects) {
        if (!offerLastProject || reopenProjectDialog != null) return;
        IdeProjectStartup startup = IdeProjectStartup.load(this);
        File project = startup.lastOpened(this, projects);
        if (project == null) {
            offerLastProject = false;
            return;
        }
        if (!startup.confirm) {
            reopenProject(project);
            return;
        }
        reopenProjectDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_reopen_project_title).setMessage(project.getPath())
            .setPositiveButton(R.string.ide_open_project, (dialog, which) -> reopenProject(project))
            .setNegativeButton(android.R.string.cancel, (dialog, which) -> offerLastProject = false).show();
        reopenProjectDialog.setOnCancelListener(dialog -> offerLastProject = false);
        reopenProjectDialog.setOnDismissListener(dialog -> reopenProjectDialog = null);
    }
    private void reopenProject(File project) {
        offerLastProject = false;
        openProject(project);
    }
    private List<File> recentProjects() throws IOException {
        return new IdeRecentProjects(this, workspace).projects(false);
    }
    private void chooseProject() {
        background(() -> new IdeRecentProjects(this, workspace).projects(true), projects -> {
            if (projects.isEmpty()) { Toast.makeText(this, R.string.ide_no_projects, Toast.LENGTH_LONG).show(); return; }
            LinearLayout rows = new LinearLayout(this); rows.setOrientation(LinearLayout.VERTICAL);
            ScrollView scroll = new ScrollView(this); scroll.addView(rows);
            androidx.appcompat.app.AlertDialog choices = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_open_project).setView(scroll).setNegativeButton(android.R.string.cancel, null).create();
            for (File project : projects) {
                LinearLayout row = IdeWelcomeView.projectRow(this, project, () -> {
                    choices.dismiss(); openProject(project);
                }, label -> {
                    choices.dismiss();
                    if (label == R.string.ide_export_project) requestProjectExport(project);
                    else if (label == R.string.ide_delete_project) deleteProject(project);
                    else background(() -> { new IdeRecentProjects(this, workspace).remove(project); return true; }, done -> showDirectory());
                });
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(54));
                params.topMargin = dp(8); rows.addView(row, params);
            }
            choices.show();
        });
    }
    private void createProject() {
        if (Build.VERSION.SDK_INT < 26) { fail(new IOException(getString(R.string.ide_android_version))); return; }
        new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_project_type)
            .setItems(new String[]{getString(R.string.ide_android_project), getString(R.string.ide_linux_project),
                getString(R.string.ide_windows_project), getString(R.string.ide_algorithm_project)}, (dialog,which)-> {
                if(which==0)createAndroidProject();
                else if(which==1)createLinuxProject();
                else if(which==2)IdeLinuxProjectWizard.windows().show(getSupportFragmentManager(), "ide-windows-project-wizard");
                else IdeLinuxProjectWizard.algorithm().show(getSupportFragmentManager(), "ide-algorithm-project-wizard");
            }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void createLinuxProject() {
        new IdeLinuxProjectWizard().show(getSupportFragmentManager(), "ide-linux-project-wizard");
    }
    @Override public void createNativeProject(String name,String type) throws Exception {
        if(Build.VERSION.SDK_INT<26)throw new IOException(getString(R.string.ide_android_version));
        if(busy)throw new IOException(getString(R.string.ide_template_busy));
        workspace.project(name);
        background(()->type.startsWith("algorithm-")
                ? IdeAlgorithmTemplate.create(workspace,name,type,path->getAssets().open(path))
                : IdeLinuxTemplate.create(workspace,name,type,path->getAssets().open(path)),
            this::openProject);
    }
    private void createAndroidProject() {
        IdeTemplateClient client = new IdeTemplateClient();
        templateWork(client, () -> client.list(getApplicationContext()), metadata ->
            IdeTemplateWizard.create(metadata).show(getSupportFragmentManager(), "ide-template-wizard"));
    }
    @Override public void createFromTemplate(String id, org.json.JSONObject parameters) throws Exception {
        if (busy) throw new IOException(getString(R.string.ide_template_busy));
        if (workspace.project(parameters.getString("project_app_name")).exists()) throw new IOException(getString(R.string.ide_template_exists));
        IdeTemplateClient client = new IdeTemplateClient();
        templateWork(client, () -> client.create(getApplicationContext(), workspace, id, parameters), this::openProject);
    }
    private <T> void templateWork(IdeTemplateClient client, Work<T> work, Done<T> done) {
        if (busy) return;
        busy = true; templateClient = client;
        androidx.appcompat.app.AlertDialog progress = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_new_project).setMessage(R.string.ide_template_loading)
            .setNegativeButton(android.R.string.cancel, (d, w) -> client.cancel()).create();
        templateProgress = progress; progress.setOnCancelListener(d -> client.cancel()); progress.show();
        io.execute(() -> {
            try {
                T result = work.run();
                handler.post(() -> { busy = false; if (!isFinishing() && !isDestroyed()) done.accept(result); });
            } catch (Exception e) {
                handler.post(() -> { busy = false; if (!isFinishing() && !isDestroyed() && !(e instanceof java.io.InterruptedIOException) && !(e instanceof InterruptedException)) fail(e); });
            } finally {
                handler.post(() -> { progress.dismiss(); if (templateClient == client) { templateClient = null; templateProgress = null; } });
            }
        });
    }
    private void cloneProject() {
        if (Build.VERSION.SDK_INT < 26) { fail(new IOException(getString(R.string.ide_android_version))); return; }
        LinearLayout fields = new LinearLayout(this); fields.setOrientation(LinearLayout.VERTICAL);
        EditText remote = input(getString(R.string.ide_git_remote), ""); remote.setId(R.id.ide_git_remote);
        remote.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        remote.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(2048)});
        EditText name = input(getString(R.string.ide_project_name), "ClonedProject"); name.setId(R.id.ide_git_project_name);
        name.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(80)});
        fields.addView(remote); fields.addView(name);
        androidx.appcompat.app.AlertDialog dialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_git_clone).setView(fields)
            .setPositiveButton(R.string.ide_git_clone, null).setNegativeButton(android.R.string.cancel, null).create();
        dialog.show(); IdeHelp.title(dialog, R.string.ide_git_help);
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                String address = IdeGitClone.remote(remote.getText().toString().trim()), project = name.getText().toString().trim();
                IdeGitClone.target(workspace, project); dialog.dismiss();
                IdeBuildService.cloneProject(this, project, address); showTask();
            } catch (IOException error) { fail(new IOException(getString(R.string.ide_git_invalid) + "\n" + error.getMessage())); }
        });
    }
    private void openClonedProject() {
        background(() -> {
            Properties state = new IdeJobStore(this).read();
            if (!"clone".equals(state.getProperty("operation")) || !"succeeded".equals(state.getProperty("state")))
                throw new IOException(getString(R.string.ide_git_no_project));
            String name = state.getProperty("project"); File project = workspace.project(name);
            if (!project.equals(new File(workspace.root, name)) || !project.isDirectory()) throw new IOException(getString(R.string.ide_git_no_project));
            return project;
        }, this::openProject);
    }
    private void showFileCreation(File project, File parent) {
        List<IdeFileCreation.Kind> choices = new ArrayList<>(Build.VERSION.SDK_INT >= 26
            ? IdeFileCreation.choices(project, parent) : Collections.singletonList(IdeFileCreation.Kind.EMPTY));
        choices.add(IdeFileCreation.Kind.FOLDER);
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(16), 0, dp(16), 0);
        Spinner type = new Spinner(this, Spinner.MODE_DROPDOWN);
        type.setContentDescription(getString(R.string.ide_create_file_type));
        List<String> labels = new ArrayList<>();
        for (IdeFileCreation.Kind choice : choices) labels.add(getString(choice.label));
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        type.setAdapter(adapter);
        fields.addView(type);
        EditText name = input(getString(R.string.ide_name), "");
        fields.addView(name);
        CheckBox layout = new CheckBox(this);
        layout.setText(R.string.ide_create_activity_layout);
        layout.setVisibility(View.GONE);
        if (choices.contains(IdeFileCreation.Kind.ACTIVITY)) {
            fields.addView(layout);
            type.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> list, View row, int position, long id) {
                    layout.setVisibility(choices.get(position) == IdeFileCreation.Kind.ACTIVITY ? View.VISIBLE : View.GONE);
                }
                @Override public void onNothingSelected(AdapterView<?> list) { layout.setVisibility(View.GONE); }
            });
        }
        new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_new_entry).setMessage(parent.getPath()).setView(fields)
            .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                IdeFileCreation.Kind selected = choices.get(Math.max(0, type.getSelectedItemPosition()));
                boolean folder = selected == IdeFileCreation.Kind.FOLDER;
                String value = name.getText().toString().trim();
                boolean activityLayout = layout.isChecked();
                IdeEditorSettings settings = IdeEditorSettings.load(this);
                String indent = settings.softTabs ? "        ".substring(0, settings.tabWidth) : "\t";
                Set<String> openPaths = new HashSet<>(session.documents.keySet());
                background(() -> {
                    if (Build.VERSION.SDK_INT < 26) return createLegacyEntry(project, parent, value, folder);
                    return IdeFileCreation.create(workspace, project, parent, selected, value, activityLayout, indent, openPaths, path -> {
                        try (InputStream input = getAssets().open(path); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                            byte[] bytes = new byte[1024];
                            int count;
                            while ((count = input.read(bytes)) != -1) output.write(bytes, 0, count);
                            return output.toString("UTF-8");
                        }
                    });
                }, file -> fileCreated(project, file, folder));
            })
            .setNegativeButton(android.R.string.cancel, null).show();
    }
    private File createLegacyEntry(File project, File parent, String name, boolean folder) throws IOException {
        if (name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/") || name.contains("\\"))
            throw new IOException("Invalid file name");
        File file = workspace.checked(new File(parent, name));
        if (!project.equals(workspace.owner(file))) throw new IOException("Path leaves project");
        if (folder ? !file.mkdir() : !file.createNewFile()) throw new IOException("Already exists or cannot create");
        return file;
    }
    private void fileCreated(File project, File file, boolean folder) {
        for (File parent = file.getParentFile(); parent != null && !parent.equals(project); parent = parent.getParentFile())
            session.expanded.add(parent.getAbsolutePath());
        renderTree(project);
        if (!folder) openFile(file, null, null);
    }
    private void deleteProject() {
        try {
            File project = currentProject();
            if (project == null) return;
            deleteProject(project);
        } catch (IOException e) { fail(e); }
    }
    private void deleteProject(File project) {
        if (deleteProjectDialog != null) return;
        deleteProjectDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_delete_project)
            .setMessage(getString(R.string.ide_delete_warning, project.getName()) + "\n\n" + project.getAbsolutePath())
            .setPositiveButton(R.string.ide_file_delete, (d, w) -> {
                if (project.equals(resourceProject)) {
                    // The existing deletion confirmation also authorizes closing this project.
                    session.projectClose = new IdeProjectClose(project, workspace.root, 0, true);
                    startWorkspaceClose();
                } else deleteProjectFiles(project);
            })
            .setNegativeButton(android.R.string.cancel, null).show();
        deleteProjectDialog.setOnDismissListener(dialog -> deleteProjectDialog = null);
    }
    private void deleteProjectFiles(File project) {
        Context application = getApplicationContext(); IdeWorkspace files = workspace;
        background(() -> {
            new IdeRecentProjects(application, files).delete(project, () -> {
                if (IdeJobStore.active(new IdeJobStore(application).read()))
                    throw new IOException("Wait for the active task or cancel it first.");
            }); return true;
        }, done -> { directory = workspace.root; showDirectory(); }, error -> {
            directory = project.isDirectory() ? project : workspace.root; showDirectory(); fail(error);
        });
    }
    private void openFile(File file, @Nullable String restored, @Nullable String saved) {
        openFile(file, restored, saved, null);
    }
    private void openFile(File file, @Nullable String restored, @Nullable String saved, @Nullable Integer cursor) {
        openFile(file, restored, saved, cursor, null);
    }
    private interface NavigationCommit {
        boolean apply(IdeNavigationHistory.Location origin, IdeEditorSession.Document target);
    }
    private void openFile(File file, @Nullable String restored, @Nullable String saved, @Nullable Integer cursor,
                          @Nullable NavigationCommit commit) {
        openDocument(file, restored, saved, cursor, commit, null);
    }
    private void openDocument(File file, @Nullable String restored, @Nullable String saved, @Nullable Integer cursor,
                              @Nullable NavigationCommit commit, @Nullable IdeDependencySource source) {
        if (!session.documents.containsKey(file.getAbsolutePath()) && session.tabCount() >= IdeEditorSession.MAX_DOCUMENTS) {
            Toast.makeText(this, R.string.ide_tab_limit, Toast.LENGTH_LONG).show(); return;
        }
        final IdeEditorSession.Document existing = session.documents.get(file.getAbsolutePath());
        final IdeDependencySource dependency = source != null ? source : existing == null ? null : existing.dependencySource;
        final boolean alreadyOpen = existing != null;
        background(() -> {
            if (dependency != null) return dependency.text;
            File checked = workspace.checked(file);
            if (alreadyOpen) return null; // Reuse unsaved buffers, including files removed externally.
            if (!checked.isFile() || checked.length() > MAX_EDITOR_SIZE) throw new IOException(getString(R.string.ide_text_only));
            byte[] bytes = new byte[(int)checked.length()];
            try (DataInputStream in = new DataInputStream(new FileInputStream(checked))) { in.readFully(bytes); }
            for (byte value : bytes) if (value == 0) throw new IOException(getString(R.string.ide_text_only));
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        }, value -> {
            captureDocument();
            String path = file.getAbsolutePath();
            IdeNavigationHistory.Location origin = currentLocation();
            IdeEditorSession.Document target = session.documents.get(path);
            if (target == null) target = new IdeEditorSession.Document(restored == null ? value : restored, saved == null ? value : saved, dependency);
            if (commit != null && !commit.apply(origin, target)) return;
            closeProjectOverlay();
            // showWorkspace/displayDocument capture the old editor themselves.
            // Release it after the snapshot, before changing a same-file cursor.
            releaseEditor(); editing = null;
            if (cursor != null) {
                target.cursor = Math.min(Math.max(0, cursor), target.text.length());
                target.selectionEnd = target.cursor;
                if (commit == null) {
                    session.navigation.recordJump(origin, new IdeNavigationHistory.Location(path, target.cursor, 0, target.dependencySource));
                    target.revealCursor = true; // Retained until asynchronous Sora layout completes.
                }
            }
            session.selectDocument(path, target);
            if (dependency == null) directory = file.getParentFile();
            showWorkspace();
        });
    }
    private IdeNavigationHistory.Location currentLocation() {
        if (editing == null || editor == null) return null;
        IdeEditorSession.Document active = session.documents.get(editing.getAbsolutePath());
        return new IdeNavigationHistory.Location(editing.getAbsolutePath(), editor.getSelectionStart(),
            editor.viewportX(), editor.viewportY(),
            active == null ? null : active.dependencySource);
    }
    private void navigateHistory(boolean forward) {
        IdeNavigationHistory.Location location = forward ? session.navigation.peekForward() : session.navigation.peekBack();
        if (location == null) return;
        openDocument(new File(location.path), null, null, location.cursor, (origin, target) -> {
            boolean moved = forward ? session.navigation.commitForward(location, origin) : session.navigation.commitBack(location, origin);
            if (moved) { target.scrollX = location.scrollX; target.scroll = location.scroll; target.revealCursor = false; }
            return moved;
        }, location.dependencySource);
    }
    private void captureDocument() {
        if (editing == null || editor == null) return;
        IdeEditorSession.Document document = session.documents.get(editing.getAbsolutePath());
        if (document == null) return;
        if (document.dependencySource == null) {
            document.text = editor.getText().toString();
            document.saved = savedText;
        }
        document.cursor = editor.getSelectionStart();
        document.scrollX = editor.viewportX(); document.scroll = editor.viewportY();
        document.selectionEnd = editor.getCursor().getRight();
        document.buffer = editor.getText();
    }
    private void displayDocument(String path) {
        captureDocument();
        IdeEditorSession.Document document = session.documents.get(path);
        if (document == null) return;
        if(agentPanel!=null)agentPanel.presented(false);
        releaseEditor();session.agentTabSelected=false;
        editing = new File(path); savedText = document.saved; session.active = path;
        editorHost.removeAllViews();
        editor = new IdeCodeEditor(this, editing.getName());
        IdeCodeEditor target = editor;
        target.replaceComponent(EditorTextActionWindow.class, new IdeSelectionActionWindow(target,
            action -> automaticResumed && !busy && editor == target && canRunWorkspaceAction(action),
            this::runSelectionAction));
        editor.setId(R.id.ide_workspace_editor);
        if (session.fileMutation != null || session.pendingSave != null || session.projectTransfer != null
                || document.dependencySource != null || agentRunning()) editor.setEditable(false);
        editor.setText(document.editorText());
        if(Build.VERSION.SDK_INT>=26&&projectCapabilities.usesNativeTasks()&&document.dependencySource==null&&IdeDebugSources.supported(editing.getName()))try {
            File debugProject=currentProject();if(debugProject!=null)debugEditor=new IdeDebugEditorBinding(editor,debugProject,editing,this::fail);
        }catch(IOException e){fail(e);}
        editor.restoreSelection(document.cursor, Math.max(document.cursor, document.selectionEnd));
        editorHost.addView(editor, new FrameLayout.LayoutParams(-1, -1));
        editorKeys = new IdeEditorKeysBar(this, editorHost, target,
            () -> automaticResumed && inWorkspace && !busy && editor == target && session.projectClose == null, () -> save(null));
        if (imeController != null) imeController.editorKeys(editorKeys);
        syntax = new IdeSyntax(editor, editing.getName());
        editorSearch = new IdeEditorSearch(editor, searchPanel, searchOverlay, document.search);
        final int cursor = document.cursor;
        final boolean reveal = document.revealCursor;
        if (!reveal) target.restoreScroll(document.scrollX, document.scroll);
        target.post(() -> {
            if (editor != target) return;
            if (reveal) target.whenLayoutReady(() -> {
                if (editor == target) { target.setSelection(cursor); document.revealCursor = false; }
            });
            target.whenLayoutReady(() -> {
                if (editor == target) refreshWorkspaceActions();
            });
            target.whenReady(()->{if(editor==target&&session.projectClose==null){prewarmCompletion();if(session.layoutDesign!=null)showLayoutDesigner();if(session.linuxUiDesign!=null)showLinuxUiDesigner();}});
        });
        editor.subscribeEvent(io.github.rosemoe.sora.event.ContentChangeEvent.class, (event, unsubscribe) -> {
            document.version++;
            target.setDiagnostics(null);
            automaticOwnsMarkers = false; automaticDiagnosticError = null;
            boolean wasDirty = document.dirty(); document.text = target.getText().toString();
            if (activePane == ProjectPane.OUTLINE && symbolOutline != null && !sidebarHidden && !editorFullscreen)
                symbolOutline.update(editing, document.text);
            // Pinned Sora refreshes a visible popup on a single-column deletion.
            // Keep that session through our asynchronous native refresh so another
            // backspace cancels the old request and queries the newest prefix.
            boolean refreshDeletion = target.deletionHadCompletion()
                || automaticCompletionDeleting && automaticCompletionBusy();
            cancelAutomaticCompletion(true);
            if (!event.isCausedByUndoManager() && !target.isApplyingCompletion()
                    && (event.getAction() == ContentChangeEvent.ACTION_INSERT
                        || event.getAction() == ContentChangeEvent.ACTION_DELETE && refreshDeletion && !target.hasComposingText()
                            && event.getChangeEnd().column - event.getChangeStart().column == 1)
                    && event.getChangeStart().line == event.getChangeEnd().line
                    && IdeCompletionSnapshot.canComplete(editing, document.text, target.getSelectionStart())) {
                automaticCompletionDeleting = event.getAction() == ContentChangeEvent.ACTION_DELETE;
                automaticCompletionRequested = true; configureAutomaticCompletion();
                if (automaticCompletionBusy() && automaticDiagnostics != null) automaticDiagnostics.paused(true);
            }
            if (automaticDiagnostics != null) automaticDiagnostics.changed();
            boolean signatureSession = automaticSignatureRequested;
            cancelAutomaticSignature();
            if (!event.isCausedByUndoManager() && !target.isApplyingCompletion()
                    && event.getChangeStart().line == event.getChangeEnd().line
                    && event.getChangedText().length() > 0 && event.getChangedText().length() <= 2
                    && (event.getAction() == ContentChangeEvent.ACTION_INSERT
                        && (signatureSession || IdeSignatureSnapshot.trigger(event.getChangedText()))
                        || event.getAction() == ContentChangeEvent.ACTION_DELETE && signatureSession)) {
                automaticSignatureRequested = true; configureAutomaticSignature();
                if (automaticSignatureBusy() && automaticDiagnostics != null) automaticDiagnostics.paused(true);
            }
            if (wasDirty != document.dirty()) renderTabs();
            else refreshWorkspaceActions();
        });
        editor.subscribeEvent(io.github.rosemoe.sora.event.SelectionChangeEvent.class, (event, unsubscribe) -> {
            if (event.isSelected() || event.getCause() != SelectionChangeEvent.CAUSE_TEXT_MODIFICATION)
                cancelAutomaticCompletion();
            if (event.isSelected() || event.getCause() != SelectionChangeEvent.CAUSE_TEXT_MODIFICATION && !target.isCommittingText())
                cancelAutomaticSignature();
        });
        editor.subscribeEvent(io.github.rosemoe.sora.event.EditorFocusChangeEvent.class, (event, unsubscribe) -> {
            if (!event.isGainFocus()) { cancelAutomaticCompletion(); cancelAutomaticSignature(); }
        });
        editor.subscribeEvent(ScrollEvent.class, (event, unsubscribe) -> {
            if (!target.isResizing() && event.getCause() != ScrollEvent.CAUSE_MAKE_POSITION_VISIBLE
                    && (event.getStartX() != event.getEndX() || event.getStartY() != event.getEndY())) cancelAutomaticSignature();
        });
        renderTabs();
        configureAutomaticDiagnostics();
        configureAutomaticCompletion();
        configureAutomaticSignature();
        updateSymbolOutline();
    }
    private void releaseEditor() {
        if (editorKeys != null) { editorKeys.close(); editorKeys=null; }
        if (imeController != null) imeController.editorKeys(null);
        if(Build.VERSION.SDK_INT>=26&&debugEditor!=null){debugEditor.close();debugEditor=null;}
        cancelAutomaticCompletion();
        cancelAutomaticSignature();
        if (automaticDiagnostics != null) automaticDiagnostics.enabled(false);
        automaticOwnsMarkers = false; automaticDiagnosticError = null; automaticDiagnosticCount = 0;
        if (editorSearch != null) { editorSearch.close(); editorSearch = null; }
        if (syntax != null) { syntax.detach(); syntax = null; }
        if (editor != null) { editor.release(); editor = null; }
    }
    private void showWorkspace() {
        resetExitConfirmation();
        captureDocument();
        final File project;
        try { project = currentProject(); if (project == null) return; }
        catch (IOException e) { fail(e); return; }
        if (!inWorkspace) {
            try { new IdeRecentProjects(this, workspace).opened(project); }
            catch (IOException e) { fail(e); return; }
        }
        if (toolProject != null && !toolProject.equals(project)) clearProjectPanes();
        toolProject = project;resourceProject=project;
        if (session.projectClose == null) IdeBuildService.openWorkspace(project.getName());
        try { projectCapabilities = IdeProjectCapabilities.read(project); }
        catch (Exception error) { fail(error); return; }
        linuxWorkspace = projectCapabilities.linux;
        if (workspaceToolbar != null) workspaceToolbar.setCapabilities(projectCapabilities);
        if (workspaceToolbar != null) workspaceToolbar.setAlgorithm(IdePractice.isAlgorithm(project));
        inWorkspace = true; pageScroll.setVisibility(View.GONE);
        if (navigation != null) navigation.setVisible(false);
        title.setVisibility(View.GONE);
        rootToolbar.setVisibility(View.GONE);
        clearStandaloneTask();
        if (workbench == null) {
            workbench = new LinearLayout(this);
            workspaceToolbar = new IdeWorkspaceToolbar(this, this::canRunWorkspaceAction,
                this::isWorkspaceActionSelected, this::runWorkspaceAction, this::toggleSidebarPin, this::workspaceMenu);
            workspaceToolbar.setCapabilities(projectCapabilities);
            workspaceToolbar.setAlgorithm(IdePractice.isAlgorithm(project));
            workspaceToolbar.setSidebarPinned(sidebarPinned);
            workbench.addView(workspaceToolbar, new LinearLayout.LayoutParams(dp(IdeWorkspaceToolbar.RAIL_WIDTH_DP), -1));
            sidebarDivider = new View(this);
            sidebarDivider.setBackgroundResource(R.color.local_games_outline);
            workbench.addView(sidebarDivider, new LinearLayout.LayoutParams(dp(1), -1));
            LinearLayout surface = new LinearLayout(this);
            surface.setOrientation(LinearLayout.VERTICAL);
            FrameLayout sidebarOverlay = null;
            if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_PORTRAIT) {
                portraitWorkspaceSurface = surface;
                sidebarOverlay = new FrameLayout(this);
                sidebarOverlay.addView(surface, new FrameLayout.LayoutParams(-1, -1));
                workbench.addView(sidebarOverlay, new LinearLayout.LayoutParams(0, -1, 1));
            } else {
                workbench.addView(surface, new LinearLayout.LayoutParams(0, -1, 1));
            }
            LinearLayout body = new LinearLayout(this);
            treeScroll = new ScrollView(this); treeScroll.setId(R.id.ide_file_tree); treeScroll.setFillViewport(true);
            treeScroll.setOnTouchListener((view,event)->{treeScrollInteraction++;return false;});
            treeScroll.setOnGenericMotionListener((view,event)->{treeScrollInteraction++;return false;});
            treeScroll.setBackgroundResource(R.color.local_games_surface);
            treeRows = new LinearLayout(this); treeRows.setOrientation(LinearLayout.VERTICAL); treeScroll.addView(treeRows);
            int screen = getResources().getConfiguration().screenWidthDp;
            int width = Math.min(Math.min(184, Math.max(96, screen * 3 / 10)), Math.max(0, screen - 144));
            projectPanel = new LinearLayout(this);
            projectPanel.setOrientation(LinearLayout.VERTICAL);
            projectPanel.setBackgroundResource(R.color.local_games_surface);
            projectPanelTitle = text(14);
            projectPanelTitle.setSingleLine();
            projectPanelTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
            projectPanelTitle.setTypeface(null, Typeface.BOLD);
            projectPanel.addView(projectPanelTitle);
            treeToolbar = new LinearLayout(this); treeToolbar.setId(R.id.ide_project_tree_toolbar);
            treeToolbar.setGravity(Gravity.CENTER_VERTICAL); treeToolbar.setPadding(dp(4),0,dp(4),0);
            TextView treeHeading = text(12); treeHeading.setText(R.string.ide_tree_title);
            treeHeading.setSingleLine(); treeHeading.setEllipsize(android.text.TextUtils.TruncateAt.END);
            treeHeading.setTypeface(null, Typeface.BOLD); treeHeading.setPadding(dp(4),0,0,0);
            treeToolbar.addView(treeHeading, new LinearLayout.LayoutParams(0,-2,1));
            treeTools = null;
            treeRefresh = treeTool(R.id.ide_tree_refresh, R.string.ide_tree_refresh, R.drawable.local_games_ic_refresh, this::refreshFileTree);
            HorizontalScrollView treeToolScroll = new HorizontalScrollView(this);
            treeToolScroll.setHorizontalScrollBarEnabled(false);
            treeTools = new LinearLayout(this); treeToolScroll.addView(treeTools);
            treeToolbar.addView(treeToolScroll,new LinearLayout.LayoutParams(0,-1,3));
            treeLocate = treeTool(R.id.ide_tree_locate, R.string.ide_tree_locate, R.drawable.ide_ic_tree_locate, this::locateTreeFile);
            treeExpand = treeTool(R.id.ide_tree_expand, R.string.ide_tree_expand, R.drawable.ide_ic_tree_expand, () -> {
                treeCollapsed = false; treeExpandAll = true; treeReveal = null;
                if (toolProject != null) renderTree(toolProject);
            });
            treeCollapse = treeTool(R.id.ide_tree_collapse, R.string.ide_tree_collapse, R.drawable.ide_ic_tree_collapse, () -> {
                if (toolProject == null) return;
                String root = toolProject.getAbsolutePath();
                session.expanded.removeIf(path -> path.equals(root) || path.startsWith(root + File.separator));
                treeCollapsed = true; treeExpandAll = false; treeReveal = null; treeLimit = 500;
                treeScroll.scrollTo(0,0); renderTree(toolProject);
            });
            projectPanel.addView(treeToolbar, new LinearLayout.LayoutParams(-1,dp(32)));
            projectPanelHost = new FrameLayout(this);
            projectPanelHost.setId(R.id.ide_workspace_tool_host);
            projectPanelHost.addView(treeScroll, new FrameLayout.LayoutParams(-1, -1));
            projectPanel.addView(projectPanelHost, new LinearLayout.LayoutParams(-1, 0, 1));
            if (sidebarOverlay != null) sidebarOverlay.addView(projectPanel, new FrameLayout.LayoutParams(-1, -1));
            else body.addView(projectPanel, new LinearLayout.LayoutParams(dp(width), -1));
            LinearLayout center = new LinearLayout(this); center.setOrientation(LinearLayout.VERTICAL);
            HorizontalScrollView tabScroll = new HorizontalScrollView(this); tabScroll.setHorizontalScrollBarEnabled(false);
            tabScroll.setId(R.id.ide_editor_tabs);
            tabs = new LinearLayout(this); tabs.setBackgroundResource(R.color.local_games_surface);
            tabScroll.addView(tabs);
            editorToolbar = new IdeEditorToolbar(this, tabScroll, this::runWorkspaceAction,
                this::toggleEditorFullscreen, this::editorMenu);
            center.addView(editorToolbar, new LinearLayout.LayoutParams(-1, -2));
            automaticDiagnosticStatus = text(12); automaticDiagnosticStatus.setId(R.id.ide_java_auto_status);
            automaticDiagnosticStatus.setMaxLines(2); automaticDiagnosticStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
            automaticDiagnosticStatus.setVisibility(View.GONE);
            automaticDiagnosticStatus.setOnClickListener(v -> {
                if (busy) return;
                if (automaticDiagnosticError != null) fail(automaticDiagnosticError); else runLanguage("diagnostics");
            });
            center.addView(automaticDiagnosticStatus);
            automaticCompletionStatus = text(12); automaticCompletionStatus.setId(R.id.ide_java_completion_status);
            automaticCompletionStatus.setMaxLines(2); automaticCompletionStatus.setVisibility(View.GONE);
            automaticCompletionStatus.setOnClickListener(v -> {
                if (busy) return;
                if (automaticCompletionError != null) fail(automaticCompletionError);
                else if (automaticCompletionWarning != null) {
                    String warning = automaticCompletionWarning; cancelAutomaticCompletion();
                    completionDetailsDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                        .setTitle(R.string.ide_xml_complete).setMessage(warning)
                        .setPositiveButton(android.R.string.ok, null).show();
                }
            });
            center.addView(automaticCompletionStatus);
            automaticSignatureStatus = text(12); automaticSignatureStatus.setId(R.id.ide_java_signature_status);
            automaticSignatureStatus.setMaxLines(2); automaticSignatureStatus.setVisibility(View.GONE);
            automaticSignatureStatus.setOnClickListener(v -> {
                if (!busy && automaticSignatureError != null) fail(automaticSignatureError);
            });
            center.addView(automaticSignatureStatus);
            FrameLayout documentArea = new FrameLayout(this);
            editorHost = new FrameLayout(this);
            documentArea.addView(editorHost, new FrameLayout.LayoutParams(-1, -1));
            ScrollView overlay = new ScrollView(this) {
                @Override protected void onMeasure(int width, int height) {
                    super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(width), dp(432)),
                        MeasureSpec.EXACTLY), height);
                }
            };
            overlay.setId(R.id.ide_editor_search_overlay);
            overlay.setVisibility(View.GONE);
            overlay.setBackgroundResource(R.drawable.local_games_bg_dialog);
            overlay.setElevation(dp(6));
            overlay.setPadding(dp(8), dp(4), dp(8), dp(4));
            searchPanel = new LinearLayout(this);
            overlay.addView(searchPanel);
            searchOverlay = overlay;
            documentArea.addView(overlay, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.END));
            center.addView(documentArea, new LinearLayout.LayoutParams(-1, 0, 1));
            body.addView(center, new LinearLayout.LayoutParams(0, -1, 1));
            surface.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
            logDock = new IdeLogDock(this, body, this::toggleLogFilters, this::clearLogOutput);
            logDock.restore(restoredLogHeight, restoredLogMaximized);
            logDock.programMaximized(restoredProgramMaximized);
            surface.addView(logDock.dividerView, new LinearLayout.LayoutParams(-1, dp(6)));
            surface.addView(logDock, new LinearLayout.LayoutParams(-1, 0, 0.5f));
            surface.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->logDock.adapt(
                Math.max(0, surface.getWidth() - (projectPanel.getParent() == body
                    && projectPanel.getVisibility() == View.VISIBLE ? projectPanel.getWidth() : 0))));
            logPanel = new LinearLayout(this); logPanel.setOrientation(LinearLayout.VERTICAL);
            logPanel.setBackgroundResource(R.color.local_games_surface);
            buildLogFilter = input(getString(R.string.ide_run_logs_filter), buildLogQuery);
            buildLogFilter.setId(R.id.ide_build_log_filter);
            buildLogFilter.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
            buildLogFilter.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                    buildLogQuery = value.toString();
                    renderBuildLog();
                }
                @Override public void afterTextChanged(android.text.Editable value) { }
            });
            logPanel.addView(buildLogFilter);
            logScroll = new ScrollView(this); logPanel.addView(logScroll, new LinearLayout.LayoutParams(-1, 0, 1));
            logScroll.setId(R.id.ide_build_log_output);
            TextView output = text(12);
            output.setTypeface(Typeface.MONOSPACE);
            output.setTextIsSelectable(true);
            logScroll.addView(output);
            logPanel.setId(R.id.ide_build_log_panel);
            logDock.content.addView(logPanel, new FrameLayout.LayoutParams(-1, -1));
            pageHost.addView(workbench);
        }
        workbench.setVisibility(View.VISIBLE);
        if(imeController!=null)imeController.layer(workbench);
        if(session.projectClose==null&&Build.VERSION.SDK_INT>=26&&restoredLinuxRun!=null&&project.getName().equals(restoredLinuxRun.getString("project"))) {
            Bundle pending=restoredLinuxRun;restoredLinuxRun=null;
            try{mountLinuxRun(pending);}catch(Exception error){fail(error);}
        }
        if (!treeCollapsed) session.expanded.add(project.getAbsolutePath());
        renderTree(project);
        if (session.fileMutation != null) {
            releaseEditor(); editing = null; editorHost.removeAllViews();
            TextView progress = text(14); progress.setText(R.string.ide_file_working); editorHost.addView(progress); renderTabs();
        } else if (session.agentTabSelected && Build.VERSION.SDK_INT>=26) displayAgentTab();
        else if (session.active != null && session.documents.containsKey(session.active)) displayDocument(session.active);
        else { editorHost.removeAllViews(); TextView hint = text(14); hint.setText(R.string.ide_no_open_file); IdeHelp.label(hint, R.string.ide_select_file); editorHost.addView(hint); renderTabs(); }
        if (editor == null) {
            editorFullscreen = false;
        }
        applyFullscreen();
        displayProjectPane();
        restoreVisibleProjectPane();
        scheduleSidebarHide();
    }
    private void workspaceMenu() {
        if (busy) return;
        resetExitConfirmation();
        androidx.appcompat.widget.PopupMenu popup = makeActionMenu(workspaceToolbar.overflowAnchor());
        addWorkspaceMenuItems(popup.getMenu());
        popup.show();
    }
    private void addWorkspaceMenuItems(Menu menu) {
        menu.add(0, R.string.ide_export_project, 4, R.string.ide_export_project)
            .setIcon(IdeWorkspaceToolbar.actionIcon(this, R.drawable.local_games_ic_download))
            .setOnMenuItemClickListener(item -> {
                try { File project = currentProject(); if (project != null) requestProjectExport(project); }
                catch (IOException error) { fail(error); }
                return true;
            });
        menu.add(0, View.NO_ID, 0, R.string.ide_customize_sidebar).setIcon(IdeWorkspaceToolbar.actionIcon(this, R.drawable.local_games_ic_settings))
            .setOnMenuItemClickListener(item -> { openTool(ProjectPane.SHORTCUTS); return true; });
        if (editor != null) menu.add(0, View.NO_ID, 2, R.string.ide_hide_sidebar).setIcon(IdeWorkspaceToolbar.actionIcon(this, R.drawable.ide_ic_sidebar))
            .setOnMenuItemClickListener(item -> { setSidebarHidden(true); return true; });
        if (nativeBuildActive) menu.add(0, View.NO_ID, 3, R.string.ide_cancel_task)
            .setIcon(IdeWorkspaceToolbar.actionIcon(this, R.drawable.ide_ic_close))
            .setOnMenuItemClickListener(item -> { IdeBuildService.start(this, "cancel", null); return true; });
        addActions(menu, true);
        menu.add(2, R.string.ide_exit_ide, 1000, R.string.ide_exit_ide)
            .setIcon(IdeWorkspaceToolbar.actionIcon(this, R.drawable.ide_ic_exit_app))
            .setOnMenuItemClickListener(item -> { requestWorkspaceClose(workspace.root, 0); return true; });
    }

    private void editorMenu(View anchor) {
        resetExitConfirmation();
        if (busy) return;
        androidx.appcompat.widget.PopupMenu popup = makeActionMenu(anchor);
        Menu menu = popup.getMenu();
        if (editor != null) {
            menu.add(0, View.NO_ID, 0, editorActionsExpanded ? R.string.ide_hide_editor_shortcuts : R.string.ide_show_editor_shortcuts)
                .setIcon(IdeWorkspaceToolbar.actionIcon(this, R.drawable.ide_ic_tools))
                .setOnMenuItemClickListener(item -> {
                    editorActionsExpanded = !editorActionsExpanded;
                    refreshWorkspaceActions();
                    return true;
                });
            if (!editorFullscreen) menu.add(0, View.NO_ID, 1, R.string.ide_editor_fullscreen)
                .setIcon(IdeWorkspaceToolbar.actionIcon(this, R.drawable.ide_ic_fullscreen))
                .setOnMenuItemClickListener(item -> { toggleEditorFullscreen(); return true; });
        }
        menu.add(0, View.NO_ID, 2, R.string.ide_ui_font_size)
            .setIcon(IdeWorkspaceToolbar.actionIcon(this, R.drawable.local_games_ic_settings))
            .setOnMenuItemClickListener(item -> { showUiFontSettings(); return true; });
        addActions(menu, false);
        popup.show();
    }

    private androidx.appcompat.widget.PopupMenu makeActionMenu(View anchor) {
        cancelAutomaticCompletion();
        cancelAutomaticSignature();
        Context popupContext = new androidx.appcompat.view.ContextThemeWrapper(this, R.style.ThemeOverlay_TermuxLocalGames_IdePopup);
        androidx.appcompat.widget.PopupMenu popup = new androidx.appcompat.widget.PopupMenu(popupContext, anchor);
        popup.setForceShowIcon(true);
        androidx.core.view.MenuCompat.setGroupDividerEnabled(popup.getMenu(), true);
        return popup;
    }

    private void addActions(Menu menu, boolean project) {
        boolean layoutEditor = !project && (layoutFile(editing) || linuxUiFile(editing));
        for (Action action : Action.values()) {
            if (action == Action.PRACTICE && !IdePractice.isAlgorithm(toolProject)) continue;
            if (!action.supports(projectCapabilities)) continue;
            if (action == Action.SYNC || action == Action.RUN || action == Action.DEBUG || action == Action.STOP
                    || action == Action.RUN_PANEL || action == Action.DEBUG_PANEL && workspaceToolbar.isPinned(action)) continue;
            if (action.project != project || project && workspaceToolbar.isPinned(action)) continue;
            if (!project && !action.fileMenu()) continue;
            if (action == Action.UNDO_REPLACEMENT && !session.hasProjectReplacementUndo()) continue;
            boolean enabled = canRunWorkspaceAction(action);
            if (!project && !enabled) continue;
            android.graphics.drawable.Drawable icon = IdeWorkspaceToolbar.actionIcon(this, action.icon);
            if (!enabled) icon.setAlpha(110);
            int order = layoutEditor && action == Action.DESIGNER ? 3 : action.ordinal() + 4;
            menu.add(1, action.ordinal(), order, action.title).setIcon(icon)
                .setEnabled(enabled)
                .setOnMenuItemClickListener(item -> { runWorkspaceAction(action); return true; });
        }
    }

    private void restoreProjectPane(String name) {
        if (name == null) return;
        try { activePane = ProjectPane.valueOf("BUILD_ACTIONS".equals(name) ? "BUILD" : name); }
        catch (IllegalArgumentException ignored) { /* A removed pane falls back to the file tree. */ }
    }

    private void restoreVisibleProjectPane() {
        if(activePane==ProjectPane.AGENT&&Build.VERSION.SDK_INT>=26){try{ensureAgentWorkspace();showTool(ProjectPane.AGENT,agentHistory);}catch(Exception error){fail(error);}return;}
        if (!sidebarHidden && session.treeVisible && !editorFullscreen && activePane != null && projectPanes.get(activePane) == null)
            openTool(activePane);
    }

    private void toggleTool(ProjectPane pane) {
        if (!inWorkspace || session.projectClose != null || session.fileMutation != null || session.pendingSave != null) return;
        if (busy && activePane != pane) return;
        if (!editorFullscreen && !sidebarHidden && session.treeVisible && activePane == pane) {
            session.treeVisible = false; applySidebarVisibility(); refreshWorkspaceActions();
        } else { editorFullscreen = false; sidebarHidden = false; session.treeVisible = true;
            applyFullscreen(); openTool(pane); }
    }

    private void toggleProgramPane() {
        if (activeBottomPane == BottomPane.PROGRAM && !editorFullscreen) showBottomPane(null);
        else { editorFullscreen = false; applyFullscreen(); showBottomPane(BottomPane.PROGRAM); }
    }

    private void openTool(ProjectPane pane) {
        if (!inWorkspace || busy) return;
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null)linuxRunPanel.abandonPresentation();
        activePane = pane; session.treeVisible = true; sidebarHidden = false;
        if (pane == ProjectPane.BUILD && projectCapabilities.usesNativeTasks()) { build(); return; }
        View existing = projectPanes.get(pane);
        if (existing != null) {
            showTool(pane, existing);
            if(pane==ProjectPane.AGENT)displayAgentTab();
            if (pane == ProjectPane.SEARCH) projectSearch.refresh();
            if (pane == ProjectPane.OUTLINE) symbolOutline.toolInstalled();
            if (pane == ProjectPane.PRACTICE && practicePanel != null) practicePanel.refresh();
            return;
        }
        TextView loading = text(13); loading.setText(R.string.ide_panel_loading); showTool(pane, loading);
        switch (pane) {
            case SHORTCUTS: showTool(pane, workspaceToolbar.createShortcutPicker()); break;
            case TOOLS: showWorkspacePreferences(); break;
            case SEARCH: showProjectSearch(); break;
            case INDEX: showProjectIndex(); break;
            case OUTLINE: showSymbolOutline(); break;
            case PRACTICE: showPracticeNotebook(); break;
            case AGENT: showAgent(); break;
            case TASKS: chooseGradleTarget(false); break;
            case VARIANTS: chooseGradleTarget(true); break;
            case BUILD: build(); break;
        }
    }

    private void showTool(ProjectPane pane, View content) {
        boolean hidden = activePane == pane && projectPanes.containsKey(pane) && (sidebarHidden || !session.treeVisible);
        projectPanes.put(pane, content);
        if (activePane != pane) return;
        if (hidden) { displayProjectPane(); return; }
        activePane = pane;
        session.treeVisible = true;
        sidebarHidden = false;
        applySidebarVisibility();
        displayProjectPane();
        scheduleSidebarHide();
    }

    private void showFileTree() {
        boolean returning = activePane != null;
        activePane = null;
        session.treeVisible = true;
        displayProjectPane();
        applySidebarVisibility();
        if (returning) refreshFileTree();
        scheduleSidebarHide();
    }

    private void displayProjectPane() {
        if (projectPanelHost == null) return;
        View chosen = activePane == null ? null : projectPanes.get(activePane);
        View previous = projectPanelHost.getChildAt(1);
        if (previous != chosen) {
            if (previous != null) projectPanelHost.removeView(previous);
            if (chosen != null) projectPanelHost.addView(chosen, new FrameLayout.LayoutParams(-1, -1));
        }
        treeScroll.setVisibility(chosen == null ? View.VISIBLE : View.GONE);
        if (treeToolbar != null) treeToolbar.setVisibility(chosen == null ? View.VISIBLE : View.GONE);
        refreshTreeTools();
        projectPanelTitle.setVisibility(chosen == null ? View.GONE : View.VISIBLE);
        if (chosen != null) projectPanelTitle.setText(activePane == ProjectPane.TOOLS ? preferenceTitle() : activePane.title);
        updateSymbolOutline();
    }

    private void closeTool(ProjectPane pane) {
        if (pane == ProjectPane.SEARCH && projectSearch != null) {
            projectSearch.close();
            projectSearch = null;
        }
        projectPanes.remove(pane);
        if (activePane == pane) showFileTree();
    }

    private void clearProjectPanes() {
        if (agentPanel != null) { agentPanel.detach(); agentPanel = null; }
        if(agentHistory!=null){agentHistory.close();agentHistory=null;}
        if(session.agents!=null){session.agents.close();session.agents=null;}
        session.closeAgentTab();
        treeExpandAll = false; treeCollapsed = false; treeReveal = null;
        if (practicePanel != null) { practicePanel.close(); practicePanel = null; }
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null){linuxRunPanel.close();if(logDock!=null)logDock.content.removeView(linuxRunPanel);linuxRunPanel=null;}
        if(imeController!=null)imeController.layer(null);
        preferenceRows = null;
        if (projectSearch != null) projectSearch.close();
        if (symbolOutline != null) { symbolOutline.close(); symbolOutline = null; }
        if (runLogWindow != null) {
            runLogWindow.close();
            logDock.content.removeView(runLogWindow.view());
        }
        projectSearch = null;
        runLogWindow = null;
        if (projectTerminal != null) {
            projectTerminal.show(false);
            logDock.content.removeView(projectTerminal);
            logDock.setTerminalTabs(null);
            projectTerminal = null;
        }
        session.terminals.detachViews();
        projectPanes.clear();
        if (programEmpty != null) { logDock.content.removeView(programEmpty); programEmpty = null; }
        if (debugPanel != null && logDock != null) logDock.content.removeView(debugPanel);
        debugPanel=null;lastDebugLocation="";shownDebugPause="";
        activePane = null;
        activeBottomPane = null;
        lastBottomPane = BottomPane.TERMINAL;
        toolProject = null;
        displayProjectPane();
        if (logDock != null) {
            logDock.restoreHeight();
            applyBottomPane();
        }
    }

    private Button panelToggle(int id, int label, int icon, Runnable toggle) {
        Button button = IdeWorkspaceToolbar.iconButton(this, label, icon);
        button.setId(id);
        button.setPadding(dp(9), 0, dp(9), 0);
        button.setVisibility(View.GONE);
        button.setOnClickListener(view -> toggle.run());
        statusBar.addView(button, new LinearLayout.LayoutParams(dp(42), dp(36)));
        return button;
    }

    private void updatePanelToggles() {
        int visibility = inWorkspace ? View.VISIBLE : View.GONE;
        toggleSidebar.setVisibility(visibility);
        toggleBottomPane.setVisibility(visibility);
        toggleSidebar.setSelected(!sidebarHidden);
        toggleBottomPane.setSelected(activeBottomPane != null);
        IdeWorkspaceToolbar.describeButton(toggleSidebar, sidebarHidden ? R.string.ide_show_sidebar : R.string.ide_hide_sidebar);
        IdeWorkspaceToolbar.describeButton(toggleBottomPane,
            activeBottomPane == null ? R.string.ide_show_bottom_panel : R.string.ide_hide_bottom_panel);
    }

    private void refreshWorkspaceActions() {
        refreshTreeTools();
        observedProgramActive = linuxProgramActive();
        workspaceToolbar.refresh();
        editorToolbar.capabilities(projectCapabilities);
        editorToolbar.refresh(this::canRunWorkspaceAction, editor != null, editorFullscreen, editorActionsExpanded);
    }

    private boolean linuxProgramActive() {
        return Build.VERSION.SDK_INT >= 26 && linuxRunPanel != null && linuxRunPanel.isRunning();
    }

    private void toggleEditorFullscreen() {
        if (!editorFullscreen && (busy || editor == null)) return;
        editorFullscreen = !editorFullscreen;
        applyFullscreen();
        restoreVisibleProjectPane();
        scheduleSidebarHide();
    }

    private void applyFullscreen() {
        if (fullscreenApplied != editorFullscreen) {
            fullscreenApplied = editorFullscreen;
            androidx.core.view.WindowInsetsControllerCompat bars = androidx.core.view.WindowCompat.getInsetsController(
                getWindow(), getWindow().getDecorView());
            if (editorFullscreen) {
                previousSystemBarsBehavior = bars.getSystemBarsBehavior();
                bars.setSystemBarsBehavior(androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                bars.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            } else {
                bars.setSystemBarsBehavior(previousSystemBarsBehavior);
                bars.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            }
        }
        if (!inWorkspace) return;
        statusBar.setVisibility(editorFullscreen ? View.GONE : View.VISIBLE);
        applyBottomPane();
        applySidebarVisibility();
    }

    private void applySidebarVisibility() {
        int visibility = editorFullscreen || sidebarHidden ? View.GONE : View.VISIBLE;
        boolean panelVisible = visibility == View.VISIBLE && session.treeVisible;
        if (portraitWorkspaceSurface != null) {
            int surfaceVisibility = panelVisible ? View.INVISIBLE : View.VISIBLE;
            if (portraitWorkspaceSurface.getVisibility() != surfaceVisibility) {
                View focus = (panelVisible ? portraitWorkspaceSurface : projectPanel).findFocus();
                if (focus != null) {
                    androidx.core.view.WindowCompat.getInsetsController(getWindow(), focus)
                        .hide(androidx.core.view.WindowInsetsCompat.Type.ime());
                    focus.clearFocus();
                }
                portraitWorkspaceSurface.setVisibility(surfaceVisibility);
            }
        }
        workspaceToolbar.setVisibility(visibility);
        sidebarDivider.setVisibility(visibility);
        projectPanel.setVisibility(panelVisible ? View.VISIBLE : View.GONE);
        updatePanelToggles();
        refreshWorkspaceActions();
        updateSymbolOutline();
    }

    private boolean closeProjectOverlay() {
        if (portraitWorkspaceSurface == null || !projectPanel.isShown()) return false;
        session.treeVisible = false;
        applySidebarVisibility();
        return true;
    }

    private void setSidebarHidden(boolean hidden) {
        sidebarHidden = hidden;
        applySidebarVisibility();
        restoreVisibleProjectPane();
        scheduleSidebarHide();
    }

    private void toggleSidebarPin() {
        sidebarPinned = !sidebarPinned;
        getSharedPreferences("termux_ide", MODE_PRIVATE).edit().putBoolean("workspace_sidebar_pinned", sidebarPinned).apply();
        workspaceToolbar.setSidebarPinned(sidebarPinned);
        scheduleSidebarHide();
    }

    private void hideIdleSidebar() {
        if (busy) { scheduleSidebarHide(); return; }
        if (inWorkspace && editor != null && !editorFullscreen && !sidebarPinned && activePane == null && hasWindowFocus()) {
            setSidebarHidden(true);
        }
    }

    private void scheduleSidebarHide() {
        handler.removeCallbacks(hideIdleSidebar);
        if (inWorkspace && editor != null && !editorFullscreen && !sidebarPinned && !sidebarHidden && activePane == null && hasWindowFocus()) {
            handler.postDelayed(hideIdleSidebar, SIDEBAR_HIDE_MS);
        }
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null)linuxRunPanel.windowFocus(hasFocus);
        scheduleSidebarHide();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (imeController != null) imeController.touch(event);
        if (inWorkspace && !sidebarPinned && !sidebarHidden
                && (touches(event, workspaceToolbar) || touches(event, projectPanel))) scheduleSidebarHide();
        return super.dispatchTouchEvent(event);
    }

    private boolean touches(MotionEvent event, View view) {
        if (!view.isShown()) return false;
        android.graphics.Rect bounds = new android.graphics.Rect();
        return view.getGlobalVisibleRect(bounds) && bounds.contains((int) event.getRawX(), (int) event.getRawY());
    }

    private boolean isWorkspaceActionSelected(Action action) {
        if (editorFullscreen) return false;
        switch (action) {
            case FILES: return !sidebarHidden && activePane == null && session.treeVisible;
            case DEBUG_PANEL: return activeBottomPane == BottomPane.DEBUG;
            case RUN_PANEL: return activeBottomPane == BottomPane.PROGRAM;
            case BUILD: return !sidebarHidden && session.treeVisible && activePane == ProjectPane.BUILD;
            case BUILD_LOG: return activeBottomPane == BottomPane.BUILD;
            case PROJECT_SEARCH: return !sidebarHidden && session.treeVisible && activePane == ProjectPane.SEARCH;
            case PROJECT_INDEX: return !sidebarHidden && session.treeVisible && activePane == ProjectPane.INDEX;
            case OUTLINE: return !sidebarHidden && session.treeVisible && activePane == ProjectPane.OUTLINE;
            case PRACTICE: return !sidebarHidden && session.treeVisible && activePane == ProjectPane.PRACTICE;
            case AGENT: return !sidebarHidden && session.treeVisible && activePane == ProjectPane.AGENT;
            case TOOLS: return !sidebarHidden && session.treeVisible && activePane == ProjectPane.TOOLS;
            case GRADLE_TASKS: return !sidebarHidden && session.treeVisible && activePane == ProjectPane.TASKS;
            case GRADLE_VARIANTS: return !sidebarHidden && session.treeVisible && activePane == ProjectPane.VARIANTS;
            case RUN_LOGS: return activeBottomPane == BottomPane.RUN;
            case TERMINAL: return activeBottomPane == BottomPane.TERMINAL;
            default: return false;
        }
    }

    private boolean canRunWorkspaceAction(Action action) {
        if (session.projectTransfer != null) return false;
        boolean hasEditor = editor != null;
        boolean editable = hasEditor && editor.isEditable();
        boolean nativeSupported = Build.VERSION.SDK_INT >= 26;
        if (!action.supports(projectCapabilities)) return false;
        switch (action) {
            case AGENT: return nativeSupported;
            case PRACTICE: return nativeSupported && IdePractice.isAlgorithm(toolProject);
            case SAVE: case LONG_SELECT: case PASTE:
                return editable;
            case COPY:
                return hasEditor && editor.getCursor().isSelected();
            case CUT:
                return editable && editor.getCursor().isSelected();
            case UNDO:
                return editable && editor.canUndo();
            case REDO:
                return editable && editor.canRedo();
            case CLOSE_TAB:
                return session.agentTabSelected || session.active != null;
            case CLOSE_OTHERS:
                return !session.agentTabSelected && session.active != null && session.documents.size() > 1;
            case CLOSE_ALL:
                return !session.documents.isEmpty();
            case UNDO_REPLACEMENT:
                return session.hasProjectReplacementUndo();
            case DEBUG: case RUN:
                return nativeSupported && !nativeBuildActive && !linuxProgramActive();
            case RUN_PANEL: case DEBUG_PANEL: return nativeSupported;
            case STOP: return nativeSupported && nativeLinuxTask;
            case SYNC: return nativeSupported && !nativeBuildActive && !linuxProgramActive();
            case LAUNCH_APP: case GRADLE_TASKS: case GRADLE_VARIANTS: case EXPORT_APK: case PROJECT_INDEX:
                return nativeSupported;
            case BUILD: case OUTLINE: case PROJECT_SEARCH:
                return nativeSupported;
            case NATIVE_DEFINITION: case NATIVE_REFERENCES:
                return nativeSupported && hasEditor && IdeClangdNavigation.supports(editing);
            case JNI_NAVIGATION:
                return nativeSupported && hasEditor && IdeJniNavigation.supports(editing);
            case JAVA_COMPLETE: case JAVA_DEFINITION: case JAVA_REFERENCES: case JAVA_DIAGNOSTICS:
            case JAVA_SIGNATURE: case JAVA_FORMAT: case SORT_IMPORTS: case REMOVE_IMPORTS:
            case IMPLEMENT_METHODS: case GENERATE_ACCESSORS: case GENERATE_CONSTRUCTOR: case GENERATE_TO_STRING:
            case OVERRIDE_METHODS: case EXPAND_SELECTION: case AUTO_IMPORTS:
                return nativeSupported && editable && editing != null && editing.getName().endsWith(".java");
            case COMMENT_LINES: case UNCOMMENT_LINES:
                return editable && editing != null && editing.getName().endsWith(".java");
            case FORMAT:
                return nativeSupported && editable && editing != null
                    && (editing.getName().endsWith(".java") || editing.getName().endsWith(".xml"));
            case XML_FORMAT: case XML_COMPLETE:
                return nativeSupported && editable && editing != null && editing.getName().endsWith(".xml");
            case BACK:
                return hasEditor && session.navigation.peekBack() != null;
            case FORWARD:
                return hasEditor && session.navigation.peekForward() != null;
            case FIND: case FIND_REPLACE: case SELECT_ALL: case RELOAD_COLORS:
                return hasEditor;
            case DESIGNER:
                return nativeSupported && editable && (layoutFile(editing) || linuxUiFile(editing));
            default:
                return true;
        }
    }

    private void runWorkspaceAction(Action action) {
        boolean panelToggle = action == Action.BUILD || action == Action.PROJECT_SEARCH || action == Action.OUTLINE
            || action == Action.PRACTICE || action == Action.AGENT
            || action == Action.PROJECT_INDEX || action == Action.GRADLE_TASKS || action == Action.GRADLE_VARIANTS
            || action == Action.TOOLS || action == Action.DEBUG_PANEL || action == Action.RUN_PANEL;
        if (session.projectClose != null || session.pendingSave != null || session.fileMutation != null
                || busy && !panelToggle || !canRunWorkspaceAction(action)) return;
        switch (action) {
            case FILES: toggleTree(); break;
            case SAVE: save(null); break;
            case BUILD: toggleTool(ProjectPane.BUILD); break;
            case DEBUG_PANEL: showBottomPane(activeBottomPane == BottomPane.DEBUG ? null : BottomPane.DEBUG); break;
            case RUN_PANEL: toggleProgramPane(); break;
            case DEBUG: editorFullscreen = false; applyFullscreen(); showBottomPane(BottomPane.DEBUG);
                if(Build.VERSION.SDK_INT>=26&&(IdeDebugSession.current()==null||!IdeDebugSession.current().isActive()))runLinux("debug",null);break;
            case RUN: runLinux("run", null); break;
            case STOP: stopDebugOrRun(); break;
            case BUILD_LOG: showBottomPane(activeBottomPane == BottomPane.BUILD ? null : BottomPane.BUILD); break;
            case UNDO_REPLACEMENT: undoProjectReplacement(); break;
            case DESIGNER: openLayoutDesigner(); break;
            case RUN_LOGS: showRunLogs(); break;
            case AUTO_IMPORTS: runLanguage("auto-imports"); break;
            case XML_OPTIONS: showXmlFormattingSettings(); break;
            case RELOAD_COLORS: editor.reloadColorScheme(); break;
            case EXPAND_SELECTION: runLanguage("expand-selection"); break;
            case SELECT_ALL: editor.selectAll(); break;
            case CUT: editor.cutText(); break;
            case COPY: editor.copyText(); break;
            case PASTE: editor.pasteText(); break;
            case LONG_SELECT: editor.beginLongSelect(); break;
            case COMMENT_LINES: commentJavaLines(false); break;
            case UNCOMMENT_LINES: commentJavaLines(true); break;
            case OVERRIDE_METHODS: runLanguage("overridable-methods"); break;
            case GENERATE_TO_STRING: runLanguage("to-string-fields"); break;
            case GENERATE_CONSTRUCTOR: runLanguage("constructor-fields"); break;
            case GENERATE_ACCESSORS: runLanguage("accessor-fields"); break;
            case IMPLEMENT_METHODS: runLanguage("implement-methods"); break;
            case SORT_IMPORTS: runLanguage("sort-imports"); break;
            case REMOVE_IMPORTS: runLanguage("remove-unused-imports"); break;
            case LAUNCH_APP: launchInstalledApp(); break;
            case EXPORT_APK: chooseArtifact(); break;
            case EXPORT_LOG: exportBuildLog(); break;
            case EDITOR_SETTINGS: showEditorSettings(); break;
            case CLOSE_OTHERS: closeOtherDocuments(); break;
            case CLOSE_ALL: closeDocuments(new ArrayList<>(session.documents.keySet())); break;
            case XML_COMPLETE: runLanguage("xml-complete"); break;
            case PROJECT_SEARCH: toggleTool(ProjectPane.SEARCH); break;
            case FIND: editorSearch.show(false); break;
            case FIND_REPLACE: editorSearch.show(true); break;
            case FORMAT: runLanguage(editing.getName().endsWith(".java") ? "format" : "xml-format"); break;
            case GRADLE_TASKS: toggleTool(ProjectPane.TASKS); break;
            case GRADLE_VARIANTS: toggleTool(ProjectPane.VARIANTS); break;
            case JAVA_COMPLETE: runLanguage("complete"); break;
            case JAVA_DEFINITION: runLanguage("definition"); break;
            case NATIVE_DEFINITION: runNativeNavigation(IdeClangdNavigation.Query.DEFINITION); break;
            case NATIVE_REFERENCES: runNativeNavigation(IdeClangdNavigation.Query.REFERENCES); break;
            case JNI_NAVIGATION: runJniNavigation(); break;
            case JAVA_REFERENCES: runLanguage("references"); break;
            case JAVA_DIAGNOSTICS: runLanguage("diagnostics"); break;
            case JAVA_SIGNATURE: runLanguage("signature"); break;
            case JAVA_FORMAT: runLanguage("format"); break;
            case XML_FORMAT: runLanguage("xml-format"); break;
            case BACK: navigateHistory(false); break;
            case FORWARD: navigateHistory(true); break;
            case PROJECT_INDEX: toggleTool(ProjectPane.INDEX); break;
            case OUTLINE: toggleTool(ProjectPane.OUTLINE); break;
            case PRACTICE: toggleTool(ProjectPane.PRACTICE); break;
            case AGENT: toggleTool(ProjectPane.AGENT); break;
            case SYNC: save(() -> {
                try { File project = currentProject(); if (project != null) startTask("sync", project.getName()); }
                catch (IOException e) { fail(e); }
            }); break;
            case UNDO: editor.undo(); break;
            case REDO: editor.redo(); break;
            case PROJECTS: requestWorkspaceClose(workspace.root, 0); break;
            case CLOSE_TAB: closeDocument(); break;
            case TOOLS: toggleTool(ProjectPane.TOOLS); break;
            case TERMINAL: showBottomPane(activeBottomPane == BottomPane.TERMINAL ? null : BottomPane.TERMINAL); break;
            case DELETE_PROJECT: afterDiscard(this::deleteProject); break;
        }
    }
    private void commentJavaLines(boolean remove) {
        if (busy || editor == null || !editor.isEditable() || editing == null || !editing.getName().endsWith(".java")) return;
        if (!editor.commentLines(remove)) Toast.makeText(this, R.string.ide_java_comment_capacity, Toast.LENGTH_LONG).show();
    }
    private void showProjectIndex() {
        captureDocument();
        final File project;
        try { project = currentProject(); if (project == null) return; }
        catch (IOException e) { fail(e); return; }
        background(() -> IdeLanguageWorkspace.index(getFilesDir(), project, new IdeToolchain(this).identity()), index -> {
            if (project.equals(toolProject)) showTool(ProjectPane.INDEX, IdeIndexPanel.create(this, index, file -> openFile(file, null, null)));
        }, error -> {
            if (!project.equals(toolProject)) return;
            TextView message = text(13); message.setText(failureMessage(error)); showTool(ProjectPane.INDEX, message);
        });
    }
    private void showPracticeNotebook() {
        File project = toolProject;
        if (!IdePractice.isAlgorithm(project)) { showFileTree(); return; }
        if (practicePanel == null) practicePanel = new IdePracticePanel(this, project,
            () -> !busy && !nativeBuildActive && !linuxProgramActive(), document -> {
                if (!project.equals(toolProject) || !automaticResumed || isFinishing()) return;
                save(() -> background(() -> IdePractice.start(workspace, project, document, path -> getAssets().open(path)), source -> {
                    if (!project.equals(toolProject)) return;
                    for (File folder = source.getParentFile(); folder != null && !folder.equals(project); folder = folder.getParentFile())
                        session.expanded.add(folder.getAbsolutePath());
                    renderTree(project);
                    openFile(source, null, null);
                }));
            });
        showTool(ProjectPane.PRACTICE, practicePanel);
    }

    private void showSymbolOutline() {
        symbolOutline = new IdeSymbolOutlinePanel(this, () -> {
            if (busy) return;
            openTool(ProjectPane.TOOLS);
            selectPreferenceCategory(PreferenceCategory.TOOLCHAIN);
        }, this::jumpToSymbol);
        showTool(ProjectPane.OUTLINE, symbolOutline.view());
    }

    private void updateSymbolOutline() {
        if (symbolOutline == null) return;
        if (activePane == ProjectPane.OUTLINE && !sidebarHidden && !editorFullscreen && session.treeVisible && editor != null)
            symbolOutline.update(editing, editor.getText().toString());
        else symbolOutline.stop();
    }

    private void jumpToSymbol(File file, String snapshot, int offset) {
        IdeCodeEditor target = editor;
        if (target == null || !file.equals(editing)) return;
        target.whenLayoutReady(() -> {
            if (editor != target || !snapshot.contentEquals(target.getText())) return;
            IdeNavigationHistory.Location origin = currentLocation();
            session.navigation.recordJump(origin, new IdeNavigationHistory.Location(origin.path, offset, 0, origin.dependencySource));
            target.setSelection(offset);
            closeProjectOverlay();
            refreshWorkspaceActions();
        });
    }

    private void runNativeNavigation(IdeClangdNavigation.Query query) {
        boolean references = query == IdeClangdNavigation.Query.REFERENCES;
        IdeClangdNavigation client = new IdeClangdNavigation(languageSession);
        runCodeNavigation(references ? R.string.ide_native_references : R.string.ide_native_definition,
            R.string.ide_native_working, references ? R.string.ide_native_no_references : R.string.ide_native_no_definition,
            references, (context, receipt, caret) -> client.find(context, receipt, caret, query), client::cancel, client::isCancelled);
    }

    private void runJniNavigation() {
        IdeJniNavigation client = new IdeJniNavigation();
        runCodeNavigation(R.string.ide_jni_navigation, R.string.ide_jni_working, R.string.ide_jni_no_results,
            false, client::find, client::cancel, client::isCancelled);
    }

    private interface CodeNavigation {
        List<IdeClangdNavigation.Location> find(Context context, IdeDiagnosticsSnapshot receipt, int caret) throws Exception;
    }

    private void runCodeNavigation(int title, int working, int noResults, boolean alwaysList, CodeNavigation lookup,
                                   Runnable cancel, java.util.function.BooleanSupplier cancelled) {
        if (busy || editor == null) return;
        captureDocument();
        IdeDiagnosticsSnapshot receipt;
        try {
            File project = currentProject();
            if (project == null) return;
            receipt = new IdeDiagnosticsSnapshot(project, editing, session);
        } catch (IOException error) { fail(error); return; }
        IdeCodeEditor source = editor;
        int caret = source.getSelectionStart();
        cancelCodeNavigation = cancel;
        androidx.appcompat.app.AlertDialog progress = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(title).setMessage(working)
            .setNegativeButton(android.R.string.cancel, (dialog, which) -> cancel.run()).create();
        progress.setOnCancelListener(dialog -> cancel.run());
        languageProgress = progress;
        progress.show();
        Context application = getApplicationContext();
        background(() -> {
            try { return lookup.find(application, receipt, caret); }
            catch (Exception error) { if (cancelled.getAsBoolean()) return Collections.<IdeClangdNavigation.Location>emptyList(); throw error; }
            finally {
                handler.post(() -> {
                    if (cancelCodeNavigation == cancel) cancelCodeNavigation = null;
                    if (languageProgress == progress) languageProgress = null;
                    progress.dismiss();
                });
            }
        }, locations -> {
            if (cancelled.getAsBoolean()) return;
            if (locations.isEmpty()) {
                Toast.makeText(this, noResults, Toast.LENGTH_SHORT).show();
            } else if (!alwaysList && locations.size() == 1) {
                openNativeLocation(source, receipt, caret, locations.get(0));
            } else {
                String[] names = locations.stream().map(location -> receipt.project.toPath().relativize(location.file.toPath())
                    + ":" + (location.line + 1)).toArray(String[]::new);
                codeActionsDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                    .setTitle(title).setItems(names, (dialog, which) ->
                        openNativeLocation(source, receipt, caret, locations.get(which)))
                    .setNegativeButton(android.R.string.cancel, null).show();
            }
        });
    }

    private void openNativeLocation(IdeCodeEditor source, IdeDiagnosticsSnapshot receipt, int caret,
                                     IdeClangdNavigation.Location location) {
        if (editor != source || source.getSelectionStart() != caret || !receipt.matches(editing, session)) {
            Toast.makeText(this, R.string.ide_native_outdated, Toast.LENGTH_SHORT).show();
            return;
        }
        openFile(location.file, null, null, location.offset, (origin, target) -> {
            if (editor != source || source.getSelectionStart() != caret || !receipt.matches(editing, session)
                    || !location.snapshot.equals(target.text)) {
                Toast.makeText(this, R.string.ide_native_outdated, Toast.LENGTH_SHORT).show();
                return false;
            }
            session.navigation.recordJump(origin, new IdeNavigationHistory.Location(location.file.getAbsolutePath(), location.offset, 0));
            target.revealCursor = true;
            return true;
        });
    }
    private void showProjectSearch() {
        captureDocument();
        try {
            File project = currentProject(); if (project == null) return;
            projectSearch = new IdeProjectSearchPanel(this, project, () -> {
                captureDocument();
                return session.replacementDrafts();
            }, match ->
                openFile(match.file, null, null, match.start, (origin, target) -> {
                    if (!match.accepts(target.text)) {
                        Toast.makeText(this, R.string.ide_project_search_changed, Toast.LENGTH_LONG).show(); return false;
                    }
                    session.navigation.recordJump(origin, new IdeNavigationHistory.Location(match.file.getAbsolutePath(), match.start, 0));
                    target.revealCursor = true; return true;
                }), plan -> {
                    showFileTree();
                    applyProjectReplacement(plan);
                });
            showTool(ProjectPane.SEARCH, projectSearch.view());
        } catch (IOException e) { fail(e); }
    }
    private void applyProjectReplacement(IdeProjectReplacement.Plan plan) {
        applyProjectReplacement(plan,null);
    }
    private void applyProjectReplacement(IdeProjectReplacement.Plan plan,IdeDiagnosticsSnapshot sourceReceipt) {
        if (busy) return;
        captureDocument();
        if(sourceReceipt!=null&&!sourceReceipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
        try { session.requireProjectReplacement(plan); }
        catch (Exception error) { fail(new IOException(IdeProjectSearchPanel.replacementError(this, error))); return; }
        background(() -> {
            try {
                if (IdeJobStore.active(new IdeJobStore(getApplicationContext()).read()))
                    throw new IOException("Wait for the active task or cancel it first.");
                plan.validateFiles(); return plan;
            } catch (Exception error) { throw new IOException(IdeProjectSearchPanel.replacementError(this, error)); }
        }, checked -> {
            captureDocument();
            if(sourceReceipt!=null&&!sourceReceipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
            try {
                session.requireProjectReplacement(checked);
                Map<String,int[]> mapped=new LinkedHashMap<>();
                if(sourceReceipt!=null)for(IdeProjectReplacement.Entry entry:checked.entries) {
                    IdeEditorSession.Document document=session.documents.get(entry.file.getPath());
                    if(document!=null){IdeImportAction.Plan edit=IdeImportAction.plan(entry.before,entry.after);mapped.put(entry.file.getPath(),new int[]{edit.map(document.cursor),document.selectionEnd<0?-1:edit.map(document.selectionEnd)});}
                }
                releaseEditor(); editing = null;
                if (sourceReceipt == null) session.applyProjectReplacement(checked);
                else session.applySourceEdit(checked);
                for(Map.Entry<String,int[]> entry:mapped.entrySet()){IdeEditorSession.Document document=session.documents.get(entry.getKey());document.cursor=entry.getValue()[0];document.selectionEnd=entry.getValue()[1];}
                showWorkspace();
                Toast.makeText(this, sourceReceipt==null?R.string.ide_project_replace_applied:R.string.ide_java_method_created, Toast.LENGTH_LONG).show();
            } catch (Exception error) {
                if (editor == null) showWorkspace();
                fail(new IOException(IdeProjectSearchPanel.replacementError(this, error)));
            }
        });
    }
    private void undoProjectReplacement() {
        if (busy || !session.hasProjectReplacementUndo()) return;
        captureDocument();
        try {
            session.requireProjectReplacementUndo();
            releaseEditor();
            editing = null;
            int files = session.undoProjectReplacement();
            showWorkspace();
            Toast.makeText(this, getString(R.string.ide_project_replace_undone, files), Toast.LENGTH_SHORT).show();
        } catch (IdeProjectReplacement.ChangedException changed) {
            if (editor == null) showWorkspace();
            Toast.makeText(this, R.string.ide_project_replace_undo_changed, Toast.LENGTH_LONG).show();
        }
    }
    private static boolean layoutFile(File file){return file!=null&&file.getName().endsWith(".xml")&&file.getParentFile()!=null&&file.getParentFile().getName().matches("layout(?:-[A-Za-z0-9_+.-]+)?");}
    private static boolean linuxUiFile(File file){return file!=null&&file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".ui");}
    private void openLayoutDesigner(){
        if(linuxUiFile(editing)){openLinuxUiDesigner();return;}
        if(busy||editor==null||!editor.isEditable()||!layoutFile(editing)||Build.VERSION.SDK_INT<26)return;
        captureDocument();
        try {
            File project=currentProject(),file=editing;if(project==null)return;
            if(!file.getCanonicalPath().startsWith(project.getCanonicalPath()+File.separator)||!file.getCanonicalFile().equals(file.getAbsoluteFile()))throw new IOException("Layout is outside the project");
            IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(project,file,session);IdeCodeEditor target=editor;
            background(()->IdeLayoutDesigner.prepare(getApplicationContext(),receipt),pending->{
                if(editor!=target||!receipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
                session.layoutDesign=pending;showLayoutDesigner();
            });
        }catch(Exception error){fail(error);}
    }
    private void closeLayoutDesigner(){if(layoutDesigner!=null){layoutDesigner.dismiss();layoutDesigner=null;}session.layoutDesign=null;if(automaticDiagnostics!=null)automaticDiagnostics.paused(false);}
    private void showLayoutDesigner(){
        if(layoutDesigner!=null||session.layoutDesign==null||editor==null||isFinishing()||isDestroyed())return;
        IdeLayoutDesigner.Pending pending=session.layoutDesign;captureDocument();
        if(!pending.receipt.matches(editing,session)){closeLayoutDesigner();return;}
        if(automaticDiagnostics!=null)automaticDiagnostics.paused(true);
        layoutDesigner=new IdeLayoutDesigner(this,pending,after->{
            captureDocument();if(editor==null||!editor.isEditable()||!pending.receipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
            try {IdeImportAction.Plan plan=IdeImportAction.plan(pending.receipt.text,after);IdeCodeEditor target=editor;
                target.whenReady(()->{if(editor==target&&pending.receipt.matches(editing,session)){target.applyImportAction(plan);closeLayoutDesigner();}});
            }catch(Exception error){fail(error);}
        },this::closeLayoutDesigner,languageSession);
    }
    private void openLinuxUiDesigner(){
        if(busy||editor==null||!editor.isEditable()||!linuxUiFile(editing)||Build.VERSION.SDK_INT<26)return;
        captureDocument();
        try {
            File project=currentProject(),file=editing;if(project==null)return;
            if(!file.getCanonicalPath().startsWith(project.getCanonicalPath()+File.separator)||!file.getCanonicalFile().equals(file.getAbsoluteFile()))throw new IOException("UI file is outside the project");
            IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(project,file,session);IdeCodeEditor target=editor;
            background(()->new IdeLinuxUiDesigner.Pending(receipt),pending->{
                if(editor!=target||!receipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
                session.linuxUiDesign=pending;showLinuxUiDesigner();
            });
        }catch(Exception error){fail(error);}
    }
    private void closeLinuxUiDesigner(){
        if(Build.VERSION.SDK_INT>=26&&linuxUiDesigner!=null){linuxUiDesigner.dismiss();linuxUiDesigner=null;}
        session.linuxUiDesign=null;if(automaticDiagnostics!=null)automaticDiagnostics.paused(false);
    }
    private void showLinuxUiDesigner(){
        if(Build.VERSION.SDK_INT<26)return;
        if(linuxUiDesigner!=null||session.linuxUiDesign==null||editor==null||isFinishing()||isDestroyed())return;
        IdeLinuxUiDesigner.Pending pending=session.linuxUiDesign;captureDocument();
        if(!pending.receipt.matches(editing,session)){closeLinuxUiDesigner();return;}
        if(automaticDiagnostics!=null)automaticDiagnostics.paused(true);
        linuxUiDesigner=new IdeLinuxUiDesigner(this,pending,after->{
            captureDocument();if(editor==null||!editor.isEditable()||!pending.receipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
            try {
                IdeImportAction.Plan plan=IdeImportAction.plan(pending.receipt.text,after);IdeCodeEditor target=editor;
                target.whenReady(()->{
                    if(editor==target&&pending.receipt.matches(editing,session)){
                        target.applyImportAction(plan);closeLinuxUiDesigner();
                    }else Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();
                });
            }catch(Exception error){fail(error);}
        },this::closeLinuxUiDesigner);
    }
    private void runLanguage(String operation) { runLanguage(operation, null); }
    private void runLanguage(String operation, IdeImportFix importFix) {
        runLanguage(operation,importFix,null);
    }
    private void runLanguage(String operation, IdeImportFix importFix, org.json.JSONArray selectedFields) {
        runLanguage(operation,importFix,selectedFields,null);
    }
    private void runLanguage(String operation, IdeImportFix importFix, org.json.JSONArray selectedFields, org.json.JSONObject diagnosticProblem) {
        runLanguage(operation, importFix, selectedFields, diagnosticProblem, false);
    }
    private void runSelectionAction(Action action) {
        if (action == Action.JAVA_DEFINITION) runLanguage("definition", null, null, null, true);
        else runWorkspaceAction(action);
    }
    private void runLanguage(String operation, IdeImportFix importFix, org.json.JSONArray selectedFields,
                             org.json.JSONObject diagnosticProblem, boolean jumpToSingleDefinition) {
        if (busy) return;
        if (codeActionsDialog != null) { codeActionsDialog.dismiss(); codeActionsDialog = null; }
        cancelAutomaticCompletion();
        cancelAutomaticSignature();
        boolean xml = operation.startsWith("xml-");
        if (editor == null || !editor.isEditable() || editing == null || !editing.getName().endsWith(xml ? ".xml" : ".java")) return;
        if (automaticDiagnostics != null) automaticDiagnostics.paused(true);
        captureDocument();
        final File project, file = editing;
        final IdeCodeEditor target = editor;
        final IdeEditorSession.Document document = session.documents.get(file.getAbsolutePath());
        final String snapshot = target.getText().toString(); final long version = document.version;
        final int cursorLeft = target.getSelectionStart(), cursorRight = target.getCursor().getRight();
        final int offset = importFix == null ? cursorLeft : importFix.end;
        final org.json.JSONArray documents;
        final IdeDiagnosticsSnapshot sourcesReceipt;
        final IdeCompletionSnapshot completionReceipt;
        final IdeSelectionSnapshot selectionReceipt;
        try {
            project = currentProject(); if (project == null) return;
            if (importFix != null && !importFix.matches(snapshot)) throw new IOException(getString(R.string.ide_java_outdated));
            completionReceipt = operation.equals("complete") || operation.equals("xml-complete") || importFix != null
                ? new IdeCompletionSnapshot(project, file, session, offset, false) : null;
            sourcesReceipt = completionReceipt == null ? new IdeDiagnosticsSnapshot(project, file, session) : completionReceipt.sources;
            selectionReceipt=operation.equals("expand-selection")?new IdeSelectionSnapshot(sourcesReceipt,cursorLeft,cursorRight):null;
            documents = sourcesReceipt.documents();
        } catch (Exception e) { fail(e); return; }
        IdeNativeLanguageClient client = new IdeNativeLanguageClient(languageSession); languageClient = client;
        androidx.appcompat.app.AlertDialog progress = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(operation.equals("xml-complete") ? R.string.ide_xml_complete : xml ? R.string.ide_xml_format : R.string.ide_java_analysis)
            .setMessage(xml ? R.string.ide_xml_working : R.string.ide_java_working)
            .setView(new ProgressBar(this)).setNegativeButton(android.R.string.cancel, (d, which) -> client.cancel()).create();
        languageProgress = progress; progress.setOnCancelListener(dialog -> client.cancel()); progress.show();
        Context application = getApplicationContext();
        background(() -> {
            try { return importFix!=null?client.diagnosticFix(application,project,file,snapshot,version,offset,documents,importFix.operation(),importFix.diagnostic())
                :diagnosticProblem!=null?client.diagnosticFix(application,project,file,snapshot,version,offset,documents,operation,diagnosticProblem)
                :selectionReceipt!=null?client.expandSelection(application,project,file,snapshot,version,cursorLeft,cursorRight,documents)
                :client.request(application, project, file, snapshot, version, offset, documents, operation, selectedFields); }
            catch (Exception e) { if (client.isCancelled()) return null; throw e; }
            finally { handler.post(() -> { progress.dismiss(); if (languageClient == client) { languageClient = null; languageProgress = null; } }); }
        }, result -> {
            if (result == null || client.isCancelled()) return;
            boolean current = editor == target && sourcesReceipt.matches(editing, session);
            if (!current) { Toast.makeText(this, R.string.ide_java_outdated, Toast.LENGTH_LONG).show(); return; }
            try {
                if(selectionReceipt!=null) {
                    int[] range=selectionReceipt.expanded(result);
                    if(selectionReceipt.matches(editing,session,target.getSelectionStart(),target.getCursor().getRight()))target.whenReady(()->{
                        if(editor==target&&selectionReceipt.matches(editing,session,target.getSelectionStart(),target.getCursor().getRight()))target.restoreSelection(range[0],range[1]);
                    });
                    else Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();
                }
                else if (importFix != null) showImportFixes(importFix, result, target, completionReceipt, cursorLeft, cursorRight);
                else {
                    if (jumpToSingleDefinition && (target.getSelectionStart() != cursorLeft || target.getCursor().getRight() != cursorRight)) {
                        Toast.makeText(this, R.string.ide_java_outdated, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    showLanguageResult(operation, result, file, target, snapshot, version, offset,
                        completionReceipt, sourcesReceipt, jumpToSingleDefinition);
                }
            }
            catch (Exception e) { fail(e); }
        });
    }
    private void showLanguageResult(String operation, org.json.JSONObject result, File file, IdeCodeEditor target,
                                String snapshot, long version, int offset, IdeCompletionSnapshot completionReceipt,
                                IdeDiagnosticsSnapshot sourcesReceipt, boolean jumpToSingleDefinition) throws Exception {
        if(operation.equals("create-missing-method")){showCreatedMethod(result,target,sourcesReceipt);return;}
        if(operation.equals("variable-to-statement")||operation.equals("field-to-block")||operation.equals("remove-method")||operation.equals("remove-class")) {
            showJavaEditPreview(result.getString("formatted"),target,sourcesReceipt,9);return;
        }
        if(operation.equals("auto-imports")) {
            org.json.JSONArray groups=result.getJSONArray("groups");
            if(groups.length()>128)throw new IOException("Too many import groups");
            if(groups.length()==0){Toast.makeText(this,R.string.ide_java_no_results,Toast.LENGTH_LONG).show();return;}
            showAutoImportChoices(groups,0,new org.json.JSONArray(),target,sourcesReceipt);return;
        }
        if(operation.equals("apply-auto-imports")){showJavaEditPreview(result.getString("formatted"),target,sourcesReceipt,0);return;}
        if(operation.equals("add-throws")){showJavaEditPreview(result.getString("formatted"),target,sourcesReceipt,6);return;}
        if(operation.equals("suppress-unchecked")){showJavaEditPreview(result.getString("formatted"),target,sourcesReceipt,7);return;}
        if(operation.equals("remove-unused-throws")){showJavaEditPreview(result.getString("formatted"),target,sourcesReceipt,8);return;}
        if(operation.equals("overridable-methods")){showOverrideMethods(result,target,sourcesReceipt,offset);return;}
        if(operation.equals("accessor-fields")||operation.equals("constructor-fields")||operation.equals("to-string-fields")) {
            showFieldGenerationFields(result,target,sourcesReceipt,offset,operation.equals("constructor-fields")?1:operation.equals("to-string-fields")?2:0);return;
        }
        if (IdeImportAction.supports(operation) || operation.equals("implement-methods") || operation.equals("generate-accessors") || operation.equals("generate-constructor") || operation.equals("generate-to-string") || operation.equals("generate-overrides")) {
            showJavaEditPreview(result.getString("formatted"), target, sourcesReceipt, operation.equals("implement-methods")?1:operation.equals("generate-accessors")?2:operation.equals("generate-constructor")?3:operation.equals("generate-to-string")?4:operation.equals("generate-overrides")?5:0); return;
        }
        if (operation.equals("format") || operation.equals("xml-format")) {
            String formatted = result.getString("formatted");
            if (formatted.length() > MAX_EDITOR_SIZE) throw new IOException(getString(R.string.ide_text_only));
            if (!formatted.equals(snapshot)) {
                target.whenReady(() -> {
                    if (editor == target && target.getText().toString().equals(snapshot)) {
                        target.getText().replace(0, target.length(), formatted);
                        target.setSelection(Math.min(offset, formatted.length()));
                    }
                });
            }
            return;
        }
        boolean complete = operation.equals("complete") || operation.equals("xml-complete");
        if (complete && completionReceipt == null) throw new IOException("Missing completion receipt");
        org.json.JSONArray values = result.getJSONArray(operation.equals("signature") ? "signatures" : complete ? "completions"
            : operation.equals("diagnostics") ? "diagnostics" : "locations");
        if (jumpToSingleDefinition && values.length() == 1) {
            openJavaLocation(values.getJSONObject(0));
            return;
        }
        final java.util.List<IdeCompletionSnapshot.Edit> completionChoices = completionReceipt == null ? null : completionReceipt.edits(result);
        ArrayList<String> labels = new ArrayList<>();
        if (completionChoices != null) for (IdeCompletionSnapshot.Edit choice : completionChoices) {
            String label = choice.name + "\n" + choice.detail;
            if (operation.equals("xml-complete") && choice.api != null) {
                String versions = choice.api.text(this);
                if (!versions.isEmpty()) label += "\n" + versions;
            }
            labels.add(label);
        }
        else if (operation.equals("diagnostics")) {
            for (int i = 0; i < values.length(); i++) {
                org.json.JSONObject problem = values.getJSONObject(i);
                labels.add(new File(problem.getString("file")).getName() + ":" + problem.getLong("line")
                    + ":" + problem.getLong("column") + "\n" + problem.getString("message"));
            }
            IdeDiagnosticRegions regions = new IdeDiagnosticRegions(values, file.getCanonicalPath(), snapshot.length());
            target.setDiagnostics(regions.regions); automaticOwnsMarkers = false;
        } else if (operation.equals("signature")) labels.addAll(IdeSignatureHelp.labels(this, values));
        else for (int i = 0; i < values.length(); i++) {
            org.json.JSONObject value = values.getJSONObject(i);
            labels.add(value.getString("file") + ":" + value.getLong("start"));
        }
        if (operation.equals("xml-complete")) {
            org.json.JSONObject inventory = result.optJSONObject("inventory");
            org.json.JSONArray warnings = inventory == null ? null : inventory.optJSONArray("warnings");
            if (result.optBoolean("incomplete") || warnings != null && warnings.length() > 0) {
                StringBuilder warning = new StringBuilder(getString(R.string.ide_xml_partial));
                if (warnings != null) for (int i = 0; i < Math.min(3, warnings.length()); i++) warning.append("\n").append(warnings.getString(i));
                Toast.makeText(this, warning.toString(), Toast.LENGTH_LONG).show();
            }
        }
        if (labels.isEmpty()) { Toast.makeText(this, operation.equals("diagnostics")
            ? R.string.ide_java_no_diagnostics : R.string.ide_java_no_results, Toast.LENGTH_LONG).show(); return; }
        int title = operation.equals("signature") ? R.string.ide_java_signature : operation.equals("xml-complete") ? R.string.ide_xml_complete : complete ? R.string.ide_java_complete : operation.equals("diagnostics")
            ? R.string.ide_java_diagnostics : operation.equals("definition") ? R.string.ide_java_definition : R.string.ide_java_references;
        new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(title)
            .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                try {
                    if (operation.equals("signature")) return;
                    IdeEditorSession.Document current = session.documents.get(file.getAbsolutePath());
                    if (editor != target || current == null || current.version != version) {
                        Toast.makeText(this, R.string.ide_java_outdated, Toast.LENGTH_LONG).show(); return;
                    }
                    if (completionChoices != null) {
                        if (!completionReceipt.matches(file, session, target.getSelectionStart(), target.getCursor().getRight()))
                            throw new IOException(getString(R.string.ide_java_outdated));
                        IdeCompletionSnapshot.Edit choice = completionChoices.get(which);
                        target.whenReady(() -> {
                            if (editor == target && completionReceipt.matches(file, session, target.getSelectionStart(), target.getCursor().getRight()))
                                target.applyCompletion(choice);
                        });
                        return;
                    }
                    org.json.JSONObject value = values.getJSONObject(which);
                    if (operation.equals("diagnostics")) {
                        showDiagnosticActions(value, target, sourcesReceipt); return;
                    }
                    openJavaLocation(value);
                } catch (Exception e) { fail(e); }
            }).setNegativeButton(android.R.string.cancel, null).show();
    }
    private void openJavaLocation(org.json.JSONObject value) throws Exception {
        String path = value.getString("file");
        long start = value.optLong("start", -1);
        if (path.isEmpty() || start < 0 || start > Integer.MAX_VALUE) return;
        if (value.isNull("source")) openFile(new File(path), null, null, (int) start);
        else {
            IdeDependencySource source = new IdeDependencySource(value.getJSONObject("source"));
            if (start > source.text.length()) throw new IOException("Invalid dependency source position");
            openDocument(source.virtualFile(getFilesDir()), null, null, (int) start, null, source);
        }
    }
    private void showOverrideMethods(org.json.JSONObject result,IdeCodeEditor target,IdeDiagnosticsSnapshot receipt,int offset)throws Exception {
        org.json.JSONArray methods=result.getJSONArray("methods");
        if(methods.length()==0){Toast.makeText(this,R.string.ide_java_no_overridable_methods,Toast.LENGTH_LONG).show();return;}
        if(methods.length()>1000)throw new IOException("Too many override candidates");
        String[] labels=new String[methods.length()];boolean[] checked=new boolean[methods.length()];
        for(int i=0;i<labels.length;i++) {
            org.json.JSONObject method=methods.getJSONObject(i);
            labels[i]=method.getString("label")+"\n"+method.getString("declaringType")+"\n"+getString(method.getBoolean("abstractMethod")?R.string.ide_java_override_placeholder:R.string.ide_java_override_delegate);
        }
        codeActionsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_java_select_override_methods).setMultiChoiceItems(labels,checked,(dialog,which,value)->checked[which]=value)
            .setPositiveButton(R.string.ide_java_preview_accessors,(dialog,which)->{
                if(editor!=target||!receipt.matches(editing,session)||target.getSelectionStart()!=offset){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
                org.json.JSONArray selected=new org.json.JSONArray();
                try{for(int i=0;i<checked.length;i++)if(checked[i])selected.put(methods.getJSONObject(i).getString("id"));}
                catch(org.json.JSONException error){fail(error);return;}
                if(selected.length()==0){Toast.makeText(this,R.string.ide_java_no_methods_selected,Toast.LENGTH_LONG).show();return;}
                runLanguage("generate-overrides",null,selected);
            }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void showFieldGenerationFields(org.json.JSONObject result,IdeCodeEditor target,IdeDiagnosticsSnapshot receipt,int offset,int kind)throws Exception {
        boolean constructor=kind==1,toString=kind==2;
        org.json.JSONArray fields=result.getJSONArray("fields");
        if(fields.length()==0){Toast.makeText(this,constructor?R.string.ide_java_no_constructor_fields:toString?R.string.ide_java_no_to_string_fields:R.string.ide_java_no_accessor_fields,Toast.LENGTH_LONG).show();return;}
        if(fields.length()>100)throw new IOException("Too many accessor fields");
        String[] labels=new String[fields.length()];boolean[] checked=new boolean[fields.length()],required=new boolean[fields.length()];
        for(int i=0;i<labels.length;i++) {
            org.json.JSONObject field=fields.getJSONObject(i);
            required[i]=constructor&&field.getBoolean("required");checked[i]=required[i];
            labels[i]=field.getString("name")+": "+field.getString("type")+(toString?"":constructor
                ?required[i]?"\n"+getString(R.string.ide_java_constructor_required):""
                :"\n"+getString(field.getBoolean("getter")?field.getBoolean("setter")?R.string.ide_java_getter_setter:R.string.ide_java_getter_only:R.string.ide_java_setter_only));
        }
        codeActionsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(constructor?R.string.ide_java_select_constructor_fields:toString?R.string.ide_java_select_to_string_fields:R.string.ide_java_select_accessor_fields).setMultiChoiceItems(labels,checked,(dialog,which,value)->{
                checked[which]=required[which]||value;
                if(required[which]&&!value) {
                    ((androidx.appcompat.app.AlertDialog)dialog).getListView().setItemChecked(which,true);
                    Toast.makeText(this,R.string.ide_java_constructor_required,Toast.LENGTH_LONG).show();
                }
            })
            .setPositiveButton(R.string.ide_java_preview_accessors,(dialog,which)->{
                if(editor!=target||!receipt.matches(editing,session)||target.getSelectionStart()!=offset) {
                    Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;
                }
                org.json.JSONArray selected=new org.json.JSONArray();
                try {for(int i=0;i<checked.length;i++)if(checked[i])selected.put(fields.getJSONObject(i).getString("name"));}
                catch(org.json.JSONException error){fail(error);return;}
                if(selected.length()==0){Toast.makeText(this,R.string.ide_java_no_fields_selected,Toast.LENGTH_LONG).show();return;}
                runLanguage(constructor?"generate-constructor":toString?"generate-to-string":"generate-accessors",null,selected);
            }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void showXmlFormattingSettings() {
        if(busy)return;
        try {
            org.json.JSONObject values=IdeXmlFormattingSettings.load(this).json();
            LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);int pad=Math.round(16*getResources().getDisplayMetrics().density);body.setPadding(pad,pad,pad,pad);
            int[] labels={R.string.ide_xml_trim_final,R.string.ide_xml_insert_final,R.string.ide_xml_split_attributes,R.string.ide_xml_join_cdata,R.string.ide_xml_join_comments,R.string.ide_xml_join_content,R.string.ide_xml_empty_space,R.string.ide_xml_preserve_empty,R.string.ide_xml_preserve_attributes,R.string.ide_xml_close_new_line,R.string.ide_xml_trim_trailing};
            ArrayList<CheckBox> checks=new ArrayList<>();
            for(int i=0;i<labels.length;i++){CheckBox box=new CheckBox(this);box.setText(labels[i]);box.setChecked(values.getBoolean(IdeXmlFormattingSettings.BOOLEANS.get(i)));body.addView(box);checks.add(box);}
            String[] numbers={"maxLineWidth","preservedNewLines","splitAttributesIndentSize"};int[] numericLabels={R.string.ide_xml_line_width,R.string.ide_xml_preserved_lines,R.string.ide_xml_attribute_indent};int[] ids={R.id.ide_xml_line_width,R.id.ide_xml_preserved_lines,R.id.ide_xml_attribute_indent};ArrayList<EditText> inputs=new ArrayList<>();
            for(int i=0;i<numbers.length;i++){TextView label=text(14);label.setText(numericLabels[i]);body.addView(label);EditText input=new EditText(this);input.setId(ids[i]);input.setSingleLine(true);input.setInputType(InputType.TYPE_CLASS_NUMBER);if(values.has(numbers[i]))input.setText(Integer.toString(values.getInt(numbers[i])));else input.setHint(R.string.ide_xml_attribute_indent_auto);body.addView(input);inputs.add(input);}
            TextView modeLabel=text(14);modeLabel.setText(R.string.ide_xml_empty_mode);body.addView(modeLabel);Spinner mode=new Spinner(this);mode.setId(R.id.ide_xml_empty_mode);mode.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,new String[]{getString(R.string.ide_xml_empty_collapse),getString(R.string.ide_xml_empty_expand),getString(R.string.ide_xml_empty_ignore)}));mode.setSelection(IdeXmlFormattingSettings.MODES.indexOf(values.getString("emptyElementsBehavior")));body.addView(mode);
            ScrollView scroll=new ScrollView(this);scroll.addView(body);
            settingsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_xml_options).setView(scroll).setPositiveButton(android.R.string.ok,null).setNegativeButton(android.R.string.cancel,null).show();
            androidx.appcompat.app.AlertDialog dialog=settingsDialog;
            IdeHelp.title(dialog, R.string.ide_xml_options_content);
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(view->{
                try {
                    org.json.JSONObject selected=new org.json.JSONObject();for(int i=0;i<checks.size();i++)selected.put(IdeXmlFormattingSettings.BOOLEANS.get(i),checks.get(i).isChecked());
                    for(int i=0;i<numbers.length;i++){String raw=inputs.get(i).getText().toString().trim();if(i==2&&raw.isEmpty())continue;selected.put(numbers[i],Integer.parseInt(raw));}
                    selected.put("emptyElementsBehavior",IdeXmlFormattingSettings.MODES.get(mode.getSelectedItemPosition()));IdeXmlFormattingSettings settings=IdeXmlFormattingSettings.parse(selected);
                    try{settings.save(this);}catch(IOException saveError){fail(saveError);return;}
                    if(languageClient!=null)languageClient.cancel();dialog.dismiss();
                }catch(Exception invalid){Toast.makeText(this,R.string.ide_xml_options_invalid,Toast.LENGTH_LONG).show();}
            });
        }catch(Exception error){fail(error);}
    }
    private void showAutoImportChoices(org.json.JSONArray groups,int index,org.json.JSONArray selected,
                                       IdeCodeEditor target,IdeDiagnosticsSnapshot receipt) throws Exception {
        if(editor!=target||!receipt.matches(editing,session)) {
            Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;
        }
        while(index<groups.length()) {
            org.json.JSONObject group=groups.getJSONObject(index);
            String name=group.getString("name");org.json.JSONArray choices=group.getJSONArray("choices");
            if(name.isEmpty()||choices.length()==0||choices.length()>10000)throw new IOException("Invalid import choices");
            if(choices.length()==1) {
                selected.put(new org.json.JSONObject().put("name",name).put("qualified",choices.getString(0)));index++;continue;
            }
            String[] labels=new String[choices.length()];for(int i=0;i<labels.length;i++)labels[i]=choices.getString(i);
            final int next=index+1;
            codeActionsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(getString(R.string.ide_java_auto_imports_choose,name))
                .setItems(labels,(dialog,which)->{
                    try {
                        selected.put(new org.json.JSONObject().put("name",name).put("qualified",labels[which]));
                        showAutoImportChoices(groups,next,selected,target,receipt);
                    }catch(Exception error){fail(error);}
                }).setNegativeButton(android.R.string.cancel,null).show();return;
        }
        runLanguage("apply-auto-imports",null,selected);
    }
    private void showCreatedMethod(org.json.JSONObject result,IdeCodeEditor target,IdeDiagnosticsSnapshot receipt)throws Exception {
        File file=new File(result.getString("targetFile"));String before=result.getString("targetBefore"),after=result.getString("formatted");
        if(!file.getAbsoluteFile().equals(file.getCanonicalFile()))throw new IOException("Invalid generated method target");
        if(file.equals(receipt.file)) {
            if(!before.equals(receipt.text))throw new IOException(getString(R.string.ide_java_outdated));
            showJavaEditPreview(after,target,receipt,10);return;
        }
        Map<File,IdeProjectReplacement.Draft> drafts=session.replacementDrafts();
        background(()->IdeProjectReplacement.prepareSourceEdit(receipt.project,file,before,after,drafts),plan->{
            if(editor!=target||!receipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
            try {
                IdeImportAction.Plan preview=IdeImportAction.plan(before,after);
                LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
                for(int i=0;i<2;i++) {TextView label=text(14);label.setText(i==0?R.string.ide_import_action_before:R.string.ide_import_action_after);body.addView(label);TextView code=text(12);code.setTypeface(Typeface.MONOSPACE);code.setId(i==0?R.id.ide_import_action_before:R.id.ide_import_action_after);code.setText(i==0?preview.previewBefore:preview.previewAfter);body.addView(code);}
                ScrollView scroll=new ScrollView(this);scroll.setId(R.id.ide_import_action_preview);scroll.addView(body);
                codeActionsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                    .setTitle(R.string.ide_java_create_missing_method).setMessage(plan.entries.get(0).relative).setView(scroll)
                    .setPositiveButton(R.string.ide_import_action_apply,(d,which)->applyProjectReplacement(plan,receipt))
                    .setNegativeButton(android.R.string.cancel,null).show();
            }catch(Exception error){fail(error);}
        });
    }
    private void showJavaEditPreview(String after, IdeCodeEditor target, IdeDiagnosticsSnapshot receipt, int generation) throws IOException {
        IdeImportAction.Plan plan = IdeImportAction.plan(receipt.text, after);
        if (!plan.changed()) { Toast.makeText(this, generation==1 ? R.string.ide_java_no_abstract_methods : R.string.ide_import_action_unchanged, Toast.LENGTH_LONG).show(); return; }
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < 2; i++) {
            TextView label = text(14); label.setText(i == 0 ? R.string.ide_import_action_before : R.string.ide_import_action_after); body.addView(label);
            TextView code = text(12); code.setTypeface(Typeface.MONOSPACE);
            code.setId(i == 0 ? R.id.ide_import_action_before : R.id.ide_import_action_after);
            code.setText(i == 0 ? plan.previewBefore : plan.previewAfter); body.addView(code);
        }
        ScrollView scroll = new ScrollView(this); scroll.setId(R.id.ide_import_action_preview); scroll.addView(body);
        codeActionsDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(generation==10?R.string.ide_java_create_missing_method:generation==9?R.string.ide_java_unused_preview:generation==8?R.string.ide_java_remove_unused_throws:generation==7?R.string.ide_java_suppress_unchecked:generation==6?R.string.ide_java_add_throws:generation!=0 ? R.string.ide_java_implement_preview : R.string.ide_import_action_preview)
            .setView(scroll)
            .setPositiveButton(R.string.ide_import_action_apply, (dialog, which) -> {
                if (editor != target || !receipt.matches(editing, session)) {
                    Toast.makeText(this, R.string.ide_java_outdated, Toast.LENGTH_LONG).show(); return;
                }
                target.whenReady(() -> {
                    if (editor == target && receipt.matches(editing, session)) target.applyImportAction(plan);
                });
            }).setNegativeButton(android.R.string.cancel, null).show();
        int[] help = {0, R.string.ide_java_implement_description, R.string.ide_java_accessors_description,
            R.string.ide_java_constructor_description, R.string.ide_java_to_string_description,
            R.string.ide_java_override_description, R.string.ide_java_add_throws_description,
            R.string.ide_java_suppress_unchecked_description, R.string.ide_java_remove_unused_throws_description};
        if (generation > 0 && generation < help.length) IdeHelp.title(codeActionsDialog, help[generation]);
    }
    private void showDiagnosticActions(org.json.JSONObject problem, IdeCodeEditor target, IdeDiagnosticsSnapshot receipt) throws Exception {
        if (editor != target || !receipt.matches(editing, session)) {
            Toast.makeText(this, R.string.ide_java_outdated, Toast.LENGTH_LONG).show(); return;
        }
        Runnable navigate = () -> {
            String path = problem.optString("file"); long start = problem.optLong("start", -1);
            if (!path.isEmpty() && start >= 0 && start <= Integer.MAX_VALUE) openFile(new File(path), null, null, (int)start);
        };
        org.json.JSONObject missingMethod=IdeMissingMethodFix.forDiagnostic(problem,receipt.file,receipt.text);
        IdeImportFix staticFix = IdeImportFix.forStaticDiagnostic(problem, receipt.file, receipt.text);
        if(missingMethod!=null) {
            ArrayList<String> actions = new ArrayList<>();
            actions.add(getString(R.string.ide_java_go_to_problem));
            actions.add(getString(R.string.ide_java_create_missing_method));
            if (staticFix != null) actions.add(getString(R.string.ide_java_add_static_import));
            codeActionsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_java_diagnostic_actions)
                .setItems(actions.toArray(new String[0]),(dialog,which)->{
                    if(editor!=target||!receipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
                    if (which == 0) navigate.run();
                    else if (which == 1) runLanguage("create-missing-method", null, null, missingMethod);
                    else runLanguage(staticFix.operation(), staticFix);
                }).setNegativeButton(android.R.string.cancel,null).show();return;
        }
        org.json.JSONObject unusedDeclaration=IdeUnusedDeclarationFix.forDiagnostic(problem,receipt.file,receipt.text);
        if(unusedDeclaration!=null) {
            String action=IdeUnusedDeclarationFix.operation(unusedDeclaration.getString("code"));
            int title=action.equals("variable-to-statement")?R.string.ide_java_variable_to_statement:action.equals("field-to-block")?R.string.ide_java_field_to_block:action.equals("remove-method")?R.string.ide_java_remove_method:R.string.ide_java_remove_class;
            codeActionsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_java_diagnostic_actions)
                .setItems(new String[]{getString(R.string.ide_java_go_to_problem),getString(title)},(dialog,which)->{
                    if(editor!=target||!receipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
                    if(which==0)navigate.run();else runLanguage(action,null,null,unusedDeclaration);
                }).setNegativeButton(android.R.string.cancel,null).show();return;
        }
        long actionStart=problem.optLong("start",-1);
        org.json.JSONObject unusedThrowsProblem=IdeUnusedThrowsFix.forDiagnostic(problem,receipt.file,receipt.text);
        if(unusedThrowsProblem!=null) {
            codeActionsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_java_diagnostic_actions)
                .setItems(new String[]{getString(R.string.ide_java_go_to_problem),getString(R.string.ide_java_remove_unused_throws)},(dialog,which)->{
                    if(editor!=target||!receipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
                    if(which==0)navigate.run();else runLanguage("remove-unused-throws",null,null,unusedThrowsProblem);
                }).setNegativeButton(android.R.string.cancel,null).show();
            return;
        }
        org.json.JSONObject warningProblem=IdeUncheckedFix.forDiagnostic(problem,receipt.file,receipt.text);
        if(warningProblem!=null) {
            codeActionsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_java_diagnostic_actions)
                .setItems(new String[]{getString(R.string.ide_java_go_to_problem),getString(R.string.ide_java_suppress_unchecked)},(dialog,which)->{
                    if(editor!=target||!receipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
                    if(which==0)navigate.run();else runLanguage("suppress-unchecked",null,null,warningProblem);
                }).setNegativeButton(android.R.string.cancel,null).show();
            return;
        }
        org.json.JSONObject diagnosticProblem=IdeExceptionFix.forDiagnostic(problem,receipt.file,receipt.text);
        if(diagnosticProblem!=null) {
            codeActionsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_java_diagnostic_actions)
                .setItems(new String[]{getString(R.string.ide_java_go_to_problem),getString(R.string.ide_java_add_throws)},(dialog,which)->{
                    if(editor!=target||!receipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
                    if(which==0)navigate.run();else runLanguage("add-throws",null,null,diagnosticProblem);
                }).setNegativeButton(android.R.string.cancel,null).show();
            return;
        }
        boolean missingConstructor="compiler.err.var.not.initialized.in.default.constructor".equals(problem.optString("code"));
        if ((missingConstructor || "compiler.err.does.not.override.abstract".equals(problem.optString("code")))
                && receipt.file.getCanonicalPath().equals(problem.optString("file")) && actionStart>=0 && actionStart<receipt.text.length()) {
            codeActionsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_java_diagnostic_actions)
                .setItems(new String[]{getString(R.string.ide_java_go_to_problem),getString(missingConstructor?R.string.ide_java_generate_constructor:R.string.ide_java_implement_methods)},(dialog,which)->{
                    if(editor!=target||!receipt.matches(editing,session)){Toast.makeText(this,R.string.ide_java_outdated,Toast.LENGTH_LONG).show();return;}
                    if(which==0)navigate.run();else target.whenReady(()->{
                        if(editor==target&&receipt.matches(editing,session)){target.setSelection((int)actionStart);runLanguage(missingConstructor?"constructor-fields":"implement-methods");}
                    });
                }).setNegativeButton(android.R.string.cancel,null).show();
            return;
        }
        IdeImportFix fix = IdeImportFix.forDiagnostic(problem, receipt.file, receipt.text);
        if (fix == null) { navigate.run(); return; }
        codeActionsDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_java_diagnostic_actions)
            .setItems(new String[]{getString(R.string.ide_java_go_to_problem), getString(R.string.ide_java_add_import),
                getString(R.string.ide_java_add_static_import)}, (dialog, which) -> {
                if (editor != target || !receipt.matches(editing, session)) {
                    Toast.makeText(this, R.string.ide_java_outdated, Toast.LENGTH_LONG).show(); return;
                }
                if (which == 0) navigate.run();
                else if (which == 1) runLanguage(fix.operation(), fix);
                else runLanguage(staticFix.operation(), staticFix);
            }).setNegativeButton(android.R.string.cancel, null).show();
    }
    private boolean importFixCurrent(IdeCodeEditor target, IdeCompletionSnapshot receipt, int left, int right) {
        return automaticResumed && !isFinishing() && !isDestroyed() && editor == target && receipt.sources.matches(editing, session)
            && target.getSelectionStart() == left && target.getCursor().getRight() == right;
    }
    private void showImportFixes(IdeImportFix fix, org.json.JSONObject result, IdeCodeEditor target,
                                IdeCompletionSnapshot receipt, int left, int right) throws Exception {
        if (!importFixCurrent(target, receipt, left, right)) {
            Toast.makeText(this, R.string.ide_java_outdated, Toast.LENGTH_LONG).show(); return;
        }
        java.util.List<IdeCompletionSnapshot.Edit> choices = fix.choices(receipt, result);
        if (choices.isEmpty()) { Toast.makeText(this, R.string.ide_java_no_results, Toast.LENGTH_LONG).show(); return; }
        ArrayList<String> labels = new ArrayList<>();
        for (IdeCompletionSnapshot.Edit choice : choices) labels.add(choice.detail);
        codeActionsDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(fix.staticImport ? R.string.ide_java_add_static_import : R.string.ide_java_add_import)
            .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                if (!importFixCurrent(target, receipt, left, right)) {
                    Toast.makeText(this, R.string.ide_java_outdated, Toast.LENGTH_LONG).show(); return;
                }
                target.whenReady(() -> {
                    if (importFixCurrent(target, receipt, left, right)) target.applyImport(choices.get(which));
                });
            }).setNegativeButton(android.R.string.cancel, null).show();
    }
    private void toggleTree() {
        if (activePane != null) showFileTree();
        else {
            session.treeVisible = !session.treeVisible;
            applySidebarVisibility();
        }
    }
    private void renderTabs() {
        if (tabs == null) return;
        refreshWorkspaceActions();
        tabs.removeAllViews();
        List<String> pending = session.reviewPaths();
        if (!pending.isEmpty()) {
            Button review = new Button(this);
            review.setId(R.id.ide_project_replace_review);
            review.setAllCaps(false);
            review.setTextSize(6);
            review.setMinHeight(0); review.setMinimumHeight(0);
            review.setPadding(dp(6), 0, dp(6), 0);
            String label = getString(R.string.ide_project_replace_review, pending.size());
            review.setText(pending.contains(session.active)
                ? getString(R.string.ide_project_replace_reviewing, new File(session.active).getName()) : label);
            review.setContentDescription(label);
            review.setOnClickListener(view -> { if (!busy) showReplacementDrafts(); });
            tabs.addView(review, new LinearLayout.LayoutParams(-2, dp(22)));
        }
        for (Map.Entry<String, IdeEditorSession.Document> entry : session.documents.entrySet()) {
            if (entry.getValue().isReviewOnly()) continue;
            String path = entry.getKey(); TextView tab = text(7);
            tab.setPadding(dp(6), 0, dp(6), 0);
            tab.setGravity(Gravity.CENTER_VERTICAL);
            IdeDependencySource dependency = entry.getValue().dependencySource;
            tab.setText((dependency == null ? new File(path).getName() : getString(R.string.ide_dependency_source_tab, new File(path).getName()))
                + (entry.getValue().dirty() ? " •" : ""));
            tab.setContentDescription(dependency == null ? path : dependency.label()); tab.setSingleLine(); tab.setMaxWidth(dp(220));
            tab.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            if ((path.equals(session.active) && !session.agentTabSelected)) {
                tab.setTypeface(null, Typeface.BOLD); tab.setBackgroundResource(R.color.local_games_selected_surface);
                tab.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.local_games_primary_text));
            }
            tab.setAlpha((path.equals(session.active) && !session.agentTabSelected) ? 1f : 0.65f);
            tab.setOnClickListener(v -> { if (!busy) displayDocument(path); });
            tab.setOnLongClickListener(v -> { if (!busy) { displayDocument(path); fileTabMenu(tabs); } return true; });
            LinearLayout tabItem = new LinearLayout(this); tabItem.setGravity(Gravity.CENTER_VERTICAL);
            tabItem.setBackgroundResource((path.equals(session.active) && !session.agentTabSelected) ? R.color.local_games_selected_surface : R.color.local_games_surface);
            tabItem.addView(tab, new LinearLayout.LayoutParams(-2, dp(22)));
            TextView close = text(9); close.setText("×"); close.setGravity(Gravity.CENTER);
            close.setPadding(0, 0, 0, 0); close.setContentDescription(getString(R.string.ide_close_file, new File(path).getName()));
            close.setOnClickListener(v -> { if (!busy) { displayDocument(path); closeDocument(); } });
            tabItem.addView(close, new LinearLayout.LayoutParams(dp(22), dp(22)));
            tabs.addView(tabItem);
        }
        if(session.agentTabOpen){
            LinearLayout item=new LinearLayout(this);item.setGravity(Gravity.CENTER_VERTICAL);item.setBackgroundResource(session.agentTabSelected?R.color.local_games_selected_surface:R.color.local_games_surface);
            TextView tab=text(7);tab.setId(R.id.ide_agent_editor_tab);tab.setText(R.string.ide_agent);tab.setGravity(Gravity.CENTER_VERTICAL);tab.setPadding(dp(6),0,dp(6),0);tab.setAlpha(session.agentTabSelected?1f:.65f);tab.setOnClickListener(v->{if(!busy)displayAgentTab();});item.addView(tab,new LinearLayout.LayoutParams(-2,dp(22)));
            TextView close=text(9);close.setId(R.id.ide_agent_close_tab);close.setText("×");close.setGravity(Gravity.CENTER);close.setContentDescription(getString(R.string.ide_close_tab));close.setOnClickListener(v->{if(!busy)closeAgentTab();});item.addView(close,new LinearLayout.LayoutParams(dp(22),dp(22)));tabs.addView(item);
        }
    }
    private void showReplacementDrafts() {
        try {
            File project = currentProject();
            if (project == null) return;
            List<String> paths = session.reviewPaths();
            String[] labels = new String[paths.size()];
            for (int i = 0; i < paths.size(); i++) {
                String path = paths.get(i);
                labels[i] = project.toPath().relativize(new File(path).toPath()).toString()
                    + (session.documents.get(path).dirty() ? " •" : "");
            }
            new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_project_replace_review_title)
                .setItems(labels, (dialog, which) -> { if (!busy) displayDocument(paths.get(which)); })
                .setNegativeButton(android.R.string.cancel, null).show();
        } catch (IOException error) { fail(error); }
    }
    private void closeDocument() {
        if(session.agentTabSelected){closeAgentTab();return;}
        if (session.active != null) closeDocuments(Collections.singletonList(session.active));
    }
    private void fileTabMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add(0, 0, 0, R.string.ide_close_tab);
        popup.getMenu().add(0, 1, 1, R.string.ide_close_other_files).setEnabled(session.documents.size() > 1);
        popup.getMenu().add(0, 2, 2, R.string.ide_close_all_files);
        popup.setOnMenuItemClickListener(item -> {
            if (busy) return true;
            if (item.getItemId() == 0) closeDocument();
            else if (item.getItemId() == 1) closeOtherDocuments();
            else closeDocuments(new ArrayList<>(session.documents.keySet()));
            return true;
        });
        popup.show();
    }
    private void closeOtherDocuments() {
        if (session.active == null) return;
        List<String> paths = new ArrayList<>(session.documents.keySet()); paths.remove(session.active);
        closeDocuments(paths);
    }
    private void closeDocuments(Collection<String> requested) {
        if (busy || isFinishing() || isDestroyed()) return;
        captureDocument();
        final List<String> paths = new ArrayList<>();
        List<String> unsaved = new ArrayList<>();
        for (String path : requested) {
            IdeEditorSession.Document document = session.documents.get(path);
            if (document == null) continue;
            paths.add(path); if (document.dirty()) unsaved.add(path);
        }
        if (paths.isEmpty()) return;
        Runnable close = () -> {
            if (busy || isFinishing() || isDestroyed()) return;
            captureDocument(); releaseEditor(); editing = null;
            session.closeDocuments(paths); showWorkspace();
        };
        if (unsaved.isEmpty()) close.run();
        else closeFilesDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_close_unsaved_title)
            .setMessage(getString(R.string.ide_close_unsaved, unsaved.size(), android.text.TextUtils.join("\n", unsaved)))
            .setPositiveButton(R.string.ide_save_and_close, (d, w) -> saveDocuments(paths, () -> closeDocuments(paths)))
            .setNeutralButton(R.string.ide_discard_and_close, (d, w) -> close.run())
            .setNegativeButton(android.R.string.cancel, null).show();
    }
    private Button treeTool(int id, int label, int icon, Runnable action) {
        Button button = IdeWorkspaceToolbar.iconButton(this,label,icon); button.setId(id);
        button.setCompoundDrawablesRelative(IdeWorkspaceToolbar.icon(this,icon,18),null,null,null);
        button.setPadding(dp(6),0,dp(6),0);
        button.setOnClickListener(v -> { if (!busy && session.projectClose == null && inWorkspace) action.run(); });
        (treeTools == null ? treeToolbar : treeTools).addView(button,new LinearLayout.LayoutParams(dp(30),dp(32)));return button;
    }
    private void refreshTreeTools() {
        if (treeRefresh == null || treeLocate == null || treeExpand == null || treeCollapse == null) return;
        boolean available = inWorkspace && toolProject != null && !busy && session.projectClose == null;
        IdeEditorSession.Document active = session.active == null ? null : session.documents.get(session.active);
        boolean local = editing != null && editing.isFile() && toolProject != null
            && editing.getAbsolutePath().startsWith(toolProject.getAbsolutePath() + File.separator)
            && (active == null || active.dependencySource == null);
        treeLocate.setEnabled(available && local);
        treeRefresh.setEnabled(available); treeExpand.setEnabled(available); treeCollapse.setEnabled(available);
        for (Button button : new Button[]{treeRefresh,treeLocate,treeExpand,treeCollapse}) button.setAlpha(button.isEnabled()?1f:.35f);
    }
    private void refreshFileTree() {
        if (!inWorkspace || toolProject == null || busy || session.projectClose != null) return;
        treeExpandAll = false; treeReveal = null;
        renderTree(toolProject, true);
    }
    private void locateTreeFile() {
        if (editing == null || toolProject == null) return;
        try {
            File project = toolProject, target = editing.getAbsoluteFile();
            if (!project.equals(workspace.owner(target)) || !target.isFile()) return;
            treeCollapsed = false; treeExpandAll = false;
            for (File parent=target.getParentFile(); parent!=null; parent=parent.getParentFile()) {
                session.expanded.add(parent.getAbsolutePath());
                if (parent.equals(project)) break;
            }
            treeReveal = target.getAbsolutePath(); renderTree(project);
        } catch (IOException error) { fail(error); }
    }
    private void renderTree(File project) {
        renderTree(project, false);
    }
    private void renderTree(File project, boolean preserveViewport) {
        final int generation = ++treeGeneration, initialLimit = treeLimit;
        final boolean expandAll = treeExpandAll;
        final String reveal = treeReveal;
        final Set<String> expanded = new HashSet<>(session.expanded);
        io.execute(() -> {
            List<File> files = new ArrayList<>(); List<Integer> depths = new ArrayList<>();
            int limit = initialLimit;
            try {
                while (true) {
                    files.clear(); depths.clear();
                    collectTree(project, project.getCanonicalFile(), limit, 0, expanded, files, depths, new HashSet<>(), expandAll);
                    boolean found = reveal == null || files.stream().anyMatch(file -> file.getAbsolutePath().equals(reveal));
                    if (found || files.size() < limit || limit >= Math.max(initialLimit,5000)) break;
                    limit = Math.min(limit + 500, Math.max(initialLimit,5000));
                }
            } catch (IOException e) { handler.post(() -> { if (!isDestroyed()) fail(e); }); }
            final int loadedLimit = limit;
            handler.post(() -> {
                if (isDestroyed() || !inWorkspace || generation != treeGeneration || !project.equals(toolProject)) return;
                if (expandAll) session.expanded.addAll(expanded);
                treeLimit = Math.max(treeLimit, loadedLimit);
                final int oldScroll = treeScroll.getScrollY(), interaction = treeScrollInteraction;
                final List<String> anchors = new ArrayList<>();
                final List<Integer> offsets = new ArrayList<>();
                if (preserveViewport) {
                    int first = 0;
                    while (first < treeRows.getChildCount() && treeRows.getChildAt(first).getBottom() <= oldScroll) first++;
                    for (int index : new int[]{first,first+1,first-1,first+2,first-2}) {
                        if (index < 0 || index >= treeRows.getChildCount()) continue;
                        View row = treeRows.getChildAt(index);
                        if (row.getTag() instanceof String) { anchors.add((String)row.getTag()); offsets.add(row.getTop()-oldScroll); }
                    }
                }
                treeRows.removeAllViews();
                for (int i = 0; i < files.size(); i++) {
                    File file = files.get(i); boolean folder = file.isDirectory();
                    TextView row = text(12); row.setSingleLine(); row.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                    row.setPadding(dp(10 + depths.get(i) * 12), dp(10), dp(6), dp(10));
                    row.setText((folder ? (expanded.contains(file.getAbsolutePath()) ? "▾ " : "▸ ") : "  ") + file.getName());
                    row.setContentDescription(file.getName()); row.setTag(file.getAbsolutePath());
                    if (file.getAbsolutePath().equals(session.active)) row.setBackgroundResource(R.color.local_games_selected_surface);
                    row.setOnClickListener(v -> {
                        if (busy) return;
                        if (folder) {
                            treeExpandAll = false; treeReveal = null; directory = file;
                            if (!session.expanded.remove(file.getAbsolutePath())) session.expanded.add(file.getAbsolutePath());
                            if (file.equals(project)) treeCollapsed = !session.expanded.contains(file.getAbsolutePath());
                            renderTree(project);
                        }
                        else {
                            if (portraitWorkspaceSurface == null && getResources().getConfiguration().screenWidthDp < 600) {
                                session.treeVisible = false;
                            }
                            openFile(file, null, null);
                        }
                    });
                    row.setOnLongClickListener(v -> { if (!busy) showFileActions(project, file, v); return true; });
                    treeRows.addView(row);
                }
                if (files.size() >= loadedLimit) {
                    TextView more = text(12); more.setText(R.string.ide_more_files);
                    more.setOnClickListener(v -> { treeLimit += 500; renderTree(project); }); treeRows.addView(more);
                }
                if (reveal != null && reveal.equals(treeReveal)) {
                    treeReveal = null;
                    View target = treeRows.findViewWithTag(reveal);
                    if (target == null) Toast.makeText(this, R.string.ide_tree_reveal_limited, Toast.LENGTH_SHORT).show();
                    else treeRows.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override public void onGlobalLayout() {
                            treeRows.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                            if (generation == treeGeneration && project.equals(toolProject))
                                treeScroll.scrollTo(0,Math.max(0,target.getTop()-dp(32)));
                        }
                    });
                }
                if (preserveViewport) treeRows.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
                    @Override public void onGlobalLayout() {
                        treeRows.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                        if (isDestroyed() || !inWorkspace || generation != treeGeneration || !project.equals(toolProject)
                                || interaction != treeScrollInteraction) return;
                        int target = oldScroll;
                        for (int i=0;i<anchors.size();i++) {
                            View anchor = treeRows.findViewWithTag(anchors.get(i));
                            if (anchor != null) { target=anchor.getTop()-offsets.get(i); break; }
                        }
                        treeScroll.scrollTo(0,Math.max(0,target));
                    }
                });
                refreshTreeTools();
            });
        });
    }
    private void collectTree(File file, File boundary, int limit, int depth, Set<String> expanded, List<File> files, List<Integer> depths, Set<String> visited, boolean expandAll) throws IOException {
        if (depth > 30 || files.size() >= limit || Thread.currentThread().isInterrupted()) return;
        File checked = workspace.checked(file);
        if (!checked.equals(boundary) && !checked.getPath().startsWith(boundary.getPath() + File.separator)) return;
        files.add(file); depths.add(depth);
        if (expandAll && file.isDirectory()) expanded.add(file.getAbsolutePath());
        if (!file.isDirectory() || !expanded.contains(file.getAbsolutePath()) || !visited.add(checked.getCanonicalPath())) return;
        File[] children = checked.listFiles(); if (children == null) return;
        Arrays.sort(children, (a, b) -> a.isDirectory() != b.isDirectory() ? (a.isDirectory() ? -1 : 1) : a.getName().compareToIgnoreCase(b.getName()));
        for (File child : children) { try { workspace.checked(child); } catch (IOException ignored) { continue; } collectTree(child, boundary, limit, depth + 1, expanded, files, depths, visited, expandAll); }
    }
    private void showFileActions(File project, File file, View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        if (Build.VERSION.SDK_INT >= 26 && IdePractice.isAlgorithm(project)
                && IdePractice.isProblem(project, file))
            menu.getMenu().add(0, 6, 0, R.string.ide_practice_start);
        if (file.isDirectory()) menu.getMenu().add(0, 5, 0, R.string.ide_new_entry);
        menu.getMenu().add(0, 0, 1, R.string.ide_file_rename).setEnabled(Build.VERSION.SDK_INT >= 26);
        menu.getMenu().add(0, 1, 2, R.string.ide_file_delete).setEnabled(Build.VERSION.SDK_INT >= 26 && !file.equals(project));
        menu.getMenu().add(0, 2, 3, R.string.ide_file_copy_path);
        menu.getMenu().add(0, 3, 4, R.string.ide_file_copy_relative_path);
        menu.getMenu().add(0, 4, 5, R.string.ide_file_open_with).setEnabled(file.isFile());
        menu.setOnMenuItemClickListener(item -> {
            try {
                if (item.getItemId() == 6 && Build.VERSION.SDK_INT >= 26) {
                    background(() -> IdePractice.start(workspace, project, file, path -> getAssets().open(path)), source -> {
                        for (File folder = source.getParentFile(); folder != null && !folder.equals(project); folder = folder.getParentFile())
                            session.expanded.add(folder.getAbsolutePath());
                        renderTree(project);
                        openFile(source, null, null);
                    });
                }
                else if (item.getItemId() == 5) showFileCreation(project, file);
                else if(item.getItemId()==4)openWith(project,file);
                else if (item.getItemId() >= 2) {
                    workspace.checked(file);
                    String path = file.getAbsolutePath(), root = project.getAbsolutePath();
                    if (!path.equals(root) && !path.startsWith(root + File.separator)) throw new IOException("Path leaves project");
                    if (item.getItemId() == 3) path = path.equals(root) ? "." : path.substring(root.length() + 1);
                    ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText(file.getName(), path));
                    Toast.makeText(this, R.string.ide_file_path_copied, Toast.LENGTH_SHORT).show();
                } else if (Build.VERSION.SDK_INT >= 26) {
                    captureDocument();
                    IdeFileActions.Plan plan = file.equals(project)?IdeFileActions.inspectProject(workspace,project):IdeFileActions.inspect(workspace, project, file);
                    if (item.getItemId() == 0) {
                        EditText name = input(getString(R.string.ide_name), file.getName());
                        androidx.appcompat.app.AlertDialog rename = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                            .setTitle(R.string.ide_file_rename).setMessage(file.getPath()).setView(name)
                            .setPositiveButton(android.R.string.ok, (d, w) -> startFileMutation(plan, name.getText().toString().trim()))
                            .setNegativeButton(android.R.string.cancel, null).show();
                        if (plan.projectRoot) IdeHelp.title(rename, R.string.ide_project_rename_summary);
                    } else {
                        new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                            .setTitle(R.string.ide_file_delete)
                            .setMessage(getString(R.string.ide_file_delete_confirm, file.getPath(), session.dirtyWithin(plan)))
                            .setPositiveButton(android.R.string.ok, (d, w) -> startFileMutation(plan, null))
                            .setNegativeButton(android.R.string.cancel, null).show();
                    }
                }
            } catch (Exception e) { fail(e); }
            return true;
        });
        menu.show();
    }
    private void openWith(File project,File file)throws IOException {
        captureDocument();
        File selected=IdeOpenWith.checked(workspace,project,file);
        IdeEditorSession.Document document=session.documents.get(selected.getPath());
        if(document!=null&&document.dirty()) {
            codeActionsDialog=new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_open_with_saved_title).setMessage(R.string.ide_open_with_unsaved)
                .setPositiveButton(R.string.ide_open_with_disk,(dialog,which)->launchOpenWith(project,selected))
                .setNegativeButton(android.R.string.cancel,null).show();
        } else launchOpenWith(project,selected);
    }
    private void launchOpenWith(File project,File file) {
        if(busy||isFinishing()||isDestroyed())return;
        try {startActivity(IdeOpenWith.chooser(this,workspace,project,file,getString(R.string.ide_file_open_with)));}
        catch(ActivityNotFoundException error){Toast.makeText(this,R.string.ide_open_with_no_app,Toast.LENGTH_LONG).show();}
        catch(Exception error){fail(error);}
    }
    private void startFileMutation(IdeFileActions.Plan plan, String name) {
        if (busy) return;
        try {
            captureDocument();
            if (name != null) session.requireRenameAvailable(plan, name);
            if (projectPanes.containsKey(ProjectPane.SEARCH)) closeTool(ProjectPane.SEARCH);
            final IdeFileMutation operation = new IdeFileMutation(plan, directory, name);
            final IdeWorkspace files = workspace;
            final Context application = getApplicationContext();
            session.fileMutation = operation; busy = true;
            releaseEditor(); editing = null; editorHost.removeAllViews();
            TextView progress = text(14); progress.setText(R.string.ide_file_working); editorHost.addView(progress);
            // The retained receipt is consumed by the resumed Activity's poll, including after rotation.
            new Thread(() -> operation.execute(files, () -> {
                if (IdeJobStore.active(new IdeJobStore(application).read()))
                    throw new IOException("Wait for the active task or cancel it first.");
            },application.getFilesDir()), "ide-file-operation").start();
        } catch (Exception e) { fail(e); }
    }
    private void finishFileMutation() {
        IdeFileMutation operation = session.fileMutation;
        if (operation == null || !operation.done) return;
        captureDocument(); releaseEditor(); editing = null;
        session.fileMutation = null; busy = false;
        if (operation.result != null) {
            session.applyFileMutation(operation.result);
            if(operation.result.plan.projectRoot&&!operation.result.target.equals(operation.result.plan.source)) {
                SharedPreferences recent=getSharedPreferences("termux_ide_recent_projects",MODE_PRIVATE);
                Object stamp=recent.getAll().get(operation.result.plan.source.getPath());
                recent.edit().remove(operation.result.plan.source.getPath()).putLong(operation.result.target.getPath(),stamp instanceof Long?(Long)stamp:System.currentTimeMillis()).apply();
                Toast.makeText(this,R.string.ide_project_rename_resync,Toast.LENGTH_LONG).show();
            }
            String next = operation.result.map(operation.directory.getPath());
            directory = next == null ? operation.plan.source.getParentFile() : new File(next);
        } else directory = operation.directory;
        showWorkspace();
        if (operation.failure != null) fail(operation.failure);
        if (operation.result != null && operation.result.cleanupFailure != null) {
            final File remaining = operation.result.cleanup;
            new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setMessage(getString(R.string.ide_file_cleanup_pending, remaining.getPath()))
                .setPositiveButton(R.string.ide_file_retry_cleanup, (d, w) -> background(() -> {
                    IdeFileActions.cleanup(workspace, remaining); return true;
                }, ignored -> Toast.makeText(this, R.string.ide_file_deleted, Toast.LENGTH_SHORT).show()))
                .setNegativeButton(android.R.string.cancel, null).show();
        }
    }
    private void showBottomPane(@Nullable BottomPane pane) {
        if (!inWorkspace) return;
        if (Build.VERSION.SDK_INT >= 26 && linuxRunPanel != null && pane != BottomPane.BUILD && pane != BottomPane.PROGRAM)
            linuxRunPanel.abandonPresentation();
        if (pane == null && activeBottomPane != BottomPane.PROGRAM) logDock.restoreHeight();
        else if (pane != null) {
            lastBottomPane = pane;
            closeProjectOverlay();
        }
        activeBottomPane = pane;
        applyBottomPane();
        refreshWorkspaceActions();
    }

    private void applyBottomPane() {
        boolean visible = inWorkspace && !editorFullscreen && activeBottomPane != null;
        boolean build = visible && activeBottomPane == BottomPane.BUILD;
        boolean runtime = visible && activeBottomPane == BottomPane.RUN;
        boolean terminal = visible && activeBottomPane == BottomPane.TERMINAL;
        boolean program = visible && activeBottomPane == BottomPane.PROGRAM;
        boolean debug = visible && activeBottomPane == BottomPane.DEBUG;
        if (debug && debugPanel == null) showDebugPanel();
        if (debugPanel != null) {
            debugPanel.setVisibility(debug ? View.VISIBLE : View.GONE);
            if (debug) debugPanel.refresh();
        }
        if (runtime && runLogWindow == null) {
            runLogWindow = new IdeRunLogPanel(this, session.runLogState,
                () -> launchInstalledApp(true), this::exportRuntimeLog, () -> showBottomPane(null));
            logDock.content.addView(runLogWindow.view(), new FrameLayout.LayoutParams(-1, -1));
        }
        if (runLogWindow != null) {
            runLogWindow.view().setVisibility(runtime ? View.VISIBLE : View.GONE);
            runLogWindow.setVisible(runtime && automaticResumed);
        }
        if (terminal && projectTerminal == null) {
            projectTerminal = new IdeTerminalPanel(this, toolProject, session.terminals);
            logDock.setTerminalTabs(projectTerminal.header);
            logDock.content.addView(projectTerminal, new FrameLayout.LayoutParams(-1, -1));
        }
        if (projectTerminal != null) projectTerminal.show(terminal);
        if (program && linuxRunPanel == null && programEmpty == null) {
            programEmpty = text(14); programEmpty.setText(R.string.ide_program_empty);
            programEmpty.setGravity(Gravity.CENTER);
            logDock.content.addView(programEmpty, new FrameLayout.LayoutParams(-1, -1));
        }
        if (programEmpty != null) programEmpty.setVisibility(program && linuxRunPanel == null ? View.VISIBLE : View.GONE);
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null)linuxRunPanel.show(program&&automaticResumed);
        logDock.picker(debug?R.string.ide_debug:program?R.string.ide_linux_program:terminal?R.string.ide_terminal:runtime?R.string.ide_run_logs:R.string.ide_build_log,this::chooseDockPane);
        logDock.show(visible, runtime, build || runtime, terminal, program);
        updatePanelToggles();
        logPanel.setVisibility(build ? View.VISIBLE : View.GONE);
        logView = build ? (TextView) logScroll.getChildAt(0) : null;
        logDock.clear.setEnabled(runtime || buildLogEnd != null);
        applyLogFilters();
        if (build) refreshTask();
    }

    private void toggleLogFilters() {
        logFiltersExpanded = !logFiltersExpanded;
        if (!logFiltersExpanded) {
            View filter = activeBottomPane == BottomPane.RUN ? runLogWindow.filterInput() : buildLogFilter;
            if (filter.hasFocus()) {
                ((android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(filter.getWindowToken(), 0);
                filter.clearFocus();
            }
        }
        applyLogFilters();
    }

    private void applyLogFilters() {
        buildLogFilter.setVisibility(logFiltersExpanded && activeBottomPane == BottomPane.BUILD ? View.VISIBLE : View.GONE);
        if (runLogWindow != null) runLogWindow.showFilters(logFiltersExpanded && activeBottomPane == BottomPane.RUN);
        logDock.filter.setSelected(logFiltersExpanded);
    }

    private void clearLogOutput() {
        if (activeBottomPane == BottomPane.RUN) runLogWindow.clear();
        else if (buildLogEnd != null) {
            session.clearedBuildLog = buildLogEnd;
            buildLogOutput = "";
            renderBuildLog();
            refreshTask();
        }
    }

    private void renderBuildLog() {
        if (logView == null || logView.getParent() != logScroll) return;
        String query = buildLogQuery.trim().toLowerCase(Locale.ROOT);
        String display = buildLogOutput;
        if (!query.isEmpty()) {
            StringBuilder matches = new StringBuilder();
            for (String line : display.split("\n", -1)) {
                if (line.toLowerCase(Locale.ROOT).contains(query)) matches.append(line).append('\n');
            }
            display = matches.toString();
        }
        TextView target = logView;
        if (display.contentEquals(target.getText())) return;
        target.setText(display);
        androidx.core.view.OneShotPreDrawListener.add(logScroll, () -> {
            if (logView == target && logScroll.isShown()) logScroll.scrollTo(0, target.getBottom());
        });
    }

    private void save(@Nullable Runnable after) {
        saveDocuments(new ArrayList<>(session.documents.keySet()), after);
    }
    private void saveDocuments(Collection<String> paths, @Nullable Runnable after) {
        if (busy || isFinishing() || isDestroyed()) return;
        captureDocument();
        try {
            File project = currentProject();
            if (project == null) return;
            IdeDocumentSave operation = new IdeDocumentSave(project, session, paths);
            if (operation.isEmpty()) { if (after != null) after.run(); return; }
            afterSave = after;
            cancelAutomaticCompletion();
            cancelAutomaticSignature();
            session.pendingSave = operation;
            busy = true;
            if (editor != null) editor.setEditable(false);
            IdeWorkspace files = workspace;
            new Thread(() -> operation.execute(files), "ide-document-save").start();
        } catch (IOException error) { fail(error); }
    }
    private void finishDocumentSave() {
        IdeDocumentSave operation = session.pendingSave;
        if (operation == null || !operation.done) return;
        operation.applyTo(session);
        session.pendingSave = null;
        busy = false;
        if (session.saveThenExport != null) {
            String requested = session.saveThenExport; session.saveThenExport = null;
            if (operation.failure == null) session.requestedProjectExport = requested;
        }
        if (editing != null && editor != null) {
            IdeEditorSession.Document document = session.documents.get(editing.getAbsolutePath());
            savedText = document.saved;
            editor.setEditable(document.dependencySource == null && !agentRunning());
        }
        renderTabs();
        Runnable after = afterSave;
        afterSave = null;
        if (session.projectClose != null && session.projectClose.state == IdeProjectClose.State.SAVING) {
            if (operation.failure == null) startWorkspaceClose();
            else {
                session.projectClose = null; dismissProjectClose();
                if (operation.failure instanceof IdeProjectReplacement.ChangedException)
                    Toast.makeText(this, R.string.ide_project_replace_save_changed, Toast.LENGTH_LONG).show();
                else fail(operation.failure);
            }
            return;
        }
        if (operation.failure instanceof IdeProjectReplacement.ChangedException)
            Toast.makeText(this, R.string.ide_project_replace_save_changed, Toast.LENGTH_LONG).show();
        else if (operation.failure != null) fail(operation.failure);
        else {
            Toast.makeText(this, R.string.ide_saved, Toast.LENGTH_SHORT).show();
            if (after != null) after.run();
        }
    }
    private void build() {
        final File project;
        try { project = currentProject(); if (project == null) return; }
        catch (IOException error) { fail(error); return; }
        if (IdeLinuxProject.isNative(project)) { showLinuxBuild(project); return; }
        TextView loading = text(13);
        loading.setText(R.string.ide_loading_gradle_targets);
        showTool(ProjectPane.BUILD, loading);
        background(() -> {
            try {
                return android.util.Pair.<IdeGradleBuildPlan, Exception>create(new IdeGradleBuildPlan(
                    new IdeProjectModelStore(getFilesDir()).readForLanguage(project, new IdeToolchain(this).identity())), null);
            } catch (Exception error) { return android.util.Pair.<IdeGradleBuildPlan, Exception>create(null, error); }
        }, result -> {
            if (result.second != null) { loading.setText(failureMessage(result.second)); return; }
            IdeGradleBuildPlan targets = result.first;
            showTool(ProjectPane.BUILD, new IdeBuildActionsPanel(this, targets, plan -> {
                if (busy) return;
                save(() -> {
                    if (canStartTask()) {
                        try {
                            IdeBuildService.startBuildAction(this, project.getName(), plan.action.name(), plan.module, targets.syncedAt);
                            showTask();
                        } catch (Exception error) { fail(error); }
                    }
                });
            }));
        });
    }
    private void showLinuxBuild(File project) {
        showLinuxBuild(project, false);
    }
    private void showLinuxBuild(File project, boolean debug) {
        long sequence = ++linuxBuildLoadSequence;
        TextView loading=text(13);loading.setText(R.string.ide_linux_loading);showTool(ProjectPane.BUILD,loading);
        background(()-> {
            IdeLinuxProject linux=new IdeLinuxProject(project, debug);
            try {
                return android.util.Pair.create(linux, android.util.Pair.<List<IdeLinuxProject.Target>,IdeLinuxProject.TargetException>create(linux.targets(), null));
            } catch (IdeLinuxProject.TargetException failure) {
                return android.util.Pair.create(linux, android.util.Pair.create(Collections.<IdeLinuxProject.Target>emptyList(), failure));
            }
        },result->{
            if (sequence != linuxBuildLoadSequence || !project.equals(toolProject) || activePane!=ProjectPane.BUILD) return;
            showTool(ProjectPane.BUILD,new IdeLinuxBuildPanel(this,result.first,result.second.first,result.second.second,this::runLinux));
        });
    }
    private void runLinux(String action,String target) {
        if(Build.VERSION.SDK_INT<26){fail(new IOException(getString(R.string.ide_android_version)));return;}
        try {
            File project=currentProject();if(project==null||!IdeLinuxProject.isNative(project))return;
            if (IdeLinuxProject.isWindows(project) && "run".equals(action))
                throw new IOException(getString(R.string.ide_windows_use_wine));
            Properties state=new IdeJobStore(this).read();
            if("stop".equals(action)) {
                if("linux".equals(state.getProperty("operation")) && project.getName().equals(state.getProperty("project"))
                        && IdeJobStore.active(state)) {
                    String request=state.getProperty("linuxRequest");
                    if(request!=null)IdeBuildService.stopLinux(this,request);
                    else IdeBuildService.start(this,"cancel",null);
                }
                return;
            }
            if(("run".equals(action)||"debug".equals(action))&&linuxRunPanel!=null&&linuxRunPanel.isRunning()
                    && IdeJobStore.active(state)) {
                editorFullscreen=false;applyFullscreen();showBottomPane(BottomPane.PROGRAM);return;
            }
            if(("run".equals(action)||"debug".equals(action))&&IdeJobStore.active(state)) {
                showLinuxRun(IdeLinuxRunPanel.prepare(this,project.getName(),target,"debug".equals(action)));return;
            }
            final String selected=target!=null?target:getSharedPreferences("termux_ide",0).getString("linux-target:"+project.getCanonicalPath(),null);
            Runnable launch=()-> {
                if(!canStartTask())return;
                try {
                    ++linuxBuildLoadSequence;
                    if ("run".equals(action) && IdePractice.isAlgorithm(project))
                        IdePractice.selectSource(project, editing);
                    if("debug".equals(action)||"run".equals(action))showLinuxRun(IdeLinuxRunPanel.prepare(this,project.getName(),selected,"debug".equals(action)));
                    else {IdeBuildService.startLinux(this,project.getName(),action,selected,null);showTask();}
                }catch(Exception error){fail(error);}
            };
            if ("debug".equals(action)) prepareDebug(launch);
            else if ("prepare-native".equals(action) || "check-native".equals(action)) launch.run();
            else save(launch);
        }catch(Exception error){fail(error);}
    }
    @androidx.annotation.RequiresApi(26)
    private void mountLinuxRun(Bundle launch) throws Exception {
        File project=currentProject();
        if(project==null||!project.getName().equals(launch.getString("project")))throw new IOException("Run belongs to another project");
        if(linuxRunPanel!=null&&linuxRunPanel.request().equals(launch.getString("request")))return;
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null){linuxRunPanel.close();logDock.content.removeView(linuxRunPanel);}
        final String request = launch.getString("request");
        linuxRunPanel=new IdeLinuxRunPanel(this,launch,()->showBottomPane(null),()->showBottomPane(BottomPane.BUILD), destination -> {
            if (!automaticResumed || busy || session.projectClose != null || !inWorkspace || !project.equals(toolProject)
                    || linuxRunPanel == null || !request.equals(linuxRunPanel.request())) return false;
            editorFullscreen=false;applyFullscreen();
            showBottomPane(destination == IdeRunPresentation.Destination.PROGRAM ? BottomPane.PROGRAM : BottomPane.BUILD);
            if (destination == IdeRunPresentation.Destination.TARGETS) {
                activePane = ProjectPane.BUILD; session.treeVisible = true; sidebarHidden = false;
                applySidebarVisibility();
                showLinuxBuild(project, linuxRunPanel.isDebugging());
            }
            if (destination == IdeRunPresentation.Destination.PROGRAM && !linuxRunPanel.isConsole()) logDock.programMaximized(true);
            return true;
        });
        logDock.content.addView(linuxRunPanel,new FrameLayout.LayoutParams(-1,-1));
        if (programEmpty != null) programEmpty.setVisibility(View.GONE);
    }
    @androidx.annotation.RequiresApi(26)
    private void showLinuxRun(Bundle launch) throws Exception {
        if (linuxRunPanel == null || !linuxRunPanel.request().equals(launch.getString("request"))) logDock.programMaximized(false);
        mountLinuxRun(launch);editorFullscreen=false;applyFullscreen();showBottomPane(BottomPane.BUILD);
        refreshWorkspaceActions();
    }
    private void chooseDockPane() {
        PopupMenu menu=new PopupMenu(this,logDock);
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null)menu.getMenu().add(R.string.ide_linux_program).setOnMenuItemClickListener(item->{showBottomPane(BottomPane.PROGRAM);return true;});
        if (Build.VERSION.SDK_INT >= 26 && projectCapabilities.usesNativeTasks()) menu.getMenu().add(R.string.ide_debug).setOnMenuItemClickListener(item->{showBottomPane(BottomPane.DEBUG);return true;});
        menu.getMenu().add(R.string.ide_build_log).setOnMenuItemClickListener(item->{showBottomPane(BottomPane.BUILD);return true;});
        menu.getMenu().add(R.string.ide_terminal).setOnMenuItemClickListener(item->{showBottomPane(BottomPane.TERMINAL);return true;});
        menu.getMenu().add(R.string.ide_run_logs).setOnMenuItemClickListener(item->{showBottomPane(BottomPane.RUN);return true;});
        menu.show();
    }
    private void prepareDebug(Runnable launch) {
        if(Build.VERSION.SDK_INT<26)return;
        if(debugEditor!=null)debugEditor.flushNow();
        save(()->background(()->{IdeDebugEditorBinding.awaitPending();return true;},ready->launch.run()));
    }
    private void stopDebugOrRun() {
        if(Build.VERSION.SDK_INT<26)return;
        IdeDebugSession debug=IdeDebugSession.current();
        if(debug!=null&&debug.isActive())try{File p=currentProject();if(p!=null&&debug.belongsTo(p))IdeBuildService.start(this,"cancel",null);}catch(IOException e){fail(e);}
        else runLinux("stop",null);
    }
    private void showDebugPanel() {
        if(Build.VERSION.SDK_INT<26||!projectCapabilities.usesNativeTasks())return;
        try {
            File project=currentProject();if(project==null)return;
            if(debugPanel==null)debugPanel=new IdeDebugPanel(this,project,this::stopDebugOrRun,this::navigateDebugSource,point->new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(point.path+":"+point.line).setItems(new String[]{point.enabled?"Disable breakpoint":"Enable breakpoint","Remove breakpoint","Show source"},(d,which)->{
                    if(which==2){openFile(new File(project,point.path),null,null);return;}
                    background(()->{IdeBreakpointStore store=new IdeBreakpointStore(this,project);if(which==0)store.enabled(point,!point.enabled);else store.remove(point);return store.read();},points->{
                        debugPanel.breakpoints(points);IdeDebugSession session=IdeDebugSession.current();if(session!=null&&session.belongsTo(project))session.refreshBreakpoints();if(debugEditor!=null)debugEditor.changed();
                    });
                }).show());
            if (debugPanel.getParent() == null) logDock.content.addView(debugPanel, new FrameLayout.LayoutParams(-1,-1));
            io.execute(()->{try{List<IdeBreakpointStore.Point> points=new IdeBreakpointStore(this,project).read();handler.post(()->{if(debugPanel!=null&&project.equals(toolProject))debugPanel.breakpoints(points);});}catch(Exception e){handler.post(()->fail(e));}});
        }catch(IOException e){fail(e);}
    }
    private void refreshDebug() {
        if(Build.VERSION.SDK_INT<26||!inWorkspace)return;
        if(debugPanel!=null&&activeBottomPane==BottomPane.DEBUG) {
            debugPanel.refresh();long revision=IdeBreakpointStore.revision();
            if(revision!=debugBreakpointRevision)try{File project=currentProject();if(project!=null){debugBreakpointRevision=revision;IdeDebugPanel panel=debugPanel;
                io.execute(()->{try{List<IdeBreakpointStore.Point> points=new IdeBreakpointStore(getApplicationContext(),project).read();handler.post(()->{if(debugPanel==panel)panel.breakpoints(points);});}catch(IOException ignored){}});
            }}catch(IOException ignored){}
        }
        if(debugEditor!=null)debugEditor.refresh();
        IdeDebugSession session=IdeDebugSession.current();if(session==null||!session.isActive())return;
        if (toolProject == null || !session.belongsTo(toolProject) || this.session.projectClose != null) return;
        IdeDebugSession.Snapshot state=session.snapshot();
        String pause = state.request + ":" + state.pause;
        if (state.paused && !pause.equals(shownDebugPause)) {
            shownDebugPause = pause; editorFullscreen = false; applyFullscreen(); showBottomPane(BottomPane.DEBUG);
        }
        String location=state.request+":"+state.pause+":"+state.thread+":"+state.frame+":"+state.source+":"+state.line;
        if(state.paused&&!location.equals(lastDebugLocation)){lastDebugLocation=location;navigateDebugSource(state.source,state.line);}
    }
    private void navigateDebugSource(String key,Integer line) {
        if(Build.VERSION.SDK_INT<26)return;
        if(line==null||line<1)return;
        IdeDebugSession debug=IdeDebugSession.current();if(debug==null)return;
        IdeDebugSession.Snapshot expected=debug.snapshot();if(!expected.paused)return;
        io.execute(()->{try{File file=debug.sources.resolve(key);if(file==null)return;handler.post(()->{
            if(!inWorkspace||IdeDebugSession.current()!=debug)return;
            IdeDebugSession.Snapshot now=debug.snapshot();if(!now.paused||now.pause!=expected.pause||!now.thread.equals(expected.thread)||!now.frame.equals(expected.frame))return;
            try{if(!debug.belongsTo(currentProject()))return;IdeEditorSession.Document draft=session.documents.get(file.getAbsolutePath());
                if(draft!=null&&!debug.sources.matchesHash(new IdeBreakpointStore(this,debug.project).relative(file),IdeBreakpointStore.hash(draft.text)))return;
                openFile(file,null,null,null,(origin,target)->{int offset=0,at=1;while(at<line&&offset<target.text.length()){if(target.text.charAt(offset++)=='\n')at++;}target.cursor=target.selectionEnd=offset;target.revealCursor=true;return true;});
            }catch(IOException e){fail(e);}
        });}catch(IOException ignored){}});
    }
    private void chooseGradleTarget(boolean variants) {
        final File project;
        try { project = currentProject(); if (project == null) return; }
        catch (IOException e) { fail(e); return; }
        ProjectPane pane = variants ? ProjectPane.VARIANTS : ProjectPane.TASKS;
        TextView loading = text(13);
        loading.setText(R.string.ide_loading_gradle_targets);
        showTool(pane, loading);
        background(() -> {
            try {
                IdeGradleTargets targets = new IdeGradleTargets(new IdeProjectModelStore(getFilesDir())
                    .readForLanguage(project, new IdeToolchain(this).identity()));
                return android.util.Pair.<IdeGradleTargets, Exception>create(targets, null);
            } catch (Exception error) {
                return android.util.Pair.<IdeGradleTargets, Exception>create(null, error);
            }
        }, result -> {
            if (result.second != null) {
                loading.setText(failureMessage(result.second));
                return;
            }
            IdeGradleTargets targets = result.first;
            List<Object> choices = new ArrayList<>();
            if (variants) choices.addAll(targets.variants);
            else choices.addAll(targets.tasks);
            if (choices.isEmpty()) {
                loading.setText(R.string.ide_gradle_no_targets);
                return;
            }
            LinearLayout layout = new LinearLayout(this);
            layout.setOrientation(LinearLayout.VERTICAL);
            ListView list = new ListView(this);
            list.setId(R.id.ide_gradle_target_list);
            list.setItemsCanFocus(true);
            list.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            int actionLabel = variants ? R.string.ide_sync_project : R.string.ide_gradle_run;
            int actionIcon = variants ? R.drawable.local_games_ic_refresh : R.drawable.local_games_ic_play;
            ArrayAdapter<Object> adapter = new ArrayAdapter<Object>(this, android.R.layout.simple_list_item_1, choices) {
                @Override public View getView(int position, View recycled, ViewGroup parent) {
                    LinearLayout row = (LinearLayout) recycled;
                    if (row == null) {
                        row = new LinearLayout(IdeActivity.this);
                        row.setGravity(Gravity.CENTER_VERTICAL);
                        TextView label = text(13);
                        label.setPadding(dp(12), dp(8), 0, dp(8));
                        label.setMaxLines(2);
                        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
                        Button execute = IdeWorkspaceToolbar.iconButton(IdeActivity.this, actionLabel, actionIcon);
                        execute.setId(R.id.ide_gradle_execute);
                        row.addView(execute, new LinearLayout.LayoutParams(dp(48), dp(48)));
                    }
                    Object choice = getItem(position);
                    String name = choice.toString();
                    TextView label = (TextView) row.getChildAt(0);
                    label.setText(name);
                    String description = choice instanceof IdeGradleTargets.Task ? ((IdeGradleTargets.Task) choice).description : "";
                    androidx.appcompat.widget.TooltipCompat.setTooltipText(label,
                        description.isEmpty() ? name : name + "\n" + description);
                    Button execute = (Button) row.getChildAt(1);
                    execute.setContentDescription(getString(actionLabel) + " · " + name);
                    execute.setOnClickListener(button -> runGradleTarget(pane, project, targets, choice));
                    return row;
                }
            };
            list.setAdapter(adapter);
            if (choices.size() > 1) {
                EditText filter = input(getString(R.string.ide_gradle_filter_targets), "");
                filter.setId(R.id.ide_gradle_target_filter);
                filter.addTextChangedListener(new android.text.TextWatcher() {
                    @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                    @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                        adapter.getFilter().filter(s);
                    }
                    @Override public void afterTextChanged(android.text.Editable s) { }
                });
                layout.addView(filter);
            }
            layout.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
            showTool(pane, layout);
        });
    }
    private void runGradleTarget(ProjectPane pane, File project, IdeGradleTargets targets, Object choice) {
        if (busy) return;
        if (pane == ProjectPane.TASKS) {
            String task = ((IdeGradleTargets.Task) choice).path;
            save(() -> startTask("gradle", project.getName(), task, null, targets.syncedAt));
            return;
        }
        IdeGradleTargets.Variant variant = (IdeGradleTargets.Variant) choice;
        try {
            String selections = targets.selections().put(variant.module, variant.name).toString();
            save(() -> startTask("sync", project.getName(), null, selections, targets.syncedAt));
        } catch (org.json.JSONException error) { fail(error); }
    }
    private void startTask(String operation, String project) {
        startTask(operation, project, null, null, 0);
    }
    private void startTask(String operation, String project, String task, String variants, long syncedAt) {
        if (!canStartTask()) return;
        try { IdeBuildService.start(this, operation, project, task, variants, syncedAt); showTask(); }
        catch (Exception error) { fail(error); }
    }
    private boolean canStartTask() {
        cancelAutomaticCompletion();
        cancelAutomaticSignature();
        try {
            if (Build.VERSION.SDK_INT < 26) throw new IOException(getString(R.string.ide_android_version));
            if (!LocalGames.requireHost(this).isRuntimeAvailable()) throw new IOException(getString(R.string.ide_runtime_missing));
            if (IdeJobStore.active(new IdeJobStore(this).read())) { Toast.makeText(this, R.string.ide_already_running, Toast.LENGTH_LONG).show(); showTask(); return false; }
            return true;
        } catch (Exception e) { fail(e); }
        return false;
    }
    private boolean agentRunning() { return Build.VERSION.SDK_INT >= 26 && session.agents != null && session.agents.running(); }

    private void updateAgentEditorState() {
        if (editor == null || busy) return;
        IdeEditorSession.Document doc = session.documents.get(session.active);
        editor.setEditable(doc != null && doc.dependencySource == null && !agentRunning());
        refreshWorkspaceActions();
    }

    boolean openProjectAgentFromRobot(){
        if(!inWorkspace)return false;
        if(busy||session.projectClose!=null||session.fileMutation!=null||session.pendingSave!=null)return true;
        editorFullscreen=false;sidebarHidden=false;session.treeVisible=true;applyFullscreen();openTool(ProjectPane.AGENT);if(agentPanel!=null){View input=agentPanel.findViewById(R.id.ide_agent_prompt);if(input!=null)input.requestFocus();}return true;
    }

    @androidx.annotation.RequiresApi(26)
    private void ensureAgentWorkspace() throws Exception {
        File project=currentProject();if(project==null)throw new IOException("没有打开工程");
        if(session.agents==null)session.agents=new IdeAgentWorkspace(this,project);
        IdeAgentWorkspace agents=session.agents;
        if(!project.equals(agents.project))throw new IOException("Agent 工程已变化");
        agents.listen(new IdeAgentWorkspace.Listener(){
            @Override public void changed(IdeAgentClient client){if(agentHistory!=null)agentHistory.changed(client);updateAgentEditorState();}
            @Override public void finished(IdeAgentClient client){if(agentHistory!=null)agentHistory.refresh();refreshAgentFiles(project);}
            @Override public void selectionChanged(){
                if(isDestroyed())return;
                try{if(agentPanel!=null)agentPanel.select(agents.current());if(agentHistory!=null)agentHistory.refresh();}catch(Exception error){fail(error);}
            }
        });
        for(IdeAgentClient client:agents.clients())bindAgentIdeTools(client,project);
        if(agentHistory==null)agentHistory=new IdeAgentHistoryPanel(this,agents,new IdeAgentHistoryPanel.Host(){
            @Override public void renamed(){if(agentPanel!=null)agentPanel.changed();}
            @Override public void open(String id){selectAgentConversation(id,false);}
            @Override public void create(){selectAgentConversation(null,true);}
            @Override public void deleted(String id){
                if(agentHistory!=null)agentHistory.refresh();
            }
        });
        if(agentPanel!=null)return;
        agentPanel=new IdeAgentPanel(this,new IdeAgentPanel.Host(){
            @Override public IdeAgentWorkspace workspace(){return agents;}
            @Override public IdeAgentClient client(boolean fresh)throws Exception{IdeAgentClient client=fresh?agents.create():agents.current();bindAgentIdeTools(client,project);return client;}
            @Override public IdeAgentClient resume(String id)throws Exception{IdeAgentClient client=agents.select(id);bindAgentIdeTools(client,project);return client;}
            @Override public void conversationSelected(String id){if(agentHistory!=null)agentHistory.refresh();}
            @Override public void beforeSend(Runnable send){save(send);}
            @Override public IdeAgentKeysBar keyboard(EditText input,java.util.function.BooleanSupplier visible,java.util.function.Predicate<String> navigate){return new IdeAgentKeysBar(IdeActivity.this,pageHost,input,visible,imeController,navigate);}
            @Override public void runningChanged(){updateAgentEditorState();}
            @Override public void finished(){if(agentHistory!=null)agentHistory.refresh();refreshAgentFiles(project);}
            @Override public String selection(){return session.agentSelection==null?"":session.agentSelection;}
        },()->UiNavigation.openDestination(this,R.id.local_games_navigation_settings));
    }
    private void selectAgentConversation(String id,boolean fresh){
        if(busy||session.projectClose!=null)return;
        try{ensureAgentWorkspace();IdeAgentClient client=fresh?session.agents.create():session.agents.select(id);bindAgentIdeTools(client,currentProject());agentPanel.select(client);displayAgentTab();agentHistory.refresh();
            if(getResources().getConfiguration().screenWidthDp<600){session.treeVisible=false;applySidebarVisibility();}
        }catch(Exception error){fail(error);}
    }
    private void displayAgentTab(){
        if(Build.VERSION.SDK_INT<26||editorHost==null)return;
        try{
            ensureAgentWorkspace();
            if(editor!=null&&editing!=null){int left=editor.getSelectionStart(),right=editor.getCursor().getRight();String code=editor.getText().toString();session.agentSelection="文件："+editing.getName()+(right>left?"\n```\n"+code.substring(left,Math.min(right,left+12000))+"\n```":"");}
            captureDocument();releaseEditor();editing=null;session.selectAgentTab();
            if(agentPanel.getParent()!=editorHost){if(agentPanel.getParent() instanceof ViewGroup)((ViewGroup)agentPanel.getParent()).removeView(agentPanel);editorHost.removeAllViews();editorHost.addView(agentPanel,new FrameLayout.LayoutParams(-1,-1));}
            agentPanel.presented(true);agentPanel.post(()->{if(agentPanel!=null&&session.agentTabSelected)agentPanel.presented(true);});renderTabs();
        }catch(Exception error){fail(error);}
    }
    private void closeAgentTab(){
        if(agentPanel!=null)agentPanel.presented(false);boolean selected=session.agentTabSelected;session.closeAgentTab();
        if(!selected){renderTabs();return;}
        if(session.active!=null&&session.documents.containsKey(session.active))displayDocument(session.active);
        else{editorHost.removeAllViews();TextView hint=text(14);hint.setText(R.string.ide_no_open_file);editorHost.addView(hint);renderTabs();}
    }
    @androidx.annotation.RequiresApi(26)
    private void showAgent(){
        try{ensureAgentWorkspace();showTool(ProjectPane.AGENT,agentHistory);displayAgentTab();}catch(Exception error){fail(error);}
    }

    private void bindAgentIdeTools(IdeAgentClient client,File project){
        java.lang.ref.WeakReference<IdeActivity> reference=new java.lang.ref.WeakReference<>(this);
        client.ideUi((action,args,cancelled)->{
            java.util.concurrent.CompletableFuture<org.json.JSONObject> result=new java.util.concurrent.CompletableFuture<>();
            IdeActivity owner=reference.get();if(owner==null){result.completeExceptionally(new IdeGuiToolError("ui_unavailable","IDE 界面已关闭","打开工程后重新截图"));return result;}
            owner.handler.post(()->{
                try{
                    if(cancelled.getAsBoolean()||client.closed()||owner.isDestroyed()||!owner.inWorkspace||!project.equals(owner.currentProject()))throw new IdeGuiToolError("workspace_changed","当前工程界面已变化或 Agent 已停止","回到当前工程并重新截图");
                    if("console".equals(action)){
                        IdeLinuxConsole.Session console=IdeLinuxConsole.find(args.getString("request"));String text="";
                        if(console!=null){if(console.result!=null)text=console.result.output;else if(console.terminal!=null&&console.terminal.getEmulator()!=null)text=console.terminal.getEmulator().getScreen().getTranscriptText();}
                        if(text.length()>16000)text=text.substring(text.length()-16000);result.complete(new org.json.JSONObject().put("text",text));
                    }else if("screenshot".equals(action)){
                        if(owner.linuxRunPanel==null||!owner.linuxRunPanel.request().equals(args.getString("request")))throw new IOException("当前工程没有匹配的运行窗口");
                        owner.linuxRunPanel.screenshot(args.getString("request"),args.optInt("max_edge",0),client,cancelled).whenComplete((image,error)->{
                            if(error!=null)result.completeExceptionally(error);
                            else owner.handler.post(()->{try{if(client.closed()||owner.isDestroyed()||!project.equals(owner.currentProject()))throw new IOException("工程已变化或 Agent 已停止");result.complete(image);}catch(Exception changed){result.completeExceptionally(changed);}});
                        });
                    }else if("input".equals(action)){
                        if(owner.linuxRunPanel==null)throw new IdeGuiToolError("run_unavailable","没有运行窗口","先 ide_status / ide_logs 检查运行");
                        owner.linuxRunPanel.input(args.getString("request"),args.getJSONObject("input"),client,()->{try{return cancelled.getAsBoolean()||client.closed()||owner.isDestroyed()||!owner.inWorkspace||!project.equals(owner.currentProject());}catch(Exception changed){return true;}})
                            .whenComplete((value,error)->{if(error!=null)result.completeExceptionally(error);else result.complete(value);});
                    }else if("logs".equals(action)){owner.showBottomPane(BottomPane.BUILD);result.complete(new org.json.JSONObject().put("shown",true));}
                    else if("run".equals(action)||"debug".equals(action)){
                        Bundle launch=IdeLinuxRunPanel.prepare(owner,project.getName(),args.optString("target",null),"debug".equals(action));
                        client.ideRunRequest(launch.getString("request"));owner.showLinuxRun(launch);
                        if("debug".equals(action))owner.showDebugPanel();
                        result.complete(new org.json.JSONObject().put("request",launch.getString("request")).put("launch_requested",true));
                    }else if("launch".equals(action)){
                        owner.io.execute(()->{try{
                            IdeLaunchTargets targets=new IdeLaunchTargets(new IdeProjectModelStore(owner.getFilesDir()).readForLanguage(project,new IdeToolchain(owner).identity()));
                            String module=args.optString("module",null);List<IdeLaunchTargets.Target> choices=new ArrayList<>();for(IdeLaunchTargets.Target target:targets.applications)if(module==null||module.equals(target.module))choices.add(target);
                            if(choices.size()!=1)throw new IOException("请用 ide_status 选择唯一应用 module，且先安装构建产物");IdeLaunchTargets.Target target=choices.get(0);
                            owner.handler.post(()->{try{if(client.closed()||owner.isDestroyed()||!project.equals(owner.currentProject()))throw new IOException("工程已变化或 Agent 已停止");IdeRunLogs.start(owner,target.applicationId);IdeInstalledApp.launch(owner,target);IdeRunLogs.request(owner,target.applicationId);result.complete(new org.json.JSONObject().put("launch_requested",true).put("application_id",target.applicationId));}catch(Exception error){result.completeExceptionally(error);}});
                        }catch(Exception error){result.completeExceptionally(error);}});
                    }else if("install".equals(action)){
                        File apk=IdeOpenWith.checked(new IdeWorkspace(new File(owner.getFilesDir(),"home/projects")),project,new File(args.getString("path")));
                        android.net.Uri uri=androidx.core.content.FileProvider.getUriForFile(owner,owner.getPackageName()+".ide-open",apk);
                        Intent install=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        install.setClipData(android.content.ClipData.newRawUri(apk.getName(),uri));owner.startActivity(install);
                        result.complete(new org.json.JSONObject().put("installation_requested",true).put("requires_user_action",true));
                    }else throw new IOException("未知 IDE 界面操作");
                }catch(Exception error){
                    // This catch only covers synchronous pre-dispatch guards. Never recast a
                    // future failure after input as safe-to-repeat rejection.
                    if("input".equals(action)&&error instanceof IdeGuiToolError&&owner.linuxRunPanel!=null) {
                        owner.linuxRunPanel.recoverInput((IdeGuiToolError)error,args.optString("request"),client,
                            ()->{try{return cancelled.getAsBoolean()||client.closed()||owner.isDestroyed()||!owner.inWorkspace||!project.equals(owner.currentProject());}catch(IOException changed){return true;}})
                            .whenComplete((value,failure)->{if(failure!=null)result.completeExceptionally(failure);else result.complete(value);});
                    }else result.completeExceptionally(error);
                }
            });return result;
        });
    }

    private void refreshAgentFiles(File project) {
        if (isFinishing() || isDestroyed() || session.projectClose != null) return;
        captureDocument();
        List<String> paths = new ArrayList<>();
        for (Map.Entry<String,IdeEditorSession.Document> entry : session.documents.entrySet())
            if (entry.getValue().dependencySource == null && entry.getKey().startsWith(project.getPath() + File.separator)) paths.add(entry.getKey());
        background(() -> {
            Map<String,String> result = new LinkedHashMap<>();
            for (String path : paths) {
                try {
                    File file = workspace.checked(new File(path));
                    if (file.getPath().startsWith(project.getCanonicalPath() + File.separator) && file.isFile() && file.length() <= MAX_EDITOR_SIZE) {
                        byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
                        result.put(path, new String(bytes, StandardCharsets.UTF_8));
                    }
                } catch (IOException unavailable) { /* Keep an open buffer for a removed/unreadable file. */ }
            }
            return result;
        }, values -> {
            if (!project.equals(toolProject)) return;
            captureDocument();
            String active = session.active; boolean reload = false;
            for (Map.Entry<String,String> entry : values.entrySet()) {
                IdeEditorSession.Document old = session.documents.get(entry.getKey());
                if (old == null || old.dirty() || old.dependencySource != null || old.text.equals(entry.getValue())) continue;
                if (entry.getKey().equals(active)) { releaseEditor(); editing = null; reload = true; }
                IdeEditorSession.Document next = new IdeEditorSession.Document(entry.getValue(), entry.getValue());
                next.cursor = Math.min(old.cursor, next.text.length()); next.selectionEnd = next.cursor;
                next.scroll = old.scroll; next.scrollX = old.scrollX;
                session.documents.put(entry.getKey(), next);
            }
            if (reload && !session.agentTabSelected) displayDocument(active);
            renderTabs(); renderTree(project); updateAgentEditorState();
        });
    }

    private void showPreferences() {
        if (inWorkspace) { openTool(ProjectPane.TOOLS); return; }
        reset(getString(R.string.ide_preferences));
        page = Page.TOOLS;
        preferenceRows = content;
        renderPreferences();
    }

    private void showWorkspacePreferences() {
        ScrollView scroll = new ScrollView(this);
        preferenceRows = new LinearLayout(this);
        preferenceRows.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(preferenceRows);
        showTool(ProjectPane.TOOLS, scroll);
        renderPreferences();
    }

    private int preferenceTitle() {
        return preferenceCategory == null ? R.string.ide_preferences : preferenceCategory.title;
    }

    private void selectPreferenceCategory(@Nullable PreferenceCategory category) {
        preferenceCategory = category;
        renderPreferences();
        ScrollView scroll = inWorkspace ? (ScrollView) preferenceRows.getParent() : pageScroll;
        scroll.scrollTo(0, 0);
    }

    private void renderPreferences() {
        TextView heading = inWorkspace ? projectPanelTitle : title;
        heading.setText(preferenceTitle());
        preferenceRows.removeAllViews();
        if (preferenceCategory == null) {
            for (PreferenceCategory category : PreferenceCategory.values()) {
                preferenceRow(category.title, () -> selectPreferenceCategory(category))
                    .setCompoundDrawablesRelative(null, null,
                        IdeWorkspaceToolbar.icon(this, R.drawable.local_games_ic_chevron_right, 16), null);
            }
            return;
        }
        TextView up = preferenceRow(R.string.ide_preferences, () -> selectPreferenceCategory(null));
        up.setId(R.id.ide_preferences_up);
        up.setCompoundDrawablesRelative(IdeWorkspaceToolbar.icon(this, R.drawable.local_games_ic_back, 16), null, null, null);
        View divider = new View(this);
        divider.setBackgroundResource(R.color.local_games_outline);
        preferenceRows.addView(divider, new LinearLayout.LayoutParams(-1, dp(1)));
        switch (preferenceCategory) {
            case APPEARANCE:
                preferenceRow(R.string.ide_ui_font_size, this::showUiFontSettings);
                preferenceRow(R.string.ide_editor_settings, this::showEditorSettings);
                preferenceRow(com.termux.floatingime.R.string.fime_keyboard_short, this::showEditorKeyboardSettings);
                break;
            case GRADLE:
                preferenceRow(R.string.ide_gradle_preferences, this::showGradlePreferences);
                if (Build.VERSION.SDK_INT >= 26) preferenceRow(R.string.ide_gradle_clear_cache, this::confirmGradleCacheClear);
                break;
            case TOOLCHAIN:
                preferenceRow(R.string.ide_tool_paths, () -> background(() -> new IdeToolchain(this).installedJavaHomes(), this::editPaths));
                preferenceRow(R.string.ide_preferences_toolchain_status, this::showToolchainStatus);
                preferenceRow(R.string.ide_check_tools, () -> {
                    if (inWorkspace && (usesNativeCompiler() || IdePractice.isAlgorithm(toolProject))) runLinux("check-native", null);
                    else startTask("check", null);
                });
                preferenceRow(R.string.ide_prepare_tools, this::confirmPrepareTools);
                preferenceRow(R.string.ide_install_ndk, this::confirmInstallNdk);
                break;
            case PROJECT:
                preferenceRow(R.string.ide_project_startup_settings, this::showProjectStartupSettings);
                break;
            case ABOUT:
                preferenceRow(R.string.ide_editor_license, this::showIdeLicenses);
                break;
        }
    }

    private TextView preferenceRow(int label, Runnable open) {
        TextView row = text(13);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(dp(48));
        row.setText(label);
        row.setCompoundDrawablePadding(dp(6));
        row.setBackgroundResource(R.drawable.ide_bg_sidebar_button);
        row.setFocusable(true);
        row.setOnClickListener(view -> { if (!busy) open.run(); });
        preferenceRows.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private void showToolchainStatus() {
        background(() -> {
            IdeToolchain tools = new IdeToolchain(this);
            return tools.describe() + "\n" + IdeNdk.status(this, tools.sdk);
        }, description ->
            new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_preferences_toolchain_status)
                .setMessage(description)
                .setPositiveButton(android.R.string.ok, null).show());
    }

    private boolean usesNativeCompiler() {
        return projectCapabilities == IdeProjectCapabilities.LINUX_NATIVE
            || projectCapabilities == IdeProjectCapabilities.WINDOWS_NATIVE;
    }

    private void confirmPrepareTools() {
        boolean nativeProject = inWorkspace && usesNativeCompiler();
        boolean algorithm = inWorkspace && toolProject != null && IdePractice.isAlgorithm(toolProject);
        new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_prepare_tools)
            .setMessage(inWorkspace && projectCapabilities == IdeProjectCapabilities.WINDOWS_NATIVE ? R.string.ide_prepare_windows
                : algorithm ? R.string.ide_prepare_algorithm : nativeProject ? R.string.ide_prepare_linux_native : R.string.ide_prepare_warning)
            .setPositiveButton(R.string.ide_accept_prepare, (d, w) -> {
                if (nativeProject || algorithm) runLinux("prepare-native", null);
                else startTask("prepare", null);
            })
            .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void confirmInstallNdk() {
        if (!IdeNdk.supportsDevice()) {
            fail(new IOException(getString(R.string.ide_ndk_arm64)));
            return;
        }
        new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_install_ndk)
            .setMessage(getString(R.string.ide_install_ndk_description, IdeNdk.VERSION))
            .setPositiveButton(android.R.string.ok, (d, w) -> startTask("install-ndk", null))
            .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void showIdeLicenses() {
        background(() -> {
            StringBuilder licenses = new StringBuilder();
            for (String path : new String[] {"ide/licenses/sora-editor.txt", "ide/tooling/LICENSE.txt", "ide/index/LICENSE.txt",
                    "ide/java/LICENSE.txt", "ide/java/compiler/OPENJDK-GPL2-CLASSPATH.txt", "ide/editor-actions/NOTICE.txt", "ide/editor-actions/LICENSE.txt", "ide/agent/LICENSE.txt"}) {
                licenses.append(path).append("\n\n");
                try (InputStream input = getAssets().open(path); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] bytes = new byte[4096]; int count;
                    while ((count = input.read(bytes)) != -1) output.write(bytes, 0, count);
                    licenses.append(output.toString("UTF-8")).append("\n\n");
                }
            }
            return licenses.toString();
        }, license -> new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_editor_license).setMessage(license)
            .setPositiveButton(android.R.string.ok, null).show());
    }
    @androidx.annotation.RequiresApi(26)
    private void confirmGradleCacheClear() {
        new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_gradle_clear_cache).setMessage(R.string.ide_gradle_clear_cache_confirmation)
            .setPositiveButton(R.string.ide_gradle_clear_cache, (dialog, which) ->
                background(() -> IdeBuildService.clearGradleCache(getApplicationContext()), cleared ->
                    Toast.makeText(this, cleared ? R.string.ide_gradle_cache_cleared : R.string.ide_gradle_cache_empty,
                        Toast.LENGTH_LONG).show()))
            .setNegativeButton(android.R.string.cancel, null).show();
    }
    private void showProjectStartupSettings() {
        IdeProjectStartup startup = IdeProjectStartup.load(this);
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(16), dp(8), dp(16), dp(8));
        CheckBox reopen = new CheckBox(this);
        reopen.setText(R.string.ide_reopen_project);
        reopen.setChecked(startup.autoOpen);
        fields.addView(reopen);
        CheckBox confirm = new CheckBox(this);
        confirm.setText(R.string.ide_confirm_reopen_project);
        confirm.setChecked(startup.confirm);
        confirm.setEnabled(startup.autoOpen);
        fields.addView(confirm);
        reopen.setOnCheckedChangeListener((view, checked) -> confirm.setEnabled(checked));
        new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_project_startup_settings).setView(fields)
            .setPositiveButton(android.R.string.ok, (dialog, which) -> IdeProjectStartup.save(this, reopen.isChecked(), confirm.isChecked()))
            .setNegativeButton(android.R.string.cancel, null).show();
    }
    private void showGradlePreferences() {
        IdeGradlePreferences preferences = IdeGradlePreferences.load(this);
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(16), dp(8), dp(16), dp(8));
        TextView pathLabel = text(13);
        pathLabel.setText(R.string.ide_gradle_installation);
        fields.addView(pathLabel);
        EditText path = input(getString(R.string.ide_gradle_use_wrapper), preferences.installationPath);
        path.setId(View.generateViewId());
        pathLabel.setLabelFor(path.getId());
        fields.addView(path);
        boolean[] enabled = new boolean[IdeGradlePreferences.Option.values().length];
        for (IdeGradlePreferences.Option option : IdeGradlePreferences.Option.values()) {
            int index = option.ordinal();
            enabled[index] = preferences.enabled(option);
            CheckBox check = new CheckBox(this);
            check.setText(option.label());
            check.setChecked(enabled[index]);
            check.setOnCheckedChangeListener((view, checked) -> enabled[index] = checked);
            fields.addView(check);
            if (option == IdeGradlePreferences.Option.SCAN) IdeHelp.bind(check, R.string.ide_gradle_scan_help);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(fields);
        androidx.appcompat.app.AlertDialog dialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_gradle_preferences).setView(scroll)
            .setPositiveButton(android.R.string.ok, null).setNegativeButton(android.R.string.cancel, null).show();
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                IdeGradlePreferences.save(this, enabled, path.getText().toString());
                dialog.dismiss();
            } catch (IOException error) {
                path.setError(error.getMessage());
                path.requestFocus();
            }
        });
    }
    private void showUiFontSettings() {
        int current = uiFontPercent(this);
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(12), 0, dp(12), dp(8));
        TextView value = text(16);
        value.setGravity(Gravity.CENTER);
        value.setText(getString(R.string.ide_ui_font_percent, current));
        fields.addView(value);
        SeekBar scale = new SeekBar(this);
        scale.setId(R.id.ide_ui_font_scale);
        scale.setMax(MAX_UI_FONT_PERCENT - MIN_UI_FONT_PERCENT);
        scale.setProgress(current - MIN_UI_FONT_PERCENT);
        scale.setContentDescription(value.getText());
        fields.addView(scale, new LinearLayout.LayoutParams(-1, -2));
        scale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                value.setText(getString(R.string.ide_ui_font_percent, MIN_UI_FONT_PERCENT + progress));
                bar.setContentDescription(value.getText());
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        LinearLayout limits = new LinearLayout(this);
        TextView minimum = text(12), maximum = text(12);
        minimum.setText(getString(R.string.ide_ui_font_percent, MIN_UI_FONT_PERCENT));
        maximum.setText(getString(R.string.ide_ui_font_percent, MAX_UI_FONT_PERCENT));
        maximum.setGravity(Gravity.END);
        limits.addView(minimum, new LinearLayout.LayoutParams(0, -2, 1));
        limits.addView(maximum, new LinearLayout.LayoutParams(0, -2, 1));
        fields.addView(limits);
        settingsDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_ui_font_size)
            .setView(fields)
            .setPositiveButton(android.R.string.ok, (dialog, button) -> {
                int percent = MIN_UI_FONT_PERCENT + scale.getProgress();
                if (percent == current) return;
                getSharedPreferences("termux_ide", MODE_PRIVATE).edit().putInt(UI_FONT_PERCENT, percent).apply();
                recreate();
            })
            .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void showEditorKeyboardSettings() {
        startActivity(LocalGamesActivity.keyboardSettingsIntent(this));
    }

    private void showEditorSettings() {
        background(()->IdeEditorColors.list(getApplicationContext()),choices->settingsDialog = IdeEditorSettingsDialog.show(this, choices,() -> {
            if (editor != null && !isFinishing() && !isDestroyed()) {
                if(languageClient!=null)languageClient.cancel();
                editor.reloadSettings(); if(editorKeys!=null)editorKeys.reload(); cancelAutomaticCompletion(); cancelAutomaticSignature();
                configureAutomaticDiagnostics(); configureAutomaticCompletion(); configureAutomaticSignature();
                if (syntax != null) syntax.reloadSettings();
            }
        }));
    }
    private void initializeAutomaticDiagnostics() {
        automaticDiagnostics = new IdeAutoDiagnostics<>(android.os.SystemClock::uptimeMillis,
            new IdeAutoDiagnostics.View<IdeDiagnosticsSnapshot, org.json.JSONObject>() {
                @Override public IdeDiagnosticsSnapshot capture() throws Exception {
                    if (!automaticDiagnosticsAllowed()) return null;
                    captureDocument(); File project = currentProject();
                    return project == null ? null : new IdeDiagnosticsSnapshot(project, editing, session);
                }
                @Override public IdeAutoDiagnostics.Task<org.json.JSONObject> task(IdeDiagnosticsSnapshot input) {
                    return new IdeJavaDiagnosticsTask(getApplicationContext(), input, languageSession);
                }
                @Override public boolean current(IdeDiagnosticsSnapshot input) {
                    return automaticDiagnosticsAllowed() && input.matches(editing, session);
                }
                @Override public void complete(IdeDiagnosticsSnapshot input, org.json.JSONObject result, Exception error) {
                    automaticDiagnosticError = error; automaticDiagnosticCount = 0;
                    if (error == null) try {
                        IdeDiagnosticRegions regions = new IdeDiagnosticRegions(result.getJSONArray("diagnostics"),
                            input.file.getCanonicalPath(), input.text.length());
                        editor.setDiagnostics(regions.regions); automaticDiagnosticCount = regions.count;
                        automaticOwnsMarkers = true;
                    } catch (Exception failure) { automaticDiagnosticError = failure; }
                    if (automaticDiagnosticError != null && automaticOwnsMarkers && editor != null) {
                        editor.setDiagnostics(null); automaticOwnsMarkers = false;
                    }
                }
                @Override public void state(IdeAutoDiagnostics.State state) {
                    if (state == IdeAutoDiagnostics.State.WORKING || state == IdeAutoDiagnostics.State.WAITING)
                        automaticDiagnosticError = null;
                    renderAutomaticDiagnosticStatus(state);
                }
            });
    }
    private boolean automaticDiagnosticsAllowed() {
        return automaticResumed && !busy && !nativeBuildActive && !automaticCompletionBusy() && !automaticSignatureBusy() && inWorkspace && page == Page.DIRECTORY
            && editor != null && editor.isEditable() && editing != null && editing.getName().endsWith(".java");
    }
    private void configureAutomaticDiagnostics() {
        if (automaticDiagnostics == null) return;
        boolean enabled = Build.VERSION.SDK_INT >= 26 && editor != null && editor.isEditable() && editing != null && editing.getName().endsWith(".java")
            && IdeEditorSettings.load(this).automaticJavaDiagnostics;
        if (!enabled && automaticOwnsMarkers && editor != null) { editor.setDiagnostics(null); automaticOwnsMarkers = false; }
        automaticDiagnostics.enabled(enabled); automaticDiagnostics.paused(!automaticDiagnosticsAllowed());
        renderAutomaticDiagnosticStatus(automaticDiagnostics.state());
    }
    private void tickAutomaticDiagnostics() {
        if (automaticDiagnostics == null) return;
        automaticDiagnostics.paused(!automaticDiagnosticsAllowed()); automaticDiagnostics.tick();
    }
    private void renderAutomaticDiagnosticStatus(IdeAutoDiagnostics.State state) {
        if (automaticDiagnosticStatus == null) return;
        automaticDiagnosticStatus.setVisibility(state == IdeAutoDiagnostics.State.DISABLED ? View.GONE : View.VISIBLE);
        if (state == IdeAutoDiagnostics.State.DISABLED) return;
        String text;
        if (automaticDiagnosticError != null && (state == IdeAutoDiagnostics.State.FAILED || state == IdeAutoDiagnostics.State.READY)) {
            String message = failureMessage(automaticDiagnosticError);
            text = getString(R.string.ide_java_auto_failed, message.substring(0, Math.min(message.length(), 240)));
        } else text = state == IdeAutoDiagnostics.State.READY ? getString(R.string.ide_java_auto_ready, automaticDiagnosticCount)
            : getString(state == IdeAutoDiagnostics.State.PAUSED ? R.string.ide_java_auto_paused
                : state == IdeAutoDiagnostics.State.WORKING ? R.string.ide_java_auto_working : R.string.ide_java_auto_waiting);
        automaticDiagnosticStatus.setText(text);
    }
    private void initializeAutomaticSignature() {
        automaticSignature = new IdeAutoDiagnostics<>(android.os.SystemClock::uptimeMillis,
            new IdeAutoDiagnostics.View<IdeSignatureSnapshot, org.json.JSONObject>() {
                @Override public IdeSignatureSnapshot capture() throws Exception {
                    if (!automaticSignatureAllowed() || editor.hasComposingText()) return null;
                    captureDocument(); File project = currentProject();
                    return project == null ? null : new IdeSignatureSnapshot(project, editing, session, editor.getSelectionStart());
                }
                @Override public IdeAutoDiagnostics.Task<org.json.JSONObject> task(IdeSignatureSnapshot input) {
                    return new IdeNativeSignatureTask(getApplicationContext(), input, languageSession);
                }
                @Override public boolean current(IdeSignatureSnapshot input) { return signatureCurrent(input); }
                @Override public void complete(IdeSignatureSnapshot input, org.json.JSONObject result, Exception error) {
                    automaticSignatureError = error; automaticSignatureCount = 0;
                    automaticSignatureText = null; automaticSignatureReceipt = null;
                    if (error == null) try {
                        org.json.JSONArray signatures = result.getJSONArray("signatures");
                        automaticSignatureText = IdeSignatureHelp.display(IdeActivity.this, signatures);
                        automaticSignatureCount = signatures.length(); automaticSignatureReceipt = input;
                        if (automaticSignatureCount == 0) automaticSignatureRequested = false;
                    } catch (Exception failure) { automaticSignatureError = failure; }
                }
                @Override public void state(IdeAutoDiagnostics.State state) {
                    if (state == IdeAutoDiagnostics.State.WAITING || state == IdeAutoDiagnostics.State.WORKING) automaticSignatureError = null;
                    renderAutomaticSignatureStatus(state);
                }
            });
    }
    private boolean automaticSignatureAllowed() {
        return automaticResumed && automaticSignatureRequested && !busy && !nativeBuildActive && !automaticCompletionBusy()
            && inWorkspace && page == Page.DIRECTORY && editor != null && editor.isEditable() && editor.hasFocus()
            && !editor.getCursor().isSelected() && editing != null && editing.getName().endsWith(".java");
    }
    private boolean signatureCurrent(IdeSignatureSnapshot input) {
        return input != null && automaticSignatureAllowed() && !editor.hasComposingText()
            && input.matches(editing, session, editor.getSelectionStart(), editor.getCursor().getRight());
    }
    private boolean automaticSignatureBusy() {
        if (automaticSignature == null) return false;
        IdeAutoDiagnostics.State state = automaticSignature.state();
        return state == IdeAutoDiagnostics.State.WAITING || state == IdeAutoDiagnostics.State.WORKING;
    }
    private void configureAutomaticSignature() {
        if (automaticSignature == null) return;
        boolean enabled = Build.VERSION.SDK_INT >= 26 && IdeEditorSettings.load(this).automaticJavaSignature;
        if (!enabled) { cancelAutomaticSignature(); return; }
        automaticSignature.enabled(automaticSignatureRequested);
        automaticSignature.paused(!automaticSignatureAllowed());
        renderAutomaticSignatureStatus(automaticSignature.state());
    }
    private void cancelAutomaticSignature() {
        automaticSignatureRequested = false; automaticSignatureError = null; automaticSignatureCount = 0;
        automaticSignatureReceipt = null; automaticSignatureText = null;
        if (editor != null) editor.hideSignature();
        if (automaticSignature != null) automaticSignature.enabled(false);
        if (automaticSignatureStatus != null) automaticSignatureStatus.setVisibility(View.GONE);
    }
    private void tickAutomaticSignature() {
        if (automaticSignature == null) return;
        configureAutomaticSignature(); automaticSignature.tick();
        if (!automaticSignatureRequested) automaticSignature.enabled(false);
        if (editor == null) return;
        if (automaticSignature.state() == IdeAutoDiagnostics.State.READY && automaticSignatureText != null
                && signatureCurrent(automaticSignatureReceipt) && !editor.isCompletionShowing()) {
            if (!editor.isSignatureShowing()) editor.showSignature(automaticSignatureText);
        } else editor.hideSignature();
    }
    private void renderAutomaticSignatureStatus(IdeAutoDiagnostics.State state) {
        if (automaticSignatureStatus == null) return;
        automaticSignatureStatus.setVisibility(state == IdeAutoDiagnostics.State.DISABLED || !automaticSignatureRequested ? View.GONE : View.VISIBLE);
        if (state == IdeAutoDiagnostics.State.DISABLED || !automaticSignatureRequested) return;
        String label;
        if (automaticSignatureError != null) {
            String message = failureMessage(automaticSignatureError);
            label = getString(R.string.ide_java_signature_failed, message.substring(0, Math.min(message.length(), 240)));
        } else label = state == IdeAutoDiagnostics.State.READY ? getString(R.string.ide_java_signature_ready, automaticSignatureCount)
            : getString(state == IdeAutoDiagnostics.State.WORKING ? R.string.ide_java_signature_working
                : state == IdeAutoDiagnostics.State.PAUSED ? R.string.ide_java_signature_paused : R.string.ide_java_signature_waiting);
        automaticSignatureStatus.setText(label);
    }
    private void initializeAutomaticCompletion() {
        automaticCompletion = new IdeAutoDiagnostics<>(android.os.SystemClock::uptimeMillis,
            new IdeAutoDiagnostics.View<IdeCompletionSnapshot, org.json.JSONObject>() {
                @Override public IdeCompletionSnapshot capture() throws Exception {
                    if (!automaticCompletionAllowed() || editor.hasComposingText()) return null;
                    captureDocument(); File project = currentProject();
                    return project == null ? null : new IdeCompletionSnapshot(project, editing, session, editor.getSelectionStart());
                }
                @Override public IdeAutoDiagnostics.Task<org.json.JSONObject> task(IdeCompletionSnapshot input) {
                    return new IdeNativeCompletionTask(getApplicationContext(), input, languageSession);
                }
                @Override public boolean current(IdeCompletionSnapshot input) { return completionCurrent(input); }
                @Override public void complete(IdeCompletionSnapshot input, org.json.JSONObject result, Exception error) {
                    automaticCompletionError = error; automaticCompletionCount = 0; automaticCompletionWarning = null;
                    if (error == null) try {
                        java.util.List<IdeCompletionSnapshot.Edit> items = input.edits(result);
                        automaticCompletionCount = items.size();
                        if (input.xml) {
                            org.json.JSONObject inventory = result.optJSONObject("inventory");
                            org.json.JSONArray warnings = inventory == null ? null : inventory.optJSONArray("warnings");
                            if (result.optBoolean("incomplete") || warnings != null && warnings.length() > 0) {
                                StringBuilder message = new StringBuilder(getString(R.string.ide_xml_partial));
                                if (warnings != null) for (int i = 0; i < Math.min(3, warnings.length()); i++) {
                                    String warning = warnings.getString(i);
                                    message.append("\n").append(warning.substring(0, Math.min(warning.length(), 240)));
                                }
                                automaticCompletionWarning = message.toString();
                            }
                        }
                        String candidateKey = String.valueOf(result.optJSONArray("completions"));
                        if (!candidateKey.equals(automaticCompletionCandidateKey)) {
                            editor.showCompletions(input, items, () -> completionCurrent(input));
                            automaticCompletionCandidateKey = candidateKey;
                        }
                        // Preserve fast candidates while the component independently warms its index.
                        if (result.optBoolean("completionIndexPending")) {
                            handler.removeCallbacks(automaticCompletionRefinement);
                            handler.postDelayed(automaticCompletionRefinement, automaticCompletionRefinementDelay);
                            automaticCompletionRefinementDelay = Math.min(3000, automaticCompletionRefinementDelay * 2);
                        }
                    } catch (Exception failure) { automaticCompletionError = failure; }
                }
                @Override public void state(IdeAutoDiagnostics.State state) { renderAutomaticCompletionStatus(state); }
            });
        automaticCompletion.onReady(() -> handler.post(automaticCompletionFinished));
    }
    private boolean automaticCompletionAllowed() {
        return automaticResumed && automaticCompletionRequested && !busy && !nativeBuildActive
            && inWorkspace && page == Page.DIRECTORY && editor != null && editor.isEditable()
            && editor.hasFocus() && !editor.getCursor().isSelected() && IdeCompletionSnapshot.supports(editing);
    }
    private boolean completionCurrent(IdeCompletionSnapshot input) {
        return automaticCompletionAllowed() && !editor.hasComposingText()
            && input.matches(editing, session, editor.getSelectionStart(), editor.getCursor().getRight());
    }
    private boolean automaticCompletionBusy() {
        if (automaticCompletion == null) return false;
        IdeAutoDiagnostics.State state = automaticCompletion.state();
        return state == IdeAutoDiagnostics.State.WAITING || state == IdeAutoDiagnostics.State.WORKING;
    }
    private void configureAutomaticCompletion() {
        if (automaticCompletion == null) return;
        IdeEditorSettings settings = IdeEditorSettings.load(this);
        automaticCompletion.idleMillis(settings.completionDelayMillis);
        boolean enabled = Build.VERSION.SDK_INT >= 26 && automaticCompletionRequested && IdeCompletionSnapshot.supports(editing)
            && settings.automaticCompletion(editing);
        automaticCompletion.enabled(enabled); automaticCompletion.paused(!automaticCompletionAllowed());
        renderAutomaticCompletionStatus(automaticCompletion.state());
        scheduleAutomaticCompletionWakeup();
        if (!automaticCompletionRequested) prewarmCompletion();
    }
    private void prewarmCompletion() {
        if (Build.VERSION.SDK_INT < 26 || !automaticResumed || !inWorkspace || busy || nativeBuildActive
                || session.projectClose != null || editor == null || !editor.isEditable()
                || !IdeCompletionSnapshot.supports(editing)) return;
        IdeEditorSettings options = IdeEditorSettings.load(this);
        if (!options.automaticCompletion(editing)) return;
        try {
            captureDocument(); File project = currentProject();
            if (project != null) languageSession.prewarm(getApplicationContext(),
                new IdeCompletionSnapshot(project, editing, session, editor.getSelectionStart(), false));
        } catch (Exception unavailable) { /* Sync or the next normal request can prepare the session. */ }
    }
    private void cancelAutomaticCompletion() { cancelAutomaticCompletion(false); }
    private void cancelAutomaticCompletion(boolean superseded) {
        cancelAutomaticCompletionWakeup();
        handler.removeCallbacks(automaticCompletionRefinement);
        handler.removeCallbacks(automaticCompletionFinished);
        automaticCompletionCandidateKey = null;
        automaticCompletionRefinementDelay = 300;
        automaticCompletionDeleting = false;
        automaticCompletionRequested = false; automaticCompletionError = null; automaticCompletionCount = 0; automaticCompletionWarning = null;
        if (editor != null) editor.clearCompletions();
        if (automaticCompletion != null) {
            if (superseded) automaticCompletion.supersede();
            else automaticCompletion.enabled(false);
        }
    }
    private void tickAutomaticCompletion() {
        if (automaticCompletion == null) return;
        boolean allowed = automaticCompletionAllowed();
        if (!allowed && editor != null) editor.clearCompletions();
        automaticCompletion.paused(!allowed); automaticCompletion.tick();
        scheduleAutomaticCompletionWakeup();
    }
    private void cancelAutomaticCompletionWakeup() {
        handler.removeCallbacks(automaticCompletionWakeup);
        automaticCompletionWakeupAt = -1;
    }
    private void scheduleAutomaticCompletionWakeup() {
        long due = automaticCompletion != null && automaticCompletionAllowed() ? automaticCompletion.wakeupAt() : -1;
        // A due request blocked by composition or worker draining retries on the existing poll.
        // Never repost an already elapsed deadline in a tight main-thread loop.
        if (due <= android.os.SystemClock.uptimeMillis()) due = -1;
        if (due == automaticCompletionWakeupAt) return;
        cancelAutomaticCompletionWakeup();
        if (due >= 0) {
            automaticCompletionWakeupAt = due;
            handler.postAtTime(automaticCompletionWakeup, due);
        }
    }
    private void renderAutomaticCompletionStatus(IdeAutoDiagnostics.State state) {
        if (automaticCompletionStatus == null) return;
        boolean xml = IdeCompletionSnapshot.isXml(editing);
        boolean nativeCode = IdeClangdNavigation.supports(editing);
        automaticCompletionStatus.setId(xml ? R.id.ide_xml_completion_status : R.id.ide_java_completion_status);
        automaticCompletionStatus.setVisibility(state == IdeAutoDiagnostics.State.DISABLED ? View.GONE : View.VISIBLE);
        if (state == IdeAutoDiagnostics.State.DISABLED) return;
        String text;
        if (automaticCompletionError != null) {
            String message = failureMessage(automaticCompletionError);
            text = getString(nativeCode ? R.string.ide_cpp_completion_failed
                : xml ? R.string.ide_xml_completion_failed : R.string.ide_java_completion_failed,
                message.substring(0, Math.min(message.length(), 240)));
        } else if (nativeCode) {
            text = state == IdeAutoDiagnostics.State.READY
                ? getString(R.string.ide_cpp_completion_ready, automaticCompletionCount)
                : getString(R.string.ide_cpp_completion_working);
        } else {
            int resource;
            switch (state) {
                case READY:
                    resource = xml ? (automaticCompletionWarning == null ? R.string.ide_xml_completion_ready : R.string.ide_xml_completion_partial)
                        : R.string.ide_java_completion_ready; break;
                case PAUSED: resource = xml ? R.string.ide_xml_completion_paused : R.string.ide_java_completion_paused; break;
                case WORKING: resource = xml ? R.string.ide_xml_completion_working : R.string.ide_java_completion_working; break;
                default: resource = xml ? R.string.ide_xml_completion_waiting : R.string.ide_java_completion_waiting;
            }
            text = state == IdeAutoDiagnostics.State.READY ? getString(resource, automaticCompletionCount) : getString(resource);
        }
        automaticCompletionStatus.setText(text);
    }
    private void showRunLogs() {
        if (linuxWorkspace) {showBottomPane(BottomPane.BUILD);return;}
        if (Build.VERSION.SDK_INT >= 26) showBottomPane(activeBottomPane == BottomPane.RUN ? null : BottomPane.RUN);
    }

    private void launchInstalledApp(){launchInstalledApp(false);}
    private void launchInstalledApp(boolean logs) {
        if (Build.VERSION.SDK_INT < 26) return;
        final File project;
        try { project = currentProject(); if (project == null) return; }
        catch (IOException error) { fail(error); return; }
        background(() -> new IdeLaunchTargets(new IdeProjectModelStore(getFilesDir())
            .readForLanguage(project, new IdeToolchain(this).identity())), targets -> {
            if (targets.applications.isEmpty()) {
                Toast.makeText(this, R.string.ide_launch_no_apps, Toast.LENGTH_LONG).show(); return;
            }
            String[] labels = new String[targets.applications.size()];
            for (int i = 0; i < labels.length; i++) labels[i] = targets.applications.get(i).toString();
            launchDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_launch_installed_app).setItems(labels, (d, which) -> {
                    IdeLaunchTargets.Target choice = targets.applications.get(which);
                    launchDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                        .setTitle(R.string.ide_launch_installed_app).setMessage(getString(logs?R.string.ide_run_logs_confirm:R.string.ide_launch_confirm, choice.toString()))
                        .setPositiveButton(R.string.ide_launch_app, (dialog, button) -> background(() -> {
                            new IdeLaunchTargets(new IdeProjectModelStore(getFilesDir()).readForLanguage(project,
                                new IdeToolchain(this).identity())).require(choice, targets.syncedAt);
                            return choice;
                        }, target -> { try { if(logs){IdeRunLogs.start(this,target.applicationId);session.runLogSession=IdeRunLogs.sessionId();}IdeInstalledApp.launch(this, target);if(logs)IdeRunLogs.request(this,target.applicationId); } catch (Exception error) { if(logs)IdeRunLogs.stop();fail(error); } }))
                        .setNegativeButton(android.R.string.cancel, null).show();
                }).setNegativeButton(android.R.string.cancel, null).show();
        });
    }
    private void editPaths(List<File> installedJdks) {
        LinearLayout fields = new LinearLayout(this); fields.setOrientation(LinearLayout.VERTICAL);
        SharedPreferences paths = getSharedPreferences("termux_ide", MODE_PRIVATE);
        EditText java = input("JAVA_HOME", paths.getString("java_home", ""));
        EditText sdk = input("ANDROID_HOME", paths.getString("sdk_home", ""));
        fields.addView(java);
        Button jdk = new Button(this);
        jdk.setText(R.string.ide_pick_installed_jdk);
        jdk.setOnClickListener(view -> {
            String[] choices = new String[installedJdks.size() + 1];
            choices[0] = getString(R.string.ide_jdk_automatic);
            for (int i = 0; i < installedJdks.size(); i++) choices[i + 1] = installedJdks.get(i).getPath();
            new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_pick_installed_jdk)
                .setItems(choices, (dialog, which) -> java.setText(which == 0 ? "" : choices[which]))
                .setNegativeButton(android.R.string.cancel, null).show();
        });
        fields.addView(jdk);
        fields.addView(sdk);
        new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_tool_paths).setView(fields)
            .setPositiveButton(android.R.string.ok, (d, w) -> {
                paths.edit().putString("java_home", java.getText().toString().trim())
                    .putString("sdk_home", sdk.getText().toString().trim()).apply();
            }).setNegativeButton(android.R.string.cancel, null).show();
    }
    private void showTask() {
        if (inWorkspace) { showBottomPane(BottomPane.BUILD); return; }
        reset(getString(R.string.ide_task));
        page = Page.TASK;
        taskMenuButton.setVisibility(View.VISIBLE); taskMenuButton.setEnabled(false);
        taskMenuAction.setVisible(true);
        logView = text(12); logView.setTypeface(Typeface.MONOSPACE); logView.setTextIsSelectable(true); content.addView(logView);
        TextView target = logView;
        taskLogFollower = new IdeTaskLogFollower(pageScroll, target,
            () -> page == Page.TASK && logView == target && !isFinishing() && !isDestroyed());
        refreshTask();
    }
    private void showTaskMenu() {
        if (busy || page != Page.TASK || inWorkspace) return;
        try {
            if (taskMenu != null) taskMenu.dismiss();
            PopupMenu menu = new PopupMenu(this, taskMenuButton);
            populateTaskMenu(menu.getMenu(), new IdeJobStore(this).read());
            if (menu.getMenu().size() == 0) return;
            taskMenu = menu;
            menu.setOnDismissListener(dismissed -> { if (taskMenu == dismissed) taskMenu = null; });
            menu.show();
        } catch (IOException error) { fail(error); }
    }
    private void populateTaskMenu(Menu menu, Properties task) {
        Map<Integer, Runnable> actions = new LinkedHashMap<>();
        String id = task.getProperty("id");
        if (IdeJobStore.active(task)) actions.put(android.R.string.cancel,
            () -> IdeBuildService.start(this, "cancel", null));
        if (id != null) actions.put(R.string.ide_export_build_log, this::exportBuildLog);
        String operation = task.getProperty("operation", "");
        if ("succeeded".equals(task.getProperty("state"))
            && Arrays.asList("build", "gradle", "build-action").contains(operation)) {
            try {
                int count = Integer.parseInt(task.getProperty("apk.count", "0"));
                if (count > 0) {
                    for (int i = 0; i < count; i++) checkedArtifact(task.getProperty("apk." + i));
                    actions.put(R.string.ide_export_apk, this::chooseArtifact);
                }
            } catch (IOException | NumberFormatException ignored) { }
        }
        if ("clone".equals(operation)) {
            if ("succeeded".equals(task.getProperty("state")))
                actions.put(R.string.ide_git_open, this::openClonedProject);
            if (!IdeJobStore.active(task) && task.containsKey("cloneCleanup"))
                actions.put(R.string.ide_git_cleanup, () -> background(() -> {
                    IdeBuildService.cleanupClone(getApplicationContext()); return true;
                }, ignored -> refreshTask()));
        }
        for (int i = menu.size() - 1; i >= 0; i--) {
            int label = menu.getItem(i).getItemId();
            if (!actions.containsKey(label)) menu.removeItem(label);
        }
        for (Map.Entry<Integer, Runnable> action : actions.entrySet()) {
            int label = action.getKey();
            taskMenuItem(menu, label, id, !busy && (label != R.string.ide_export_build_log || !IdeJobStore.active(task)), action.getValue());
        }
    }
    private void taskMenuItem(Menu menu, int label, String id, boolean enabled, Runnable action) {
        MenuItem entry = menu.findItem(label);
        if (entry == null) entry = menu.add(0, label, Menu.NONE, label);
        entry.setEnabled(enabled).setOnMenuItemClickListener(item -> {
            if (busy || page != Page.TASK || inWorkspace) return true;
            try {
                // A menu opened for an older job must not act on a replacement job.
                if (Objects.equals(id, new IdeJobStore(this).read().getProperty("id"))) action.run();
                else refreshTask();
            } catch (IOException error) { fail(error); }
            return true;
        });
    }
    private void refreshTask() {
        if (status == null || refreshingTask || io.isShutdown()) return;
        refreshingTask = true;
        TextView targetLog = logView;
        boolean buildDock = targetLog != null && targetLog.getParent() == logScroll;
        IdeJobStore.LogPosition clear = buildDock ? session.clearedBuildLog : null;
        io.execute(() -> {
            try {
                IdeJobStore store = new IdeJobStore(this); Properties task = store.read();
                IdeJobStore.LogTail tail = targetLog == null ? null : store.tail(task, clear);
                String installProgress = IdeJobStore.active(task) && task.getProperty("id") != null
                    ? IdeInstallProgress.read(store.directory(task.getProperty("id"))) : "";
                boolean cleared = clear != null && clear.belongsTo(task);
                String log = tail == null ? "" : tail.text;
                if (tail != null && !cleared) {
                    int count = Integer.parseInt(task.getProperty("apk.count", "0"));
                    for (int i = 0; i < count; i++) {
                        File apk = checkedArtifact(task.getProperty("apk." + i));
                        log += "\n" + apk.getName() + " · " + android.text.format.Formatter.formatFileSize(this, apk.length())
                            + " · " + new java.util.Date(apk.lastModified()) + "\n" + apk;
                    }
                }
                String output = log;
                handler.post(() -> {
                    refreshingTask = false;
                    if (isFinishing() || isDestroyed()) return;
                    boolean taskActive = IdeJobStore.active(task);
                    boolean justFinished = nativeBuildActive && !taskActive;
                    boolean matchingLinuxTask = taskActive && "linux".equals(task.getProperty("operation"))
                        && toolProject != null && toolProject.getName().equals(task.getProperty("project"));
                    boolean activeChanged = nativeBuildActive != taskActive || nativeLinuxTask != matchingLinuxTask
                        || observedProgramActive != linuxProgramActive();
                    nativeBuildActive = taskActive; nativeLinuxTask = matchingLinuxTask;
                    if (activeChanged && workspaceToolbar != null) refreshWorkspaceActions();
                    if (linuxTargetRefresh.claim(toolProject, task, projectCapabilities.usesNativeTasks() && activePane == ProjectPane.BUILD
                            && !sidebarHidden && session.treeVisible && !busy && inWorkspace))
                        showLinuxBuild(toolProject, "debug".equals(task.getProperty("linuxAction")));
                    if (justFinished && practicePanel != null) practicePanel.refresh();
                    if (symbolOutline != null && activePane == ProjectPane.OUTLINE && !sidebarHidden && !editorFullscreen)
                        symbolOutline.toolInstalled();
                    if (nativeBuildActive && automaticDiagnostics != null) automaticDiagnostics.paused(true);
                    String summary = getString(taskStateLabel(task.getProperty("state", "idle")))
                        + " · " + task.getProperty("project", "")
                        + (task.containsKey("gradleTask") ? " · " + task.getProperty("gradleTask") : "");
                    String statusText = installProgress.isEmpty() ? summary : summary + " · " + installProgress;
                    if (!statusText.contentEquals(status.getText())) status.setText(statusText);
                    if (targetLog != null && logView == targetLog) {
                        String display = cleared ? output : summary + "\n" + task.getProperty("message", "") + "\n" + output;
                        if (buildDock) {
                            if (clear != session.clearedBuildLog) return;
                            buildLogEnd = tail.end;
                            logDock.clear.setEnabled(buildLogEnd != null);
                            buildLogOutput = display;
                            renderBuildLog();
                        } else if (page == Page.TASK && taskLogFollower != null) {
                            taskLogFollower.render(display);
                            if (taskMenu != null) populateTaskMenu(taskMenu.getMenu(), task);
                            taskMenuButton.setEnabled(task.containsKey("id"));
                        }
                    }
                });
            } catch (Exception e) {
                handler.post(() -> {
                    refreshingTask = false;
                    if (!isFinishing() && !isDestroyed()) status.setText(e.getMessage());
                });
            }
        });
    }
    private static int taskStateLabel(String state) {
        switch (state) {
            case "queued": return R.string.ide_state_queued;
            case "running": return R.string.ide_state_running;
            case "cleaning": return R.string.ide_state_cleaning;
            case "cleanup-pending": return R.string.ide_state_cleanup_pending;
            case "cancelling": return R.string.ide_state_cancelling;
            case "cancelled": return R.string.ide_state_cancelled;
            case "succeeded": return R.string.ide_state_succeeded;
            case "needs-target": return R.string.ide_linux_needs_target;
            case "failed": return R.string.ide_state_failed;
            case "interrupted": return R.string.ide_state_interrupted;
            default: return R.string.ide_state_idle;
        }
    }
    private void chooseArtifact() {
        try {
            Properties task = new IdeJobStore(this).read();
            if (!"succeeded".equals(task.getProperty("state"))) throw new IOException(getString(R.string.ide_no_apk));
            int count = Integer.parseInt(task.getProperty("apk.count", "0"));
            if (count == 0) throw new IOException(getString(R.string.ide_no_apk));
            String[] names = new String[count]; File[] files = new File[count];
            for (int i = 0; i < count; i++) { files[i] = checkedArtifact(task.getProperty("apk." + i)); names[i] = files[i].getName(); }
            new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_export_apk)
                .setItems(names, (d, which) -> {
                    exportFile = files[which];
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/vnd.android.package-archive")
                        .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, exportFile.getName()), EXPORT);
                }).show();
        } catch (Exception e) { fail(e); }
    }
    private void clearRunLogExport() {
        new IdeRunLogExport(getCacheDir()).remove(exportRunLog);
        exportRunLog = null; exportRunLogDestination = null;
    }
    private void exportRuntimeLog(IdeRunLogs.Snapshot snapshot) {
        if (busy || isFinishing() || isDestroyed()) return;
        clearRunLogExport();
        IdeRunLogExport exports = new IdeRunLogExport(getCacheDir());
        IdeRunLogExport.Pending pending = new IdeRunLogExport.Pending(exports);
        preparingRunLogExport = pending; busy = true;
        io.execute(() -> {
            try {
                pending.complete(exports.create(snapshot));
                handler.post(() -> {
                    busy = false; preparingRunLogExport = null;
                    if (isFinishing() || isDestroyed()) { pending.cancel(); return; }
                    File file = pending.take(); if (file == null) return;
                    exportRunLog = file.getPath();
                    try {
                        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
                            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "ide-runtime-" + file.getName()), EXPORT_RUN_LOG);
                    } catch (RuntimeException error) { clearRunLogExport(); fail(error); }
                });
            } catch (Exception error) {
                pending.cancel(); handler.post(() -> {
                    busy = false; preparingRunLogExport = null;
                    if (!isFinishing() && !isDestroyed()) fail(error);
                });
            }
        });
    }
    private void copyPendingRunLogExport() {
        if (busy || isFinishing() || isDestroyed() || exportRunLog == null || exportRunLogDestination == null) return;
        String path = exportRunLog; Uri destination = exportRunLogDestination;
        exportRunLogDestination = null; busy = true;
        IdeRunLogExport exports = new IdeRunLogExport(getCacheDir());
        io.execute(() -> {
            Exception failure = null;
            try (InputStream input = new FileInputStream(exports.checked(path));
                 OutputStream output = getContentResolver().openOutputStream(destination, "wt")) {
                if (output == null) throw new IOException("Cannot open runtime log destination");
                copy(input, output, new long[]{0}, IdeRunLogExport.LIMIT);
            } catch (Exception error) { failure = error; }
            finally { exports.remove(path); }
            Exception result = failure;
            handler.post(() -> {
                busy = false;
                if (path.equals(exportRunLog)) { exportRunLog = null; exportRunLogDestination = null; }
                if (isFinishing() || isDestroyed()) return;
                if (result == null) Toast.makeText(this, R.string.ide_exported, Toast.LENGTH_LONG).show(); else fail(result);
            });
        });
    }
    private void clearLogExport() {
        new IdeTaskLogExport(getCacheDir()).remove(exportLog); exportLog = null; exportLogDestination = null;
    }
    private void copyPendingLogExport() {
        if (busy || isFinishing() || isDestroyed() || exportLog == null || exportLogDestination == null) return;
        final String pending = exportLog; final Uri destination = exportLogDestination;
        exportLogDestination = null;
        background(() -> {
            File source = new IdeTaskLogExport(getCacheDir()).checked(pending);
            try (InputStream in = new FileInputStream(source); OutputStream out = getContentResolver().openOutputStream(destination, "wt")) {
                if (out == null) throw new IOException("Cannot open export destination");
                copy(in, out, new long[]{0}, IdeTaskLogExport.SNAPSHOT_LIMIT);
            }
            return pending;
        }, saved -> {
            new IdeTaskLogExport(getCacheDir()).remove(saved);
            if (saved.equals(exportLog)) exportLog = null;
            Toast.makeText(this, R.string.ide_exported, Toast.LENGTH_LONG).show();
        });
    }
    private void exportBuildLog() {
        if (busy || isFinishing() || isDestroyed()) return;
        clearLogExport();
        IdeTaskLogExport exports = new IdeTaskLogExport(getCacheDir());
        IdeTaskLogExport.Pending pending = new IdeTaskLogExport.Pending(exports); preparingLogExport = pending;
        Context application = getApplicationContext(); busy = true;
        io.execute(() -> {
            try {
                IdeJobStore jobs = new IdeJobStore(application);
                pending.complete(exports.create(jobs.root(), jobs.read()));
                handler.post(() -> {
                    busy = false; preparingLogExport = null;
                    if (isFinishing() || isDestroyed()) { pending.cancel(); return; }
                    File snapshot = pending.take(); if (snapshot == null) return;
                    exportLog = snapshot.getPath();
                    try {
                        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/plain")
                            .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "ide-task-" + snapshot.getName()), EXPORT_LOG);
                    } catch (RuntimeException error) { clearLogExport(); fail(error); }
                });
            } catch (Exception error) {
                pending.cancel();
                handler.post(() -> {
                    busy = false; preparingLogExport = null;
                    if (!isFinishing() && !isDestroyed()) fail(error);
                });
            }
        });
    }
    private File checkedArtifact(String path) throws IOException {
        if (path == null) throw new IOException("Missing APK");
        File file = new File(path).getCanonicalFile();
        File jobs = new IdeJobStore(this).root().getCanonicalFile();
        if (!file.getPath().startsWith(jobs.getPath() + File.separator) || !file.isFile() || !file.getName().endsWith(".apk")) throw new IOException("APK not found");
        return file;
    }
    @Override protected void onActivityResult(int request, int result, @Nullable Intent data) {
        if(Build.VERSION.SDK_INT>=26&&linuxRunPanel!=null)linuxRunPanel.activityResult(request,result,data);
        super.onActivityResult(request, result, data);
        if (request == EXPORT_PROJECT) {
            IdeProjectTransferTask task = session.projectTransfer;
            Uri destination = result == RESULT_OK && data != null ? data.getData() : null;
            if (task == null || task.kind != IdeProjectTransferTask.Kind.EXPORT || !task.pickerLaunched
                    || task.state != IdeProjectTransferTask.State.READY) {
                if (destination != null && !IdeProjectTransferTask.removeDestination(this, destination))
                    fail(new IOException(getString(R.string.ide_transfer_partial)));
                return;
            }
            if (destination == null) task.cancel();
            else task.write(destination);
            return;
        }
        if (request == EXPORT_RUN_LOG) {
            if (result != RESULT_OK || data == null || data.getData() == null) { clearRunLogExport(); return; }
            if (exportRunLog == null) { fail(new IOException("Runtime log snapshot is unavailable")); return; }
            if (!"content".equals(data.getData().getScheme())) { clearRunLogExport(); fail(new IOException("Choose a document-provider destination")); return; }
            exportRunLogDestination = data.getData(); copyPendingRunLogExport();
            return;
        }
        if (request == EXPORT_LOG) {
            if (result != RESULT_OK || data == null || data.getData() == null) { clearLogExport(); return; }
            if (exportLog == null) { fail(new IdeTaskLogExport.UnavailableException()); return; }
            exportLogDestination = data.getData(); copyPendingLogExport();
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == IMPORT || request == IMPORT_ZIP) {
            acceptProjectImport(uri, request == IMPORT_ZIP);
        } else if (request == EXPORT && exportFile != null) {
            File source = exportFile;
            background(() -> {
                try (InputStream in = new FileInputStream(checkedArtifact(source.getPath())); OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException("Cannot open export destination"); copy(in, out, new long[] {0}, Long.MAX_VALUE);
                }
                return true;
            }, done -> Toast.makeText(this, R.string.ide_exported, Toast.LENGTH_LONG).show());
        }
    }
    private void showProjectImportMenu() {
        if (Build.VERSION.SDK_INT < 26) { fail(new IOException(getString(R.string.ide_android_version))); return; }
        View anchor = content.findViewWithTag(R.string.ide_import_project);
        PopupMenu menu = new PopupMenu(this, anchor == null ? rootToolbar : anchor);
        menu.getMenu().add(0, R.string.ide_import_directory, 0, R.string.ide_import_directory);
        menu.getMenu().add(0, R.string.ide_import_zip, 1, R.string.ide_import_zip);
        menu.setOnMenuItemClickListener(item -> {
            if (isFinishing() || isDestroyed() || busy) return true;
            boolean zip = item.getItemId() == R.string.ide_import_zip;
            Intent picker = zip ? new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"})
                : new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            try { startActivityForResult(picker.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), zip ? IMPORT_ZIP : IMPORT); }
            catch (RuntimeException error) { fail(error); }
            return true;
        }); menu.show();
    }
    private void acceptProjectImport(Uri uri, boolean zip) {
        if (!"content".equals(uri.getScheme())) { fail(new IOException(getString(R.string.ide_transfer_invalid))); return; }
        session.pendingProjectImportUri = uri.toString(); session.pendingProjectImportZip = zip;
        String name = null;
        try {
            DocumentFile document = zip ? DocumentFile.fromSingleUri(this, uri) : DocumentFile.fromTreeUri(this, uri);
            if (document != null) name = document.getName();
        } catch (RuntimeException ignored) { }
        if (name != null && zip && name.toLowerCase(Locale.ROOT).endsWith(".zip")) name = name.substring(0, name.length() - 4);
        try { workspace.project(name == null ? "" : name); }
        catch (Exception invalid) { name = "ImportedProject"; }
        session.pendingProjectImportName = name;
        showProjectImportName();
    }
    private void showProjectImportName() {
        if (busy || projectImportDialog != null || session.pendingProjectImportUri == null) return;
        EditText name = input(getString(R.string.ide_project_name), session.pendingProjectImportName);
        name.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            public void onTextChanged(CharSequence text, int start, int before, int count) { session.pendingProjectImportName = text.toString(); }
            public void afterTextChanged(android.text.Editable text) { }
        });
        projectImportDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_import_project).setView(name)
            .setPositiveButton(android.R.string.ok, null).setNegativeButton(android.R.string.cancel, (dialog, which) -> session.pendingProjectImportUri = null)
            .setOnCancelListener(dialog -> session.pendingProjectImportUri = null).create();
        androidx.appcompat.app.AlertDialog shown = projectImportDialog;
        shown.setOnDismissListener(dialog -> { if (projectImportDialog == shown) projectImportDialog = null; });
        shown.show();
        shown.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (busy || isFinishing() || isDestroyed()) return;
            String selected = name.getText().toString().trim();
            try {
                File target = workspace.project(selected);
                if (java.nio.file.Files.exists(target.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                    name.setError(getString(R.string.ide_transfer_exists)); return;
                }
            } catch (IOException error) { name.setError(getString(R.string.ide_transfer_name)); return; }
            Uri source = Uri.parse(session.pendingProjectImportUri);
            IdeProjectTransferTask.Kind kind = session.pendingProjectImportZip ? IdeProjectTransferTask.Kind.ZIP : IdeProjectTransferTask.Kind.DIRECTORY;
            session.pendingProjectImportUri = null; shown.dismiss();
            startProjectTransfer(new IdeProjectTransferTask(this, workspace, kind, source, selected, null));
        });
    }
    private void requestProjectExport(File project) {
        if (busy || session.projectClose != null) return;
        if (Build.VERSION.SDK_INT < 26) { fail(new IOException(getString(R.string.ide_android_version))); return; }
        try {
            if (!project.equals(workspace.project(project.getName())) || !project.isDirectory())
                throw new IOException(getString(R.string.ide_reopen_project_unavailable));
            if (!isProjectActivity() || !project.equals(currentProject())) {
                openProject(project, IdeWorkspaceActivity.open(this, project.getName()).putExtra(EXTRA_EXPORT_PROJECT, project.getName()));
                return;
            }
            captureDocument(); requireProjectExportIdle(project);
            if (session.dirty()) {
                if (projectExportDialog != null) return;
                session.confirmProjectExport = project.getName();
                projectExportDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                    .setTitle(R.string.ide_export_project).setMessage(R.string.ide_export_unsaved)
                    .setPositiveButton(R.string.ide_save_export_project, (dialog, which) -> {
                        if (isFinishing() || isDestroyed()) return;
                        session.confirmProjectExport = null;
                        session.saveThenExport = project.getName(); save(null);
                        if (session.pendingSave == null) {
                            session.saveThenExport = null;
                            if (!session.dirty()) session.requestedProjectExport = project.getName();
                        }
                    }).setNegativeButton(android.R.string.cancel, (dialog, which) -> session.confirmProjectExport = null)
                    .setOnCancelListener(dialog -> session.confirmProjectExport = null).create();
                projectExportDialog.setOnDismissListener(dialog -> projectExportDialog = null);
                projectExportDialog.show();
                return;
            }
            startProjectTransfer(new IdeProjectTransferTask(this, workspace, IdeProjectTransferTask.Kind.EXPORT, null, project.getName(), project));
        } catch (Exception error) { fail(error); }
    }
    private void requireProjectExportIdle(File project) throws IOException {
        Properties task = new IdeJobStore(this).read();
        boolean terminal = false;
        for (IdeTerminalSessions.Tab tab : session.terminals.tabs()) if (tab.shell != null) terminal = true;
        if (session.pendingSave != null || session.fileMutation != null || session.projectClose != null || agentRunning() || terminal
                || IdeJobStore.active(task) && project.getName().equals(task.getProperty("project")))
            throw new IOException(getString(R.string.ide_transfer_busy));
    }
    private void startProjectTransfer(IdeProjectTransferTask task) {
        if (busy) return;
        cancelAutomaticCompletion(); cancelAutomaticSignature();
        session.projectTransfer = task; busy = true;
        if (editor != null) editor.setEditable(false);
        task.start(); tickProjectTransfer();
    }
    private void tickProjectTransfer() {
        if (isFinishing() || isDestroyed() || !automaticResumed) return;
        IdeProjectTransferTask task = session.projectTransfer;
        if (task == null) {
            if (!busy && session.recoverProjectTransfers) {
                session.recoverProjectTransfers = false;
                startProjectTransfer(new IdeProjectTransferTask(this, workspace, IdeProjectTransferTask.Kind.RECOVER, null, null, null));
                return;
            }
            if (!busy && session.confirmProjectExport != null && projectExportDialog == null) {
                try { requestProjectExport(workspace.project(session.confirmProjectExport)); }
                catch (IOException error) { session.confirmProjectExport = null; fail(error); }
                return;
            }
            if (session.requestedProjectExport != null && !busy && session.projectClose == null) {
                try {
                    File requested = workspace.project(session.requestedProjectExport);
                    session.requestedProjectExport = null;
                    if (requested.equals(currentProject())) requestProjectExport(requested);
                } catch (IOException error) { session.requestedProjectExport = null; fail(error); }
            } else if (!busy && session.pendingProjectImportUri != null) showProjectImportName();
            return;
        }
        if (task.state == IdeProjectTransferTask.State.DONE) {
            if (projectTransferDialog != null) { projectTransferDialog.dismiss(); projectTransferDialog = null; }
            session.projectTransfer = null; busy = false; updateAgentEditorState();
            if (task.failure instanceof IdeProjectArchive.Failure
                    && ((IdeProjectArchive.Failure)task.failure).problem == IdeProjectArchive.Problem.EXISTS
                    && (task.kind == IdeProjectTransferTask.Kind.DIRECTORY || task.kind == IdeProjectTransferTask.Kind.ZIP)) {
                session.pendingProjectImportUri = task.sourceUri().toString();
                session.pendingProjectImportZip = task.kind == IdeProjectTransferTask.Kind.ZIP;
                session.pendingProjectImportName = task.name;
                showProjectImportName(); Toast.makeText(this, R.string.ide_transfer_exists, Toast.LENGTH_LONG).show();
                return;
            }
            boolean userCancelled = task.failure instanceof IdeProjectArchive.Failure
                && ((IdeProjectArchive.Failure)task.failure).problem == IdeProjectArchive.Problem.CANCELLED;
            if (userCancelled) Toast.makeText(this, R.string.ide_transfer_cancelled, Toast.LENGTH_SHORT).show();
            else if (task.failure != null) {
                new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                    .setTitle(R.string.ide_transfer_title).setMessage(IdeProjectTransferTask.message(this, task.failure))
                    .setPositiveButton(android.R.string.ok, null)
                    .setNeutralButton(R.string.ide_transfer_retry_cleanup, (dialog, which) -> startProjectTransfer(
                        new IdeProjectTransferTask(this, workspace, IdeProjectTransferTask.Kind.RECOVER, null, null, null))).show();
            } else if (task.kind == IdeProjectTransferTask.Kind.EXPORT && !task.cancelled)
                Toast.makeText(this, R.string.ide_exported, Toast.LENGTH_LONG).show();
            else if (task.kind == IdeProjectTransferTask.Kind.RECOVER && task.recovered > 0)
                Toast.makeText(this, R.string.ide_transfer_interrupted, Toast.LENGTH_LONG).show();
            if (task.result != null && (task.kind == IdeProjectTransferTask.Kind.DIRECTORY || task.kind == IdeProjectTransferTask.Kind.ZIP)) openProject(task.result);
            return;
        }
        if (task.state == IdeProjectTransferTask.State.READY) {
            if (projectTransferDialog != null) { projectTransferDialog.dismiss(); projectTransferDialog = null; }
            if (!task.pickerLaunched) {
                task.pickerLaunched = true;
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("application/zip").putExtra(Intent.EXTRA_TITLE, task.name + ".zip"), EXPORT_PROJECT);
                } catch (RuntimeException error) { task.failure = error; task.cancel(); }
            }
            return;
        }
        if (projectTransferDialog == null) {
            projectTransferProgress = text(14);
            projectTransferDialog = new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_transfer_title).setView(projectTransferProgress).setCancelable(false)
                .setNegativeButton(android.R.string.cancel, null).create();
            projectTransferDialog.show();
            TextView progress = projectTransferProgress;
            projectTransferDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE)
                .setOnClickListener(view -> { task.cancel(); progress.setText(R.string.ide_transfer_cleanup); });
        }
        int phase;
        switch (task.phase) {
            case "scan": phase = R.string.ide_transfer_scan; break;
            case "import": phase = R.string.ide_transfer_import; break;
            case "export": phase = R.string.ide_transfer_export; break;
            case "verify": phase = R.string.ide_transfer_verify; break;
            case "write": phase = R.string.ide_transfer_write; break;
            default: phase = task.kind == IdeProjectTransferTask.Kind.RECOVER ? R.string.ide_transfer_cleanup : R.string.ide_transfer_read;
        }
        projectTransferProgress.setText(task.cancelled ? getString(R.string.ide_transfer_cleanup) : getString(R.string.ide_transfer_progress,
            getString(phase), task.entries, android.text.format.Formatter.formatShortFileSize(this, task.bytes)));
    }
    private static void copy(InputStream in, OutputStream out, long[] budget, long max) throws IOException {
        byte[] buffer = new byte[32768]; int n;
        while ((n = in.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new IOException("Cancelled");
            budget[0] += n; if (budget[0] > max) throw new IOException("Import exceeds 2 GiB"); out.write(buffer, 0, n);
        }
    }
    private void afterDiscard(Runnable action) {
        if (busy) return;
        captureDocument();
        if (session.dirty()) {
            new FrostedDialogBuilder(this, R.style.ThemeOverlay_TermuxLocalGames_Dialog).setMessage(R.string.ide_unsaved)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    session.discard();
                    IdeEditorSession.Document active = session.documents.get(session.active);
                    if (editor != null && active != null && active.dependencySource == null) editor.setText(savedText);
                    action.run();
                })
                .setNegativeButton(android.R.string.cancel, null).show();
        } else action.run();
    }
    private interface Work<T> { T run() throws Exception; }
    private interface Done<T> { void accept(T result); }
    private <T> void background(Work<T> task, Done<T> done) {
        background(task, done, this::fail);
    }
    private <T> void background(Work<T> task, Done<T> done, Done<Exception> failed) {
        cancelAutomaticCompletion();
        cancelAutomaticSignature();
        if (busy) return; busy = true;
        io.execute(() -> {
            try { T result = task.run(); handler.post(() -> { busy = false; if (!isFinishing() && !isDestroyed()) done.accept(result); }); }
            catch (Exception e) { handler.post(() -> { busy = false; if (!isFinishing() && !isDestroyed()) failed.accept(e); }); }
        });
    }
    private EditText input(String hint, String value) { EditText input = new EditText(this); input.setSingleLine(); input.setHint(hint); input.setText(value); return input; }
    private TextView text(int sp) { TextView view = new TextView(this); view.setTextSize(sp); view.setPadding(dp(12), dp(8), dp(12), dp(8)); view.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.local_games_on_surface)); return view; }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private String failureMessage(Exception e) { return e instanceof IdeProjectModelStore.StaleModelException ? getString(R.string.ide_model_stale)
        : e instanceof java.util.concurrent.TimeoutException ? getString(R.string.ide_operation_timeout)
        : e instanceof IdeLaunchTargets.MissingApplicationIdException ? getString(R.string.ide_launch_missing_id)
        : e instanceof IdeInstalledApp.UnavailableException ? getString(R.string.ide_launch_unavailable)
        : e instanceof IdeTaskLogExport.RunningException ? getString(R.string.ide_log_export_running)
        : e instanceof IdeTaskLogExport.UnavailableException ? getString(R.string.ide_log_export_unavailable)
        : e instanceof IdeTaskLogExport.CapacityException ? getString(R.string.ide_log_export_capacity)
        : e.getMessage() == null ? getString(R.string.ide_io_error) : e.getMessage(); }
    private void fail(Exception e) { Toast.makeText(this, failureMessage(e), Toast.LENGTH_LONG).show(); }
}
