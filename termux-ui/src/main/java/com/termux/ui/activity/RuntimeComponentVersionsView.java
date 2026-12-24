package com.termux.ui.activity;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;

import com.termux.ui.R;
import com.termux.ui.api.ComponentTasks;
import com.termux.ui.api.CustomComponentInstallTasks;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.RuntimeComponentVariant;
import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.components.catalog.ComponentCatalogItem;
import com.termux.ui.components.catalog.ComponentCatalogRepository;
import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.components.index.ComponentIndex;
import com.termux.ui.components.index.ComponentIndexParser;
import com.termux.ui.components.install.ComponentInstallationReader;
import com.termux.ui.components.install.InstalledComponent;
import com.termux.ui.data.FileComponentTaskRepository;
import com.termux.ui.data.CustomComponentInstallation;
import com.termux.ui.data.FileCustomComponentInstallTaskRepository;
import com.termux.ui.data.FileCustomRuntimeComponentRepository;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.ComponentTask;
import com.termux.ui.domain.ComponentTaskState;
import com.termux.ui.domain.CustomComponentInstallTask;
import com.termux.ui.domain.CustomComponentInstallTaskState;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.RuntimeTranslator;
import com.termux.ui.wine.domain.DxvkFamily;
import com.termux.ui.wine.runtime.NativeTurnipVersions;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import androidx.activity.ComponentActivity;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import static com.termux.ui.activity.RuntimeComponentVersionsActivity.*;

/** Shared component list and operation pages, embedded or hosted independently. */
public final class RuntimeComponentVersionsView extends LinearLayout implements AutoCloseable {
    public interface Listener {
        void onClosed();
        void onSelected(Intent selection);
    }
    private final ComponentActivity activity;
    private final Listener listener;
    private final Intent request;
    private boolean closed;
    private final LifecycleEventObserver lifecycle = (owner, event) -> {
        if (event == Lifecycle.Event.ON_RESUME) resume();
        else if (event == Lifecycle.Event.ON_PAUSE) pause();
        else if (event == Lifecycle.Event.ON_DESTROY) close();
    };
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable refresh = () -> reload();
    private ActivityResultLauncher<String[]> filePicker;
    private CustomRuntimeComponent.Kind kind;
    private GameRuntimeBackendType backend;
    private RuntimeTranslator locked;
    private Mode mode;
    private DxvkFamily dxvkFamily;
    private String selected;
    private String pendingCustomId;
    private GameStoragePaths paths;
    private FileCustomRuntimeComponentRepository customComponents;
    private LinearLayout content;
    private ScrollView scroll;
    private Toolbar toolbar;
    private String operationId;
    private int listScrollY;
    private int operationScrollY;
    private boolean restoreScroll;
    private List<Row> installedRows = new ArrayList<>();
    private List<Row> onlineRows = new ArrayList<>();
    private boolean loading;
    private boolean resumed;
    private String signature;


    public RuntimeComponentVersionsView(ComponentActivity activity, Intent request,
            @Nullable Bundle state, Listener listener) {
        super(activity);
        this.activity = activity;
        this.listener = listener;
        this.request = new Intent(request);
        try {
            kind = CustomRuntimeComponent.Kind.valueOf(request.getStringExtra(EXTRA_KIND));
            backend = GameRuntimeBackendType.fromStorageValue(request.getStringExtra(EXTRA_BACKEND));
            mode = Mode.valueOf(request.getStringExtra(EXTRA_MODE));
            String family = request.getStringExtra(EXTRA_DXVK_FAMILY);
            dxvkFamily = kind == CustomRuntimeComponent.Kind.DXVK && family != null
                ? DxvkFamily.valueOf(family) : null;
            String value = request.getStringExtra(EXTRA_LOCKED_TRANSLATOR);
            locked = value == null ? null : RuntimeTranslator.fromStorageValue(value);
            if (!RuntimeComponentVersions.supports(kind, backend)) throw new IllegalArgumentException("component_scope_unsupported");
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("component_request_invalid", error);
        }
        selected = request.getStringExtra(EXTRA_SELECTION_ID);
        pendingCustomId = state == null ? null : state.getString("pendingCustomId");
        if (state != null) {
            operationId = state.getString("operationId");
            listScrollY = state.getInt("listScrollY");
            operationScrollY = state.getInt("operationScrollY");
            restoreScroll = true;
        }
        if (kind == CustomRuntimeComponent.Kind.BOX64) {
            selected = RuntimeComponentVersions.selectedBox64Id(backend, selected);
        }
        paths = new GameStoragePaths(getFilesDir());
        customComponents = new FileCustomRuntimeComponentRepository(paths.getCustomRuntimeComponentsDirectory());
        LinearLayout root = this;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(color(R.color.local_games_background));
        toolbar = new Toolbar(activity);
        toolbar.setTitle(getString(R.string.component_versions_title, familyTitle()));
        toolbar.setSubtitle(backend == GameRuntimeBackendType.ROOTFS_PROOT ? "PRoot" : "Native");
        toolbar.setTitleTextColor(color(R.color.local_games_on_surface));
        toolbar.setSubtitleTextColor(color(R.color.local_games_on_surface_secondary));
        toolbar.setNavigationIcon(R.drawable.local_games_ic_back);
        if (toolbar.getNavigationIcon() != null) toolbar.getNavigationIcon().setTint(color(R.color.local_games_on_surface));
        toolbar.setNavigationContentDescription(androidx.appcompat.R.string.abc_action_bar_up_description);
        toolbar.setNavigationOnClickListener(view -> navigateBack());
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, getResources().getDimensionPixelSize(R.dimen.local_games_toolbar_height)));
        scroll = new ScrollView(activity);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(12), dp(16), dp(24));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        // Registry registration without a LifecycleOwner supports embedding after onStart.
        // The stable key and saved pending id also cover a system picker across recreation.
        filePicker = activity.getActivityResultRegistry().register("runtime.component.document",
            new ActivityResultContracts.OpenDocument(), uri -> handler.post(() -> picked(uri)));
        activity.getLifecycle().addObserver(lifecycle);
    }

    private void picked(@Nullable Uri uri) {
        if (isDestroyed()) return;
        String reinstallId = pendingCustomId;
        pendingCustomId = null;
        if (uri == null) return;
        if (reinstallId != null) {
            try {
                CustomRuntimeComponent component = customComponents.find(reinstallId)
                    .orElseThrow(() -> new IOException("custom_component_unknown"));
                enqueueCustom(component.getId(), component.getKind(), component.getTranslator(), component.getDisplayName(), uri);
            } catch (IOException error) { fail(error); }
        } else showCustomComponentMetadataDialog(kind, backend == GameRuntimeBackendType.ROOTFS_PROOT, uri);
    }

    public Intent request() { return new Intent(request); }
    public Bundle saveState() {
        Bundle state = new Bundle();
        state.putString("pendingCustomId", pendingCustomId);
        rememberScroll();
        state.putString("operationId", operationId);
        state.putInt("listScrollY", listScrollY);
        state.putInt("operationScrollY", operationScrollY);
        return state;
    }


    private void resume() {
        if (closed) return;
        resumed = true;
        reload();
    }
    private void pause() {
        resumed = false;
        handler.removeCallbacks(refresh);
    }
    @Override public void close() {
        if (closed) return;
        closed = true;
        pause();
        activity.getLifecycle().removeObserver(lifecycle);
        if (filePicker != null) filePicker.unregister();
        handler.removeCallbacksAndMessages(null);
        ioExecutor.shutdownNow();
    }
    private boolean isFinishing() { return activity.isFinishing(); }
    private boolean isDestroyed() { return closed || activity.isDestroyed(); }
    private void runOnUiThread(Runnable task) { handler.post(() -> { if (!isDestroyed()) task.run(); }); }
    private String getString(int id, Object... args) { return activity.getString(id, args); }
    private File getFilesDir() { return activity.getFilesDir(); }
    private android.content.res.AssetManager getAssets() { return activity.getAssets(); }
    private static final class Row {
        final String id, name;
        final ComponentDescriptor descriptor;
        final ComponentTask task;
        final boolean available;
        int description;
        CustomRuntimeComponent custom;
        Row(String id, String name, ComponentDescriptor descriptor, ComponentTask task, boolean available) {
            this.id = id; this.name = name; this.descriptor = descriptor; this.task = task; this.available = available;
        }
    }

    private String familyTitle() {
        return dxvkFamily == null ? RuntimeComponentVersions.displayName(kind) : dxvkFamily.displayName();
    }

    private boolean acceptsFamily(String id, String name) {
        return dxvkFamily == null || dxvkFamily == DxvkFamily.of(id, name);
    }

    private String componentName(String id, String name) {
        return NativeTurnipVersions.MESA_27.equals(id) ? NativeTurnipVersions.displayName(id) : name;
    }

    private void reload() {
        if (!resumed || loading || isFinishing() || isDestroyed()) return;
        loading = true;
        ioExecutor.execute(() -> {
            try {
                List<Row> installed = new ArrayList<>();
                List<Row> online = new ArrayList<>();
                Map<String, Row> unique = new LinkedHashMap<>();
                String selectedName = selected;
                CustomRuntimeComponent.Kind selectedKind = com.termux.ui.wine.runtime.DirectXDisplayNames.kindOf(selected);
                for (RuntimeComponentVariant entry : LocalGames.requireHost(activity)
                    .listInstalledRuntimeComponentVariants(kind, backend)) {
                    if (entry.getKind() != kind || entry.getBackendType() != backend) throw new IOException("component_variant_scope_mismatch");
                    if (entry.getId().equals(selected)) selectedName = entry.getDisplayName();
                    if (entry.getId().equals(selected)) selectedKind = entry.getKind();
                    if (!acceptsFamily(entry.getId(), entry.getDisplayName())) continue;
                    unique.put(entry.getId(), new Row(entry.getId(), componentName(entry.getId(), entry.getDisplayName()), null, null, true));
                }
                for (CustomRuntimeComponent entry : customComponents.list()) {
                    if (entry.getBackendType() == backend && entry.getId().equals(selected)) {
                        selectedName = entry.getDisplayName();
                        selectedKind = entry.getKind();
                    }
                    if (!RuntimeComponentVersions.accepts(entry, kind, backend, locked)) continue;
                    if (entry.getId().equals(selected)) selectedName = entry.getDisplayName();
                    if (!acceptsFamily(entry.getId(), entry.getDisplayName())) continue;
                    boolean available = CustomComponentInstallation.isAvailable(paths, entry);
                    Row row = new Row(entry.getId(), entry.getDisplayName(), null, null, available);
                    row.custom = entry;
                    if (available) unique.put(entry.getId(), row);
                    else online.add(row);
                }
                if (kind == CustomRuntimeComponent.Kind.WINED3D) {
                    String builtin = backend == GameRuntimeBackendType.ROOTFS_PROOT ? "rootfs-wined3d" : "wined3d";
                    unique.put(builtin, new Row(builtin, getString(R.string.component_wine_builtin), null, null, true));
                } else if (kind == CustomRuntimeComponent.Kind.VIRGL_CLIENT) {
                    String builtin = backend == GameRuntimeBackendType.ROOTFS_PROOT ? "rootfs-virgl-mesa" : "virgl";
                    boolean available = backend == GameRuntimeBackendType.ROOTFS_PROOT
                        ? new File(paths.getSharedRootfsDirectory(), "usr/lib/aarch64-linux-gnu/libGL.so.1").isFile()
                        : LocalGames.requireHost(activity).isRuntimeComponentAvailable("virgl-mesa");
                    if (available) unique.put(builtin,
                        new Row(builtin, getString(R.string.component_environment_builtin), null, null, true));
                } else if (kind == CustomRuntimeComponent.Kind.VIRGL_HOST) {
                    unique.put("", new Row("", getString(R.string.component_virgl_host_default), null, null, true));
                }
                ComponentStoragePaths storage = new ComponentStoragePaths(getFilesDir());
                ComponentInstallationReader receipts = new ComponentInstallationReader(storage.getInstallDirectory());
                ComponentIndex index;
                try (InputStream stream = getAssets().open("termux-app-packages/index-v1.json")) {
                    index = new ComponentIndexParser().parse(stream);
                }
                // Hangover belongs to the base image, not to the downloadable component catalog.
                if (kind == CustomRuntimeComponent.Kind.WINE && backend == GameRuntimeBackendType.ROOTFS_PROOT
                    && (locked == null || locked == RuntimeTranslator.HANGOVER)) {
                    boolean ready = new com.termux.ui.wine.runtime.RuntimeEnvironmentStatus(paths).rootfsState()
                        == com.termux.ui.wine.domain.RuntimeReadinessState.READY;
                    Row bundled = new Row(RuntimeComponentVersions.PREINSTALLED_HANGOVER, "Hangover 11.16", null, null, ready);
                    bundled.description = ready ? R.string.component_versions_preinstalled_ready
                        : paths.getSharedRootfsContainerDirectory().exists()
                            ? R.string.component_versions_preinstalled_incomplete
                            : R.string.component_versions_preinstalled_pending;
                    unique.put(bundled.id, bundled);
                }
                for (ComponentCatalogItem item : new ComponentCatalogRepository(index,
                    new FileComponentTaskRepository(storage.getTasksDirectory()), receipts).load()) {
                    ComponentDescriptor descriptor = item.getDescriptor();
                    if (!RuntimeComponentVersions.accepts(descriptor, kind, backend, locked)) continue;
                    if (descriptor.getId().equals(selected)) selectedName = descriptor.getDisplayName();
                    if (!acceptsFamily(descriptor.getId(), descriptor.getDisplayName())) continue;
                    InstalledComponent receipt = receipts.read(descriptor.getId()).getActive().orElse(null);
                    boolean available = receipt != null &&
                        receipt.getDirectory().isDirectory();
                    if (backend == GameRuntimeBackendType.GLIBC_TERMUX_BOX || com.termux.ui.wine.domain.OpenGLComponents.isHost(descriptor.getId())) {
                        available = LocalGames.requireHost(activity).isRuntimeComponentAvailable(descriptor.getId(),
                            descriptor.getVersion(), descriptor.getSha256());
                    }
                    if (available && com.termux.ui.wine.domain.OpenGLComponents.contains(descriptor.getId())) {
                        try { if (receipt == null) throw new IOException("opengl_receipt_missing");
                            com.termux.ui.wine.domain.OpenGLComponents.validatePayload(receipt.getDirectory(), descriptor.getId()); }
                        catch (IOException error) { available = false; }
                    }
                    String selectionId = RuntimeComponentVersions.catalogSelectionId(descriptor, kind, backend);
                    ComponentTask task = item.getTask().orElse(null);
                    Row row = new Row(selectionId, componentName(selectionId, descriptor.getDisplayName()), descriptor, task, available);
                    if (selectionId != null && available) unique.put(selectionId, row);
                    else if (!available) online.add(row);
                }
                installed.addAll(unique.values());
                String scopedSelection = acceptsFamily(selected, selectedName)
                    ? RuntimeComponentVersions.selectionForKind(kind, selected, selectedKind) : "";
                runOnUiThread(() -> {
                    loading = false;
                    selected = scopedSelection;
                    if (!isDestroyed() && !isFinishing()) render(installed, online);
                    if (resumed) handler.postDelayed(refresh, 1500);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    loading = false;
                    if (isDestroyed() || isFinishing()) return;
                    signature = null;
                    SettingsMenuBuilder menu = new SettingsMenuBuilder(activity, content);
                    menu.row(getString(R.string.component_versions_failed, error.getMessage()),
                        getString(R.string.component_versions_retry), view -> reload());
                });
            }
        });
    }

    private void render(List<Row> installed, List<Row> online) {
        installedRows = new ArrayList<>(installed);
        onlineRows = new ArrayList<>(online);
        if (operationId != null) {
            Row operation = findOperation();
            if (operation != null) {
                renderOperations(operation);
                return;
            }
            operationId = null;
            restoreScroll = true;
            signature = null;
            Toast.makeText(activity, R.string.component_versions_selection_unavailable, Toast.LENGTH_LONG).show();
        }
        toolbar.setTitle(getString(R.string.component_versions_title, familyTitle()));
        StringBuilder next = new StringBuilder();
        for (Row row : installed) next.append(row.id).append(row.name).append(row.description).append(row.task == null ? "" : row.task.getState());
        for (Row row : online) next.append(row.id).append(row.available)
            .append(row.task == null ? "" : row.task.getState().name());
        next.append(selected).append(mode);
        if (next.toString().equals(signature)) return;
        signature = next.toString();
        if (!restoreScroll) rememberScroll();
        int scrollY = listScrollY;
        restoreScroll = false;
        SettingsMenuBuilder menu = new SettingsMenuBuilder(activity, content);
        List<Row> preinstalled = new ArrayList<>();
        List<Row> separate = new ArrayList<>();
        for (Row row : installed) (row.description != 0 ? preinstalled : separate).add(row);
        boolean currentFound = false;
        if (!preinstalled.isEmpty()) {
            menu.heading(getString(R.string.component_versions_preinstalled));
            for (Row row : preinstalled) {
                boolean current = row.id.equals(selected);
                currentFound |= current;
                String description = getString(row.description);
                if (current) description += " · " + getString(R.string.component_versions_current);
                LinearLayout item = mode == Mode.SELECT
                    ? FrostedMenuRow.addChoice(activity, content, row.name, description, current, view -> choose(row.id))
                    : FrostedMenuRow.add(activity, content, row.name, description, 1, false, null);
                addActions(item, row);
            }
        }
        installed = separate;
        if (!installed.isEmpty() || preinstalled.isEmpty()) {
            menu.heading(getString(R.string.component_versions_installed));
            if (installed.isEmpty()) menu.row(getString(R.string.component_versions_empty), null, null);
        }
        for (Row row : installed) {
            boolean current = row.id.equals(selected);
            currentFound |= current;
            LinearLayout item;
            if (mode == Mode.SELECT) {
                item = FrostedMenuRow.addChoice(activity, content, row.name,
                    getString(current ? R.string.component_versions_current : R.string.component_versions_installed),
                    current, view -> choose(row.id));
            } else item = FrostedMenuRow.add(activity, content, row.name,
                getString(R.string.component_versions_installed), 1, false, null);
            addActions(item, row);
        }
        if (mode == Mode.SELECT && selected != null && !selected.isEmpty() && !currentFound) {
            menu.row(getString(R.string.component_versions_missing, selected), null, null);
        }
        if (RuntimeComponentVersions.allowsManualInstall(kind, backend, locked)) {
            menu.row(getString(R.string.component_versions_manual), null, view ->
                filePicker.launch(new String[] {"application/x-xz", "application/zstd", "application/gzip",
                    "application/x-tar", "application/octet-stream"}));
        }
        if (!online.isEmpty()) {
            menu.heading(getString(R.string.component_actions_available));
            for (Row row : online) {
                FrostedMenuRow.add(activity, content, row.name,
                    getString(row.task != null && row.task.getState().shouldRecoverAutomatically()
                        ? R.string.component_versions_in_progress : R.string.component_versions_download),
                    1, true, view -> openOperations(row));
            }
        }
        scroll.post(() -> { if (operationId == null) scroll.scrollTo(0, scrollY); });
    }

    private void addActions(LinearLayout item, Row row) {
        if (row.descriptor == null && row.custom == null &&
            !com.termux.ui.components.install.WineComponentCleanup.HANGOVER.equals(row.id)) return;
        if (row.descriptor != null) androidx.appcompat.widget.TooltipCompat.setTooltipText(item, row.descriptor.getSummary());
        android.widget.ImageButton button = new android.widget.ImageButton(activity);
        button.setImageResource(R.drawable.local_games_ic_chevron_right);
        button.setImageTintList(android.content.res.ColorStateList.valueOf(color(R.color.local_games_on_surface)));
        button.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        button.setContentDescription(getString(R.string.component_actions_menu, row.name));
        button.setOnClickListener(view -> openOperations(row));
        item.addView(button, new LinearLayout.LayoutParams(dp(48), dp(48)));
    }

    private void openOperations(Row row) {
        rememberScroll();
        operationId = row.id;
        operationScrollY = 0;
        restoreScroll = true;
        signature = null;
        render(installedRows, onlineRows);
    }

    @Nullable private Row findOperation() {
        // Downloadable metadata takes precedence over legacy host-only rows with the same id.
        for (Row row : onlineRows) if (row.id.equals(operationId)) return row;
        for (Row row : installedRows) if (row.id.equals(operationId)) return row;
        return null;
    }

    private void rememberScroll() {
        if (scroll == null || restoreScroll) return;
        if (operationId == null) listScrollY = scroll.getScrollY();
        else operationScrollY = scroll.getScrollY();
    }

    public void navigateBack() {
        if (closed) return;
        if (operationId == null) { listener.onClosed(); return; }
        rememberScroll();
        operationId = null;
        signature = null;
        restoreScroll = true;
        render(installedRows, onlineRows);
    }

    private void renderOperations(Row row) {
        boolean bundled = com.termux.ui.components.install.WineComponentCleanup.HANGOVER.equals(row.id);
        String next = "operation:" + row.id + ":" + row.available + ":" + row.description + ":"
            + (row.task == null ? "" : row.task.getState().name());
        if (next.equals(signature)) return;
        signature = next;
        if (!restoreScroll) rememberScroll();
        int scrollY = operationScrollY;
        restoreScroll = false;
        toolbar.setTitle(row.name);
        SettingsMenuBuilder menu = new SettingsMenuBuilder(activity, content);
        menu.row(getString(row.available ? R.string.component_versions_installed
            : R.string.component_versions_not_installed), null, null);
        if (kind == CustomRuntimeComponent.Kind.WINE || row.available) {
            menu.row(getString(bundled ? R.string.component_actions_clear_wine_data : R.string.component_actions_uninstall),
                null, view -> runOperation(1));
        }
        if (!bundled) menu.row(getString(row.available ? R.string.local_games_component_reinstall
            : R.string.local_games_component_install), null, view -> runOperation(row.available ? 2 : 3));
        scroll.post(() -> {
            if (row.id.equals(operationId)) scroll.scrollTo(0, scrollY);
        });
    }

    private void runOperation(int action) {
        if (isDestroyed()) return;
        Row row = findOperation();
        if (row == null) { navigateBack(); return; }
        if ((action == 2 || (action == 3 && row.custom != null)) && kind == CustomRuntimeComponent.Kind.WINE) {
            new FrostedDialogBuilder(activity, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.local_games_component_reinstall)
                .setMessage(getString(R.string.component_reinstall_wine_confirm, row.name))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.local_games_component_reinstall, (dialog, which) -> performOperation(row, action)).show();
            return;
        }
        performOperation(row, action);
    }

    private void performOperation(Row row, int action) {
        if (action == 1) uninstall(row);
        else if (row.custom != null) {
            pendingCustomId = row.custom.getId();
            filePicker.launch(new String[]{"application/octet-stream", "application/x-xz", "application/x-tar", "application/zstd", "application/gzip"});
        } else if (action == 2 && row.available && row.descriptor != null) {
            com.termux.ui.platform.ExternalStorageAccess.ensure(activity, () -> {
                if (!isDestroyed()) ComponentTaskConsoleDialog.show(activity, ComponentTasks.install(activity, row.descriptor.getId(), true));
            });
        } else if (action == 3 && !row.available && row.descriptor != null) install(row);
    }

    private void uninstall(Row row) {
        if (kind != CustomRuntimeComponent.Kind.WINE) {
            com.termux.ui.platform.ExternalStorageAccess.ensure(activity, () -> uninstallReady(row));
            return;
        }
        boolean bundled = com.termux.ui.components.install.WineComponentCleanup.HANGOVER.equals(row.id);
        new FrostedDialogBuilder(activity, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(bundled ? R.string.component_actions_clear_wine_data : R.string.component_actions_uninstall)
            .setMessage(getString(bundled ? R.string.component_clear_wine_data_confirm : R.string.component_uninstall_wine_confirm, row.name))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(bundled ? R.string.component_actions_clear_wine_data : R.string.component_actions_uninstall,
                (dialog, which) -> com.termux.ui.platform.ExternalStorageAccess.ensure(activity, () -> uninstallReady(row)))
            .show();
    }

    private void uninstallReady(Row row) {
        if (isDestroyed()) return;
        Toast.makeText(activity, R.string.component_actions_removing, Toast.LENGTH_SHORT).show();
        ComponentTasks.uninstall(activity, row.id, new android.os.ResultReceiver(handler) {
            @Override protected void onReceiveResult(int result, Bundle data) {
                if (isDestroyed() || isFinishing()) return;
                if (result != 0) fail(new IOException(data == null ? "component_uninstall_failed" : data.getString(ComponentTasks.EXTRA_COMMAND_ERROR)));
                else Toast.makeText(activity,
                    com.termux.ui.components.install.WineComponentCleanup.HANGOVER.equals(row.id)
                        ? R.string.component_wine_data_cleared : R.string.component_actions_removed, Toast.LENGTH_SHORT).show();
                signature = null;
                reload();
            }
        });
    }

    private void choose(String id) {
        if (isDestroyed() || isFinishing() || mode != Mode.SELECT) return;
        listener.onSelected(new Intent().putExtra(EXTRA_SELECTION_ID, id).putExtra(EXTRA_KIND, kind.name())
            .putExtra(EXTRA_BACKEND, backend.getStorageValue()));
    }

    private void install(Row row) {
        com.termux.ui.platform.ExternalStorageAccess.ensure(activity, () -> installReady(row));
    }

    private void installReady(Row row) {
        if (isDestroyed()) return;
        try {
            String taskId;
            if (row.task != null && row.task.getState().shouldRecoverAutomatically()) taskId = row.task.getTaskId();
            else if (row.task != null && row.task.getState() == ComponentTaskState.PAUSED) {
                ComponentTasks.resume(activity, row.task.getTaskId()); taskId = row.task.getTaskId();
            } else {
                taskId = ComponentTasks.install(activity, row.descriptor.getId(), false);
            }
            if (taskId == null) { signature = null; reload(); }
            else ComponentTaskConsoleDialog.show(activity, taskId);
        } catch (RuntimeException error) { fail(error); }
    }

    private void fail(Throwable error) {
        if (isDestroyed()) return;
        Toast.makeText(activity, getString(R.string.component_versions_failed,
            error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage()), Toast.LENGTH_LONG).show();
    }

    private void reloadCustomComponentsAndRender() { signature = null; reload(); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private int color(int id) { return ContextCompat.getColor(activity, id); }
    private View scrollable(View view) { ScrollView host = new ScrollView(activity); host.addView(view); return host; }
    private void showCustomComponentMetadataDialog(CustomRuntimeComponent.Kind kind,
            boolean forRootfs, Uri uri) {
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int margin = dp(20);
        form.setPadding(margin, 0, margin, 0);
        EditText name = new EditText(activity);
        name.setHint(R.string.local_games_custom_component_name_hint);
        name.setSingleLine(true);
        name.setTextColor(color(R.color.local_games_on_surface));
        name.setHintTextColor(color(R.color.local_games_on_surface_secondary));
        form.addView(name);
        new FrostedDialogBuilder(activity, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(getString(R.string.component_versions_title, familyTitle()))
            .setView(scrollable(form))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.local_games_custom_component_add_action, (dialog, which) -> {
                String displayName = name.getText().toString().trim();
                if (displayName.isEmpty()) {
                    Toast.makeText(activity,
                        R.string.local_games_custom_component_name_required, Toast.LENGTH_LONG).show();
                    return;
                }
                RuntimeTranslator translator = kind == CustomRuntimeComponent.Kind.WINE && forRootfs
                    ? RuntimeTranslator.BOX64 : null;
                startCustomComponentInstall(kind, translator, displayName, uri);
            })
            .show();
    }

    private void startCustomComponentInstall(CustomRuntimeComponent.Kind kind,
            @Nullable RuntimeTranslator translator, String displayName, Uri uri) {
        if (isDestroyed()) return;
        String slug = displayName.toLowerCase(Locale.ROOT)
            .replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (slug.isEmpty()) slug = "build";
        if (slug.length() > 64) slug = slug.substring(0, 64);
        String componentId = (kind == CustomRuntimeComponent.Kind.DXVK && dxvkFamily != null
            ? dxvkFamily.customIdPrefix() : "custom-" + kind.name().toLowerCase(Locale.ROOT) + "-")
            + (backend == GameRuntimeBackendType.ROOTFS_PROOT ? "proot-" : "native-") + slug;
        try {
            if (customComponents.find(componentId).isPresent()) {
                Toast.makeText(activity,
                    R.string.local_games_custom_component_id_exists, Toast.LENGTH_LONG).show();
                return;
            }
        } catch (IOException error) {
            fail(error);
            return;
        }
        enqueueCustom(componentId, kind, translator, displayName, uri);
    }

    private void enqueueCustom(String componentId, CustomRuntimeComponent.Kind kind,
            @Nullable RuntimeTranslator translator, String displayName, Uri uri) {
        if (isDestroyed()) return;
        String finalComponentId = componentId;
        RuntimeTranslator finalTranslator = translator;
        Toast.makeText(activity, R.string.local_games_custom_component_installing,
            Toast.LENGTH_SHORT).show();
        ioExecutor.execute(() -> {
            File staged;
            String sha256;
            try {
                staged = stageCustomComponentPayload(uri);
                sha256 = sha256Of(staged);
            } catch (IOException | NoSuchAlgorithmException | RuntimeException error) {
                runOnUiThread(() -> Toast.makeText(activity,
                    R.string.local_games_custom_component_pick_failed, Toast.LENGTH_LONG).show());
                return;
            }
            try {
                String taskId = CustomComponentInstallTasks.enqueue(activity, finalComponentId, kind,
                    finalTranslator, displayName, staged, sha256, backend);
                runOnUiThread(() -> { if (!isDestroyed() && !isFinishing()) showCustomComponentConsole(taskId); });
            } catch (RuntimeException error) {
                runOnUiThread(() -> fail(error));
            }
        });
    }

    private File stageCustomComponentPayload(Uri uri) throws IOException {
        File directory = paths.getCustomComponentStagingDirectory();
        if (!directory.isDirectory() && !directory.mkdirs()) {
            throw new IOException("custom_component_staging_directory_failed");
        }
        File staged = new File(directory, "pick-" + UUID.randomUUID() + ".payload");
        try (InputStream input = activity.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("custom_component_source_unavailable");
            try (OutputStream output = new FileOutputStream(staged)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) >= 0) output.write(buffer, 0, read);
            }
        }
        return staged;
    }

    private static String sha256Of(File file) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) digest.update(buffer, 0, read);
        }
        StringBuilder hex = new StringBuilder();
        for (byte value : digest.digest()) hex.append(String.format("%02x", value & 0xff));
        return hex.toString();
    }

    private void showCustomComponentConsole(String taskId) {
        RuntimeSetupConsoleDialog.TaskStatusLookup lookup = id -> {
            try {
                CustomComponentInstallTask task = new FileCustomComponentInstallTaskRepository(
                    paths.getCustomComponentInstallTasksDirectory()).find(id).orElse(null);
                if (task == null) return null;
                return new RuntimeSetupConsoleDialog.TaskStatusLookup.Status(
                    task.getState() == CustomComponentInstallTaskState.FAILED, false,
                    task.getState() == CustomComponentInstallTaskState.SUCCEEDED,
                    task.getState().name());
            } catch (IOException | RuntimeException ignored) {
                return null;
            }
        };
        RuntimeSetupConsoleDialog.show(activity, taskId,
                R.string.local_games_custom_component_console_title, lookup)
            .setOnDismissListener(dialog -> reloadCustomComponentsAndRender());
    }

}
