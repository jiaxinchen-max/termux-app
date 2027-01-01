package com.termux.ui.wine.activity;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.termux.ui.R;
import com.termux.ui.activity.FrostedDialogBuilder;
import com.termux.ui.activity.FrostedMenuRow;
import com.termux.ui.activity.GamesHelpDialog;
import com.termux.ui.activity.RuntimeComponentVersionsActivity;
import com.termux.ui.activity.RuntimeComponentVersionsView;
import com.termux.ui.api.RuntimeComponentVariant;
import com.termux.ui.api.LocalGames;
import com.termux.ui.components.index.ComponentIndex;
import com.termux.ui.components.index.ComponentIndexParser;
import com.termux.ui.data.FileCustomRuntimeComponentRepository;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.domain.LaunchExecutionMode;
import com.termux.ui.wine.api.RuntimeWarmup;
import com.termux.ui.wine.artwork.WineWallpaperStore;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.data.RuntimeProfileRepository;
import com.termux.ui.wine.data.RuntimeProfileEditDraft;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.GameContainer;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.RuntimeProfilePresets;
import com.termux.ui.wine.domain.RuntimeProfileDiff;
import com.termux.ui.wine.domain.RuntimeTranslator;
import com.termux.ui.wine.domain.WineDllOverrides;
import com.termux.ui.wine.importer.LaunchArguments;
import com.termux.ui.wine.importer.GameLaunchPaths;
import com.termux.ui.wine.importer.GameWorkingDirectory;
import com.termux.ui.wine.runtime.GameContainerProfileResolver;
import com.termux.ui.wine.runtime.HangoverEmulationMode;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A game-bound runtime parameter editor. It intentionally owns only launch selections for this
 * game; package installation and shared GLIBC runtime management remain in the engine screen.
 */
public final class GameRuntimeOptionsView extends LinearLayout {

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(runnable ->
        new Thread(runnable, "GamesRuntimeOptionsIo"));
    private RuntimeProfileRepository profileRepository;
    private FileGameRepository gameRepository;
    private FileCustomRuntimeComponentRepository customComponents;
    @Nullable private ComponentIndex componentIndex;
    private GameStoragePaths paths;
    private List<CustomRuntimeComponent> customEntries = Collections.emptyList();
    private List<RuntimeComponentVariant> installedVariants = Collections.emptyList();
    private LinearLayout content;
    private TextView title;
    private TextView backendSubtitle;
    private FrameLayout navigationRoot;
    private LinearLayout editorContent;
    private RuntimeComponentVersionsView componentBrowser;
    private Intent browserRequest;
    private Bundle browserState;
    private LinearLayout header;
    private ProgressBar progress;
    private LinearLayout progressHost;
    private ScrollView optionsScroll;
    private ExtendedFloatingActionButton saveFab;
    private FrameLayout.LayoutParams saveFabParams;
    private int saveFabInsetEnd;
    private int saveFabInsetBottom;
    private float lastDensity;
    private final String gameId;
    private final Listener listener;
    private Game game;
    private Game gameBaseline;
    private RuntimeProfile baseline;
    private Page page = Page.ROOT;
    private Page choiceParent = Page.ROOT;
    private String choiceKey;
    private String coreKey;
    private boolean[] pendingCores;
    private final Map<String, ChoicePage> choices = new LinkedHashMap<>();
    private Bundle pageScroll = new Bundle();
    private String renderedRoute;
    private boolean restoringScroll;

    /** Rebuilt from the parent on every render; only stable keys enter saved state. */
    private static final class ChoicePage {
        final String title;
        final String[] values;
        final int checked;
        final IndexCallback callback;
        ChoicePage(String title, String[] values, int checked, IndexCallback callback) {
            this.title = title; this.values = values; this.checked = checked; this.callback = callback;
        }
    }
    private boolean destroyed;
    private boolean saving;
    private boolean repairingFonts;
    private boolean importingWallpaper;
    @Nullable private Uri pendingWallpaper;
    private boolean validatingDirectory;
    private AlertDialog directoryDialog;
    private AlertDialog fontRepairProgress;
    private Intent restoredComponentSelection;
    private Bundle restoredDraft;
    @Nullable private Boolean virtualDesktopDraft;
    @Nullable private RuntimeProfileEditDraft editSource;
    @Nullable private String loadFailure;

    private enum Page {
        ROOT, GENERAL, BASE, WINE, LIBRARIES, ENVIRONMENT, FOLDERS, ADVANCED, GRAPHICS, TURNIP_ZINK, VIRGL, DIRECTX, CHOICE, CORES
    }

    public interface Listener {
        void onRuntimeOptionsClosed();
        default void onImportDiscarded() { onRuntimeOptionsClosed(); }
        /** Called instead of {@link #onRuntimeOptionsClosed()} after a successful Save --
         *  hosts should navigate to the Library tab and, if {@code warmupTaskId} is non-null,
         *  surface that task's live setup console there. */
        void onRuntimeOptionsSaved(@Nullable String warmupTaskId, boolean rootfs);
        /** Embedded hosts disable actions while runtime settings contain unsaved changes. */
        default void onRuntimeOptionsChanged() {}
        default void onPickWallpaper() {}
    }

    public GameRuntimeOptionsView(Context context, String gameId, Listener listener) {
        super(context);
        this.gameId = gameId;
        this.listener = listener;
        this.paths = new GameStoragePaths(getContext().getFilesDir());
        com.termux.ui.wine.importer.GameImportDrafts drafts =
            new com.termux.ui.wine.importer.GameImportDrafts(getContext().getFilesDir());
        gameRepository = gameId == null || gameId.trim().isEmpty() ? new FileGameRepository(paths.getLibraryDirectory()) : drafts.editingGames(gameId);
        profileRepository = gameId == null || gameId.trim().isEmpty() ? new FileRuntimeProfileRepository(paths.getProfilesDirectory()) : drafts.editingProfiles(gameId);
        customComponents = new FileCustomRuntimeComponentRepository(
            paths.getCustomRuntimeComponentsDirectory());
        addView(createContent(), new LinearLayout.LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        if (gameId == null || gameId.trim().isEmpty()) {
            close();
            return;
        }
        load();
    }

    private View createContent() {
        FrameLayout root = new FrameLayout(getContext());
        navigationRoot = root;
        root.setBackgroundColor(color(R.color.local_games_background));

        LinearLayout innerContent = new LinearLayout(getContext());
        editorContent = innerContent;
        innerContent.setOrientation(LinearLayout.VERTICAL);

        header = new LinearLayout(getContext());
        header.setGravity(Gravity.CENTER_VERTICAL);
        // Same height and title size as every games toolbar; arrow and title share one centre line.
        header.setPadding(dp(4), 0, dp(4), 0);
        header.setMinimumHeight(getResources().getDimensionPixelSize(R.dimen.local_games_toolbar_height));
        lastDensity = getResources().getDisplayMetrics().density;
        int touchMin = getResources().getDimensionPixelSize(R.dimen.local_game_runtime_touch_min);
        ImageView back = new ImageView(getContext());
        back.setImageResource(R.drawable.local_games_ic_back);
        back.setImageTintList(android.content.res.ColorStateList.valueOf(color(R.color.local_games_on_surface)));
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setContentDescription(getContext().getString(
            androidx.appcompat.R.string.abc_action_bar_up_description));
        header.addView(back, new LinearLayout.LayoutParams(touchMin, touchMin));
        back.setOnClickListener(view -> navigateBack());
        title = text(s(R.string.local_game_runtime_title_default), 20, R.color.local_games_on_surface);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setIncludeFontPadding(false);
        title.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleBlock = new LinearLayout(getContext());
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        titleBlock.addView(title);
        backendSubtitle = text("", 12, R.color.local_games_on_surface_secondary);
        backendSubtitle.setVisibility(View.GONE);
        titleBlock.addView(backendSubtitle);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0,
            LinearLayout.LayoutParams.WRAP_CONTENT, 1);
        titleParams.setMarginStart(dp(8));
        header.addView(titleBlock, titleParams);
        // The same "?" help action every games toolbar has (icon, description, GamesHelpDialog).
        ImageView help = new ImageView(getContext());
        help.setImageResource(R.drawable.local_games_ic_help);
        help.setImageTintList(android.content.res.ColorStateList.valueOf(color(R.color.local_games_on_surface)));
        help.setScaleType(ImageView.ScaleType.CENTER);
        help.setContentDescription(getContext().getString(R.string.local_games_help));
        help.setOnClickListener(view -> GamesHelpDialog.show(getContext(),
            R.string.local_games_runtime_options_help_title,
            R.string.local_games_runtime_options_help));
        header.addView(help, new LinearLayout.LayoutParams(touchMin, touchMin));
        innerContent.addView(header);

        progress = new ProgressBar(getContext());
        progressHost = new LinearLayout(getContext());
        progressHost.setGravity(Gravity.CENTER);
        progressHost.addView(progress);
        innerContent.addView(progressHost, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        optionsScroll = new ScrollView(getContext());
        optionsScroll.setFillViewport(true);
        content = new LinearLayout(getContext());
        content.setOrientation(LinearLayout.VERTICAL);
        // Same horizontal inset as the Settings page menu (activity_local_games.xml).
        int pageInset = getResources().getDimensionPixelSize(R.dimen.local_games_page_horizontal_padding);
        // The bottom padding keeps the last row scrollable above the extended Save FAB, in
        // embedded and standalone use alike.
        content.setPadding(pageInset, dp(8), pageInset,
            getResources().getDimensionPixelSize(R.dimen.local_game_runtime_save_bar_clearance));
        optionsScroll.setClipToPadding(false);
        optionsScroll.addView(content);
        optionsScroll.setVisibility(View.GONE);
        innerContent.addView(optionsScroll, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        root.addView(innerContent, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Always-visible shortcut so a change made several sub-pages deep (e.g. Common's Wine
        // package) can be saved without first navigating back to Page.ROOT to reach the
        // Discard/Cancel/Save dialog -- see navigateBack(). Shares saveAndFinish() verbatim, so
        // its save-then-leave behavior matches that dialog's "Save" button exactly.
        saveFab = new ExtendedFloatingActionButton(getContext());
        saveFab.setText(R.string.local_game_runtime_save);
        saveFab.setMinimumHeight(touchMin);
        saveFab.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
            color(R.color.local_games_primary)));
        saveFab.setTextColor(color(R.color.local_games_on_primary));
        // Matte like the rest of the page: no elevation shadow and no state-list animator (which
        // would raise the FAB's elevation/translationZ on press and hover).
        saveFab.setStateListAnimator(null);
        saveFab.setElevation(0f);
        saveFab.setTranslationZ(0f);
        saveFab.setVisibility(View.GONE);
        saveFab.setOnClickListener(view -> {
            saveAndFinish();
        });
        saveFabParams = new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        saveFabParams.gravity = Gravity.BOTTOM | Gravity.END;
        applySaveFabMargins();
        root.addView(saveFab, saveFabParams);
        // Keep the FAB clear of the gesture bar / navigation bar when the window is laid out
        // behind them; the system delivers no insets (and nothing changes) when it already fits.
        ViewCompat.setOnApplyWindowInsetsListener(saveFab, (target, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                | WindowInsetsCompat.Type.displayCutout());
            saveFabInsetEnd = bars.right;
            saveFabInsetBottom = bars.bottom;
            applySaveFabMargins();
            return insets;
        });
        ViewCompat.requestApplyInsets(saveFab);

        return root;
    }

    private void load() {
        loadFailure = null;
        progressHost.setVisibility(View.VISIBLE);
        optionsScroll.setVisibility(View.GONE);
        ioExecutor.execute(() -> {
            try {
                com.termux.ui.wine.api.ActiveWineInstallation installation =
                    com.termux.ui.wine.api.ActiveWineInstallation.find(getContext().getFilesDir(), gameId);
                if (installation != null) {
                    post(() -> {
                        if (!destroyed) listener.onRuntimeOptionsSaved(installation.taskId, installation.rootfs);
                    });
                    return;
                }
                // Decode ownership before any process/prefix operation. Launch fields may be invalid.
                RuntimeProfileEditDraft source = ((FileRuntimeProfileRepository) profileRepository).openEditDraft(gameId);
                com.termux.ui.wine.runtime.RuntimeEditingStop.game(getContext().getFilesDir(),
                    LocalGames.requireHost(getContext()), gameId);
                try (InputStream input = getContext().getAssets().open("termux-app-packages/index-v1.json")) {
                    componentIndex = new ComponentIndexParser().parse(input);
                }
                Optional<Game> foundGame = gameRepository.find(gameId);
                if (!foundGame.isPresent()) throw new IOException("game_not_found");
                RuntimeProfile loaded = source.getOriginalProfile().orElse(null);
                List<CustomRuntimeComponent> entries = customComponents.list();
                List<RuntimeComponentVariant> variants = new ArrayList<>();
                for (CustomRuntimeComponent.Kind kind : CustomRuntimeComponent.Kind.values()) {
                    variants.addAll(LocalGames.requireHost(getContext()).listInstalledRuntimeComponentVariants(kind, source.getBinding().getRuntimeBackendType()));
                }
                post(() -> {
                    if (destroyed) return;
                    game = foundGame.get();
                    gameBaseline = game;
                    editSource = source;
                    baseline = loaded;
                    restoreEditorDraft();
                    applyRestoredDraft();
                    if (virtualDesktopDraft != null) setVirtualDesktopEnabled(virtualDesktopDraft);
                    customEntries = entries;
                    installedVariants = variants;
                    progressHost.setVisibility(View.GONE);
                    optionsScroll.setVisibility(View.VISIBLE);
                    saveFab.setVisibility(View.VISIBLE);
                    render();
                    if (restoredComponentSelection != null) {
                        Intent pending = restoredComponentSelection;
                        restoredComponentSelection = null;
                        restoreComponentSelection(pending);
                    }
                    if (pendingWallpaper != null) selectWallpaper(pendingWallpaper);
                });
            } catch (IOException | RuntimeException error) {
                post(() -> {
                    if (!destroyed) {
                        loadFailure = safeLoadFailure(error);
                        progressHost.setVisibility(View.GONE);
                        optionsScroll.setVisibility(View.VISIBLE);
                        render();
                    }
                });
            }
        });
    }

    private void render() {
        if (destroyed) return;
        if (loadFailure != null || editSource == null) { renderUnavailable(); return; }
        if (renderedRoute != null && !restoringScroll) pageScroll.putInt(renderedRoute, optionsScroll.getScrollY());
        content.removeAllViews();
        choices.clear();
        backendSubtitle.setText(getContext().getString(R.string.local_game_runtime_backend_subtitle,
            runtimeBackendLabel(editSource.getRuntimeBackendType())));
        backendSubtitle.setVisibility(View.VISIBLE);
        if (page == Page.CHOICE) renderChoicePage();
        else if (page == Page.CORES) renderCorePage();
        else renderPage(page);
        saveFab.setVisibility(page == Page.CORES || browserRequest != null ? View.GONE : View.VISIBLE);
        if (browserRequest != null && componentBrowser == null) showComponentBrowser();
        String route = routeKey();
        renderedRoute = route;
        int scrollY = pageScroll.getInt(route, 0);
        restoringScroll = true;
        optionsScroll.post(() -> {
            if (route.equals(renderedRoute)) {
                optionsScroll.scrollTo(0, scrollY);
                restoringScroll = false;
            }
        });
    }

    private static String safeLoadFailure(Throwable error) {
        String message = error.getMessage();
        return message != null && message.matches("[A-Za-z0-9_.:-]{1,200}")
            ? message : "runtime_profile_unreadable";
    }

    private void renderUnavailable() {
        content.removeAllViews();
        pageTitle(game == null ? s(R.string.local_game_runtime_title_default)
            : getContext().getString(R.string.local_game_runtime_title_root, game.getName()));
        backendSubtitle.setVisibility(View.GONE);
        saveFab.setVisibility(View.GONE);
        addHint(getContext().getString(R.string.local_game_profile_repair_unavailable,
            loadFailure == null ? "runtime_profile_missing" : loadFailure));
        addRow(s(R.string.local_game_profile_repair_retry), "", true, view -> {
            restoredDraft = null;
            virtualDesktopDraft = null;
            restoredComponentSelection = null;
            page = Page.ROOT;
            editSource = null;
            load();
        });
    }

    private void saveEditorState(Bundle state) {
        if (editSource == null) return;
        state.putString("editSourceToken", editSource.sourceToken());
        Bundle fields = new Bundle();
        for (String field : editSource.fields()) {
            String value = editSource.get(field);
            if (value != null) fields.putString(field, value);
        }
        state.putBundle("draftFields", fields);
        state.putBundle("draftEnvironment", mapBundle(editSource.getEnvironment()));
    }

    private void restoreEditorDraft() {
        if (restoredDraft == null || editSource == null || !restoredDraft.containsKey("editSourceToken")) return;
        if (!editSource.sourceToken().equals(restoredDraft.getString("editSourceToken"))) {
            loadFailure = "runtime_profile_edit_conflict";
            return;
        }
        Bundle environment = restoredDraft.getBundle("draftEnvironment");
        if (environment != null) {
            Map<String, String> entries = new LinkedHashMap<>();
            for (String key : environment.keySet()) entries.put(key, environment.getString(key));
            editSource.setEnvironment(entries);
        }
        Bundle fields = restoredDraft.getBundle("draftFields");
        if (fields != null) for (String field : editSource.fields())
            if (fields.containsKey(field)) editSource.set(field, fields.getString(field));
    }

    private boolean isHangover() {
        return editSource.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT
            && editSource.getWinePackage().startsWith("rootfs_hangover_");
    }

    private void addFieldError(String field) {
        String error = editSource.fieldError(field);
        if (error != null) {
            TextView hint = text(error.equals("required") ? s(R.string.local_game_profile_repair_required) : error,
                13, R.color.local_games_on_surface_secondary);
            hint.setTag("field-error:" + field);
            hint.setPadding(dp(4), dp(2), dp(4), dp(8));
            content.addView(hint);
        }
    }

    private void renderPage(Page target) {
        switch (target) {
            case GENERAL: renderGeneral(); break;
            case BASE: renderBase(); break;
            case WINE: renderWine(); break;
            case LIBRARIES: renderLibraries(); break;
            case FOLDERS: renderFolders(); break;
            case ADVANCED: renderAdvanced(); break;
            case ENVIRONMENT: renderEnvironment(); break;
            case GRAPHICS: renderGraphicsFamily(); break;
            case TURNIP_ZINK: renderTurnipZinkFamily(); break;
            case VIRGL: renderVirglFamily(); break;
            case DIRECTX: renderDxFamily(); break;
            default: renderRoot();
        }
    }

    private String routeKey() {
        return page.name() + (page == Page.CHOICE ? ":" + choiceParent.name() + ":" + choiceKey
            : page == Page.CORES ? ":" + coreKey : "");
    }

    private void renderChoicePage() {
        // Recreate options and callbacks from current profile data after a configuration change.
        renderPage(choiceParent);
        ChoicePage selection = choices.get(choiceKey);
        content.removeAllViews();
        if (selection == null) {
            page = choiceParent;
            renderPage(page);
            return;
        }
        pageTitle(selection.title);
        for (int index = 0; index < selection.values.length; index++) {
            final int which = index;
            FrostedMenuRow.addChoice(getContext(), content, selection.values[index], null,
                index == selection.checked, view -> {
                    selection.callback.choose(which);
                    page = choiceParent;
                    render();
                });
        }
    }

    private void renderCorePage() {
        if (!"GAMES_CPU_CORES".equals(coreKey) && !"GAMES_CPU_CORES_32".equals(coreKey)) {
            page = Page.ADVANCED;
            renderAdvanced();
            return;
        }
        int count = Math.max(1, Runtime.getRuntime().availableProcessors());
        if (pendingCores == null || pendingCores.length != count) pendingCores = selectedCores(option(coreKey), count);
        pageTitle(s("GAMES_CPU_CORES_32".equals(coreKey)
            ? R.string.local_game_runtime_advanced_cpu_cores_32 : R.string.local_game_runtime_advanced_cpu_cores));
        for (int index = 0; index < count; index++) {
            final int core = index;
            FrostedMenuRow.addToggle(getContext(), content, "CPU" + core, null, pendingCores[core],
                true, (button, checked) -> pendingCores[core] = checked);
        }
        addRow(s(R.string.local_game_runtime_env_apply), "", true, view -> {
            setOption(coreKey, selectedCoreList(pendingCores));
            pendingCores = null;
            page = Page.ADVANCED;
            render();
        });
    }

    private void renderRoot() {
        pageTitle(getContext().getString(R.string.local_game_runtime_title_root, game.getName()));
        addMenu(s(R.string.local_game_runtime_menu_general), workingDirectoryDisplay() + " · " + executableDisplay(), Page.GENERAL);
        addComponentVersionRow(s(R.string.local_game_runtime_common_wine_package), CustomRuntimeComponent.Kind.WINE,
            editSource.getWinePackage(), lockedRootfsTranslator());
        if (isHangover()) {
            HangoverEmulationMode[] modes = HangoverEmulationMode.values();
            int selectedMode = -1;
            try {
                String mode = option(HangoverEmulationMode.ENVIRONMENT_KEY);
                if (mode.isEmpty()) selectedMode = 0;
                else for (int i = 0; i < modes.length; i++)
                    if (modes[i].getStorageValue().equals(mode)) selectedMode = i;
            }
            catch (IllegalArgumentException invalidMode) {
                // Show no selection so a manually edited invalid value can be corrected here.
            }
            addChoice("hangover", s(R.string.local_game_runtime_hangover_emulator), labels("WowBox64", "FEX"),
                selectedMode, which ->
                    setOption(HangoverEmulationMode.ENVIRONMENT_KEY, modes[which].getStorageValue()));
            addReadOnly(s(R.string.local_game_runtime_hangover_64bit), "FEX (ARM64EC)");
        }
        addMenu(s(R.string.local_game_runtime_menu_common), resolutionLabel(editSource.getResolution()) + " · "
            + componentLabel(editSource.getGraphicsDriver()) + " · " + componentLabel(editSource.getDxWrapper()), Page.BASE);
        addMenu(s(R.string.local_game_runtime_menu_wine), s(R.string.local_game_runtime_menu_wine_summary), Page.WINE);
        addMenu(s(R.string.local_game_runtime_menu_libraries),
            s(R.string.local_game_runtime_menu_libraries_summary), Page.LIBRARIES);
        Map<String, String> environment = editSource.getEnvironment();
        int environmentCount = environment.size() - (environment.containsKey(WineDllOverrides.KEY) ? 1 : 0);
        addMenu(s(R.string.local_game_runtime_menu_environment), environmentCount == 0
            ? s(R.string.local_game_runtime_env_none)
            : getResources().getQuantityString(R.plurals.local_game_runtime_env_count,
                environmentCount, environmentCount), Page.ENVIRONMENT);
        addMenu(s(R.string.local_game_runtime_menu_folders), s(R.string.local_game_runtime_menu_folders_summary), Page.FOLDERS);
        addMenu(s(R.string.local_game_runtime_menu_advanced), s(R.string.local_game_runtime_menu_advanced_summary), Page.ADVANCED);
    }

    private void renderGeneral() {
        pageTitle(s(R.string.local_game_runtime_menu_general));
        addEdit(s(R.string.local_game_runtime_general_game_name), game.getName(), false, value -> {
            String trimmed = value.trim();
            if (!trimmed.isEmpty()) game = game.withLaunchDetails(trimmed,
                game.getWorkingDirectory(), game.getArguments());
            listener.onRuntimeOptionsChanged();
        });
        String rootDisplay = Uri.parse(game.getRootUri()).getPath();
        if (canEditRoot()) {
            addRow(s(R.string.local_game_runtime_general_root_dir), rootDisplay, true,
                view -> editDirectory(true));
        }
        addRow(s(R.string.local_game_runtime_general_working_dir), workingDirectoryDisplay(), true,
            view -> editDirectory(false));
        addEdit(s(R.string.local_game_runtime_general_launch_args), LaunchArguments.format(game.getArguments()), false, value -> {
            try {
                game = game.withLaunchDetails(game.getName(), game.getWorkingDirectory(),
                    LaunchArguments.parse(value));
                listener.onRuntimeOptionsChanged();
            } catch (IllegalArgumentException error) {
                Toast.makeText(getContext(), R.string.local_game_runtime_general_launch_args_invalid,
                    Toast.LENGTH_LONG).show();
            }
        });
        addReadOnly(s(R.string.local_game_runtime_general_executable), executableDisplay());
    }

    private String executableDisplay() {
        if (game.isNativeDesktop()) return s(R.string.local_game_native_desktop_title);
        return game.isWineFileBrowser() ? s(R.string.local_game_wine_file_browser) : game.getExecutable();
    }

    private File resolvedGameRoot() throws IOException {
        return resolvedGameRoot(game);
    }

    private File resolvedGameRoot(Game snapshot) throws IOException {
        com.termux.ui.wine.api.ResolvedGameDirectory resolved =
            LocalGames.requireHost(getContext()).resolveGameDirectory(snapshot.getRootUri());
        if (!resolved.isResolved()) throw new IOException("game_directory_unavailable");
        return new File(resolved.getPath());
    }

    private boolean canEditRoot() {
        return !game.isWineFileBrowser() && !game.isNativeDesktop()
            && "file".equals(Uri.parse(game.getRootUri()).getScheme());
    }

    private void editDirectory(boolean rootDirectory) {
        if (saving || directoryDialog != null || (rootDirectory && !canEditRoot())) return;
        EditText input = new EditText(getContext());
        input.setText(rootDirectory ? Uri.parse(game.getRootUri()).getPath() : workingDirectoryDisplay());
        input.setTextColor(color(R.color.local_games_on_surface));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setSingleLine(true);
        AlertDialog dialog = new FrostedDialogBuilder(getContext(), R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(rootDirectory ? R.string.local_game_runtime_general_root_dir
                : R.string.local_game_runtime_general_working_dir)
            .setView(scrollable(input))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.local_game_runtime_env_apply, null)
            .create();
        directoryDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (directoryDialog == dialog) {
                directoryDialog = null;
                validatingDirectory = false;
                listener.onRuntimeOptionsChanged();
            }
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (validatingDirectory) return;
            String value = input.getText().toString().trim();
            Game snapshot = game;
            validatingDirectory = true;
            input.setError(null);
            input.setEnabled(false);
            dialog.setCancelable(false);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            saveFab.setEnabled(false);
            listener.onRuntimeOptionsChanged();
            ioExecutor.execute(() -> {
                Game updated = null;
                Exception failure = null;
                try {
                    File originalRoot = resolvedGameRoot(snapshot);
                    if (rootDirectory) {
                        if (value.isEmpty() || !new File(value).isAbsolute()) {
                            throw new IOException("game_root_requires_absolute_path");
                        }
                        File candidate = new File(value).getCanonicalFile();
                        if (!candidate.isDirectory()) throw new IOException("game_root_missing");
                        com.termux.ui.wine.api.ResolvedGameDirectory resolved =
                            LocalGames.requireHost(getContext()).resolveGameDirectory(Uri.fromFile(candidate).toString());
                        if (!resolved.isResolved()) throw new IOException("game_root_unreadable");
                        updated = GameLaunchPaths.rebase(snapshot, originalRoot, new File(resolved.getPath()));
                    } else {
                        String relative = GameWorkingDirectory.relative(originalRoot, value);
                        updated = snapshot.withLaunchDetails(snapshot.getName(), relative, snapshot.getArguments());
                    }
                } catch (IOException | RuntimeException error) {
                    failure = error;
                }
                Game result = updated;
                Exception error = failure;
                post(() -> {
                    if (destroyed || directoryDialog != dialog || !dialog.isShowing()) return;
                    validatingDirectory = false;
                    saveFab.setEnabled(!saving);
                    input.setEnabled(true);
                    dialog.setCancelable(true);
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                    if (error != null || game != snapshot) {
                        input.setError(directoryError(error));
                        input.requestFocus();
                        listener.onRuntimeOptionsChanged();
                        return;
                    }
                    game = result;
                    dialog.dismiss();
                    render();
                    listener.onRuntimeOptionsChanged();
                });
            });
        });
    }

    private String directoryError(@Nullable Exception error) {
        String code = error == null ? "" : error.getMessage();
        if ("game_working_directory_outside_root".equals(code)) {
            return s(canEditRoot() ? R.string.local_game_directory_outside_root
                : R.string.local_game_directory_outside_authorized_root);
        }
        if ("game_root_excludes_launch_target".equals(code)) return s(R.string.local_game_root_excludes_target);
        if ("game_root_requires_absolute_path".equals(code)) return s(R.string.local_game_root_requires_absolute_path);
        if ("game_root_missing".equals(code) || "game_working_directory_missing".equals(code)) {
            return s(R.string.local_game_directory_missing);
        }
        if ("invalid_game_working_directory".equals(code)) return s(R.string.local_game_directory_invalid);
        if ("game_executable_unreadable".equals(code)) return s(R.string.local_game_executable_unreadable);
        return s(R.string.local_game_directory_unavailable);
    }

    private String workingDirectoryDisplay() {
        try {
            return com.termux.ui.wine.importer.GameWorkingDirectory.display(resolvedGameRoot(), game.getWorkingDirectory());
        } catch (IOException error) {
            return s(R.string.local_game_import_working_directory_missing);
        }
    }

    private String runtimeBackendLabel(GameRuntimeBackendType type) {
        return getContext().getString(type == GameRuntimeBackendType.ROOTFS_PROOT
            ? R.string.local_game_runtime_profile_backend_rootfs
            : R.string.local_game_runtime_profile_backend_glibc);
    }

    private void renderBase() {
        pageTitle(s(R.string.local_game_runtime_menu_common));
        String[] resolutions = com.termux.ui.wine.runtime.WineDisplayPolicy.resolutions(
            editSource.getResolution(), getResources().getStringArray(com.termux.x11.R.array.displayResolution));
        String[] resolutionLabels = new String[resolutions.length];
        for (int i = 0; i < resolutions.length; i++) resolutionLabels[i] = resolutionLabel(resolutions[i]);
        addChoice("resolution", s(R.string.local_game_runtime_common_resolution), resolutionLabels,
            indexOf(resolutions, editSource.getResolution()), which -> {
            String value = resolutions[which];
            replace(editSource.getWinePackage(), editSource.getGraphicsDriver(), editSource.getDxWrapper(),
                editSource.getAudioDriver(), value, editSource.getBox64Preset(), editSource.getEnvironment(),
                editSource.getInputProfileId(), editSource.getLaunchExecutionMode());
        });
        addFieldError("resolution");
        if (com.termux.ui.wine.runtime.WineDisplayPolicy.NATIVE.equals(editSource.getResolution()))
            addReadOnly(s(R.string.local_game_runtime_common_resolution), s(R.string.wine_resolution_native_hint));
        boolean rootfs = editSource.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT;
        addRow(s(R.string.local_game_runtime_common_graphics_driver), componentLabel(editSource.getGraphicsDriver()), true,
            view -> { page = Page.GRAPHICS; render(); });
        addFieldError("graphicsDriver");
        addRow(s(R.string.local_game_runtime_common_dx), componentLabel(editSource.getDxWrapper()), true,
            view -> { page = Page.DIRECTX; render(); });
        addFieldError("dxWrapper");
        addComponentVersionRow(s(R.string.local_game_runtime_common_wine_package), CustomRuntimeComponent.Kind.WINE,
            editSource.getWinePackage(), rootfs ? lockedRootfsTranslator() : null);
        addChoice("audio", s(R.string.local_game_runtime_common_audio_driver), withCurrent(editSource.getAudioDriver(), "alsa", "pulseaudio"), editSource.getAudioDriver(),
            value -> replace(editSource.getWinePackage(), editSource.getGraphicsDriver(), editSource.getDxWrapper(),
                value, editSource.getResolution(), editSource.getBox64Preset(), editSource.getEnvironment(),
                editSource.getInputProfileId(), editSource.getLaunchExecutionMode()));
        addFieldError("audioDriver");
        addChoice("fps", s(R.string.local_game_runtime_common_show_fps),
            labels(s(R.string.local_game_runtime_common_off), s(R.string.local_game_runtime_common_on)), "1".equals(option("GAMES_SHOW_FPS")) ? 1 : 0,
            which -> setOption("GAMES_SHOW_FPS", which == 1 ? "1" : "0"));
        androidx.appcompat.widget.TooltipCompat.setTooltipText(content.getChildAt(content.getChildCount() - 1),
            s(R.string.local_game_runtime_common_show_fps_hint));
    }

    private void renderWine() {
        pageTitle(s(R.string.local_game_runtime_menu_wine));
        addChoice("language", s(R.string.local_game_runtime_wine_language), labels(
            s(R.string.local_game_runtime_wine_language_default),
            s(R.string.local_game_runtime_wine_language_english),
            s(R.string.local_game_runtime_wine_language_chinese)),
            localeChoiceIndex(option("GAMES_LOCALE")), which -> setOption("GAMES_LOCALE",
                new String[] { "", "en_US.UTF-8", "zh_CN.UTF-8" }[which]));
        addChoice("theme", s(R.string.local_game_runtime_wine_theme), labels(
            s(R.string.local_game_runtime_wine_theme_light),
            s(R.string.local_game_runtime_wine_theme_dark)),
            "dark".equalsIgnoreCase(option("GAMES_WINE_THEME")) ? 1 : 0, which -> setOption("GAMES_WINE_THEME", which == 0 ? "light" : "dark"));
        renderWallpaper();
        addChoice("font", s(R.string.local_game_runtime_wine_font), labels("Tahoma", "Arial", "Segoe UI"),
            choiceIndex(option("GAMES_WINE_FONT"), "Tahoma", "Arial", "Segoe UI"),
            which -> setOption("GAMES_WINE_FONT", labels("Tahoma", "Arial", "Segoe UI")[which]));
        if (editSource.getRuntimeBackendType() == GameRuntimeBackendType.GLIBC_TERMUX_BOX) {
            View repair = FrostedMenuRow.add(getContext(), content, s(R.string.wine_font_repair),
                "", 1, true, view -> confirmFontRepair());
            androidx.appcompat.widget.TooltipCompat.setTooltipText(repair, s(R.string.wine_font_repair_tooltip));
        }
        addChoice("dpi", "DPI", labels("96", "120", "144", "192"),
            choiceIndex(option("GAMES_WINE_DPI"), "96", "120", "144", "192"),
            which -> setOption("GAMES_WINE_DPI", labels("96", "120", "144", "192")[which]));
        addChoice("mouse", s(R.string.local_game_runtime_wine_mouse_overlay),
            labels(s(R.string.local_game_runtime_wine_mouse_disable),
                s(R.string.local_game_runtime_wine_mouse_force)),
            "force".equals(option("GAMES_MOUSE_WARP")) ? 1 : 0,
            which -> setOption("GAMES_MOUSE_WARP", which == 1 ? "force" : "disable"));
    }

    private void renderWallpaper() {
        String background = option(WineWallpaperStore.OPTION);
        String summary = importingWallpaper ? s(R.string.wine_wallpaper_importing)
            : background.isEmpty() ? s(R.string.wine_wallpaper_default)
            : WineWallpaperStore.isImported(background) ? s(R.string.wine_wallpaper_selected) : background;
        addRow(s(R.string.local_game_runtime_wine_background), summary, !isBusy(), view -> {
            if (isBusy()) return;
            new FrostedDialogBuilder(getContext(), R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.local_game_runtime_wine_background)
                .setItems(new String[]{s(R.string.wine_wallpaper_choose), s(R.string.wine_wallpaper_default)},
                    (dialog, which) -> {
                        if (which == 0) {
                            try { listener.onPickWallpaper(); }
                            catch (android.content.ActivityNotFoundException unavailable) {
                                Toast.makeText(getContext(), R.string.wine_wallpaper_import_failed, Toast.LENGTH_LONG).show();
                            }
                        } else {
                            setOption(WineWallpaperStore.OPTION, "");
                            render();
                        }
                    }).show();
        });
    }

    void selectWallpaper(@Nullable Uri image) {
        if (image == null || destroyed || loadFailure != null) return;
        if (editSource == null) {
            pendingWallpaper = image;
            return;
        }
        if (isBusy()) return;
        pendingWallpaper = image;
        importingWallpaper = true;
        saveFab.setEnabled(false);
        listener.onRuntimeOptionsChanged();
        render();
        String resolution = editSource.getResolution();
        ioExecutor.execute(() -> {
            String imported = null;
            try {
                imported = WineWallpaperStore.importImage(getContext(), image, resolution);
            } catch (IOException | RuntimeException error) {
                android.util.Log.w("GameRuntimeOptions", "Wallpaper import failed", error);
            }
            String result = imported;
            post(() -> {
                if (destroyed) return;
                pendingWallpaper = null;
                importingWallpaper = false;
                saveFab.setEnabled(true);
                if (result != null) setOption(WineWallpaperStore.OPTION, result);
                else {
                    listener.onRuntimeOptionsChanged();
                    Toast.makeText(getContext(), R.string.wine_wallpaper_import_failed, Toast.LENGTH_LONG).show();
                }
                render();
            });
        });
    }

    private void confirmFontRepair() {
        if (isBusy()) return;
        if (hasUnsavedChanges()) {
            Toast.makeText(getContext(), R.string.wine_font_repair_save_first, Toast.LENGTH_LONG).show();
            return;
        }
        new FrostedDialogBuilder(getContext(), R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.wine_font_repair)
            .setMessage(R.string.wine_font_repair_confirmation)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.wine_font_repair, (dialog, which) -> {
                repairingFonts = true;
                saveFab.setEnabled(false);
                listener.onRuntimeOptionsChanged();
                AlertDialog progressDialog = new FrostedDialogBuilder(getContext(),
                    R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                    .setMessage(R.string.wine_font_repair_running).setCancelable(false).show();
                fontRepairProgress = progressDialog;
                ioExecutor.execute(() -> {
                    Exception failure = null;
                    try { com.termux.ui.wine.api.WineFontRepair.repair(getContext(), gameId); }
                    catch (Exception error) { failure = error; }
                    Exception result = failure;
                    post(() -> {
                        progressDialog.dismiss();
                        fontRepairProgress = null;
                        repairingFonts = false;
                        if (destroyed) return;
                        saveFab.setEnabled(true);
                        listener.onRuntimeOptionsChanged();
                        new FrostedDialogBuilder(getContext(), R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                            .setMessage(result == null ? s(R.string.wine_font_repair_success)
                                : s(R.string.wine_font_repair_error) + "\n" + result.getMessage())
                            .setPositiveButton(android.R.string.ok, null).show();
                    });
                });
            }).show();
    }

    private void renderLibraries() {
        pageTitle(s(R.string.local_game_runtime_menu_libraries));
        addDllChoice("Direct3D", "GAMES_DLL_D3D");
        addDllChoice("DirectSound", "GAMES_DLL_DSOUND");
        addDllChoice("DirectMusic", "GAMES_DLL_DMUSIC");
        addDllChoice("DirectShow", "GAMES_DLL_DSHOW");
        addDllChoice("DirectPlay", "GAMES_DLL_DPLAY");
        addControllerDllChoice("DirectInput", "GAMES_DLL_DINPUT");
        addControllerDllChoice("XInput", "GAMES_DLL_XINPUT");
        renderCustomDllOverrides();
    }

    private void renderCustomDllOverrides() {
        Map<String, WineDllOverrides.Order> overrides;
        try {
            overrides = WineDllOverrides.parse(option(WineDllOverrides.KEY));
        } catch (IllegalArgumentException invalid) {
            addRow(s(R.string.local_game_runtime_dll_reset), s(R.string.local_game_runtime_dll_invalid_list),
                true, view -> new FrostedDialogBuilder(getContext(), R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                    .setMessage(R.string.local_game_runtime_dll_invalid_list)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.local_game_runtime_dll_reset, (dialog, which) ->
                        saveCustomDllOverrides(Collections.emptyMap())).show());
            addRow(s(R.string.local_game_runtime_dll_add), "", false, null);
            return;
        }
        for (Map.Entry<String, WineDllOverrides.Order> entry : overrides.entrySet()) {
            addRow(WineDllOverrides.displayName(entry.getKey()), s(customDllOrderLabel(entry.getValue())), true,
                view -> showCustomDllEditor(overrides, entry.getKey()));
        }
        addRow(s(R.string.local_game_runtime_dll_add), "", true, view -> showCustomDllEditor(overrides, null));
    }

    private void showCustomDllEditor(Map<String, WineDllOverrides.Order> overrides, @Nullable String original) {
        LinearLayout form = new LinearLayout(getContext());
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), 0, dp(20), 0);

        EditText nameInput = new EditText(getContext());
        nameInput.setSingleLine(true);
        nameInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        nameInput.setHint(R.string.local_game_runtime_dll_name);
        nameInput.setTextColor(color(R.color.local_games_on_surface));
        if (original != null) nameInput.setText(WineDllOverrides.displayName(original));
        form.addView(nameInput);
        form.addView(text(s(R.string.local_game_runtime_dll_order), 14, R.color.local_games_on_surface_secondary));

        RadioGroup choices = new RadioGroup(getContext());
        WineDllOverrides.Order initial = original == null
            ? WineDllOverrides.Order.NATIVE_BUILTIN : overrides.get(original);
        for (WineDllOverrides.Order order : WineDllOverrides.Order.values()) {
            RadioButton button = new RadioButton(getContext());
            button.setId(View.generateViewId());
            button.setTag(order);
            button.setText(customDllOrderLabel(order));
            button.setTextColor(color(R.color.local_games_on_surface));
            choices.addView(button);
            if (order == initial) choices.check(button.getId());
        }
        form.addView(choices);

        FrostedDialogBuilder builder = new FrostedDialogBuilder(getContext(), R.style.ThemeOverlay_TermuxLocalGames_Dialog);
        builder.setTitle(original == null ? R.string.local_game_runtime_dll_add : R.string.local_game_runtime_dll_edit)
            .setView(scrollable(form))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(original == null ? R.string.local_game_runtime_env_add_action
                : R.string.local_game_runtime_env_apply, null);
        if (original != null) builder.setNeutralButton(R.string.local_game_runtime_env_delete, (dialog, which) -> {
            Map<String, WineDllOverrides.Order> edited = new LinkedHashMap<>(overrides);
            edited.remove(original);
            saveCustomDllOverrides(edited);
        });
        AlertDialog dialog = builder.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String module;
            try {
                module = WineDllOverrides.normalizeName(nameInput.getText().toString());
            } catch (IllegalArgumentException invalid) {
                nameInput.setError(s(R.string.local_game_runtime_dll_invalid_name));
                return;
            }
            if (!module.equals(original) && overrides.containsKey(module)) {
                nameInput.setError(s(R.string.local_game_runtime_dll_duplicate));
                return;
            }
            WineDllOverrides.Order order = (WineDllOverrides.Order) choices
                .findViewById(choices.getCheckedRadioButtonId()).getTag();
            if (!WineDllOverrides.isAllowed(module, order, customDllUsesHangover())) {
                nameInput.setError(s(R.string.local_game_runtime_dll_hangover_order));
                return;
            }
            Map<String, WineDllOverrides.Order> edited = new LinkedHashMap<>(overrides);
            if (original != null && !original.equals(module)) edited.remove(original);
            edited.put(module, order);
            try {
                saveCustomDllOverrides(edited);
                dialog.dismiss();
            } catch (IllegalArgumentException invalid) {
                nameInput.setError(s(R.string.local_game_runtime_dll_cannot_save));
            }
        });
    }

    private void saveCustomDllOverrides(Map<String, WineDllOverrides.Order> overrides) {
        Map<String, String> environment = new LinkedHashMap<>(editSource.getEnvironment());
        if (overrides.isEmpty()) environment.remove(WineDllOverrides.KEY);
        else environment.put(WineDllOverrides.KEY, WineDllOverrides.encode(overrides));
        editSource.setEnvironment(environment);
        listener.onRuntimeOptionsChanged();
        render();
    }

    private boolean customDllUsesHangover() {
        if (isHangover()) return true;
        if (editSource.getRuntimeBackendType() != GameRuntimeBackendType.ROOTFS_PROOT) return false;
        for (CustomRuntimeComponent component : customEntries) {
            if (component.getId().equals(editSource.getWinePackage()))
                return component.getTranslator() == RuntimeTranslator.HANGOVER;
        }
        return false;
    }

    private int customDllOrderLabel(WineDllOverrides.Order order) {
        switch (order) {
            case BUILTIN: return R.string.local_game_runtime_dll_builtin;
            case NATIVE: return R.string.local_game_runtime_dll_native;
            case NATIVE_BUILTIN: return R.string.local_game_runtime_dll_native_first;
            default: throw new IllegalArgumentException("Unsupported DLL load order");
        }
    }

    private void addInputApiRepair(String field, int label) {
        if (editSource.fieldError(field) == null) return;
        addChoice(field, s(label), labels(s(R.string.local_game_runtime_common_off),
            s(R.string.local_game_runtime_common_on)), -1,
            which -> { editSource.set(field, which == 1 ? "true" : "false"); listener.onRuntimeOptionsChanged(); });
        addFieldError(field);
    }

    private void renderFolders() {
        pageTitle(s(R.string.local_game_runtime_menu_folders));
        addEdit("D:", option("GAMES_DRIVE_D"), false, value -> setOption("GAMES_DRIVE_D", value));
        addEdit("E:", option("GAMES_DRIVE_E"), false, value -> setOption("GAMES_DRIVE_E", value));
    }

    private void renderEnvironment() {
        pageTitle(s(R.string.local_game_runtime_page_environment));
        for (Map.Entry<String, String> entry : editSource.getEnvironment().entrySet()) {
            if (WineDllOverrides.KEY.equals(entry.getKey())) continue;
            addEnvironmentEntry(entry.getKey(), entry.getValue());
            addFieldError("environment:" + entry.getKey());
        }
        addRow(s(R.string.local_game_runtime_env_add_row), "", true, view -> showAddEnvironmentVariable());
    }

    private void addEnvironmentEntry(String key, String value) {
        addRow(key, value, true, view -> {
            EditText input = new EditText(getContext());
            input.setText(value);
            input.setSingleLine(false);
            input.setTextColor(color(R.color.local_games_on_surface));
            new FrostedDialogBuilder(getContext(), R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(key)
                .setView(scrollable(input))
                .setNegativeButton(R.string.local_game_runtime_env_delete, (dialog, which) -> {
                    setOption(key, "");
                    render();
                })
                .setNeutralButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.local_game_runtime_env_apply, (dialog, which) -> {
                    setOption(key, input.getText().toString());
                    render();
                })
                .show();
        });
    }

    private void showAddEnvironmentVariable() {
        LinearLayout form = new LinearLayout(getContext());
        form.setOrientation(LinearLayout.VERTICAL);
        int margin = dp(20);
        form.setPadding(margin, 0, margin, 0);
        EditText key = new EditText(getContext());
        key.setHint("NAME"); // the variable-name placeholder is an identifier format, not prose
        key.setSingleLine(true);
        key.setTextColor(color(R.color.local_games_on_surface));
        key.setHintTextColor(color(R.color.local_games_on_surface_secondary));
        form.addView(key);
        EditText value = new EditText(getContext());
        value.setHint(R.string.local_game_runtime_env_value_hint);
        value.setSingleLine(false);
        value.setTextColor(color(R.color.local_games_on_surface));
        value.setHintTextColor(color(R.color.local_games_on_surface_secondary));
        form.addView(value);
        new FrostedDialogBuilder(getContext(), R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.local_game_runtime_env_add_title)
            .setView(scrollable(form))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.local_game_runtime_env_add_action, (dialog, which) -> {
                String name = key.getText().toString().trim();
                String optionValue = value.getText().toString();
                if (WineDllOverrides.KEY.equals(name)) {
                    Toast.makeText(getContext(), R.string.local_game_runtime_dll_use_library, Toast.LENGTH_LONG).show();
                    return;
                }
                if (!name.matches("[A-Za-z_][A-Za-z0-9_]*") || optionValue.isEmpty()) {
                    Toast.makeText(getContext(), R.string.local_game_runtime_env_invalid,
                        Toast.LENGTH_LONG).show();
                    return;
                }
                setOption(name, optionValue);
                render();
            })
            .show();
    }

    private void addComponentVersionRow(String label, CustomRuntimeComponent.Kind kind, String current,
            @Nullable RuntimeTranslator locked) {
        addRow(label, componentLabel(current), true, view -> openVersions(kind, current, locked));
    }

    /** Applies the embedded browser selection only to the current editor draft. */
    public void restoreComponentSelection(Intent data) {
        if (editSource == null) { restoredComponentSelection = data; return; }
        try {
            GameRuntimeBackendType backend = GameRuntimeBackendType.fromStorageValue(
                data.getStringExtra(RuntimeComponentVersionsActivity.EXTRA_BACKEND));
            CustomRuntimeComponent.Kind kind = CustomRuntimeComponent.Kind.valueOf(
                data.getStringExtra(RuntimeComponentVersionsActivity.EXTRA_KIND));
            String id = data.getStringExtra(RuntimeComponentVersionsActivity.EXTRA_SELECTION_ID);
            if (id == null || backend != editSource.getRuntimeBackendType()) throw new IllegalArgumentException("component_scope_mismatch");
            switch (kind) {
                case WINE:
                    replace(id, editSource.getGraphicsDriver(), editSource.getDxWrapper(), editSource.getAudioDriver(),
                        editSource.getResolution(), editSource.getBox64Preset(), editSource.getEnvironment(), editSource.getInputProfileId(), editSource.getLaunchExecutionMode()); break;
                case DXVK: case VKD3D: case WINED3D:
                    selectDx(id); break;
                case VIRGL_HOST: setOption(com.termux.ui.wine.domain.OpenGLComponents.HOST_KEY, id); break;
                case ZINK: setOption(com.termux.ui.wine.domain.ZinkComponents.KEY, id); break;
                case TURNIP: case VIRGL_CLIENT: case VORTEK:
                    selectGraphics(id, false); break;
                case BOX64: setOption("GAMES_CUSTOM_BOX64_ID", id); break;
            }
            refreshComponentLabels(kind);
            render();
        } catch (RuntimeException error) {
            Toast.makeText(getContext(), getContext().getString(R.string.component_versions_failed,
                error.getMessage()), Toast.LENGTH_LONG).show();
        }
    }

    private void openVersions(CustomRuntimeComponent.Kind kind, String current,
            @Nullable RuntimeTranslator locked) {
        openVersions(kind, current, locked, null);
    }

    private void openVersions(CustomRuntimeComponent.Kind kind, String current,
            @Nullable RuntimeTranslator locked,
            @Nullable com.termux.ui.wine.domain.DxvkFamily family) {
        Intent intent = RuntimeComponentVersionsActivity.createSelectIntent(
            getContext(), kind, editSource.getRuntimeBackendType(), current, locked);
        if (family != null) intent.putExtra(RuntimeComponentVersionsActivity.EXTRA_DXVK_FAMILY, family.name());
        if (kind == CustomRuntimeComponent.Kind.ZINK)
            intent.putExtra(RuntimeComponentVersionsActivity.EXTRA_GRAPHICS_DRIVER, editSource.getGraphicsDriver());
        browserRequest = intent;
        browserState = null;
        showComponentBrowser();
    }

    private void showComponentBrowser() {
        if (componentBrowser != null || destroyed) return;
        try {
            componentBrowser = new RuntimeComponentVersionsView((ComponentActivity) getContext(),
                browserRequest, browserState, new RuntimeComponentVersionsView.Listener() {
                    public void onClosed() { closeComponentBrowser(); }
                    public void onSelected(Intent selection) {
                        closeComponentBrowser();
                        restoreComponentSelection(selection);
                    }
                });
            browserState = null;
            editorContent.setVisibility(View.GONE);
            saveFab.setVisibility(View.GONE);
            navigationRoot.addView(componentBrowser, new FrameLayout.LayoutParams(-1, -1));
        } catch (IllegalArgumentException error) {
            browserRequest = null;
            browserState = null;
            editorContent.setVisibility(View.VISIBLE);
            saveFab.setVisibility(page == Page.CORES ? View.GONE : View.VISIBLE);
            Toast.makeText(getContext(), getContext().getString(R.string.component_versions_failed,
                error.getMessage()), Toast.LENGTH_LONG).show();
        }
    }

    private void closeComponentBrowser() {
        if (componentBrowser != null) {
            componentBrowser.close();
            navigationRoot.removeView(componentBrowser);
            componentBrowser = null;
        }
        browserRequest = null;
        browserState = null;
        editorContent.setVisibility(View.VISIBLE);
        render();
    }

    private void refreshComponentLabels(CustomRuntimeComponent.Kind kind) {
        ioExecutor.execute(() -> {
            try {
                List<CustomRuntimeComponent> entries = customComponents.list();
                List<RuntimeComponentVariant> variants = LocalGames.requireHost(getContext())
                    .listInstalledRuntimeComponentVariants(kind, editSource.getRuntimeBackendType());
                post(() -> {
                    if (destroyed) return;
                    customEntries = entries;
                    List<RuntimeComponentVariant> next = new ArrayList<>(installedVariants);
                    next.removeIf(entry -> entry.getKind() == kind);
                    next.addAll(variants);
                    installedVariants = next;
                    render();
                });
            } catch (IOException error) {
                post(() -> Toast.makeText(getContext(), getContext().getString(
                    R.string.component_versions_failed, error.getMessage()), Toast.LENGTH_LONG).show());
            }
        });
    }

    /** Keep editor changes in Activity state, never in the saved runtime configuration. */
    @Nullable public Bundle saveDraftState() {
        if (editSource == null || game == null) {
            Bundle pending = restoredDraft == null ? new Bundle() : new Bundle(restoredDraft);
            saveEditorState(pending);
            pending.putParcelable("pendingWallpaper", pendingWallpaper);
            if (virtualDesktopDraft != null) pending.putBoolean("virtualDesktopEnabled", virtualDesktopDraft);
            if (restoredComponentSelection != null) pending.putParcelable("pendingComponentSelection", restoredComponentSelection);
            return pending;
        }
        Bundle state = new Bundle();
        saveEditorState(state);
        state.putParcelable("pendingWallpaper", pendingWallpaper);
        state.putBoolean("virtualDesktopEnabled", editSource.isVirtualDesktopEnabled());
        if (restoredComponentSelection != null) state.putParcelable("pendingComponentSelection", restoredComponentSelection);
        state.putString("game", gameId);
        state.putString("backend", editSource.getRuntimeBackendType().getStorageValue());
        state.putString("container", editSource.getContainerId());
        state.putString("wine", editSource.getWinePackage());
        state.putString("graphics", editSource.getGraphicsDriver());
        state.putString("dx", editSource.getDxWrapper());
        state.putString("audio", editSource.getAudioDriver());
        state.putString("resolution", editSource.getResolution());
        state.putString("box64", editSource.getBox64Preset());
        state.putString("input", editSource.getInputProfileId());
        state.putBundle("environment", mapBundle(editSource.getEnvironment()));
        state.putString("name", game.getName());
        state.putString("rootUri", game.getRootUri());
        state.putString("executable", game.getExecutable());
        state.putString("directory", game.getWorkingDirectory());
        state.putString("arguments", LaunchArguments.format(game.getArguments()));
        state.putParcelable("componentBrowserRequest", browserRequest);
        state.putBundle("componentBrowserState", componentBrowser == null ? browserState : componentBrowser.saveState());
        state.putString("page", page.name());
        state.putString("choiceParent", choiceParent.name());
        state.putString("choiceKey", choiceKey);
        state.putString("coreKey", coreKey);
        state.putBooleanArray("pendingCores", pendingCores);
        if (renderedRoute != null && !restoringScroll) pageScroll.putInt(renderedRoute, optionsScroll.getScrollY());
        state.putBundle("pageScroll", new Bundle(pageScroll));
        return state;
    }

    /** Carries the main editor's switch into the same save transaction as runtime edits. */
    public void setVirtualDesktopEnabled(boolean enabled) {
        virtualDesktopDraft = enabled;
        if (editSource != null) {
            Map<String, String> environment = new LinkedHashMap<>(editSource.getEnvironment());
            if (!enabled) environment.put(RuntimeProfile.VIRTUAL_DESKTOP_ENV, "0");
            else if (!editSource.isVirtualDesktopEnabled()) environment.remove(RuntimeProfile.VIRTUAL_DESKTOP_ENV);
            editSource.setEnvironment(environment);
            listener.onRuntimeOptionsChanged();
        }
    }

    public void restoreDraftState(@Nullable Bundle state) {
        restoredDraft = state;
        if (state != null && pendingWallpaper == null) pendingWallpaper = state.getParcelable("pendingWallpaper");
        if (state != null && state.containsKey("pendingComponentSelection"))
            restoredComponentSelection = state.getParcelable("pendingComponentSelection");
        if (state != null && state.containsKey("virtualDesktopEnabled"))
            virtualDesktopDraft = state.getBoolean("virtualDesktopEnabled");
        if (editSource != null && game != null) {
            restoreEditorDraft();
            if (loadFailure != null) { render(); return; }
            applyRestoredDraft();
            if (virtualDesktopDraft != null) setVirtualDesktopEnabled(virtualDesktopDraft);
            render();
            if (restoredComponentSelection != null) {
                Intent selection = restoredComponentSelection;
                restoredComponentSelection = null;
                restoreComponentSelection(selection);
            }
            if (pendingWallpaper != null) selectWallpaper(pendingWallpaper);
        }
    }

    private void applyRestoredDraft() {
        Bundle state = restoredDraft;
        restoredDraft = null;
        if (state == null || !gameId.equals(state.getString("game"))
            || !editSource.getRuntimeBackendType().getStorageValue().equals(state.getString("backend"))
            || !editSource.getContainerId().equals(state.getString("container"))) return;
        game = new Game(game.getId(), state.getString("name"),
            state.getString("rootUri", game.getRootUri()), state.getString("executable", game.getExecutable()),
            state.getString("directory"), LaunchArguments.parse(state.getString("arguments")),
            game.getArtworkUri(), game.getLastPlayedAt(), game.getCreatedAt());
        if (componentBrowser != null) {
            componentBrowser.close();
            navigationRoot.removeView(componentBrowser);
            componentBrowser = null;
        }
        editorContent.setVisibility(View.VISIBLE);
        browserRequest = state.getParcelable("componentBrowserRequest");
        browserState = state.getBundle("componentBrowserState");
        page = restoredPage(state.getString("page"), Page.ROOT);
        choiceParent = restoredPage(state.getString("choiceParent"), Page.ROOT);

        choiceKey = state.getString("choiceKey");
        coreKey = state.getString("coreKey");
        pendingCores = state.getBooleanArray("pendingCores");
        Bundle scroll = state.getBundle("pageScroll");
        pageScroll = scroll == null ? new Bundle() : new Bundle(scroll);
        renderedRoute = null;
        listener.onRuntimeOptionsChanged();
    }

    private static Page restoredPage(String value, Page fallback) {
        try { return Page.valueOf(value); }
        catch (IllegalArgumentException | NullPointerException invalid) { return fallback; }
    }

    private static Bundle mapBundle(Map<String, String> map) {
        Bundle result = new Bundle();
        for (Map.Entry<String, String> entry : map.entrySet()) result.putString(entry.getKey(), entry.getValue());
        return result;
    }

    private String componentLabel(String value) {
        if (value == null || value.isEmpty()) return s(R.string.component_versions_default_translator);
        if (com.termux.ui.wine.runtime.NativeTurnipVersions.MESA_27.equals(value))
            return com.termux.ui.wine.runtime.NativeTurnipVersions.displayName(value);
        for (CustomRuntimeComponent entry : customEntries) if (entry.getId().equals(value)) return entry.getDisplayName();
        for (RuntimeComponentVariant entry : installedVariants) if (entry.getId().equals(value)) return entry.getDisplayName();
        if (componentIndex != null && componentIndex.find(value).isPresent()) return componentIndex.find(value).get().getDisplayName();
        return value;
    }

    private boolean usesVulkanWrapper() {
        String dx = editSource.getDxWrapper();
        return !com.termux.ui.wine.domain.OpenGLComponents.usesWineD3d(dx);
    }

    private void renderGraphicsFamily() {
        pageTitle(s(R.string.local_game_runtime_common_graphics_driver));
        boolean rootfs = editSource.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT;
        addRow(s(R.string.component_turnip_zink), com.termux.ui.wine.domain.TurnipComponents.uses(editSource.getGraphicsDriver())
                ? componentLabel(editSource.getGraphicsDriver()) : "",
            true, view -> { page = Page.TURNIP_ZINK; render(); });
        addRow("Vortek", com.termux.ui.wine.domain.VortekComponents.uses(editSource.getGraphicsDriver())
            ? componentLabel(editSource.getGraphicsDriver()) : "", true,
            view -> openVersions(CustomRuntimeComponent.Kind.VORTEK,
                com.termux.ui.wine.domain.VortekComponents.uses(editSource.getGraphicsDriver()) ? editSource.getGraphicsDriver() : "", null));
        androidx.appcompat.widget.TooltipCompat.setTooltipText(content.getChildAt(content.getChildCount() - 1),
            s(R.string.component_vortek_tooltip));
        if (com.termux.ui.wine.domain.VortekComponents.uses(editSource.getGraphicsDriver()))
            addZinkSelection();
        addRow("VirGL", com.termux.ui.wine.domain.OpenGLComponents.usesVirgl(editSource.getGraphicsDriver())
            ? componentLabel(editSource.getGraphicsDriver()) : "", true, view -> { page = Page.VIRGL; render(); });
        if (rootfs) FrostedMenuRow.addChoice(getContext(), content, "LLVMpipe", null,
            "rootfs-llvmpipe".equals(editSource.getGraphicsDriver()), view -> selectGraphics("rootfs-llvmpipe", true));
    }

    private void renderVirglFamily() {
        pageTitle("VirGL");
        String client = com.termux.ui.activity.RuntimeComponentVersions.selectionForKind(
            CustomRuntimeComponent.Kind.VIRGL_CLIENT, editSource.getGraphicsDriver());
        addRow(s(R.string.component_virgl_client), client.isEmpty() ? "" : componentLabel(client), true,
            view -> openVersions(CustomRuntimeComponent.Kind.VIRGL_CLIENT, editSource.getGraphicsDriver(), null));
        String host = option(com.termux.ui.wine.domain.OpenGLComponents.HOST_KEY);
        addRow(s(R.string.component_virgl_host), host.isEmpty() ? s(R.string.component_environment_builtin) : componentLabel(host), true,
            view -> openVersions(CustomRuntimeComponent.Kind.VIRGL_HOST, host, null));
    }

    private void renderTurnipZinkFamily() {
        pageTitle(s(R.string.component_turnip_zink));
        boolean turnip = com.termux.ui.wine.domain.TurnipComponents.uses(editSource.getGraphicsDriver());
        addRow(s(R.string.component_turnip_vulkan), turnip ? componentLabel(editSource.getGraphicsDriver()) : "", true,
            view -> openVersions(CustomRuntimeComponent.Kind.TURNIP, turnip ? editSource.getGraphicsDriver() : "", null));
        addZinkSelection();
    }

    private void addZinkSelection() {
        String selected = editSource.getEnvironment().get(com.termux.ui.wine.domain.ZinkComponents.KEY);
        String summary = selected == null ? s(R.string.component_zink_required) : componentLabel(selected);
        addRow(s(R.string.component_zink_opengl), summary, com.termux.ui.wine.domain.ZinkComponents.supports(editSource.getGraphicsDriver()) || selected != null,
            view -> openVersions(CustomRuntimeComponent.Kind.ZINK, selected == null ? "" : selected, null));
        androidx.appcompat.widget.TooltipCompat.setTooltipText(content.getChildAt(content.getChildCount() - 1),
            s(R.string.component_zink_tooltip));
        if (com.termux.ui.wine.domain.ZinkComponents.supports(editSource.getGraphicsDriver()) || selected != null) addFieldError("environment:" + com.termux.ui.wine.domain.ZinkComponents.KEY);
    }

    private void selectGraphics(String value, boolean returnToParent) {
        if (value.contains("virgl") && usesVulkanWrapper()) {
            Toast.makeText(getContext(), R.string.component_versions_virgl_dxvk, Toast.LENGTH_LONG).show();
            return;
        }
        Map<String, String> environment = new LinkedHashMap<>(editSource.getEnvironment());
        if (!com.termux.ui.wine.domain.ZinkComponents.supports(value))
            environment.remove(com.termux.ui.wine.domain.ZinkComponents.KEY);
        else if (!value.equals(editSource.getGraphicsDriver()))
            environment.put(com.termux.ui.wine.domain.ZinkComponents.KEY,
                com.termux.ui.wine.domain.ZinkComponents.defaultForDriver(value));
        replace(editSource.getWinePackage(), value, editSource.getDxWrapper(), editSource.getAudioDriver(),
            editSource.getResolution(), editSource.getBox64Preset(), environment,
            editSource.getInputProfileId(), editSource.getLaunchExecutionMode());
        if (returnToParent) page = Page.BASE;
        render();
    }

    private void renderDxFamily() {
        pageTitle(s(R.string.local_game_runtime_common_dx));
        boolean rootfs = editSource.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT;
        for (com.termux.ui.wine.domain.DxvkFamily family : com.termux.ui.wine.domain.DxvkFamily.values()) {
            String summary = componentSummary(CustomRuntimeComponent.Kind.DXVK);
            if (family != com.termux.ui.wine.domain.DxvkFamily.of(editSource.getDxWrapper(), summary)) summary = "";
            addRow(family.displayName(), summary, true, view -> {
                if (editSource.getGraphicsDriver().contains("virgl")) {
                    Toast.makeText(getContext(), R.string.component_versions_vulkan_required, Toast.LENGTH_LONG).show();
                    return;
                }
                openVersions(CustomRuntimeComponent.Kind.DXVK, editSource.getDxWrapper(),
                    rootfs ? GameContainerProfileResolver.resolveTranslator(editSource.getWinePackage(), paths) : null, family);
            });
        }
        if (!rootfs) addRow("VKD3D", componentSummary(CustomRuntimeComponent.Kind.VKD3D), true,
            view -> selectDxVersions(CustomRuntimeComponent.Kind.VKD3D));
        String builtin = rootfs ? "rootfs-wined3d" : "wined3d";
        addRow("WineD3D", com.termux.ui.wine.domain.OpenGLComponents.usesWineD3d(editSource.getDxWrapper())
            ? (builtin.equals(editSource.getDxWrapper()) ? s(R.string.component_wine_builtin) : componentLabel(editSource.getDxWrapper())) : "", true,
            view -> openVersions(CustomRuntimeComponent.Kind.WINED3D, editSource.getDxWrapper(),
                GameContainerProfileResolver.resolveTranslator(editSource.getWinePackage(), paths)));
    }

    private String componentSummary(CustomRuntimeComponent.Kind kind) {
        String current = editSource.getDxWrapper();
        if ("wined3d".equals(current) || "rootfs-wined3d".equals(current)) return "";
        for (CustomRuntimeComponent entry : customEntries) if (entry.getId().equals(current))
            return entry.getKind() == kind ? componentLabel(current) : "";
        for (RuntimeComponentVariant entry : installedVariants) if (entry.getId().equals(current))
            return entry.getKind() == kind ? componentLabel(current) : "";
        // Catalog selection ids retain dxvk/vkd3d in their stable identifiers.
        return current.toLowerCase(java.util.Locale.ROOT).contains(kind.name().toLowerCase(java.util.Locale.ROOT))
            ? componentLabel(current) : "";
    }

    private void selectDxVersions(CustomRuntimeComponent.Kind kind) {
        if (editSource.getGraphicsDriver().contains("virgl")) {
            Toast.makeText(getContext(), R.string.component_versions_vulkan_required, Toast.LENGTH_LONG).show();
            return;
        }
        openVersions(kind, editSource.getDxWrapper(), null);
    }

    private void selectDx(String value) {
        if (!com.termux.ui.wine.domain.OpenGLComponents.usesWineD3d(value)
            && editSource.getGraphicsDriver().contains("virgl")) {
            Toast.makeText(getContext(), R.string.component_versions_vulkan_required, Toast.LENGTH_LONG).show();
            return;
        }
        replace(editSource.getWinePackage(), editSource.getGraphicsDriver(), value, editSource.getAudioDriver(),
            editSource.getResolution(), editSource.getBox64Preset(), editSource.getEnvironment(),
            editSource.getInputProfileId(), editSource.getLaunchExecutionMode());
    }

    private static String firstLine(File file) throws IOException {
        if (!file.isFile()) return "";
        try (java.io.BufferedReader input = new java.io.BufferedReader(new java.io.FileReader(file))) {
            String line = input.readLine();
            return line == null ? "" : line.trim();
        }
    }

    private RuntimeTranslator lockedRootfsTranslator() {
        if (editSource.getRuntimeBackendType() != GameRuntimeBackendType.ROOTFS_PROOT
            || GameContainer.DEFAULT_ID.equals(editSource.getContainerId())) {
            return null;
        }
        File prefix = paths.getContainerPrefixDirectory(editSource.getContainerId(),
            GameRuntimeBackendType.ROOTFS_PROOT);
        if (!new File(prefix, "system.reg").isFile()) return null;
        try {
            String recorded = firstLine(new File(prefix, ".games-runtime/translator"));
            for (RuntimeTranslator translator : RuntimeTranslator.values()) {
                if (translator.getStorageValue().equals(recorded)) return translator;
            }
            String marker = firstLine(new File(prefix, ".games-runtime/runtime"));
            int separator = marker.indexOf('|');
            if (separator >= 0 && separator + 1 < marker.length()) {
                return GameContainerProfileResolver.resolveTranslator(marker.substring(separator + 1), paths);
            }
        } catch (IOException | RuntimeException ignored) {
            // Unreadable markers: do not restrict the choice.
        }
        return null;
    }

    private void renderAdvanced() {
        pageTitle(s(R.string.local_game_runtime_menu_advanced));
        addInputApiRepair("xinputEnabled", R.string.local_game_runtime_enable_xinput);
        addInputApiRepair("dinputEnabled", R.string.local_game_runtime_enable_dinput);
        addChoice("box64", s(R.string.local_game_runtime_advanced_box64_preset), withCurrent(editSource.getBox64Preset(), "STABILITY", "INTERMEDIATE", "PERFORMANCE"), editSource.getBox64Preset(),
            value -> replace(editSource.getWinePackage(), editSource.getGraphicsDriver(), editSource.getDxWrapper(),
                editSource.getAudioDriver(), editSource.getResolution(), value, editSource.getEnvironment(),
                editSource.getInputProfileId(), editSource.getLaunchExecutionMode()));
        addFieldError("box64Preset");
        RuntimeTranslator translator = editSource.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT
            ? lockedRootfsTranslator() : RuntimeTranslator.BOX64;
        if (translator == RuntimeTranslator.BOX64 || translator == null) {
            String box64 = option("GAMES_CUSTOM_BOX64_ID");
            box64 = com.termux.ui.activity.RuntimeComponentVersions.selectedBox64Id(
                editSource.getRuntimeBackendType(), box64);
            addComponentVersionRow(s(R.string.local_game_runtime_advanced_box64_build), CustomRuntimeComponent.Kind.BOX64,
                box64, null);
        }
        addChoice("startup", s(R.string.local_game_runtime_advanced_startup),
            labels(s(R.string.local_game_runtime_advanced_app_shell),
                s(R.string.local_game_runtime_advanced_terminal)),
            editSource.getLaunchExecutionMode() == null ? -1
                : editSource.getLaunchExecutionMode() == LaunchExecutionMode.APP_SHELL ? 0 : 1,
            which -> replace(editSource.getWinePackage(), editSource.getGraphicsDriver(), editSource.getDxWrapper(),
                editSource.getAudioDriver(), editSource.getResolution(), editSource.getBox64Preset(),
                editSource.getEnvironment(), editSource.getInputProfileId(), which == 0
                    ? LaunchExecutionMode.APP_SHELL : LaunchExecutionMode.TERMINAL_SESSION));
        addFieldError("launchExecutionMode");
        for (String field : editSource.fields()) if (field.startsWith("componentVersions:") && editSource.fieldError(field) != null) {
            addEdit(field.substring("componentVersions:".length()), editSource.get(field), false,
                value -> editSource.set(field, value));
            addFieldError(field);
        }
        addChoice("windows", s(R.string.local_game_runtime_advanced_windows_version), labels("Windows 7", "Windows 10", "Windows 11"),
            choiceIndex(option("GAMES_WINDOWS_VERSION"), "Windows 7", "Windows 10", "Windows 11"),
            which -> setOption("GAMES_WINDOWS_VERSION",
                labels("Windows 7", "Windows 10", "Windows 11")[which]));
        addCpuCoreSelector(s(R.string.local_game_runtime_advanced_cpu_cores), "GAMES_CPU_CORES");
        addCpuCoreSelector(s(R.string.local_game_runtime_advanced_cpu_cores_32), "GAMES_CPU_CORES_32");
    }

    private void pageTitle(String value) {
        title.setText(value);
        if (header.getVisibility() != View.VISIBLE) {
            LinearLayout headingBlock = new LinearLayout(getContext());
            headingBlock.setOrientation(LinearLayout.VERTICAL);
            TextView heading = text(value, 20, R.color.local_games_on_surface);
            heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            headingBlock.addView(heading);
            headingBlock.addView(text(backendSubtitle.getText().toString(), 12,
                R.color.local_games_on_surface_secondary));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.setMargins(dp(4), dp(4), dp(4), dp(14));
            content.addView(headingBlock, params);
        }
    }

    private void addMenu(String label, String summary, Page target) {
        addRow(label, summary, true, view -> { page = target; render(); });
    }

    private void addReadOnly(String label, String summary) {
        addRow(label, summary, false, null);
    }

    private void addChoice(String key, String label, String[] values, String current, ChoiceCallback callback) {
        addChoice(key, label, values, indexOf(values, current), which -> callback.choose(values[which]));
    }

    private void addChoice(String key, String label, String[] values, int checked, IndexCallback callback) {
        choices.put(key, new ChoicePage(label, values, checked, callback));
        String current = checked >= 0 && checked < values.length ? values[checked]
            : s(R.string.local_game_runtime_not_selected);
        addRow(label, current, true, view -> {
            choiceParent = page;
            choiceKey = key;
            page = Page.CHOICE;
            render();
        });
    }

    private String resolutionLabel(String value) {
        return com.termux.ui.wine.runtime.WineDisplayPolicy.NATIVE.equals(value)
            ? s(R.string.desktop_resolution_native) : value;
    }

    private void addEdit(String label, String value, boolean multiline, EditCallback callback) {
        addRow(label, value.isEmpty() ? s(R.string.local_game_runtime_env_none) : value.replace('\n', ' '), true, view -> {
            EditText input = new EditText(getContext());
            input.setText(value);
            input.setTextColor(color(R.color.local_games_on_surface));
            input.setHintTextColor(color(R.color.local_games_on_surface_secondary));
            input.setInputType(multiline ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                : InputType.TYPE_CLASS_TEXT);
            input.setMinLines(multiline ? 6 : 1);
            new FrostedDialogBuilder(getContext(), R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(label)
                .setView(scrollable(input))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.local_game_runtime_env_apply, (dialog, which) -> {
                    callback.edit(input.getText().toString());
                    render();
                })
                .show();
        });
    }

    private void addCpuCoreSelector(String label, String key) {
        String current = selectedCoreSummary(selectedCores(option(key), Math.max(1, Runtime.getRuntime().availableProcessors())));
        addRow(label, current, true, view -> {
            coreKey = key;
            pendingCores = selectedCores(option(key), Math.max(1, Runtime.getRuntime().availableProcessors()));
            page = Page.CORES;
            render();
        });
    }

    private void addDllChoice(String label, String key) {
        String[] values = labels(s(R.string.local_game_runtime_dll_builtin),
            s(R.string.local_game_runtime_dll_native),
            s(R.string.local_game_runtime_dll_native_builtin));
        addChoice(key, label, values, choiceIndex(option(key), values),
            which -> setOption(key, new String[] { "builtin", "native", "native,builtin" }[which]));
    }

    private void addControllerDllChoice(String label, String key) {
        boolean hangover = isHangover();
        String[] modes = hangover ? new String[] { "builtin", "native,builtin" }
            : new String[] { "builtin", "native", "native,builtin" };
        String[] values = hangover ? labels(s(R.string.local_game_runtime_dll_builtin),
            s(R.string.local_game_runtime_dll_native_builtin))
            : labels(s(R.string.local_game_runtime_dll_builtin), s(R.string.local_game_runtime_dll_native),
                s(R.string.local_game_runtime_dll_native_builtin));
        String selected = option(key);
        if (selected.isEmpty()) selected = RuntimeProfilePresets.DEFAULT_CONTROLLER_DLL_LOAD_ORDER;
        int checked = -1;
        for (int index = 0; index < modes.length; index++) {
            if (modes[index].equalsIgnoreCase(selected)) checked = index;
        }
        addChoice(key, label, values, checked, which -> setOption(key, modes[which]));
    }

    private String option(String key) {
        String value = editSource.getEnvironment().get(key);
        return value == null ? "" : value;
    }

    private void setOption(String key, String value) {
        Map<String, String> environment = new LinkedHashMap<>(editSource.getEnvironment());
        if (value == null || value.trim().isEmpty()) environment.remove(key);
        else environment.put(key, value.trim());
        try {
            replace(editSource.getWinePackage(), editSource.getGraphicsDriver(), editSource.getDxWrapper(),
                editSource.getAudioDriver(), editSource.getResolution(), editSource.getBox64Preset(), environment,
                editSource.getInputProfileId(), editSource.getLaunchExecutionMode());
        } catch (IllegalArgumentException error) {
            Toast.makeText(getContext(), R.string.local_game_runtime_env_invalid, Toast.LENGTH_LONG).show();
        }
    }

    private static int choiceIndex(String value, String... labels) {
        if (value == null || value.isEmpty()) return 0;
        for (int index = 0; index < labels.length; index++) {
            if (labels[index].equalsIgnoreCase(value)) return index;
        }
        if ("light".equalsIgnoreCase(value)) return 0;
        if ("dark".equalsIgnoreCase(value)) return Math.min(1, labels.length - 1);
        if ("builtin".equalsIgnoreCase(value)) return 0;
        if ("native".equalsIgnoreCase(value)) return Math.min(1, labels.length - 1);
        if ("native,builtin".equalsIgnoreCase(value)) return Math.min(2, labels.length - 1);
        return 0;
    }

    private static int localeChoiceIndex(String value) {
        if ("en_US.UTF-8".equalsIgnoreCase(value) || "en_US.utf8".equalsIgnoreCase(value)) return 1;
        if ("zh_CN.UTF-8".equalsIgnoreCase(value) || "zh_CN.utf8".equalsIgnoreCase(value)) return 2;
        return 0;
    }

    private static boolean[] selectedCores(String value, int coreCount) {
        boolean[] selected = new boolean[coreCount];
        if (value == null || value.trim().isEmpty()) {
            for (int core = 0; core < coreCount; core++) selected[core] = true;
            return selected;
        }
        for (String segment : value.split(",")) {
            String[] bounds = segment.trim().split("-", 2);
            try {
                int first = Integer.parseInt(bounds[0].trim());
                int last = bounds.length == 2 ? Integer.parseInt(bounds[1].trim()) : first;
                for (int core = Math.max(0, first); core <= Math.min(coreCount - 1, last); core++) {
                    selected[core] = true;
                }
            } catch (NumberFormatException ignored) {
                // Ignore obsolete manual entries outside the selectable CPU list.
            }
        }
        return selected;
    }

    private static String selectedCoreList(boolean[] selected) {
        StringBuilder value = new StringBuilder();
        for (int core = 0; core < selected.length; core++) {
            if (!selected[core]) continue;
            if (value.length() > 0) value.append(',');
            value.append(core);
        }
        return value.toString();
    }

    private String selectedCoreSummary(boolean[] selected) {
        String value = selectedCoreList(selected);
        if (value.isEmpty()) return s(R.string.local_game_runtime_advanced_no_cores);
        for (boolean core : selected) if (!core) return value;
        return s(R.string.local_game_runtime_advanced_all_cores);
    }

    private void addRow(String label, String summary, boolean interactive, @Nullable View.OnClickListener listener) {
        FrostedMenuRow.add(getContext(), content, label, summary, 2, interactive, listener);
    }

    private void addHint(String value) {
        TextView hint = text(value, 14, R.color.local_games_on_surface_secondary);
        hint.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(dp(4), dp(4), dp(4), dp(16));
        content.addView(hint, params);
    }

    private void replace(String wine, String graphics, String dx, String audio, String resolution,
                         String box64, Map<String, String> environment, String input,
                         LaunchExecutionMode mode) {
        editSource.replaceParameters(wine, graphics, dx, audio, resolution, box64, environment, input, mode);
        listener.onRuntimeOptionsChanged();
    }

    public boolean hasUnsavedChanges() {
        return isBusy() || (editSource != null && editSource.hasChanges()) || gameChanged();
    }

    public void navigateBack() {
        if (componentBrowser != null) { componentBrowser.navigateBack(); return; }
        if (isBusy()) return;
        if (editSource == null || loadFailure != null) { discardAndClose(); return; }
        if (page != Page.ROOT) {
            if (page == Page.CHOICE) page = choiceParent;
            else if (page == Page.CORES) { pendingCores = null; page = Page.ADVANCED; }
            else if (page == Page.VIRGL || page == Page.TURNIP_ZINK) page = Page.GRAPHICS;
            else if (page == Page.GRAPHICS || page == Page.DIRECTX) page = Page.BASE;
            else page = Page.ROOT;
            render();
            return;
        }
        boolean profileChanged = editSource.hasChanges();
        android.util.Log.d("GameRuntimeOptionsDebug", "navigateBack at ROOT profileChanged="
            + profileChanged + " gameChanged=" + gameChanged() + " baseline.backend="
            + (baseline == null ? "null" : baseline.getRuntimeBackendType())
            + " profile.backend=" + editSource.getRuntimeBackendType());
        if (profileChanged || gameChanged()) {
            new FrostedDialogBuilder(getContext(), R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.local_game_runtime_save_dialog_title)
                .setMessage(getContext().getString(R.string.local_game_runtime_save_dialog_message,
                    game.getName()))
                .setNegativeButton(R.string.local_game_runtime_save_dialog_discard,
                    (dialog, which) -> discardAndClose())
                .setNeutralButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.local_game_runtime_save, (dialog, which) -> saveAndFinish())
                .show();
            return;
        }
        discardAndClose();
    }

    private boolean gameChanged() {
        return gameBaseline != null && (!gameBaseline.getName().equals(game.getName()) ||
            !gameBaseline.getRootUri().equals(game.getRootUri()) ||
            !gameBaseline.getExecutable().equals(game.getExecutable()) ||
            !gameBaseline.getWorkingDirectory().equals(game.getWorkingDirectory()) ||
            !gameBaseline.getArguments().equals(game.getArguments()));
    }

    private void saveAndFinish() {
        if (isBusy() || game == null || loadFailure != null || editSource == null) return;
        RuntimeProfile toSave = getProfileForSave();
        if (toSave == null) { showValidationFailure(); return; }
        saving = true;
        listener.onRuntimeOptionsChanged();
        saveFab.setEnabled(false);
        Game gameToSave = game;
        boolean rootfs = toSave.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT;
        android.util.Log.d("GameRuntimeOptionsDebug", "saveAndFinish toSave.backend="
            + toSave.getRuntimeBackendType() + " containerId=" + toSave.getContainerId());
        ioExecutor.execute(() -> {
            try {
                GameLaunchPaths.validate(gameToSave, resolvedGameRoot(gameToSave));
                com.termux.ui.wine.api.WineCDriveBackupTasks.requireAvailable(getContext().getFilesDir());
                com.termux.ui.wine.runtime.RuntimeEditingStop.game(getContext().getFilesDir(), LocalGames.requireHost(getContext()), gameId);
                RuntimeProfileEditDraft source = editSource;
                new com.termux.ui.wine.importer.GameImportDrafts(getContext().getFilesDir()).commitEdited(gameToSave, toSave, source);
                // Rebase after publication even if the subsequent preparation fails.
                editSource = new FileRuntimeProfileRepository(paths.getProfilesDirectory()).openEditDraft(gameId);
                String warmupTaskId;
                try { warmupTaskId = RuntimeWarmup.warmAfterEdit(getContext(), source, toSave); }
                catch (IOException | RuntimeException preparation) {
                    throw new IOException(getContext().getString(R.string.local_game_profile_saved_prepare_failed,
                        safeLoadFailure(preparation)), preparation);
                }
                post(() -> {
                    if (!destroyed) listener.onRuntimeOptionsSaved(warmupTaskId, rootfs);
                });
            } catch (IOException | RuntimeException error) {
                android.util.Log.e("GameRuntimeOptionsDebug", "save failed", error);
                post(() -> {
                    if (destroyed) return;
                    saving = false;
                    listener.onRuntimeOptionsChanged();
                    saveFab.setEnabled(true);
                    Toast.makeText(getContext(), getContext().getString(R.string.local_game_detail_save_failed,
                        error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()),
                        Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    public void release() {
        destroyed = true;
        if (componentBrowser != null) { componentBrowser.close(); componentBrowser = null; }
        if (directoryDialog != null) directoryDialog.dismiss();
        if (fontRepairProgress != null) fontRepairProgress.dismiss();
        ioExecutor.shutdownNow();
    }

    /** Embedded landscape panels use the device back key instead of a second navigation bar. */
    public void setShowHeader(boolean show) {
        int visibility = show ? View.VISIBLE : View.GONE;
        if (header.getVisibility() == visibility) return;
        header.setVisibility(visibility);
        if (editSource != null && game != null) {
            int scrollY = optionsScroll.getScrollY();
            render();
            optionsScroll.post(() -> optionsScroll.scrollTo(0, scrollY));
        }
    }

    @Nullable public RuntimeProfile getProfileForSave() {
        if (loadFailure != null || editSource == null) return null;
        try { return buildProfileForSave(); }
        catch (IOException invalid) { return null; }
    }

    private RuntimeProfile buildProfileForSave() throws IOException {
        RuntimeProfile profile = editSource.build();
        if (profile.getWinePackage().startsWith("custom-wine-") && customDllUsesHangover()) {
            try {
                WineDllOverrides.validate(profile.getEnvironment().get(WineDllOverrides.KEY), true);
            } catch (IllegalArgumentException invalid) {
                throw new IOException(invalid.getMessage(), invalid);
            }
        }
        return profile;
    }

    public void showValidationFailure() {
        if (editSource == null || loadFailure != null) { render(); return; }
        browserRequest = null;
        if (componentBrowser != null) closeComponentBrowser();
        String reason;
        try { buildProfileForSave(); return; }
        catch (IOException invalid) { reason = invalid.getMessage(); }
        page = Page.ENVIRONMENT;
        for (String field : editSource.fields()) if (editSource.fieldError(field) != null) {
            if (field.equals("environment:" + com.termux.ui.wine.domain.ZinkComponents.KEY)) page = zinkSelectionPage();
            else if (field.equals("graphicsDriver") || field.equals("audioDriver") || field.equals("resolution")) page = Page.BASE;
            else if (field.equals("dxWrapper")) page = Page.DIRECTX;
            else if (field.equals("box64Preset") || field.equals("launchExecutionMode")
                    || field.equals("xinputEnabled") || field.equals("dinputEnabled")
                    || field.startsWith("componentVersions:")) page = Page.ADVANCED;
            break;
        }
        if (page == Page.ENVIRONMENT && ("zink_selection_required".equals(reason) ||
                "zink_selection_invalid".equals(reason))) page = zinkSelectionPage();
        if (WineDllOverrides.INVALID.equals(reason)) {
            page = Page.LIBRARIES;
            reason = s(R.string.local_game_runtime_dll_invalid_list);
        } else if (WineDllOverrides.UNSUPPORTED.equals(reason)) {
            page = Page.LIBRARIES;
            reason = s(R.string.local_game_runtime_dll_hangover_order);
        }
        render();
        Toast.makeText(getContext(), getContext().getString(R.string.local_game_detail_save_failed, reason), Toast.LENGTH_LONG).show();
    }

    private Page zinkSelectionPage() {
        return com.termux.ui.wine.domain.VortekComponents.uses(editSource.getGraphicsDriver())
            ? Page.GRAPHICS : Page.TURNIP_ZINK;
    }

    @Nullable public RuntimeProfileEditDraft getEditSource() { return editSource; }

    public void rebaseEditSource(RuntimeProfileEditDraft source) { editSource = source; }

    @Nullable public Game getGameForSave() { return game; }

    public boolean isBusy() { return saving || validatingDirectory || repairingFonts || importingWallpaper; }

    private void discardAndClose() {
        if (saving) return;
        com.termux.ui.wine.importer.GameImportDrafts drafts =
            new com.termux.ui.wine.importer.GameImportDrafts(getContext().getFilesDir());
        if (!drafts.isDraft(gameId)) { close(); return; }
        saving = true;
        saveFab.setEnabled(false);
        ioExecutor.execute(() -> {
            try {
                drafts.discard(gameId);
                post(() -> { if (!destroyed) listener.onImportDiscarded(); });
            } catch (IOException | RuntimeException error) {
                post(() -> {
                    if (destroyed) return;
                    saving = false;
                    saveFab.setEnabled(true);
                    Toast.makeText(getContext(), error.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void close() {
        if (listener != null) listener.onRuntimeOptionsClosed();
    }

    private TextView text(String value, float sizeSp, int colorRes) {
        TextView view = new TextView(getContext());
        view.setText(value);
        view.setTextSize(sizeSp);
        view.setTextColor(color(colorRes));
        return view;
    }

    /** Wraps a dialog body so it scrolls instead of being clipped in a short (landscape / IME)
     *  window; the dialog window itself is bounded by the platform, not by a fixed pixel size. */
    private ScrollView scrollable(View body) {
        ScrollView scroll = new ScrollView(getContext());
        scroll.setFillViewport(false);
        scroll.addView(body);
        return scroll;
    }

    private String s(int resource) { return getContext().getString(resource); }

    private void applySaveFabMargins() {
        int margin = getResources().getDimensionPixelSize(R.dimen.local_game_runtime_fab_margin);
        saveFabParams.setMargins(margin, margin, margin + saveFabInsetEnd,
            margin + saveFabInsetBottom);
        if (saveFab != null) saveFab.setLayoutParams(saveFabParams);
    }

    /** The host keeps this view across rotation (no recreation), so everything that was sized in
     *  dp from the display density is refreshed here; the page, the edits and open dialogs stay. */
    @Override
    protected void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        float density = getResources().getDisplayMetrics().density;
        header.setPadding(dp(4), 0, dp(4), 0);
        header.setMinimumHeight(getResources().getDimensionPixelSize(R.dimen.local_games_toolbar_height));
        int pageInset = getResources().getDimensionPixelSize(R.dimen.local_games_page_horizontal_padding);
        content.setPadding(pageInset, dp(8), pageInset,
            getResources().getDimensionPixelSize(R.dimen.local_game_runtime_save_bar_clearance));
        applySaveFabMargins();
        if (density != lastDensity) {
            lastDensity = density;
            if (editSource != null || loadFailure != null) {
                // Rows were built with the old density: rebuild them, keeping the scroll position.
                int scrollY = optionsScroll.getScrollY();
                render();
                optionsScroll.post(() -> optionsScroll.scrollTo(0, scrollY));
            }
        }
    }

    private int color(int resource) { return ContextCompat.getColor(getContext(), resource); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private static String[] labels(String... values) { return values; }
    private static String emptyAs(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }
    private static int indexOf(String[] values, String value) {
        for (int index = 0; index < values.length; index++) if (values[index].equals(value)) return index;
        return -1;
    }
    private static String[] withCurrent(String current, String... defaults) {
        List<String> values = new ArrayList<>();
        if (current != null && !current.isEmpty()) values.add(current);
        for (String value : defaults) if (!values.contains(value)) values.add(value);
        return values.toArray(new String[0]);
    }
    private static String environmentText(Map<String, String> environment) {
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> entry : environment.entrySet()) {
            if (text.length() > 0) text.append('\n');
            text.append(entry.getKey()).append('=').append(entry.getValue());
        }
        return text.toString();
    }
    private static Map<String, String> parseEnvironment(String value) {
        Map<String, String> parsed = new LinkedHashMap<>();
        for (String line : value.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            int delimiter = trimmed.indexOf('=');
            if (delimiter <= 0) throw new IllegalArgumentException("invalid environment entry");
            parsed.put(trimmed.substring(0, delimiter).trim(), trimmed.substring(delimiter + 1));
        }
        return parsed;
    }

    private interface ChoiceCallback { void choose(String value); }
    private interface IndexCallback { void choose(int value); }
    private interface EditCallback { void edit(String value); }
}
