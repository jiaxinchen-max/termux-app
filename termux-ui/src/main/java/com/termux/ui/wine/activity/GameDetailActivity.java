package com.termux.ui.wine.activity;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.FileObserver;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.termux.ui.R;
import com.termux.ui.activity.AppUiActivity;
import com.termux.ui.activity.FrostedDialogBuilder;
import com.termux.ui.activity.WindowInsetsPadding;
import com.termux.ui.api.LocalGames;
import com.termux.ui.activity.RuntimeComponentVersionsActivity;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.databinding.ActivityGameDetailBinding;
import com.termux.ui.wine.api.ResolvedGameDirectory;
import com.termux.ui.wine.artwork.GameArtworkLoader;
import com.termux.ui.wine.artwork.GameArtworkStore;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.data.GameAccessState;
import com.termux.ui.wine.data.GameRepository;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.runtime.GameEditorReadiness;
import com.termux.ui.wine.importer.LaunchArguments;
import com.termux.ui.wine.importer.SafGameAccessProbe;
import com.termux.ui.wine.recovery.GameAssetCategory;
import com.termux.ui.wine.recovery.GameAssetInventory;
import com.termux.ui.wine.recovery.GameAssetInventoryScanner;
import com.termux.ui.wine.recovery.GameAssetUsage;
import com.termux.ui.wine.recovery.GameUninstallPlan;
import com.termux.ui.wine.recovery.GameUninstaller;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Private editor for one persisted Game. */
public final class GameDetailActivity extends AppUiActivity {

    public static final String EXTRA_GAME_ID = "com.termux.ui.extra.GAME_ID";

    private static final String STATE_NAME = "game_detail.name";
    private static final String STATE_WORKING_DIRECTORY = "game_detail.working_directory";
    private static final String STATE_ARGUMENTS = "game_detail.arguments";
    private static final String STATE_SIDE_PANEL = "game_detail.side_panel";
    private static final String SIDE_PANEL_EDITOR = "editor";
    private static final String SIDE_PANEL_STORAGE = "storage";
    private static final String SIDE_PANEL_RUNTIME = "runtime";

    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor(runnable ->
        new Thread(runnable, "GamesDetailIo"));
    private final ActivityResultLauncher<Intent> coverPicker = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), result -> {
            Intent data = result.getData();
            if (result.getResultCode() == Activity.RESULT_OK && data != null &&
                data.getData() != null) replaceCover(data.getData());
        });
    private Consumer<String> pendingComponentSelection;
    private Intent restoredComponentSelection;
    private Bundle restoredRuntimeDraft;
    private final ActivityResultLauncher<Intent> componentSelector = registerForActivityResult(
        new ActivityResultContracts.StartActivityForResult(), result -> {
            Consumer<String> callback = pendingComponentSelection;
            pendingComponentSelection = null;
            if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                String id = result.getData().getStringExtra(RuntimeComponentVersionsActivity.EXTRA_SELECTION_ID);
                if (id != null && callback != null) callback.accept(id);
                else if (id != null && this.runtimeOptionsView != null) this.runtimeOptionsView.restoreComponentSelection(result.getData());
                else if (id != null) { restoredComponentSelection = result.getData(); showRuntimePanel(); }
            }
        });
    private ActivityGameDetailBinding binding;
    private GameRepository gameRepository;
    private LocalGamesHost appHost;
    private SafGameAccessProbe accessProbe;
    private GameArtworkStore artworkStore;
    private GameArtworkLoader artworkLoader;
    private String gameId;
    private Game game;
    @Nullable private GameRuntimeBackendType runtimeBackend;
    private GameAccessState accessState;
    private int operationGeneration;
    private boolean destroyed;
    private String restoredName;
    private String restoredWorkingDirectory;
    private String restoredArguments;
    private String sidePanel = SIDE_PANEL_EDITOR;
    private int sidePanelGeneration;
    private GameRuntimeOptionsView runtimeOptionsView;
    @Nullable private Bitmap currentCover;
    private boolean formEnabled = true;
    private boolean progressShown;
    private boolean storageLoading;
    @Nullable private String errorMessage;
    private boolean runtimeReady;
    private boolean resumed;
    private boolean saveFailed;
    private String savedWorkingDirectoryDisplay = "";
    private int readinessGeneration;
    private final List<FileObserver> readinessObservers = new ArrayList<>();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        gameId = getIntent().getStringExtra(EXTRA_GAME_ID);
        GameStoragePaths paths = new GameStoragePaths(getFilesDir());
        gameRepository = TextUtils.isEmpty(gameId) ? new FileGameRepository(paths.getLibraryDirectory())
            : new com.termux.ui.wine.importer.GameImportDrafts(getFilesDir()).editingGames(gameId);
        appHost = LocalGames.requireHost(this);
        accessProbe = new SafGameAccessProbe(getContentResolver());
        artworkStore = new GameArtworkStore(getFilesDir());
        artworkLoader = new GameArtworkLoader(artworkStore);
        bindContent();
        if (savedInstanceState != null) {
            saveFailed = savedInstanceState.getBoolean("game_detail.save_failed");
            restoredRuntimeDraft = savedInstanceState.getBundle("game_detail.runtime_draft");
            restoredName = savedInstanceState.getString(STATE_NAME);
            restoredWorkingDirectory = savedInstanceState.getString(STATE_WORKING_DIRECTORY);
            restoredArguments = savedInstanceState.getString(STATE_ARGUMENTS);
            sidePanel = savedInstanceState.getString(STATE_SIDE_PANEL, SIDE_PANEL_EDITOR);
        }
        if (TextUtils.isEmpty(gameId)) {
            Toast.makeText(this, R.string.local_game_detail_missing, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        loadGame(true);
    }

    /** Inflates the layout for the current resource set and wires every listener. Callbacks read
     *  the {@code binding} field, never a captured binding, so a later rebind is picked up. */
    private void bindContent() {
        binding = ActivityGameDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        binding.gameDetailChangeCover.setOnClickListener(view -> coverPicker.launch(
            new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)));
        binding.gameDetailRemoveCover.setOnClickListener(view -> removeCover());
        binding.gameDetailSave.setOnClickListener(view -> saveDetails());
        binding.gameDetailRuntimeProfile.setOnClickListener(view -> openRuntime());
        binding.gameDetailAssets.setOnClickListener(view -> openStorage());
        binding.gameDetailLaunch.setOnClickListener(view -> {
            runPreparedAction(() -> startActivity(LocalGames.createGameLaunchIntent(this, game.getId())));
        });
        binding.gameDetailDelete.setOnClickListener(view -> confirmDelete());
        TextWatcher edits = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                updatePreparedActions();
            }
            @Override public void afterTextChanged(Editable s) {}
        };
        binding.gameDetailName.addTextChangedListener(edits);
        binding.gameDetailWorkingDirectory.addTextChangedListener(edits);
        binding.gameDetailArguments.addTextChangedListener(edits);
        updatePreparedActions();
        if (!hasEmbeddedSidePanels()) {
            int maxWidth = getResources().getDimensionPixelSize(
                R.dimen.local_game_detail_content_max_width);
            ViewGroup.LayoutParams params = binding.gameDetailContent.getLayoutParams();
            params.width = getResources().getDisplayMetrics().widthPixels > maxWidth
                ? maxWidth : ViewGroup.LayoutParams.MATCH_PARENT;
            binding.gameDetailContent.setLayoutParams(params);
        }
        WindowInsetsPadding.apply(binding.gameDetailContent, true, false, true, true);
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        rebindForConfiguration();
    }

    /** The layout and layout-land variants are chosen at inflate time, so a rotation re-inflates
     *  the screen and carries the form, cover, panel and live runtime editor over. */
    private void rebindForConfiguration() {
        if (destroyed || binding == null) return;
        ActivityGameDetailBinding old = binding;
        String name = textOf(old.gameDetailName);
        String workingDirectory = textOf(old.gameDetailWorkingDirectory);
        String arguments = textOf(old.gameDetailArguments);
        CharSequence nameError = old.gameDetailNameLayout.getError();
        CharSequence workingDirectoryError = old.gameDetailWorkingDirectoryLayout.getError();
        CharSequence argumentsError = old.gameDetailArgumentsLayout.getError();
        GameRuntimeOptionsView runtime = runtimeOptionsView;
        if (runtime != null && runtime.getParent() instanceof ViewGroup) {
            ((ViewGroup) runtime.getParent()).removeView(runtime);
        }
        bindContent();
        setProgressVisible(progressShown);
        if (game != null) {
            restoredName = name;
            restoredWorkingDirectory = workingDirectory;
            restoredArguments = arguments;
            renderGame(currentCover, true);
            binding.gameDetailNameLayout.setError(nameError);
            binding.gameDetailWorkingDirectoryLayout.setError(workingDirectoryError);
            binding.gameDetailArgumentsLayout.setError(argumentsError);
            if (errorMessage != null) showError(errorMessage);
            if (!hasEmbeddedSidePanels() && storageLoading) {
                // No storage panel in this layout: drop the pending scan and its progress bar.
                ++sidePanelGeneration;
                storageLoading = false;
                setProgressVisible(false);
            }
        }
        attachRuntimeView();
    }

    /** Puts the live runtime editor back: into the landscape panel, or full screen in portrait
     *  (where no panel exists) so unsaved edits survive the rotation. */
    private void attachRuntimeView() {
        GameRuntimeOptionsView runtime = runtimeOptionsView;
        if (runtime == null) return;
        FrameLayout panel = binding.getRoot().findViewById(R.id.game_detail_runtime_panel);
        if (panel != null) {
            runtime.setShowHeader(false);
            panel.addView(runtime, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        } else if (SIDE_PANEL_RUNTIME.equals(sidePanel)) {
            runtime.setShowHeader(true);
            setContentView(runtime);
        } else {
            runtimeOptionsView = null;
            runtime.release();
        }
    }

    private void setProgressVisible(boolean visible) {
        progressShown = visible;
        if (binding == null) return;
        if (visible) binding.gameDetailProgress.show();
        else binding.gameDetailProgress.hide();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean("game_detail.save_failed", saveFailed);
        outState.putBundle("game_detail.runtime_draft", runtimeOptionsView == null
            ? restoredRuntimeDraft : runtimeOptionsView.saveDraftState());
        if (game != null && binding != null) {
            outState.putString(STATE_NAME, textOf(binding.gameDetailName));
            outState.putString(STATE_WORKING_DIRECTORY,
                textOf(binding.gameDetailWorkingDirectory));
            outState.putString(STATE_ARGUMENTS, textOf(binding.gameDetailArguments));
            outState.putString(STATE_SIDE_PANEL, sidePanel);
        }
        super.onSaveInstanceState(outState);
    }

    private void loadGame(boolean applyRestoredForm) {
        runtimeReady = false;
        ++readinessGeneration;
        int generation = ++operationGeneration;
        setProgressVisible(true);
        binding.gameDetailContent.setVisibility(View.GONE);
        ioExecutor.execute(() -> {
            Optional<Game> found = Optional.empty();
            GameAccessState loadedAccess = null;
            Bitmap cover = null;
            String error = null;
            GameRuntimeBackendType loadedBackend = null;
            try {
                com.termux.ui.wine.api.ActiveWineInstallation installation =
                    com.termux.ui.wine.api.ActiveWineInstallation.find(getFilesDir(), gameId);
                if (installation != null) {
                    runOnUiThread(() -> {
                        if (isCurrent(generation)) {
                            startActivity(LocalGames.createLibraryIntentShowingSetupConsole(this,
                                installation.taskId, installation.rootfs));
                            finish();
                        }
                    });
                    return;
                }
                com.termux.ui.wine.runtime.RuntimeEditingStop.game(getFilesDir(), appHost, gameId);
                found = gameRepository.find(gameId);
                if (found.isPresent()) {
                    try {
                        loadedBackend = new com.termux.ui.wine.importer.GameImportDrafts(getFilesDir()).editingProfiles(gameId)
                            .find(gameId).map(RuntimeProfile::getRuntimeBackendType).orElse(null);
                    } catch (IOException | RuntimeException profileError) {
                        android.util.Log.w("GameDetail", "Unable to read runtime backend", profileError);
                    }
                    loadedAccess = accessProbe.check(found.get());
                    try {
                        artworkStore.recover(gameId);
                    } catch (IOException ignored) {
                    }
                    cover = artworkLoader.load(found.get().getArtworkUri(), 512);
                }
            } catch (IOException | RuntimeException loadError) {
                error = safeMessage(loadError);
            }
            Optional<Game> loaded = found;
            GameAccessState state = loadedAccess;
            Bitmap artwork = cover;
            String failure = error;
            GameRuntimeBackendType backend = loadedBackend;
            runOnUiThread(() -> {
                if (!isCurrent(generation)) return;
                setProgressVisible(false);
                if (failure != null) {
                    Toast.makeText(this, getString(R.string.local_games_library_load_failed,
                        failure), Toast.LENGTH_LONG).show();
                    finish();
                } else if (!loaded.isPresent()) {
                    Toast.makeText(this, R.string.local_game_detail_missing,
                        Toast.LENGTH_SHORT).show();
                    finish();
                } else {
                    game = loaded.get();
                    runtimeBackend = backend;
                    accessState = state;
                    renderGame(artwork, applyRestoredForm);
                }
            });
        });
    }

    private void renderGame(@Nullable Bitmap cover, boolean applyRestoredForm) {
        clearErrors();
        binding.gameDetailContent.setVisibility(View.VISIBLE);
        binding.gameDetailTitleName.setText(game.getName());
        binding.gameDetailBackend.setText(runtimeBackend == null
            ? getString(R.string.local_game_runtime_backend_unavailable)
            : getString(R.string.local_game_runtime_backend_subtitle,
                getString(runtimeBackend == GameRuntimeBackendType.ROOTFS_PROOT
                    ? R.string.local_game_runtime_profile_backend_rootfs
                    : R.string.local_game_runtime_profile_backend_glibc)));
        binding.gameDetailExecutable.setText(getString(
            R.string.local_game_detail_executable, game.isNativeDesktop() ? getString(R.string.local_game_native_desktop_title) : game.isWineFileBrowser()
                ? getString(R.string.local_game_wine_file_browser) : game.getExecutable()));
        binding.gameDetailRootUri.setText(getString(
            R.string.local_game_detail_root, game.getRootUri()));
        binding.gameDetailName.setText(applyRestoredForm && restoredName != null
            ? restoredName : game.getName());
        savedWorkingDirectoryDisplay = workingDirectoryDisplay();
        binding.gameDetailWorkingDirectory.setText(
            applyRestoredForm && restoredWorkingDirectory != null
                ? restoredWorkingDirectory : savedWorkingDirectoryDisplay);
        binding.gameDetailArguments.setText(applyRestoredForm && restoredArguments != null
            ? restoredArguments : LaunchArguments.format(game.getArguments()));
        restoredName = null;
        restoredWorkingDirectory = null;
        restoredArguments = null;
        renderCover(cover);
        binding.gameDetailRemoveCover.setVisibility(
            game.getArtworkUri().isEmpty() ? View.GONE : View.VISIBLE);
        setFormEnabled(formEnabled);
        if (!hasEmbeddedSidePanels() && runtimeOptionsView == null) sidePanel = SIDE_PANEL_EDITOR;
        if (SIDE_PANEL_STORAGE.equals(sidePanel)) showStoragePanel();
        else if (SIDE_PANEL_RUNTIME.equals(sidePanel)) showRuntimePanel();
        else showEditorPanel();
        refreshReadiness(null);
    }

    private void openRuntime() {
        Game current = game;
        if (current == null) return;
        if (hasEmbeddedSidePanels()) {
            showRuntimePanel();
        } else {
            startActivity(LocalGames.createRuntimeOptionsIntent(this, current.getId()));
        }
    }

    private void openStorage() {
        if (game == null) return;
        if (hasEmbeddedSidePanels()) showStoragePanel();
        else startActivity(LocalGames.createGameAssetsIntent(this, game.getId()));
    }

    private boolean hasEmbeddedSidePanels() {
        return binding != null
            && binding.getRoot().findViewById(R.id.game_detail_editor_panel) != null;
    }

    private void showEditorPanel() {
        if (!hasEmbeddedSidePanels()) return;
        sidePanel = SIDE_PANEL_EDITOR;
        setSidePanelVisibility(View.VISIBLE, View.GONE, View.GONE);
    }

    private void showStoragePanel() {
        if (game == null || !hasEmbeddedSidePanels()) return;
        sidePanel = SIDE_PANEL_STORAGE;
        setSidePanelVisibility(View.GONE, View.VISIBLE, View.GONE);
        TextView total = binding.getRoot().findViewById(R.id.game_detail_storage_total);
        TextView error = binding.getRoot().findViewById(R.id.game_detail_storage_error);
        LinearLayout categories =
            binding.getRoot().findViewById(R.id.game_detail_storage_categories);
        total.setText(R.string.local_game_detail_side_panel_loading);
        error.setVisibility(View.GONE);
        categories.removeAllViews();
        int generation = ++sidePanelGeneration;
        String currentGameId = game.getId();
        storageLoading = true;
        setProgressVisible(true);
        ioExecutor.execute(() -> {
            GameAssetInventory inventory = null;
            String failure = null;
            try {
                inventory = new GameAssetInventoryScanner(getFilesDir(),
            uri -> com.termux.ui.api.LocalGames.requireHost(this).resolveGameDirectory(uri)).scan(currentGameId);
            } catch (IOException | RuntimeException loadError) {
                failure = safeMessage(loadError);
            }
            GameAssetInventory loaded = inventory;
            String errorMessage = failure;
            runOnUiThread(() -> {
                if (!isCurrentSidePanel(generation, SIDE_PANEL_STORAGE)) return;
                storageLoading = false;
                setProgressVisible(false);
                renderStoragePanel(loaded, errorMessage);
            });
        });
    }

    private void renderStoragePanel(@Nullable GameAssetInventory inventory,
                                    @Nullable String errorMessage) {
        TextView total = binding.getRoot().findViewById(R.id.game_detail_storage_total);
        TextView error = binding.getRoot().findViewById(R.id.game_detail_storage_error);
        LinearLayout categories =
            binding.getRoot().findViewById(R.id.game_detail_storage_categories);
        categories.removeAllViews();
        if (inventory == null) {
            total.setText(R.string.local_game_detail_side_panel_unavailable);
            error.setText(getString(R.string.local_game_assets_operation_failed,
                errorMessage == null ? "unknown" : errorMessage));
            error.setVisibility(View.VISIBLE);
            return;
        }
        total.setText(getString(R.string.local_game_assets_total,
            Formatter.formatFileSize(this, inventory.getPrivateBytes()),
            Formatter.formatFileSize(this, inventory.getSharedBytes()),
            Formatter.formatFileSize(this, inventory.getContentBytes()),
            inventory.isIncomplete() ? getString(R.string.local_game_assets_incomplete) : ""));
        error.setVisibility(View.GONE);
        for (GameAssetUsage usage : inventory.getUsages()) {
            int quantity = (int) Math.min(Integer.MAX_VALUE, usage.getFiles());
            addSidePanelRow(categories, getString(assetCategoryLabel(usage.getCategory())),
                getString(R.string.local_game_assets_category,
                    getString(assetCategoryLabel(usage.getCategory()))
                        + (usage.isShared() ? " " + getString(R.string.local_game_assets_shared_suffix) : ""),
                    Formatter.formatFileSize(this, usage.getBytes()),
                    getResources().getQuantityString(R.plurals.local_game_assets_file_count,
                        quantity, usage.getFiles()),
                    usage.isIncomplete()
                        ? getString(R.string.local_game_assets_incomplete) : ""));
        }
    }

    private void showRuntimePanel() {
        if (game == null || !hasEmbeddedSidePanels()) return;
        sidePanel = SIDE_PANEL_RUNTIME;
        setSidePanelVisibility(View.GONE, View.GONE, View.VISIBLE);
        if (runtimeOptionsView != null) return;
        FrameLayout panel = binding.getRoot().findViewById(R.id.game_detail_runtime_panel);
        runtimeOptionsView = new GameRuntimeOptionsView(this, game.getId(),
            new GameRuntimeOptionsView.Listener() {
                @Override public void onRuntimeOptionsChanged() { updatePreparedActions(); }
                @Override public void onRuntimeOptionsClosed() { closeRuntimePanel(); }
                @Override public void onImportDiscarded() { finish(); }

                @Override public void onRuntimeOptionsSaved(@Nullable String warmupTaskId,
                                                             boolean rootfs) {
                    startActivity(LocalGames.createLibraryIntentShowingSetupConsole(
                        GameDetailActivity.this, warmupTaskId, rootfs));
                    finish();
                }

                @Override public void onSelectRuntimeComponent(Intent intent, Consumer<String> selected) {
                    pendingComponentSelection = selected;
                    componentSelector.launch(intent);
                }
            });
        runtimeOptionsView.setShowHeader(false);
        runtimeOptionsView.restoreDraftState(restoredRuntimeDraft);
        restoredRuntimeDraft = null;
        if (restoredComponentSelection != null) {
            runtimeOptionsView.restoreComponentSelection(restoredComponentSelection);
            restoredComponentSelection = null;
        }
        panel.addView(runtimeOptionsView, new FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void setSidePanelVisibility(int editorVisibility, int storageVisibility,
                                        int runtimeVisibility) {
        View root = binding.getRoot();
        root.findViewById(R.id.game_detail_editor_panel).setVisibility(editorVisibility);
        root.findViewById(R.id.game_detail_storage_panel).setVisibility(storageVisibility);
        root.findViewById(R.id.game_detail_runtime_panel).setVisibility(runtimeVisibility);
    }

    private void closeRuntimePanel() {
        GameRuntimeOptionsView view = runtimeOptionsView;
        if (view == null) return;
        runtimeOptionsView = null;
        if (view.getParent() instanceof ViewGroup) {
            ((ViewGroup) view.getParent()).removeView(view);
        }
        view.release();
        if (destroyed || binding == null) return;
        updatePreparedActions();
        if (hasEmbeddedSidePanels()) {
            showEditorPanel();
        } else {
            // Hosted full screen after a rotation to portrait: restore the detail content.
            sidePanel = SIDE_PANEL_EDITOR;
            rebindForConfiguration();
        }
    }

    private boolean isCurrentSidePanel(int generation, String expectedPanel) {
        return !destroyed && generation == sidePanelGeneration && expectedPanel.equals(sidePanel);
    }

    private void addSidePanelRow(LinearLayout target, String label, String value) {
        TextView row = new TextView(this);
        row.setPadding(0, dp(8), 0, dp(8));
        row.setText(getString(R.string.local_game_detail_side_panel_row, label,
            TextUtils.isEmpty(value) ? "—" : value));
        row.setTextColor(ContextCompat.getColor(this, R.color.local_games_on_surface));
        row.setTextSize(13);
        target.addView(row, new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private int assetCategoryLabel(GameAssetCategory category) {
        switch (category) {
            case PREFIX: return R.string.local_game_assets_prefix;
            case BUILD_CACHE: return R.string.local_game_assets_build_cache;
            case CONTAINER: return R.string.local_game_assets_container;
            case SHARED_RUNTIME: return R.string.local_game_assets_shared_runtime;
            case CACHE: return R.string.local_game_assets_cache;
            case LOGS: return R.string.local_game_assets_logs;
            case CONFIGURATION: return R.string.local_game_assets_configuration;
            default: return R.string.local_game_assets_external;
        }
    }

    private void saveDetails() {
        if (game == null) return;
        if (runtimeOptionsView != null && runtimeOptionsView.isBusy()) return;
        Game runtimeGame = runtimeOptionsView == null ? null : runtimeOptionsView.getGameForSave();
        Game launchDraft = runtimeGame == null ? game : runtimeGame;
        clearErrors();
        String name = textOf(binding.gameDetailName).trim();
        if (name.equals(game.getName())) name = launchDraft.getName();
        String workingDirectory = null;
        List<String> arguments;
        boolean valid = true;
        if (name.isEmpty()) {
            binding.gameDetailNameLayout.setError(getString(R.string.local_game_import_invalid_name));
            valid = false;
        }
        try {
            workingDirectory = savedWorkingDirectoryDisplay.equals(textOf(binding.gameDetailWorkingDirectory))
                ? launchDraft.getWorkingDirectory()
                : com.termux.ui.wine.importer.GameWorkingDirectory.relative(
                    resolvedGameRoot(launchDraft), textOf(binding.gameDetailWorkingDirectory));
        } catch (IOException error) {
            binding.gameDetailWorkingDirectoryLayout.setError(
                getString(R.string.local_game_import_invalid_working_directory));
            valid = false;
        }
        try {
            arguments = LaunchArguments.parse(textOf(binding.gameDetailArguments));
            if (arguments.equals(game.getArguments())) arguments = launchDraft.getArguments();
        } catch (IllegalArgumentException error) {
            arguments = new ArrayList<>();
            binding.gameDetailArgumentsLayout.setError(
                getString(R.string.local_game_import_invalid_arguments));
            valid = false;
        }
        if (!valid) return;

        Game updated = new Game(game.getId(), name, launchDraft.getRootUri(), launchDraft.getExecutable(),
            workingDirectory, arguments, game.getArtworkUri(), game.getLastPlayedAt(), game.getCreatedAt());
        persistGame(updated);
    }

    private File resolvedGameRoot() throws IOException {
        return resolvedGameRoot(game);
    }

    private File resolvedGameRoot(Game snapshot) throws IOException {
        ResolvedGameDirectory resolved = appHost.resolveGameDirectory(snapshot.getRootUri());
        if (!resolved.isResolved()) throw new IOException("game_directory_unavailable");
        return new File(resolved.getPath());
    }

    private String workingDirectoryDisplay() {
        try {
            return com.termux.ui.wine.importer.GameWorkingDirectory.display(
                resolvedGameRoot(), game.getWorkingDirectory());
        } catch (IOException error) {
            binding.gameDetailWorkingDirectoryLayout.setError(
                getString(R.string.local_game_import_working_directory_missing));
            return "";
        }
    }

    private void persistGame(Game updated) {
        saveFailed = false;
        runtimeReady = false;
        ++readinessGeneration;
        int generation = ++operationGeneration;
        RuntimeProfile selectedProfile = runtimeOptionsView == null ? null : runtimeOptionsView.getProfileForSave();
        setFormEnabled(false);
        setProgressVisible(true);
        ioExecutor.execute(() -> {
            String error = null;
            String preparationTaskId = null;
            boolean rootfs = false;
            try {
                com.termux.ui.wine.importer.GameLaunchPaths.validate(updated, resolvedGameRoot(updated));
                com.termux.ui.wine.importer.GameImportDrafts drafts =
                    new com.termux.ui.wine.importer.GameImportDrafts(getFilesDir());
                RuntimeProfile profile = selectedProfile != null ? selectedProfile
                    : drafts.editingProfiles(updated.getId()).find(updated.getId())
                        .orElseThrow(() -> new IOException("runtime_profile_missing"));
                com.termux.ui.wine.api.WineCDriveBackupTasks.requireAvailable(getFilesDir());
                RuntimeProfile before = new com.termux.ui.wine.data.FileRuntimeProfileRepository(
                    new com.termux.ui.data.GameStoragePaths(getFilesDir()).getProfilesDirectory())
                    .find(profile.getId()).orElse(null);
                drafts.commit(updated, profile);
                gameRepository = drafts.editingGames(updated.getId());
                rootfs = profile.getRuntimeBackendType() ==
                    com.termux.ui.wine.domain.GameRuntimeBackendType.ROOTFS_PROOT;
                preparationTaskId = com.termux.ui.wine.api.RuntimeWarmup.warmAfterSave(this, before, profile);
            } catch (IOException | RuntimeException saveError) {
                error = safeMessage(saveError);
            }
            String failure = error;
            String taskId = preparationTaskId;
            boolean proot = rootfs;
            runOnUiThread(() -> {
                if (!isCurrent(generation)) return;
                setProgressVisible(false);
                setFormEnabled(true);
                if (failure != null) {
                    saveFailed = true;
                    updatePreparedActions();
                    showError(getString(R.string.local_game_detail_save_failed, failure));
                } else {
                    game = updated;
                    setResult(Activity.RESULT_OK);
                    startActivity(LocalGames.createLibraryIntentShowingSetupConsole(this, taskId, proot));
                    finish();
                }
            });
        });
    }

    private void replaceCover(Uri sourceUri) {
        if (game == null) return;
        Game current = game;
        int generation = ++operationGeneration;
        setFormEnabled(false);
        setProgressVisible(true);
        ioExecutor.execute(() -> {
            Game updated = null;
            Bitmap cover = null;
            String error = null;
            try (InputStream input = getContentResolver().openInputStream(sourceUri)) {
                if (input == null) throw new IOException("cover_provider_returned_null_stream");
                try (GameArtworkStore.Mutation mutation =
                         artworkStore.stageReplacement(current.getId(), input)) {
                    updated = copyWithArtwork(current, mutation.getReference());
                    gameRepository.save(updated);
                    mutation.commit();
                    cover = artworkLoader.load(updated.getArtworkUri(), 512);
                }
            } catch (IOException | RuntimeException coverError) {
                error = safeMessage(coverError);
            }
            Game saved = updated;
            Bitmap loadedCover = cover;
            String failure = error;
            runOnUiThread(() -> {
                if (!isCurrent(generation)) return;
                setProgressVisible(false);
                setFormEnabled(true);
                if (failure != null) {
                    showError(getString(R.string.local_game_detail_cover_failed, failure));
                } else {
                    game = saved;
                    setResult(Activity.RESULT_OK);
                    renderCover(loadedCover);
                    binding.gameDetailRemoveCover.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private void removeCover() {
        if (game == null || game.getArtworkUri().isEmpty()) return;
        Game current = game;
        int generation = ++operationGeneration;
        setFormEnabled(false);
        setProgressVisible(true);
        ioExecutor.execute(() -> {
            Game updated = null;
            String error = null;
            try (GameArtworkStore.Mutation mutation = artworkStore.stageRemoval(current.getId())) {
                updated = copyWithArtwork(current, "");
                gameRepository.save(updated);
                mutation.commit();
            } catch (IOException | RuntimeException removeError) {
                error = safeMessage(removeError);
            }
            Game saved = updated;
            String failure = error;
            runOnUiThread(() -> {
                if (!isCurrent(generation)) return;
                setProgressVisible(false);
                setFormEnabled(true);
                if (failure != null) {
                    showError(getString(R.string.local_game_detail_cover_failed, failure));
                } else {
                    game = saved;
                    setResult(Activity.RESULT_OK);
                    renderCover(null);
                    binding.gameDetailRemoveCover.setVisibility(View.GONE);
                }
            });
        });
    }

    private void confirmDelete() {
        if (isImportDraft()) { discardImport(); return; }
        if (game == null) return;
        String[] options = {
            getString(R.string.local_game_detail_uninstall_prefix),
            getString(R.string.local_game_detail_uninstall_cache),
            getString(R.string.local_game_detail_uninstall_logs),
            getString(R.string.local_game_detail_uninstall_configuration)
        };
        boolean[] selections = new boolean[options.length];
        new FrostedDialogBuilder(this)
            .setTitle(getString(R.string.local_game_detail_uninstall_title, game.getName()))
            .setMultiChoiceItems(options, selections,
                (dialog, which, checked) -> selections[which] = checked)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.local_game_detail_delete_confirm,
                (dialog, which) -> deleteGame(GameUninstallPlan.keepPrivateAssets(game.getId())
                    .withSelections(selections[0], selections[1], selections[2], selections[3])))
            .show();
    }

    private void deleteGame(GameUninstallPlan plan) {
        Game current = game;
        if (current == null) return;
        int generation = ++operationGeneration;
        setFormEnabled(false);
        setProgressVisible(true);
        ioExecutor.execute(() -> {
            String error = null;
            try {
                new GameUninstaller(getFilesDir(), com.termux.ui.api.LocalGames.requireHost(this)).execute(plan);
            } catch (IOException | RuntimeException deleteError) {
                error = safeMessage(deleteError);
            }
            String failure = error;
            runOnUiThread(() -> {
                if (!isCurrent(generation)) return;
                if (failure != null) {
                    setProgressVisible(false);
                    setFormEnabled(true);
                    showError(getString(R.string.local_game_detail_delete_failed, failure));
                } else {
                    setResult(Activity.RESULT_OK);
                    finish();
                }
            });
        });
    }

    private void renderCover(@Nullable Bitmap cover) {
        currentCover = cover;
        if (cover == null) {
            binding.gameDetailCover.setPadding(dp(72), dp(72), dp(72), dp(72));
            binding.gameDetailCover.setImageResource(R.drawable.local_games_cover_placeholder);
        } else {
            binding.gameDetailCover.setPadding(0, 0, 0, 0);
            binding.gameDetailCover.setImageBitmap(cover);
        }
    }

    private void setFormEnabled(boolean enabled) {
        formEnabled = enabled;
        binding.gameDetailName.setEnabled(enabled);
        binding.gameDetailWorkingDirectory.setEnabled(enabled);
        binding.gameDetailArguments.setEnabled(enabled);
        binding.gameDetailChangeCover.setEnabled(enabled);
        binding.gameDetailRemoveCover.setEnabled(enabled);
        binding.gameDetailSave.setEnabled(enabled);
        updatePreparedActions();
        binding.gameDetailRuntimeProfile.setEnabled(enabled);
        binding.gameDetailDelete.setEnabled(enabled);
    }

    private boolean preparedActionsAllowed() {
        if (destroyed || !resumed || binding == null || game == null || !formEnabled
            || saveFailed || !runtimeReady || accessState != GameAccessState.ACCESSIBLE) return false;
        return game.getName().equals(textOf(binding.gameDetailName).trim())
            && savedWorkingDirectoryDisplay.equals(textOf(binding.gameDetailWorkingDirectory))
            && LaunchArguments.format(game.getArguments()).equals(textOf(binding.gameDetailArguments))
            && (runtimeOptionsView == null || !runtimeOptionsView.hasUnsavedChanges());
    }

    private void updatePreparedActions() {
        if (binding == null) return;
        binding.gameDetailSave.setEnabled(formEnabled
            && (runtimeOptionsView == null || !runtimeOptionsView.isBusy()));
        boolean enabled = preparedActionsAllowed();
        binding.gameDetailLaunch.setEnabled(enabled);
        binding.gameDetailAssets.setEnabled(formEnabled && !isImportDraft());
    }

    private void runPreparedAction(Runnable action) {
        if (!preparedActionsAllowed()) return;
        // Re-read before executing: the visible state may predate a preparation failure.
        refreshReadiness(action);
    }

    private void refreshReadiness(@Nullable Runnable action) {
        int generation = ++readinessGeneration;
        runtimeReady = false;
        updatePreparedActions();
        if (!resumed || destroyed || game == null) return;
        String id = game.getId();
        ioExecutor.execute(() -> {
            boolean ready = false;
            GameAccessState checkedAccess = null;
            try {
                GameStoragePaths paths = new GameStoragePaths(getFilesDir());
                RuntimeProfile profile = new FileRuntimeProfileRepository(paths.getProfilesDirectory())
                    .find(id).orElse(null);
                ready = new GameEditorReadiness(paths).isReady(profile);
                Optional<Game> persisted = gameRepository.find(id);
                if (persisted.isPresent()) checkedAccess = accessProbe.check(persisted.get());
            } catch (IOException | RuntimeException error) {
                android.util.Log.w("GameDetail", "Unable to read preparation status", error);
            }
            boolean result = ready;
            GameAccessState access = checkedAccess;
            runOnUiThread(() -> {
                if (destroyed || !resumed || generation != readinessGeneration) return;
                runtimeReady = result;
                accessState = access;
                updatePreparedActions();
                if (game != null && !new com.termux.ui.wine.importer.GameImportDrafts(getFilesDir()).isDraft(id)
                        && !new File(new GameStoragePaths(getFilesDir()).getLibraryDirectory(), id + ".properties").isFile()) {
                    finish();
                    return;
                }
                if (action != null && preparedActionsAllowed()) action.run();
            });
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        GameStoragePaths paths = new GameStoragePaths(getFilesDir());
        for (File directory : new File[] {paths.getPrefixSetupTasksDirectory(),
                paths.getRuntimeSetupTasksDirectory(), paths.getProfilesDirectory()}) {
            if (!directory.isDirectory()) continue;
            FileObserver observer = new FileObserver(directory.getAbsolutePath(),
                FileObserver.CLOSE_WRITE | FileObserver.MOVED_TO | FileObserver.DELETE | FileObserver.DELETE_SELF) {
                @Override public void onEvent(int event, @Nullable String path) {
                    if (path == null || path.endsWith(".properties")) runOnUiThread(() -> {
                        if (resumed && !destroyed) refreshReadiness(null);
                    });
                }
            };
            observer.startWatching();
            readinessObservers.add(observer);
        }
        refreshReadiness(null);
    }

    @Override
    protected void onPause() {
        resumed = false;
        ++readinessGeneration;
        runtimeReady = false;
        updatePreparedActions();
        for (FileObserver observer : readinessObservers) observer.stopWatching();
        readinessObservers.clear();
        super.onPause();
    }

    private void clearErrors() {
        binding.gameDetailNameLayout.setError(null);
        binding.gameDetailWorkingDirectoryLayout.setError(null);
        binding.gameDetailArgumentsLayout.setError(null);
        binding.gameDetailError.setVisibility(View.GONE);
        errorMessage = null;
    }

    private void captureFormForRestore() {
        restoredName = textOf(binding.gameDetailName);
        restoredWorkingDirectory = textOf(binding.gameDetailWorkingDirectory);
        restoredArguments = textOf(binding.gameDetailArguments);
    }

    private void showError(String error) {
        errorMessage = error;
        binding.gameDetailError.setText(error);
        binding.gameDetailError.setVisibility(View.VISIBLE);
    }

    private boolean isCurrent(int generation) {
        return !destroyed && binding != null && generation == operationGeneration;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static Game copyWithArtwork(Game game, String artworkUri) {
        return new Game(game.getId(), game.getName(), game.getRootUri(), game.getExecutable(),
            game.getWorkingDirectory(), game.getArguments(), artworkUri, game.getLastPlayedAt(), game.getCreatedAt());
    }

    private static String textOf(android.widget.TextView view) {
        return view.getText() == null ? "" : view.getText().toString();
    }

    private static String safeMessage(Throwable error) {
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    @Override
    public void onBackPressed() {
        if (SIDE_PANEL_RUNTIME.equals(sidePanel) && runtimeOptionsView != null) {
            runtimeOptionsView.navigateBack();
            return;
        }
        if (hasEmbeddedSidePanels() && !SIDE_PANEL_EDITOR.equals(sidePanel)) {
            ++sidePanelGeneration;
            showEditorPanel();
            return;
        }
        if (isImportDraft()) {
            if (game == null) { discardImport(); return; }
            new FrostedDialogBuilder(this)
                .setTitle(R.string.local_game_runtime_save_dialog_title)
                .setMessage(getString(R.string.local_game_runtime_save_dialog_message, game.getName()))
                .setNegativeButton(R.string.local_game_runtime_save_dialog_discard,
                    (dialog, which) -> discardImport())
                .setNeutralButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.local_game_runtime_save, (dialog, which) -> saveDetails())
                .show();
            return;
        }
        super.onBackPressed();
    }

    private boolean isImportDraft() {
        return !TextUtils.isEmpty(gameId)
            && new com.termux.ui.wine.importer.GameImportDrafts(getFilesDir()).isDraft(gameId);
    }

    private void discardImport() {
        setFormEnabled(false);
        ioExecutor.execute(() -> {
            try {
                new com.termux.ui.wine.importer.GameImportDrafts(getFilesDir()).discard(gameId);
                runOnUiThread(() -> { if (!destroyed) finish(); });
            } catch (IOException | RuntimeException error) {
                runOnUiThread(() -> {
                    if (!destroyed) {
                        setFormEnabled(true);
                        showError(safeMessage(error));
                    }
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        ++operationGeneration;
        ++sidePanelGeneration;
        if (runtimeOptionsView != null) runtimeOptionsView.release();
        ioExecutor.shutdownNow();
        binding = null;
        super.onDestroy();
    }
}
