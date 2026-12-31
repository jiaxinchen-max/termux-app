package com.termux.ui.activity;

import android.content.Context;

import com.termux.terminal.TerminalSession;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.api.XServerTasks;
import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.components.index.ComponentIndex;
import com.termux.ui.components.index.ComponentIndexParser;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.desktop.api.DesktopTasks;
import com.termux.ui.desktop.data.FileDesktopDistroRepository;
import com.termux.ui.desktop.domain.DesktopDe;
import com.termux.ui.desktop.domain.DesktopDistro;
import com.termux.ui.desktop.domain.DesktopGlMode;
import com.termux.ui.desktop.domain.DesktopGuestGlMode;
import com.termux.ui.desktop.domain.DesktopRunMode;
import com.termux.ui.desktop.runtime.DesktopCreationCatalog;
import com.termux.ui.desktop.runtime.DesktopEnvironment;
import com.termux.ui.desktop.runtime.DesktopLaunchSpec;
import com.termux.ui.desktop.runtime.DesktopRendererPolicy;
import com.termux.ui.domain.XServerBackendType;
import com.termux.ui.platform.ExternalStorageAccess;
import com.termux.ui.service.SetupPreparationLog;
import com.termux.ui.wine.api.ActiveWineInstallation;
import com.termux.ui.wine.api.RuntimeWarmup;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileGameContainerRepository;
import com.termux.ui.wine.data.FileLaunchTaskRepository;
import com.termux.ui.wine.data.FilePrefixSetupTaskRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.data.FileRuntimeSetupTaskRepository;
import com.termux.ui.wine.data.RuntimeProfileEditDraft;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.GameContainer;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.PrefixSetupTask;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.RuntimeSetupTask;
import com.termux.ui.wine.domain.RuntimeSetupTaskState;
import com.termux.ui.wine.recovery.GameAssetMutationLock;
import com.termux.ui.wine.runtime.GlibcTermuxBoxBackend;
import com.termux.ui.wine.runtime.NativePrebuiltPrefixes;
import com.termux.ui.wine.runtime.ProotDependencyResolver;
import com.termux.ui.wine.runtime.RootfsSetupRecipe;
import com.termux.ui.wine.runtime.RuntimeEditingStop;
import com.termux.ui.wine.service.PrebuiltPrefixAssets;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Previews and submits a repair through the same installers as Settings. */
final class UiAgentRuntimeRepair {
    private enum Kind { WINE_GLIBC, WINE_ROOTFS, DESKTOP, LIBXSERVER }

    interface BindingCheck { void check() throws Exception; }

    private interface Submit { String run() throws Exception; }

    private static final class Plan {
        final Kind kind;
        final String confirmation;
        final String sourceToken;
        final Submit submit;

        Plan(Kind kind, String confirmation, String sourceToken, Submit submit) {
            this.kind = kind;
            this.confirmation = confirmation;
            this.sourceToken = sourceToken;
            this.submit = submit;
        }
    }

    private static final class Ticket {
        final Kind kind;
        final String entityId;

        Ticket(Kind kind, String entityId) {
            this.kind = kind;
            this.entityId = entityId;
        }
    }

    private final Context app;
    private final UiAgentScope scope;
    private final GameStoragePaths paths;
    private final Map<String, Ticket> tickets = new LinkedHashMap<>();
    private Plan preview;
    private JSONObject selection;
    private String previewId;

    UiAgentRuntimeRepair(Context app, UiAgentScope scope) {
        this.app = app;
        this.scope = scope;
        paths = new GameStoragePaths(app.getFilesDir());
    }

    JSONObject execute(JSONObject args, BindingCheck check) throws Exception {
        String entityId = args.getString("entity_id");
        if (!entityId.matches("[A-Za-z0-9._-]{1,128}") || (!scope.entity.isEmpty() && !scope.entity.equals(entityId))) {
            throw new IOException("修复目标不属于本页");
        }
        switch (args.getString("action")) {
            case "runtime_plan":
                preview = createPlan(entityId, args);
                selection = new JSONObject(args.toString());
                previewId = UUID.randomUUID().toString();
                return new JSONObject().put("plan_id", previewId).put("confirmation", preview.confirmation);
            case "runtime_apply":
                if (preview == null || !previewId.equals(args.optString("plan_id"))
                    || !entityId.equals(selection.getString("entity_id"))
                    || !preview.confirmation.equals(args.optString("confirmation"))) {
                    throw new IOException("请先生成修复计划，并原样确认该计划");
                }
                Plan approved = preview;
                preview = null;
                Plan current = createPlan(entityId, selection);
                if (!approved.sourceToken.equals(current.sourceToken) || !approved.confirmation.equals(current.confirmation)) {
                    throw new IOException("目标配置或组件状态已变化，请重新预览并确认");
                }
                check.check();
                String taskId = current.submit.run();
                tickets.put(taskId, new Ticket(current.kind, entityId));
                if (tickets.size() > 32) tickets.remove(tickets.keySet().iterator().next());
                return new JSONObject().put("task_id", taskId).put("state", "submitted");
            case "runtime_status":
                String id = args.getString("task_id");
                Ticket ticket = tickets.get(id);
                if (ticket == null || !ticket.entityId.equals(entityId)) throw new IOException("任务不属于本页修复操作");
                return readStatus(id, ticket);
            default: throw new IOException("未知修复操作");
        }
    }

    private Plan createPlan(String id, JSONObject args) throws Exception {
        String component = args.optString("component", "runtime");
        if (component.equals("libxserver")) {
            String target = scope.kind.equals("wine") ? wineTarget(id, profile(id).build()) : desktopTarget(desktop(id));
            XServerTasks xserver = new XServerTasks(app);
            if (xserver.selected() != XServerBackendType.LIBXSERVER_EXTERNAL) throw new IOException("当前没有选择 libxserver");
            if (!xserver.isSupported(XServerBackendType.LIBXSERVER_EXTERNAL)) throw new IOException("x_server_abi_unsupported");
            String confirmation = target + "\n共享 X11 组件：" + XServerTasks.LIBXSERVER_RELEASE
                + "\n配置变更：无\n安装清单中的签名包，并检查 X11 桥接协议。";
            return new Plan(Kind.LIBXSERVER, confirmation, target, () -> submitXServer(xserver));
        }
        if (!component.equals("runtime")) throw new IOException("未知受管组件");
        return scope.kind.equals("wine") ? winePlan(id, args) : desktopPlan(id, args);
    }

    private Plan winePlan(String id, JSONObject args) throws Exception {
        Game game = game(id);
        RuntimeProfileEditDraft draft = profile(id);
        String resolution = args.optString("resolution", draft.getResolution());
        String graphics = args.optString("graphics", draft.getGraphicsDriver());
        String dx = args.optString("dx_wrapper", draft.getDxWrapper());
        String target = "Wine：" + label(game.getName()) + " (" + id + ") · " + draft.getRuntimeBackendType().getStorageValue()
            + "\n容器：" + draft.getContainerId() + "\nWine：" + draft.getWinePackage();
        StringBuilder confirmation = new StringBuilder(target);
        change(confirmation, "分辨率", draft.getResolution(), resolution);
        change(confirmation, "图形驱动", draft.getGraphicsDriver(), graphics);
        change(confirmation, "DirectX", draft.getDxWrapper(), dx);
        draft.replaceParameters(draft.getWinePackage(), graphics, dx, draft.getAudioDriver(), resolution,
            draft.getBox64Preset(), draft.getEnvironment(), draft.getInputProfileId(), draft.getLaunchExecutionMode());
        RuntimeProfile candidate = draft.build();
        boolean rootfs = candidate.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT;
        Set<String> components = new LinkedHashSet<>();
        if (rootfs) {
            RootfsSetupRecipe recipe = RootfsSetupRecipe.require(candidate.getRootfsPackage());
            confirmation.append("\nRootFS：").append(recipe.getPackageName()).append(" r").append(recipe.getVersion());
            components.addAll(recipe.getBaseComponentIds());
            components.addAll(new ProotDependencyResolver().requiredComponentIds(candidate, paths));
            String prefix = PrebuiltPrefixAssets.componentId(candidate.getWinePackage());
            if (prefix != null) components.add(prefix);
        } else {
            if (!GameContainer.DEFAULT_ID.equals(candidate.getContainerId())
                && !new FileGameContainerRepository(paths.getContainersDirectory()).find(candidate.getContainerId()).isPresent())
                throw new IOException("bound_container_missing");
            confirmation.append("\nTermux GLIBC：仓库提供的主机软件包");
            GlibcTermuxBoxBackend backend = new GlibcTermuxBoxBackend();
            components.addAll(backend.requiredComponentIds(candidate, paths));
            if (!new File(backend.resolvePrefix(paths, candidate), ".games-runtime/prepared-identity").isFile())
                components.add(NativePrebuiltPrefixes.componentId(candidate.getWinePackage()));
        }
        appendComponents(confirmation, components);
        confirmation.append("\n使用已选运行环境准备组件和前缀，保留现有 C 盘和存档。");
        return new Plan(rootfs ? Kind.WINE_ROOTFS : Kind.WINE_GLIBC, confirmation.toString(), draft.sourceToken(),
            () -> submitWine(game, draft, candidate));
    }

    private void appendComponents(StringBuilder confirmation, Set<String> components) throws IOException {
        ComponentIndex index;
        try (InputStream input = app.getAssets().open("termux-app-packages/index-v1.json")) {
            index = new ComponentIndexParser().parse(input);
        }
        confirmation.append("\n受管组件：");
        for (String component : components) {
            // Custom builds are resident selections. A missing custom build has to be imported again.
            if (component.startsWith("custom-")) {
                confirmation.append("\n").append(component).append("（沿用本机导入版本）");
                continue;
            }
            ComponentDescriptor descriptor = index.find(component).orElseThrow(() -> new IOException("component_unknown:" + component));
            confirmation.append("\n").append(component).append(" r").append(descriptor.getVersion());
        }
    }

    private String submitWine(Game game, RuntimeProfileEditDraft draft, RuntimeProfile candidate) throws Exception {
        if (candidate.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT) ExternalStorageAccess.requirePermission(app);
        return GameAssetMutationLock.call(() -> {
            synchronized (RuntimeEditingStop.LOCK) {
                if (ActiveWineInstallation.find(app.getFilesDir(), game.getId()) != null) throw new IOException("runtime_installation_busy");
                FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
                FileLaunchTaskRepository launches = new FileLaunchTaskRepository(paths.getLaunchTasksDirectory());
                for (String gameId : profiles.listProfileIds()) {
                    if (!launches.findActiveForGame(gameId).isPresent()) continue;
                    RuntimeProfile peer = profiles.find(gameId).orElse(null);
                    if (peer != null && peer.getRuntimeBackendType() == candidate.getRuntimeBackendType()
                        && peer.getContainerId().equals(candidate.getContainerId())) throw new IOException("请先停止使用此运行环境的 Wine 任务");
                }
                if (!draft.sourceToken().equals(profiles.openEditDraft(game.getId()).sourceToken())) throw new IOException("runtime_profile_changed");
                if (draft.hasChanges()) draft.publish(candidate, () -> profiles.save(candidate));
                return RuntimeWarmup.warm(app, candidate);
            }
        });
    }

    private Plan desktopPlan(String id, JSONObject args) throws Exception {
        DesktopDistro current = desktop(id);
        DesktopDistro candidate = current.withOutput(args.optString("resolution", current.getResolution()),
            args.optInt("refresh_rate", current.getRefreshRate())).withRenderers(
            DesktopGlMode.fromStorageValue(args.optString("host_gl", current.getHostGlMode().getStorageValue())),
            DesktopGuestGlMode.fromStorageValue(args.optString("guest_gl", current.getGuestGlMode().getStorageValue())));
        DesktopRendererPolicy.requireSupported(candidate);
        StringBuilder confirmation = new StringBuilder(desktopTarget(current));
        change(confirmation, "分辨率", current.getResolution(), candidate.getResolution());
        change(confirmation, "刷新率", current.getRefreshRate(), candidate.getRefreshRate());
        change(confirmation, "主机渲染器", current.getHostGlMode().getStorageValue(), candidate.getHostGlMode().getStorageValue());
        change(confirmation, "容器渲染器", current.getGuestGlMode().getStorageValue(), candidate.getGuestGlMode().getStorageValue());
        if (current.getRunMode() == DesktopRunMode.PROOT) confirmation.append("\n基础镜像：")
            .append(DesktopCreationCatalog.containerImage(current.getDe()));
        if (current.getDe() == DesktopDe.HYPRLAND) confirmation.append("\n组件：")
            .append(current.getHyprlandRuntimeId()).append("、").append(current.getHyprlandThemeId());
        if (current.getDe() == DesktopDe.XFCE4) confirmation.append("\nX11 组件：").append(XServerTasks.LIBXSERVER_RELEASE);
        if (current.getDe() == DesktopDe.KWIN_PLASMA) confirmation.append("\nKWin 组件：").append(DesktopLaunchSpec.RELEASE_TAG);
        confirmation.append("\n桌面系统软件包：当前软件仓库候选版本。使用原有安装流程补齐组件，保留现有容器和用户目录。");
        return new Plan(Kind.DESKTOP, confirmation.toString(), current.getUsbStorage().getStorageValue(),
            () -> new DesktopTasks(app).repair(current, candidate));
    }

    private String submitXServer(XServerTasks xserver) throws Exception {
        for (com.termux.ui.wine.domain.LaunchTask task : new FileLaunchTaskRepository(paths.getLaunchTasksDirectory()).list())
            if (!task.getState().isTerminal()) throw new IOException("请先停止使用共享 X11 的 Wine 任务");
        DesktopTasks desktops = new DesktopTasks(app);
        for (DesktopDistro desktop : desktops.list())
            if (desktops.state(desktop).isActive()) throw new IOException("请先停止使用共享 X11 的桌面任务");
        String id = "agent-libxserver-" + UUID.randomUUID();
        File directory = xserverTaskDirectory(id);
        Files.createDirectories(directory.toPath());
        LocalGames.requireHost(app).startTermuxPackageInstall(xserver.stageLibxserverInstaller(id, directory));
        return id;
    }

    private JSONObject readStatus(String id, Ticket ticket) throws Exception {
        JSONObject status = new JSONObject().put("task_id", id).put("entity_id", ticket.entityId);
        switch (ticket.kind) {
            case WINE_GLIBC: {
                PrefixSetupTask task = new FilePrefixSetupTaskRepository(paths.getPrefixSetupTasksDirectory()).find(id)
                    .orElseThrow(() -> new IOException("prefix_setup_task_missing"));
                return wineStatus(status, task.getState(), task.getErrorCode(), new File(paths.getPrefixSetupLogsDirectory(), id + ".log"));
            }
            case WINE_ROOTFS: {
                RuntimeSetupTask task = new FileRuntimeSetupTaskRepository(paths.getRuntimeSetupTasksDirectory()).find(id)
                    .orElseThrow(() -> new IOException("rootfs_setup_task_missing"));
                return wineStatus(status, task.getState(), task.getErrorCode(), new File(paths.getRuntimeSetupLogsDirectory(), id + ".log"));
            }
            case DESKTOP: {
                DesktopTasks desktops = new DesktopTasks(app);
                String result = SetupPreparationLog.readTail(desktops.repairResult(id)).trim();
                String log = logTail(desktops.repairLog(id));
                if (terminalActive(id)) return status.put("state", "running").put("log", log);
                if (result.equals("exit:0") && new DesktopEnvironment(app.getFilesDir()).isInstalled(desktop(ticket.entityId)))
                    return status.put("state", "succeeded").put("log", log);
                return status.put("state", "failed").put("error", result.isEmpty() ? "desktop_repair_result_missing"
                    : result.equals("exit:0") ? "desktop_runtime_not_ready" : result).put("log", log);
            }
            case LIBXSERVER: {
                String log = logTail(new File(xserverTaskDirectory(id), "x-server-install.log"));
                if (terminalActive(id)) return status.put("state", "running").put("log", log);
                boolean ready = log.trim().endsWith("libxserver install finished.")
                    && new XServerTasks(app).isInstalled(XServerBackendType.LIBXSERVER_EXTERNAL);
                return status.put("state", ready ? "succeeded" : "failed")
                    .put("error", ready ? "" : "libxserver_install_failed").put("log", log);
            }
            default: throw new IOException("未知修复任务类型");
        }
    }

    private JSONObject wineStatus(JSONObject status, RuntimeSetupTaskState state, String error, File log) throws Exception {
        String id = status.getString("task_id");
        return status.put("state", state.name().toLowerCase(Locale.ROOT)).put("error", error)
            .put("preparation_log", logTail(SetupPreparationLog.file(app.getFilesDir(), id)))
            .put("log", logTail(log));
    }

    private static String logTail(File log) throws IOException {
        String text = SetupPreparationLog.readTail(log);
        return text.substring(Math.max(0, text.length() - 12000));
    }

    private boolean terminalActive(String id) {
        LocalGamesHost host = LocalGames.requireHost(app);
        if (host.isRuntimeSetupPending(id)) return true;
        TerminalSession terminal = host.getRuntimeSetupTerminal(id);
        return terminal != null && terminal.isRunning();
    }

    private RuntimeProfileEditDraft profile(String id) throws IOException {
        return new FileRuntimeProfileRepository(paths.getProfilesDirectory()).openEditDraft(id);
    }

    private Game game(String id) throws IOException {
        return new FileGameRepository(paths.getLibraryDirectory()).find(id).orElseThrow(() -> new IOException("没有该游戏"));
    }

    private String wineTarget(String id, RuntimeProfile profile) throws IOException {
        return "Wine：" + label(game(id).getName()) + " (" + id + ") · " + profile.getRuntimeBackendType().getStorageValue();
    }

    private DesktopDistro desktop(String id) throws IOException {
        return new FileDesktopDistroRepository(paths.getDesktopDistrosDirectory(), new File(app.getFilesDir(), "home"))
            .find(id).orElseThrow(() -> new IOException("没有该桌面"));
    }

    private static String desktopTarget(DesktopDistro desktop) {
        return "桌面：" + label(desktop.getName()) + " (" + desktop.getId() + ") · " + desktop.getRunMode().getStorageValue()
            + " · " + desktop.getDe().getStorageValue() + "\n容器：" + desktop.getProotDistro();
    }

    private File xserverTaskDirectory(String id) { return new File(paths.getRuntimeDirectory(), id); }

    private static String label(String value) { return value.replaceAll("[\\p{Cc}\\p{Cf}]", " "); }

    private static void change(StringBuilder text, String field, Object before, Object after) {
        text.append("\n").append(field).append("：").append(before);
        if (!before.equals(after)) text.append(" → ").append(after);
    }
}
