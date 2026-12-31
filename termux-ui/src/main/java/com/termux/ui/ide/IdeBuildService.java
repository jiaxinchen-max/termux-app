package com.termux.ui.ide;

import android.app.*;
import android.content.*;
import android.os.*;
import android.system.Os;
import android.system.OsConstants;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.api.RuntimeSetupRequest;
import com.termux.ui.api.XServerTasks;
import com.termux.ui.components.DownloadControl;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.XServerBackendType;
import com.termux.ui.service.LaunchScriptInstaller;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.concurrent.*;

/** Owns native build/install/run tasks independently of Activity lifecycles. */
public final class IdeBuildService extends Service {
    private static final String CHANNEL = "termux_ide_build";
    private static final int NOTIFICATION = 24101;
    private static final Object JOB_LOCK = new Object();
    private static volatile boolean owned;
    private static String ownedProject, ownedTask, ownedOperation;
    private static final Map<String, Long> PROJECT_EPOCHS = new HashMap<>();
    private static final Set<String> CLOSING_PROJECTS = new HashSet<>();
    private static final Set<String> EXPORTING_PROJECTS = new HashSet<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile boolean cancelled;
    private volatile File taskDirectory;
    private volatile java.lang.Process process;
    private volatile boolean supervisedConsoleStarted;
    private IdeJobStore store;
    private volatile IdeToolingRpc toolingRpc;

    public static void start(Context context, String operation, String project) {
        start(context, operation, project, null, null, 0);
    }
    public static void start(Context context, String operation, String project, String task, String variants, long syncedAt) {
        Intent intent = new Intent(context, IdeBuildService.class).putExtra("operation", operation)
            .putExtra("project", project).putExtra("gradleTask", task).putExtra("variants", variants).putExtra("syncedAt", syncedAt);
        dispatch(context, intent);
    }
    public static void startAgent(Context context,String operation,String project,String task,String action,String target,long syncedAt,String request){
        if(!request.matches("[0-9a-f-]{36}"))throw new IllegalArgumentException("Invalid Agent request");
        dispatch(context,new Intent(context,IdeBuildService.class).putExtra("operation",operation).putExtra("project",project)
            .putExtra("gradleTask",task).putExtra("buildAction",action).putExtra("buildModule",target).putExtra("syncedAt",syncedAt)
            .putExtra("linuxAction",action).putExtra("linuxTarget",target).putExtra("agentRequest",request));
    }
    public static void cancelAgentRequest(Context context,String request){
        context.getSharedPreferences("ide_agent_requests",0).edit().putBoolean("cancel:"+request,true).commit();
    }
    public static void cancelAgentJob(Context context,String project,String job){
        dispatch(context,new Intent(context,IdeBuildService.class).putExtra("operation","cancel").putExtra("jobId",job).putExtra("cancelProject",project));
    }
    public static void cloneProject(Context context, String project, String remote) {
        dispatch(context, new Intent(context, IdeBuildService.class).putExtra("operation", "clone")
            .putExtra("project", project).putExtra("cloneRemote", remote));
    }
    public static void startBuildAction(Context context, String project, String action, String module, long syncedAt) {
        dispatch(context, new Intent(context, IdeBuildService.class).putExtra("operation", "build-action")
            .putExtra("project", project).putExtra("buildAction", action).putExtra("buildModule", module).putExtra("syncedAt", syncedAt));
    }
    public static void startLinux(Context context, String project, String action, String target, String request) {
        startLinux(context,project,action,target,request,IdeLinuxRunMode.GRAPHICS);
    }
    public static void startLinux(Context context, String project, String action, String target, String request, String mode) {
        dispatch(context, new Intent(context, IdeBuildService.class).putExtra("operation", "linux")
            .putExtra("project", project).putExtra("linuxAction", action).putExtra("linuxTarget", target)
            .putExtra("linuxRequest", request).putExtra("linuxRunMode",mode));
    }
    public static void stopLinux(Context context, String request) {
        if (request == null) return;
        context.getSharedPreferences("ide_linux_requests", 0).edit().putBoolean("cancel:" + request, true).commit();
        dispatch(context, new Intent(context, IdeBuildService.class).putExtra("operation", "cancel")
            .putExtra("linuxRequest", request));
    }
    private static void dispatch(Context context, Intent intent) {
        synchronized (JOB_LOCK) {
            String project = intent.getStringExtra("project");
            if (projectTask(intent.getStringExtra("operation")) && project != null) {
                if (CLOSING_PROJECTS.contains(project)) throw new IllegalStateException("Project is closing");
                if (EXPORTING_PROJECTS.contains(project)) throw new IllegalStateException("Project is exporting");
                if (!PROJECT_EPOCHS.containsKey(project)) PROJECT_EPOCHS.put(project, UUID.randomUUID().getMostSignificantBits());
                intent.putExtra("projectEpoch", PROJECT_EPOCHS.get(project));
            }
        }
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent); else context.startService(intent);
    }
    private static boolean projectTask(String operation) {
        return Arrays.asList("build", "gradle", "build-action", "sync", "linux").contains(operation);
    }
    public static void beginWorkspaceClose(String project) {
        synchronized (JOB_LOCK) {
            if (CLOSING_PROJECTS.add(project)) PROJECT_EPOCHS.put(project, PROJECT_EPOCHS.getOrDefault(project, 0L) + 1);
        }
    }
    public static void openWorkspace(String project) {
        synchronized (JOB_LOCK) { CLOSING_PROJECTS.remove(project); }
    }
    /** Shares the dispatch lock so queued builds cannot start while the source snapshot is read. */
    public static void beginProjectExport(Context context, String project) throws IOException {
        synchronized (JOB_LOCK) {
            Properties task = new IdeJobStore(context).read();
            if (CLOSING_PROJECTS.contains(project) || EXPORTING_PROJECTS.contains(project)
                    || owned && Objects.equals(ownedProject, project)
                    || IdeJobStore.active(task) && project.equals(task.getProperty("project")))
                throw new IOException(context.getString(R.string.ide_transfer_busy));
            EXPORTING_PROJECTS.add(project);
            PROJECT_EPOCHS.put(project, PROJECT_EPOCHS.getOrDefault(project, 0L) + 1);
        }
    }
    public static void endProjectExport(String project) {
        synchronized (JOB_LOCK) { EXPORTING_PROJECTS.remove(project); }
    }
    private static boolean staleProjectRequest(Intent intent) {
        String project = intent.getStringExtra("project");
        return projectTask(intent.getStringExtra("operation")) && project != null
            && (CLOSING_PROJECTS.contains(project) || EXPORTING_PROJECTS.contains(project)
                || intent.getLongExtra("projectEpoch", 0) != PROJECT_EPOCHS.getOrDefault(project, 0L));
    }
    public static void recover(Context context) throws IOException {
        synchronized (JOB_LOCK) {
            if (owned) return;
            IdeJobStore store = new IdeJobStore(context);
            Properties state = store.read();
            if (IdeJobStore.active(state)) {
                File directory=store.directory(state.getProperty("id"));
                killGroup(directory);
                if(new File(directory,"linux-supervised").isFile()&&new File(directory,"supervisor.properties").isFile()) {
                    try {
                        File prefix=new File(com.termux.shared.termux.TermuxConstants.TERMUX_PREFIX_DIR_PATH);
                        if(IdeSupervisor.complete(directory))IdeLinuxDisplayCleanup.finish(directory,prefix);
                        else IdeLinuxDisplayCleanup.recoverAfterOwnerDeath(directory,prefix);
                    } catch(IOException error){throw error;}
                    catch(Exception error){throw new IOException("Cannot finish previous Linux process cleanup.",error);}
                    IdeLinuxSession.release(state.getProperty("linuxRequest"));
                }
                state.setProperty("state", "interrupted");
                state.setProperty("message", "The app process stopped before this task completed. Run again.");
                if ("clone".equals(state.getProperty("operation")) && state.containsKey("cloneStage"))
                    state.setProperty("cloneCleanup", state.getProperty("cloneStage"));
                store.write(state);
            }
        }
    }
    /** Off-main-thread workspace boundary: do not drop ownership while a native owner is alive. */
    public static void finishWorkspace(Context context,String project) throws Exception {
        finishWorkspace(context, project, System.nanoTime() + TimeUnit.SECONDS.toNanos(30));
    }
    public static void finishWorkspace(Context context, String project, long deadline) throws Exception {
        String sent = null;IOException recoveryFailure=null;
        while (true) {
            try{IdeProjectClose.remaining(deadline);}
            catch(java.util.concurrent.TimeoutException timeout){if(recoveryFailure!=null)throw new IOException("Project cleanup timed out: "+recoveryFailure.getMessage(),recoveryFailure);throw timeout;}
            synchronized (JOB_LOCK) {
                Properties state = new IdeJobStore(context).read();
                boolean task = project.equals(state.getProperty("project")) && projectTask(state.getProperty("operation"));
                boolean owner = owned && project.equals(ownedProject) && projectTask(ownedOperation);
                if ((!task || !IdeJobStore.active(state)) && !owner) return;
                String id = state.getProperty("id");
                if (task && IdeJobStore.active(state) && !Objects.equals(id, sent)) {
                    dispatch(context, new Intent(context, IdeBuildService.class).putExtra("operation", "cancel")
                        .putExtra("jobId", id).putExtra("cancelProject", project));
                    sent = id;
                }
                if (!owned) try { recover(context);recoveryFailure=null; } catch (IOException pending) { recoveryFailure=pending; }
            }
            long left=deadline-System.nanoTime();if(left>0)TimeUnit.NANOSECONDS.sleep(Math.min(TimeUnit.MILLISECONDS.toNanos(recoveryFailure==null?50:250),left));
        }
    }
    /** Run off the UI thread. Pending cleanup prevents another job from replacing its receipt. */
    public static void cleanupClone(Context context) throws IOException {
        IdeJobStore store = new IdeJobStore(context); Properties state;
        synchronized (JOB_LOCK) {
            if (owned) return; state = store.read();
            if (IdeJobStore.active(state) || !state.containsKey("cloneCleanup")) return;
        }
        String stage = state.getProperty("cloneCleanup");
        IdeGitClone.discard(new IdeWorkspace(new File(context.getFilesDir(), "home/projects")), stage);
        synchronized (JOB_LOCK) {
            Properties current = store.read();
            if (!owned && Objects.equals(state.getProperty("id"), current.getProperty("id"))
                && stage.equals(current.getProperty("cloneCleanup"))) {
                current.remove("cloneCleanup");
                String message = current.getProperty("message", "");
                if (message.equals(context.getString(R.string.ide_git_cleanup_needed))) current.remove("message");
                else current.setProperty("message", message.replace("\n" + context.getString(R.string.ide_git_cleanup_pending, stage), ""));
                store.write(current);
            }
        }
    }
    /** Detach only Gradle's cache while the IDE is idle, then remove it off the UI thread. */
    @androidx.annotation.RequiresApi(26)
    public static synchronized boolean clearGradleCache(Context context) throws IOException {
        File home = new File(context.getFilesDir(), "home").getCanonicalFile();
        File gradle = new File(home, ".gradle");
        synchronized (JOB_LOCK) {
            if (owned || IdeJobStore.active(new IdeJobStore(context).read()))
                throw new IOException(context.getString(R.string.ide_already_running));
            detachGradleCache(home);
        }
        if (!Files.exists(gradle.toPath(), LinkOption.NOFOLLOW_LINKS)) return false;
        if (!Files.isDirectory(gradle.toPath(), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Gradle user home is not a private directory.");
        File[] detached = gradle.listFiles(file -> file.getName().matches(
            "\\.termux-ide-cache-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"));
        if (detached == null) throw new IOException("Cannot enumerate detached Gradle caches.");
        for (File cache : detached) deletePrivate(cache);
        return detached.length != 0;
    }

    @androidx.annotation.RequiresApi(26)
    static File detachGradleCache(File home) throws IOException {
        Path gradle = home.toPath().resolve(".gradle");
        if (!Files.exists(gradle, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isDirectory(gradle, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Gradle user home is not a private directory.");
        Path cache = gradle.resolve("caches");
        if (!Files.exists(cache, LinkOption.NOFOLLOW_LINKS)) return null;
        if (!Files.isDirectory(cache, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Gradle cache is not a private directory.");
        Path detached = gradle.resolve(".termux-ide-cache-" + UUID.randomUUID());
        Files.move(cache, detached, StandardCopyOption.ATOMIC_MOVE);
        return detached.toFile();
    }
    @Override public void onCreate() {
        super.onCreate();
        store = new IdeJobStore(this);
        if (Build.VERSION.SDK_INT >= 26) ((NotificationManager)getSystemService(NOTIFICATION_SERVICE))
            .createNotificationChannel(new NotificationChannel(CHANNEL, getString(R.string.ide_title), NotificationManager.IMPORTANCE_LOW));
        Notification.Builder notification = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        int immutable = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, IdeActivity.class)
            .putExtra(IdeActivity.EXTRA_SHOW_TASK, true)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT | immutable);
        PendingIntent cancel = PendingIntent.getService(this, 1, new Intent(this, IdeBuildService.class).putExtra("operation", "cancel"), PendingIntent.FLAG_UPDATE_CURRENT | immutable);
        startForeground(NOTIFICATION, notification.setSmallIcon(R.drawable.local_games_ic_ide)
            .setContentTitle(getString(R.string.ide_title)).setContentText(getString(R.string.ide_task_running))
            .setContentIntent(open).setOngoing(true).addAction(android.R.drawable.ic_menu_close_clear_cancel,
                getString(android.R.string.cancel), cancel).build());
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String operation = intent == null ? "" : intent.getStringExtra("operation");
        if(intent!=null&&intent.getStringExtra("agentRequest")!=null&&getSharedPreferences("ide_agent_requests",0).getBoolean("cancel:"+intent.getStringExtra("agentRequest"),false)){
            synchronized(JOB_LOCK){if(!owned)stopSelf();}return START_NOT_STICKY;
        }
        if ("cancel".equals(operation)) {
            final String cancelId;
            final IdeDebugSession cancelDebug;
            final IdeToolingRpc cancelRpc;
            synchronized (JOB_LOCK) {
                String expected = intent.getStringExtra("jobId");
                if (expected != null) {
                    try {
                        Properties current = store.read();
                        if (!expected.equals(current.getProperty("id")) || !IdeJobStore.active(current)
                                || !Objects.equals(intent.getStringExtra("cancelProject"), current.getProperty("project"))
                                || (owned && !expected.equals(ownedTask))) {
                            if (!owned) stopSelf(); return START_NOT_STICKY;
                        }
                    } catch (IOException error) { if (!owned) stopSelf(); return START_NOT_STICKY; }
                }
                String request = intent.getStringExtra("linuxRequest");
                if (request != null) {
                    try { if (!request.equals(store.read().getProperty("linuxRequest"))) { if (!owned) stopSelf(); return START_NOT_STICKY; } }
                    catch (IOException error) { if (!owned) stopSelf(); return START_NOT_STICKY; }
                }
                cancelled = true;
                cancelId = ownedTask;
                cancelDebug = Build.VERSION.SDK_INT >= 26 ? IdeDebugSession.current() : null;
                cancelRpc = toolingRpc;
                try {
                    Properties state = store.read();
                    if (IdeJobStore.active(state)) { state.setProperty("state", "cancelling"); store.write(state); }
                } catch (IOException ignored) { }
            }
            if (owned) new Thread(() -> {
                try {
                    IdeDebugSession debug=cancelDebug;
                    if(Build.VERSION.SDK_INT>=26&&debug!=null&&debug.isActive())try{debug.requestStop().get(3,TimeUnit.SECONDS);}catch(Exception ignored){}
                    IdeToolingRpc rpc = cancelRpc;
                    if (rpc != null) try { rpc.call("server/cancelCurrentBuild", null, 3); } catch (Exception ignored) { }
                    killWhenReady(cancelId);
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }, "ide-cancel").start();
            else { try { recover(this); } catch (IOException ignored) { } stopSelf(); }
            return START_NOT_STICKY;
        }
        synchronized (JOB_LOCK) {
            if (intent != null && staleProjectRequest(intent)) {
                rejectLinux(intent, "Project is closing"); if (!owned) stopSelf(); return START_NOT_STICKY;
            }
            if (owned) {
                String request = intent == null ? null : intent.getStringExtra("linuxRequest");
                try { if (request != null && !request.equals(store.read().getProperty("linuxRequest"))) rejectLinux(intent, getString(R.string.ide_already_running)); }
                catch (IOException ignored) { }
                return START_NOT_STICKY;
            }
            if (!Arrays.asList("check", "prepare", "install-ndk", "build", "gradle", "build-action", "sync", "clone", "linux").contains(operation)) { stopSelf(); return START_NOT_STICKY; }
            try {
                recover(this); Properties previous = store.read();
                if (previous.containsKey("cloneCleanup")) {
                    previous.setProperty("message", getString(R.string.ide_git_cleanup_needed)); store.write(previous); rejectLinux(intent, getString(R.string.ide_git_cleanup_needed)); stopSelf(); return START_NOT_STICKY;
                }
            } catch (IOException e) { rejectLinux(intent, e.getMessage()); stopSelf(); return START_NOT_STICKY; }
            owned = true;
            ownedProject = intent.getStringExtra("project"); ownedOperation = operation; ownedTask = null;
            cancelled = false;
        }
        String project = intent.getStringExtra("project");
        String task = intent.getStringExtra("gradleTask"), variants = intent.getStringExtra("variants");
        String remote = intent.getStringExtra("cloneRemote");
        String buildAction = intent.getStringExtra("buildAction"), buildModule = intent.getStringExtra("buildModule");
        long syncedAt = intent.getLongExtra("syncedAt", 0);
        Properties state = new Properties();
        state.setProperty("id", UUID.randomUUID().toString());
        synchronized (JOB_LOCK) { ownedTask = state.getProperty("id"); }
        state.setProperty("operation", operation);
        state.setProperty("project", project == null ? "" : project);
        state.setProperty("state", "queued");
        if(intent.getStringExtra("agentRequest")!=null)state.setProperty("agentRequest",intent.getStringExtra("agentRequest"));
        if ("linux".equals(operation)) {
            String action = intent.getStringExtra("linuxAction"), target = intent.getStringExtra("linuxTarget"), request = intent.getStringExtra("linuxRequest");
            if (action != null) state.setProperty("linuxAction", action);
            if (target != null) state.setProperty("linuxTarget", target);
            if (request != null) state.setProperty("linuxRequest", request);
            state.setProperty("linuxRunMode",intent.getStringExtra("linuxRunMode")==null?IdeLinuxRunMode.GRAPHICS:intent.getStringExtra("linuxRunMode"));
            if (request != null && getSharedPreferences("ide_linux_requests", 0).getBoolean("cancel:" + request, false)) cancelled = true;
            state.setProperty("gradleTask", "CMake · " + action + (target == null ? "" : " · " + target));
        }
        if (task != null) state.setProperty("gradleTask", task);
        if (buildAction != null) state.setProperty("buildAction", buildAction);
        if (buildModule != null) state.setProperty("buildModule", buildModule);
        try { store.write(state); }
        catch (IOException e) { rejectLinux(intent, e.getMessage()); synchronized (JOB_LOCK) { owned = false; } stopSelf(); return START_NOT_STICKY; }
        worker.execute(() -> {
            try { if(state.containsKey("agentRequest")&&getSharedPreferences("ide_agent_requests",0).getBoolean("cancel:"+state.getProperty("agentRequest"),false))cancelled=true;
                execute(operation, project, task, variants, syncedAt, remote, buildAction, buildModule, state); }
            finally { new Handler(Looper.getMainLooper()).post(() -> {
                synchronized (JOB_LOCK) { owned = false; stopSelf(); }
            }); }
        });
        return START_NOT_STICKY;
    }
    private void rejectLinux(Intent intent, String message) {
        if (intent == null || !"linux".equals(intent.getStringExtra("operation"))) return;
        String request = intent.getStringExtra("linuxRequest");
        if (request == null) return;
        getSharedPreferences("ide_linux_requests", 0).edit()
            .putString("error:" + request, message == null ? "Cannot start Linux task." : message).commit();
        IdeLinuxSession.release(request);
    }
    private void execute(String operation, String projectName, String task, String variants, long syncedAt, String remote,
                         String buildAction, String buildModule, Properties state) {
        state.setProperty("state", "running");
        state.setProperty("started", Long.toString(System.currentTimeMillis()));
        try {
            taskDirectory = store.directory(state.getProperty("id"));
            if (!taskDirectory.mkdir()) throw new IOException("Cannot create task directory");
            pruneHistory(taskDirectory);
            store.write(state);
            if (Build.VERSION.SDK_INT < 26) throw new IOException("Native Android development tools require Android 8 or later.");
            IdeWorkspace workspace = new IdeWorkspace(new File(getFilesDir(), "home/projects"));
            if(cancelled)throw new InterruptedException();
            if ("linux".equals(operation)) { executeLinux(workspace, projectName, state); return; }
            if ("clone".equals(operation)) { cloneRepository(workspace, projectName, remote, state); return; }
            boolean actionBuild = "build-action".equals(operation);
            boolean gradle = "build".equals(operation) || "gradle".equals(operation) || actionBuild;
            boolean sync = "sync".equals(operation);
            File project = (gradle || sync) ? workspace.project(projectName) : new File(getFilesDir(), "home");
            if (!project.isDirectory()) throw new IOException("Project does not exist");
            IdeToolchain tools = new IdeToolchain(this);
            if ("install-ndk".equals(operation)) {
                try (IdeToolingLog log = new IdeToolingLog(taskDirectory)) {
                    prepareComponent(log, "NDK " + IdeNdk.VERSION,
                        (control, progress) -> IdeNdk.install(this, tools, tools.sdk, IdeNdk.VERSION, log, control, progress));
                }
                state.setProperty("state", "succeeded");
                return;
            }
            IdeProjectCapabilities capabilities = gradle || sync ? IdeProjectCapabilities.read(project) : IdeProjectCapabilities.ANDROID;
            if ((gradle || sync) && !capabilities.gradle) throw new IOException("This project does not use Gradle.");
            if (capabilities == IdeProjectCapabilities.LINUX_JAVA) IdeLinuxJavaBuild.requireJdk(tools.javaHome);
            File gradleInstallation = gradle || sync ? tools.gradlePreferences.installation() : null;
            IdeGradleNdk ndk = (gradle || sync) && capabilities.android() ? IdeGradleNdk.prepare(this, taskDirectory) : null;
            Set<String> ndkAttempts = new HashSet<>();
            org.json.JSONObject selections = null;
            IdeGradleBuildPlan.Plan buildPlan = null;
            if (gradle || variants != null) {
                org.json.JSONObject model = new IdeProjectModelStore(getFilesDir()).readForLanguage(project, tools.identity());
                IdeGradleTargets targets = new IdeGradleTargets(model);
                if (targets.syncedAt != syncedAt) throw new IOException("Gradle model changed. Select the target again.");
                if (actionBuild) {
                    buildPlan = new IdeGradleBuildPlan(model).require(buildAction, buildModule, syncedAt);
                    state.setProperty("gradleTask", buildPlan.summary());
                    store.write(state);
                } else if (gradle) targets.requireTask(task, "build".equals(operation));
                if (variants != null) { selections = new org.json.JSONObject(variants); targets.requireSelections(selections); }
            }
            if (sync) {
                if (selections == null) {
                    org.json.JSONObject previous = new IdeProjectModelStore(getFilesDir()).read(project);
                    selections = previous == null ? new org.json.JSONObject() : new IdeGradleTargets(previous).selections();
                }
                while (true) {
                    if (ndk != null) ndk.reset();
                    try {
                        synchronizeProject(project, selections, variants != null, tools, gradleInstallation, ndk);
                        break;
                    } catch (Exception failure) {
                        if (!installMissingNdk(ndk, tools, ndkAttempts)) throw failure;
                    }
                }
                if (cancelled) throw new InterruptedException();
                state.setProperty("state", "succeeded");
                return;
            }
            // Move all previous APK outputs outside the project before starting. Failure cannot expose them as a new result.
            if (gradle && !actionBuild && capabilities.android()) {
                IdeJobStore.isolatePreviousApks(project, workspace, new File(taskDirectory, "previous-apks"));
            }
            File script = new File(taskDirectory, "toolchain.sh");
            try (InputStream in = getAssets().open("ide/toolchain.sh"); OutputStream out = new FileOutputStream(script)) { copy(in, out); }
            File runner = new File(taskDirectory, "runner.sh");
            try (OutputStream out = new FileOutputStream(runner)) {
                out.write(IdeProcessIdentity.RUNNER_SCRIPT.getBytes(StandardCharsets.UTF_8));
            }
            File setsid = new File(tools.prefix, "bin/setsid");
            if (!setsid.canExecute()) setsid = new File("/system/bin/setsid");
            if (!setsid.canExecute()) throw new IOException("Missing setsid. Install the Termux util-linux package first.");
            ProcessBuilder builder = new ProcessBuilder(setsid.getPath(), new File(tools.prefix, "bin/bash").getPath(), runner.getPath(), actionBuild ? "gradle-batch" : operation);
            if (gradle && !actionBuild) {
                builder.command().add(task);
                builder.command().addAll(tools.gradlePreferences.arguments());
            }
            builder.directory(project).redirectErrorStream(true);
            builder.environment().clear(); builder.environment().putAll(tools.environment(this));
            capabilities.configureEnvironment(builder.environment());
            builder.environment().put("IDE_JOB_DIR", taskDirectory.getPath());
            if ("prepare".equals(operation)) builder.environment().put("IDE_PREPARE_OUTPUT", "1");
            if (gradleInstallation != null) builder.environment().put("IDE_GRADLE_INSTALLATION", gradleInstallation.getPath());
            if (ndk != null) builder.environment().put("IDE_GRADLE_NDK_INIT", ndk.init.getPath());
            if (gradle && capabilities.android() && IdeLogInjection.enabled(this)) {
                File injection=IdeLogInjection.prepare(this,taskDirectory,
                    ()->cancelled?com.termux.ui.components.DownloadControl.Decision.CANCEL:com.termux.ui.components.DownloadControl.Decision.CONTINUE,
                    (downloaded,total)->{});
                builder.environment().put("IDE_LOGSENDER_INIT",injection.getPath());
                state.setProperty("logsenderInjected","debuggable-build-types");store.write(state);
            }
            int code;
            if (actionBuild) {
                List<String> command = new ArrayList<>(builder.command());
                code = buildPlan.execute(phase -> {
                    List<String> arguments = new ArrayList<>(command);
                    arguments.addAll(phase); arguments.addAll(tools.gradlePreferences.arguments());
                    builder.command(arguments);
                    return runWithNdkRetry(builder, ndk, tools, ndkAttempts);
                }, () -> cancelled);
            } else code = runWithNdkRetry(builder, ndk, tools, ndkAttempts);
            state.setProperty("exit", Integer.toString(code));
            if (cancelled) state.setProperty("state", "cancelled");
            else if (code != 0) state.setProperty("state", "failed");
            else if ("prepare".equals(operation)) {
                prepareIdeComponents();
                state.setProperty("state", cancelled ? "cancelled" : "succeeded");
            } else if (gradle && !actionBuild && capabilities.android()) {
                List<File> apks = IdeJobStore.apks(project, workspace);
                if (apks.isEmpty() && "build".equals(operation)) throw new IOException("Gradle returned success but produced no APK.");
                File artifacts = new File(taskDirectory, "artifacts");
                if (!artifacts.mkdir()) throw new IOException("Cannot save APK artifacts");
                for (int i = 0; i < apks.size(); i++) {
                    File folder = new File(artifacts, Integer.toString(i));
                    if (!folder.mkdir()) throw new IOException("Cannot save APK artifact");
                    try (java.util.zip.ZipFile apk = new java.util.zip.ZipFile(apks.get(i))) {
                        if (apk.getEntry("AndroidManifest.xml") == null) throw new IOException("Invalid APK: " + apks.get(i).getName());
                    }
                    File target = new File(folder, apks.get(i).getName());
                    try (InputStream in = new FileInputStream(apks.get(i)); OutputStream out = new FileOutputStream(target)) { copy(in, out); }
                    state.setProperty("apk." + i, target.getPath());
                }
                state.setProperty("apk.count", Integer.toString(apks.size()));
                state.setProperty("state", "succeeded");
            } else state.setProperty("state", "succeeded");
        } catch (Exception e) {
            state.setProperty("state", cancelled ? "cancelled" : "failed");
            state.setProperty("message", cancelled ? getString(R.string.ide_state_cancelled)
                : e instanceof IdeProjectModelStore.StaleModelException ? getString(com.termux.ui.R.string.ide_model_stale)
                : e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            if (!cancelled && e instanceof IdeLinuxProject.TargetException)
                recordTargetFailure(state, (IdeLinuxProject.TargetException)e);
        } finally {
            boolean cleanupConfirmed=true;
            if(taskDirectory!=null&&new File(taskDirectory,"linux-supervised").isFile()
                    &&(new File(taskDirectory,"supervisor.properties").isFile()||supervisedConsoleStarted||process!=null&&process.isAlive())) {
                String terminalState=state.getProperty("state");state.setProperty("state","cleaning");
                try {store.write(state);cleanupConfirmed=IdeSupervisor.awaitCleanup(taskDirectory,10000);}
                catch(Exception cleanupError){cleanupConfirmed=false;}
                if(cleanupConfirmed)try {
                    IdeLinuxDisplayCleanup.finish(taskDirectory,new File(com.termux.shared.termux.TermuxConstants.TERMUX_PREFIX_DIR_PATH));
                }catch(Exception displayError){cleanupConfirmed=false;}
                state.setProperty("state",cleanupConfirmed?terminalState:"cleanup-pending");
                if(!cleanupConfirmed)state.setProperty("message","Process cleanup is pending. Stop or retry cleanup before another task.");
            } else if(taskDirectory!=null)killGroup(taskDirectory);
            if (cleanupConfirmed && process != null) process.destroy();
            process = null;
            supervisedConsoleStarted=false;
            state.setProperty("finished", Long.toString(System.currentTimeMillis()));
            if (state.containsKey("cloneCleanup")) state.setProperty("message", state.getProperty("message", "")
                + "\n" + getString(R.string.ide_git_cleanup_pending, state.getProperty("cloneCleanup")));
            try { store.write(state); } catch (IOException ignored) { }
            if ("linux".equals(operation)&&cleanupConfirmed) IdeLinuxSession.release(state.getProperty("linuxRequest"));
            if (taskDirectory != null) new IdeInstallProgress(taskDirectory).clear();
            taskDirectory = null;
        }
    }

    @androidx.annotation.RequiresApi(26)
    private void executeLinux(IdeWorkspace workspace, String name, Properties state) throws Exception {
        boolean debugging="debug".equals(state.getProperty("linuxAction"));
        IdeLinuxProject project = new IdeLinuxProject(workspace.project(name),debugging);
        IdeToolchain tools = new IdeToolchain(this);
        String action = state.getProperty("linuxAction", ""), target = state.getProperty("linuxTarget");
        boolean windows = project.profile == IdeLinuxProfile.WINDOWS;
        if (windows && "run".equals(action))
            throw new IOException(getString(R.string.ide_windows_use_wine));
        state.setProperty("linuxConfigureResult", "not_started");
        appendTargetDiagnostics(state);
        String request = state.getProperty("linuxRequest");
        String mode=IdeLinuxRunMode.read(this,project,target);
        boolean console=IdeLinuxRunMode.CONSOLE.equals(mode);
        boolean prepareNative = "prepare-native".equals(action);
        boolean checkNative = "check-native".equals(action);
        boolean algorithm = IdePractice.isAlgorithm(project.root);
        boolean runGraphics = !console && ("run".equals(action) || debugging);
        if ((prepareNative || checkNative) && project.profile == IdeLinuxProfile.JAVA && !algorithm)
            throw new IOException("This project uses the Java toolchain.");
        XServerTasks servers = console || (windows && !debugging && !prepareNative) ? null : new XServerTasks(this);
        XServerBackendType backend = servers == null ? null : servers.selected();
        if (runGraphics) IdeLinuxSession.acquire(this, request);
        new File(taskDirectory,"linux-supervised").createNewFile();
        IdeSupervisor.executable(this); // Fail before building when this APK lacks its ABI helper.
        if(project.profile==IdeLinuxProfile.JAVA && !prepareNative)IdeLinuxJavaBuild.requireJdk(tools.javaHome);
        if(debugging&&!windows&&project.profile!=IdeLinuxProfile.JAVA&&!new File(tools.prefix,"bin/gdb").canExecute())throw new IOException("Debug requires Termux gdb. Install it before debugging.");
        state.setProperty("linuxProfile",project.profile.type);
        state.setProperty("linuxRunMode",mode); // Intent cannot override the creation-time profile.
        String practiceId = IdePractice.active(project.root);
        if (practiceId != null) state.setProperty("linuxPracticeId", practiceId);
        String title = prepareNative ? getString(R.string.ide_prepare_tools)
            : checkNative ? getString(R.string.ide_check_tools) : project.profile.buildSystem + " · " + action;
        state.setProperty("gradleTask", title); resumeLinuxTask(state);
        File script=new File(taskDirectory,"toolchain.sh");
        String bash = new File(tools.prefix, "bin/bash").getPath();
        IdeLinuxBuild.Runner commands=arguments->{
            resumeLinuxTask(state);
            ProcessBuilder builder=new ProcessBuilder(IdeSupervisor.command(this,taskDirectory,arguments))
                .directory(project.root).redirectErrorStream(true);
            builder.environment().clear();builder.environment().putAll(tools.environment(this));
            if (windows) IdeProjectCapabilities.WINDOWS_NATIVE.configureEnvironment(builder.environment());
            else if (project.profile == IdeLinuxProfile.JAVA)
                IdeProjectCapabilities.LINUX_JAVA.configureEnvironment(builder.environment());
            if (practiceId != null) builder.environment().put("IDE_PRACTICE_ID", practiceId);
            if (algorithm) builder.environment().put("IDE_ALGORITHM", "1");
            builder.environment().put("IDE_JOB_DIR",taskDirectory.getPath());
            builder.environment().put("IDE_LINUX_DISPLAY",IdeLinuxWindow.DEFAULT_SIZE);
            if (backend != null) builder.environment().put("IDE_X_SERVER", backend.getStorageValue());
            int code=runTaskProcess(builder);
            if(!IdeSupervisor.complete(taskDirectory))throw new IOException("Process cleanup was not confirmed. See task log.");
            // The child phase has finished cleaning, but this foreground job still owns the next phase.
            resumeLinuxTask(state);
            return code;
        };
        if ((project.profile != IdeLinuxProfile.JAVA || algorithm) && !"clean".equals(action)) {
            try (InputStream in = getAssets().open("ide/toolchain.sh"); OutputStream out = new FileOutputStream(script)) {
                copy(in, out);
            }
            String toolAction = windows ? (prepareNative ? "prepare-windows" : debugging ? "check-windows-debug" : "check-windows")
                : prepareNative ? "prepare-linux-native" : "check-linux-native";
            int code = commands.run(Arrays.asList(bash, script.getPath(), toolAction, project.profile.type));
            if (cancelled) throw new InterruptedException();
            if (code != 0) throw new IOException(getString(prepareNative
                ? R.string.ide_linux_tools_prepare_failed : R.string.ide_linux_tools_missing, project.profile.summary()));
            if (prepareNative && backend != null) prepareLinuxXServer(servers, backend, bash, commands, state.getProperty("id"));
            if ((prepareNative || checkNative || runGraphics) && backend != null && !servers.isInstalled(backend))
                throw new IOException(getString(R.string.ide_linux_x_server_missing, backendLabel(backend)));
            if (prepareNative || checkNative) {
                state.setProperty("state", "succeeded");
                return;
            }
        }
        if(debugging&&project.profile==IdeLinuxProfile.JAVA&&commands.run(Arrays.asList(new File(tools.javaHome,"bin/java").getPath(),"--add-modules","jdk.jdi","-version"))!=0)throw new IOException("Debug requires a JDK with jdk.jdi");
        IdeDebugSources debugSources=debugging?IdeDebugSources.capture(project.root):null;
        List<String> javaArguments=new ArrayList<>(tools.gradlePreferences.arguments());
        if(debugging&&project.profile==IdeLinuxProfile.JAVA) {
            javaArguments.add("--init-script");javaArguments.add(IdeDebugTask.javaInit(taskDirectory,project.build).getPath());
        }
        IdeLinuxProject.Target built=project.profile==IdeLinuxProfile.JAVA
            ?IdeLinuxJavaBuild.execute(project,new File(tools.prefix,"bin/bash"),tools.gradlePreferences.installation(),javaArguments,action,commands,()->cancelled)
            :IdeLinuxBuild.execute(project,new File(tools.prefix,"bin/cmake"),action,target,commands,()->cancelled,
                new IdeLinuxBuild.Observer() {
                    public void configured(List<IdeLinuxProject.Target> targets) throws Exception {
                        state.setProperty("linuxConfigureResult", "succeeded");
                        state.setProperty("linuxTargetCount", Integer.toString(targets.size()));
                        StringJoiner names = new StringJoiner(", ");
                        for (int i = 0; i < Math.min(16, targets.size()); i++) names.add(targets.get(i).name);
                        state.setProperty("linuxTargetNames", names.toString());
                        state.setProperty("linuxTargetsTruncated", Boolean.toString(targets.size() > 16));
                        resumeLinuxTask(state); appendTargetDiagnostics(state);
                    }
                    public void selected(IdeLinuxProject.Target selected) throws Exception {
                        state.setProperty("linuxTarget", selected.name);
                        resumeLinuxTask(state); appendTargetDiagnostics(state);
                    }
                });
        if (windows && built != null) appendTargetLog("Windows x64: " + built.executable.getPath());
        if(debugging) {
            if(cancelled)throw new InterruptedException();
            state.setProperty("linuxPhase","debugging");state.setProperty("linuxTarget",built.name);resumeLinuxTask(state);
            int code=IdeDebugTask.linux(this,project,tools,request,taskDirectory,built,commands,debugSources,()->cancelled,()->supervisedConsoleStarted=true,()->programStarted(state));
            state.setProperty("exit",Integer.toString(code));if(cancelled)throw new InterruptedException();
            if(code!=0)throw new IOException("Debug program exited with code "+code);
            state.setProperty("state","succeeded");return;
        }
        if ("run".equals(action)) {
            if (cancelled) throw new InterruptedException();
            if(console) {
                state.setProperty("linuxPhase","running");state.setProperty("linuxTarget",built.name);resumeLinuxTask(state);
                int code=runConsole(project,tools,request,built,state);
                state.setProperty("exit",Integer.toString(code));
                if(cancelled)throw new InterruptedException();
                if(code!=0)throw new IOException("Console program exited with code "+code+".");
                state.setProperty("state","succeeded");
                return;
            }
            File windowSource = new File(taskDirectory, "linux-window.c");
            try (InputStream input = getAssets().open("ide/linux-window.c")) {
                Files.copy(input, windowSource.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            int adapterCode = commands.run(Arrays.asList(new File(tools.prefix, "bin/clang").getPath(),
                "-std=c11", "-O2", windowSource.getPath(), "-lX11", "-o", new File(taskDirectory, "linux-window").getPath()));
            if (cancelled) throw new InterruptedException();
            if (adapterCode != 0) throw new IOException("Cannot prepare Linux window adapter. Check Clang and libx11 development files. See task log.");
            // Only a successful build in this request can reach the launch phase.
            state.setProperty("linuxPhase", "running"); state.setProperty("linuxTarget", built.name); resumeLinuxTask(state);
            try (InputStream input = getAssets().open("ide/linux-run.sh")) { Files.copy(input, script.toPath(), StandardCopyOption.REPLACE_EXISTING); }
            int code = commands.run(Arrays.asList(new File(tools.prefix,"bin/bash").getPath(),script.getPath(),project.requireTarget(built.name,true).executable.getPath()));
            state.setProperty("exit", Integer.toString(code));
            if (cancelled) throw new InterruptedException();
            if (code != 0) throw new IOException("Linux program exited with code " + code + ". See task log.");
        } else state.setProperty("exit", "0");
        state.setProperty("state", "succeeded");
    }

    void recordTargetFailure(Properties state, IdeLinuxProject.TargetException failure) {
        int message;
        switch (failure.problem) {
            case SELECTION_REQUIRED: message = R.string.ide_linux_target_required; break;
            case NO_EXECUTABLES: message = R.string.ide_linux_no_targets; break;
            case TARGET_CHANGED: message = R.string.ide_linux_target_changed; break;
            case INVALID_NAME: message = R.string.ide_linux_target_invalid; break;
            default: message = R.string.ide_linux_target_model_invalid;
        }
        state.setProperty("errorCode", failure.code());
        if (failure.problem == IdeLinuxProject.TargetProblem.MODEL_INVALID
                && !"succeeded".equals(state.getProperty("linuxConfigureResult")))
            state.setProperty("linuxConfigureResult", "model_invalid");
        state.setProperty("message", getString(message));
        state.setProperty("state", failure.problem == IdeLinuxProject.TargetProblem.SELECTION_REQUIRED ? "needs-target" : "failed");
        appendTargetDiagnostics(state);
        if (failure.getCause() != null) appendTargetLog("CMake model: " + failure.getCause().getMessage());
    }
    private void appendTargetDiagnostics(Properties state) {
        appendTargetLog(com.termux.ui.diagnostics.DiagnosticLog.summary(state));
    }
    private void appendTargetLog(String text) {
        if (taskDirectory == null) return;
        try (IdeToolingLog log = new IdeToolingLog(taskDirectory)) {
            byte[] bytes = ("\n[IDE CMake]\n" + com.termux.ui.diagnostics.DiagnosticLog.clean(text) + "\n").getBytes(StandardCharsets.UTF_8);
            log.write(bytes, bytes.length);
        } catch (IOException ignored) { /* Diagnostic output cannot replace the task's actual result. */ }
    }

    private void prepareLinuxXServer(XServerTasks servers, XServerBackendType backend, String bash,
            IdeLinuxBuild.Runner runner, String taskId) throws Exception {
        File directory = new File(taskDirectory, "x11");
        List<String> command;
        if (backend == XServerBackendType.LIBXSERVER_EXTERNAL) {
            if (servers.isInstalled(backend)) return;
            RuntimeSetupRequest installer = servers.stageLibxserverInstaller(taskId, directory);
            command = Arrays.asList(bash, installer.getScriptPath(), installer.getSpecPath());
        } else {
            File script = new LaunchScriptInstaller(this, new GameStoragePaths(getFilesDir())).installX11BridgeInstaller(directory);
            command = Arrays.asList(bash, script.getPath(), directory.getPath());
        }
        int code = runner.run(command);
        if (cancelled) throw new InterruptedException();
        if (code != 0 || !servers.isInstalled(backend))
            throw new IOException(getString(R.string.ide_linux_x_server_prepare_failed, backendLabel(backend)));
    }

    private static String backendLabel(XServerBackendType backend) {
        return backend == XServerBackendType.LIBXSERVER_EXTERNAL ? "libxserver" : "Termux:X11";
    }

    private void programStarted(Properties state) throws Exception {
        state.setProperty("linuxProgramStarted", "true");
        resumeLinuxTask(state);
    }

    /** Only a continuing phase of the same live job may leave intermediate cleanup. */
    void resumeLinuxTask(Properties state) throws IOException, InterruptedException {
        synchronized(JOB_LOCK) {
            Properties current=store.read();
            String id=state.getProperty("id"),phase=current.getProperty("state");
            if(cancelled||id==null||!id.equals(current.getProperty("id"))
                    ||!Objects.equals(state.getProperty("linuxRequest"),current.getProperty("linuxRequest"))
                    ||!("running".equals(phase)||"cleaning".equals(phase)))
                throw new InterruptedException("Linux task is no longer continuing");
            state.setProperty("state","running");
            store.write(state);
        }
    }

    @androidx.annotation.RequiresApi(26)
    private int runConsole(IdeLinuxProject project,IdeToolchain tools,String request,IdeLinuxProject.Target target,Properties state) throws Exception {
        File directory=taskDirectory;
        Map<String,String> environment=new HashMap<>(tools.environment(this));
        environment.put("IDE_JOB_DIR",directory.getPath());environment.put("TERM","xterm-256color");
        environment.remove("DISPLAY");environment.remove("WAYLAND_DISPLAY");
        if(project.profile==IdeLinuxProfile.JAVA){environment.remove("ANDROID_HOME");environment.remove("ANDROID_SDK_ROOT");environment.remove("IDE_AAPT2");}
        if (state.getProperty("linuxPracticeId") != null)
            environment.put("IDE_PRACTICE_ID", state.getProperty("linuxPracticeId"));
        File executable=project.requireTarget(target.name,true).executable;
        List<String> program=project.profile==IdeLinuxProfile.JAVA?Arrays.asList(new File(tools.prefix,"bin/bash").getPath(),executable.getPath()):Collections.singletonList(executable.getPath());
        if (IdePractice.isAlgorithm(project.root) && !"debug".equals(state.getProperty("linuxAction"))) {
            // Run only after compilation. The wrapper also records results from existing recipes
            // without overwriting project-owned judges or student solutions.
            File tracker = new File(directory, "practice-history.py");
            try (InputStream input = getAssets().open("ide/algorithm/common/practice/history.py");
                    OutputStream output = new FileOutputStream(tracker)) { copy(input, output); }
            List<String> tracked = new ArrayList<>(Arrays.asList(new File(tools.prefix,"bin/python3").getPath(), tracker.getPath()));
            tracked.addAll(program);
            program = tracked;
        }
        List<String> command=IdeSupervisor.command(this,directory,program);
        CompletableFuture<IdeLinuxConsole.Session> started=new CompletableFuture<>();
        new Handler(Looper.getMainLooper()).post(()-> {
            try {
                if(cancelled)throw new InterruptedException();
                started.complete(IdeLinuxConsole.start(getApplicationContext(),request,new File(command.get(0)),project.root,
                    command.toArray(new String[0]),environment));
            } catch(Exception | LinkageError error) {started.completeExceptionally(error);}
        });
        IdeLinuxConsole.Session session=started.get();
        supervisedConsoleStarted=true;
        programStarted(state);
        if(cancelled)killWhenReady();
        IdeLinuxConsole.Result result;
        while(true)try {result=session.completion.get(200,TimeUnit.MILLISECONDS);break;}
        catch(TimeoutException waiting) {
            if(new File(directory,"supervisor.phase").isFile()) {
                Properties current=store.read();current.setProperty("state","cleaning");store.write(current);
            }
        }
        IdeLinuxConsole.save(directory,result.output);
        if(!IdeSupervisor.complete(directory))throw new IOException("Console process cleanup was not confirmed.");
        return result.exit;
    }

    @androidx.annotation.RequiresApi(26)
    private int runWithNdkRetry(ProcessBuilder builder, IdeGradleNdk ndk, IdeToolchain tools, Set<String> attempts) throws Exception {
        int code;
        do {
            if (ndk != null) ndk.reset();
            code = runTaskProcess(builder);
        } while (code != 0 && !cancelled && installMissingNdk(ndk, tools, attempts));
        return code;
    }

    @androidx.annotation.RequiresApi(26)
    private int runTaskProcess(ProcessBuilder builder) throws Exception {
        if (cancelled) throw new InterruptedException();
        // A later Rebuild phase must not let cancellation mistake the previous phase's PID for its own.
        Files.deleteIfExists(new File(taskDirectory, "pid").toPath());
        process = builder.start();
        process.getOutputStream().close();
        if (cancelled) killWhenReady();
        if(new File(taskDirectory,"linux-supervised").isFile()) {
            final File directory=taskDirectory;
            final boolean[] cleaning={false};
            return collectSupervisedOutput(process,directory,()->{
                if(!cleaning[0]&&new File(directory,"supervisor.phase").isFile()) {
                    cleaning[0]=true;Properties current=store.read();current.setProperty("state","cleaning");store.write(current);
                }
            });
        }
        try (InputStream input = process.getInputStream(); IdeToolingLog log = new IdeToolingLog(taskDirectory)) {
            if ("1".equals(builder.environment().get("IDE_PREPARE_OUTPUT"))) {
                IdeInstallProgress.collect(input, log, new IdeInstallProgress(taskDirectory));
            } else {
                byte[] buffer = new byte[8192];
                for (int count; (count = input.read(buffer)) != -1;) log.write(buffer, count);
            }
        }
        return process.waitFor();
    }

    interface PhaseMonitor {void check() throws IOException;}
    @androidx.annotation.RequiresApi(26)
    static int collectSupervisedOutput(java.lang.Process running,File directory,PhaseMonitor monitor) throws Exception {
        try(InputStream input=running.getInputStream();IdeToolingLog log=new IdeToolingLog(directory)) {
            byte[] buffer=new byte[8192];
            for(;;) {
                drainAvailable(input,log,buffer,65536);
                monitor.check();
                if(running.waitFor(25,TimeUnit.MILLISECONDS)) {
                    // An abnormally killed supervisor may leave a descendant holding
                    // this pipe. Drain queued output, never wait for inherited EOF.
                    drainAvailable(input,log,buffer,input.available());
                    return running.exitValue();
                }
            }
        }
    }
    private static void drainAvailable(InputStream input,IdeToolingLog log,byte[] buffer,int budget) throws IOException {
        while(budget>0) {
            int available=input.available();if(available<=0)return;
            int count=input.read(buffer,0,Math.min(Math.min(available,buffer.length),budget));
            if(count<0)return;
            log.write(buffer,count);budget-=count;
        }
    }

    private boolean installMissingNdk(IdeGradleNdk ndk, IdeToolchain tools, Set<String> attempts) throws Exception {
        if (ndk == null || cancelled) return false;
        IdeGradleNdk.Request request = ndk.missing();
        if (request == null) return false;
        if (!attempts.add(request.sdk.getPath() + "\n" + request.version))
            throw new IOException(getString(R.string.ide_ndk_retry_failed, request.version, request.module));
        killGroup(taskDirectory);
        if (process != null) {
            process.destroyForcibly();
            process.waitFor(5, TimeUnit.SECONDS);
            process = null;
        }
        Files.deleteIfExists(new File(taskDirectory, "pid").toPath());
        try (IdeToolingLog log = new IdeToolingLog(taskDirectory)) {
            writeToolingLog(log, "Gradle module " + request.module + " requires NDK " + request.version);
            prepareComponent(log, "NDK " + request.version,
                (control, progress) -> IdeNdk.install(this, tools, request.sdk, request.version, log, control, progress));
            writeToolingLog(log, "Retrying Gradle with NDK " + request.version);
        }
        return true;
    }

    private void prepareIdeComponents() throws Exception {
        try (IdeToolingLog log = new IdeToolingLog(taskDirectory)) {
            prepareComponent(log, "Gradle Tooling", (control, progress) -> IdeToolingRuntime.prepare(this, control, progress));
            prepareComponent(log, "Java language", (control, progress) -> IdeToolingRuntime.prepareJava(this, control, progress));
            prepareComponent(log, "XML language", (control, progress) -> IdeToolingRuntime.prepareXml(this, control, progress));
            prepareComponent(log, "Android resources", (control, progress) -> IdeToolingRuntime.prepareResources(this, control, progress));
            prepareComponent(log, "Tree-sitter", (control, progress) ->
                IdeToolingRuntime.prepareArchive(this, IdeSyntaxPlugins.pin(this), control, progress));
            prepareComponent(log, "Layout preview", (control, progress) ->
                IdeToolingRuntime.prepareArchive(this, IdeDrawablePlugins.pin(this), control, progress));
            prepareComponent(log, "Project templates", (control, progress) -> IdeToolingRuntime.prepareTemplates(this, control, progress));
            prepareComponent(log, "Template gallery", (control, progress) -> IdeToolingRuntime.prepareTemplateGallery(this, control, progress));
            prepareComponent(log, "Runtime logs", (control, progress) -> IdeToolingRuntime.prepareLogSender(this, control, progress));
            prepareComponent(log, "Java debugger", (control, progress) -> IdeToolingRuntime.prepareDebugAgent(this, control, progress));
        }
    }

    private interface ComponentPreparation {
        void run(DownloadControl control, IdeToolingRuntime.Progress progress) throws Exception;
    }

    private void prepareComponent(IdeToolingLog log, String name, ComponentPreparation preparation) throws Exception {
        if (cancelled) throw new InterruptedException();
        writeToolingLog(log, "Preparing " + name);
        IdeInstallProgress progress = new IdeInstallProgress(taskDirectory);
        progress.clear();
        progress.update(name);
        try {
            preparation.run(() -> cancelled ? DownloadControl.Decision.CANCEL : DownloadControl.Decision.CONTINUE,
                (done, total) -> {
                    String amount = total > 0 ? Math.min(100, (long)(100.0 * done / total)) + "% (" + done + "/" + total + " bytes)"
                        : done + " bytes";
                    progress.update(name + ": " + amount);
                });
        } catch (InterruptedException interrupted) {
            throw interrupted;
        } catch (Exception failure) {
            throw new IOException("Cannot prepare " + name + ": " + failure.getMessage(), failure);
        } finally { progress.clear(); }
        if (cancelled) throw new InterruptedException();
        writeToolingLog(log, name + " ready");
    }

    private static void writeToolingLog(IdeToolingLog log, String text) throws IOException {
        byte[] bytes = (text + "\n").getBytes(StandardCharsets.UTF_8);
        log.write(bytes, bytes.length);
    }

    private void cloneRepository(IdeWorkspace workspace, String name, String remote, Properties state) throws Exception {
        IdeToolchain tools = new IdeToolchain(this); File git = new File(tools.prefix, "bin/git");
        if (!git.canExecute()) throw new IOException(getString(R.string.ide_git_missing));
        String address = IdeGitClone.remote(remote);
        String resolution = null;
        if (address.startsWith("http://") || address.startsWith("https://")) {
            try { resolution = IdeGitClone.curlResolve(address, java.net.InetAddress.getAllByName(new java.net.URI(address).getHost())); }
            catch (java.net.UnknownHostException unavailable) { /* Let native Git report its own resolver failure. */ }
        }
        if (cancelled) throw new InterruptedException();
        if ((address.startsWith("ssh://") || !address.contains("://")) && !new File(tools.prefix, "bin/ssh").canExecute())
            throw new IOException(getString(R.string.ide_git_missing));
        IdeGitClone.Plan plan = IdeGitClone.begin(workspace, name, address);
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "ide-clone-timeout"); t.setDaemon(true); return t; });
        java.util.concurrent.atomic.AtomicBoolean expired = new java.util.concurrent.atomic.AtomicBoolean();
        final File ownedTask = taskDirectory;
        try {
            state.setProperty("cloneStage", plan.staging.getName()); store.write(state);
            File template = new File(taskDirectory, "empty-template"); if (!template.mkdir()) throw new IOException("Cannot create Git template directory");
            File runner = new File(taskDirectory, "runner.sh"), script = new File(taskDirectory, "toolchain.sh");
            try (OutputStream output = new FileOutputStream(runner)) { output.write(IdeProcessIdentity.RUNNER_SCRIPT.getBytes(StandardCharsets.UTF_8)); }
            try (OutputStream output = new FileOutputStream(script)) { output.write(IdeGitClone.script(git).getBytes(StandardCharsets.UTF_8)); }
            File setsid = new File(tools.prefix, "bin/setsid"); if (!setsid.canExecute()) setsid = new File("/system/bin/setsid");
            if (!setsid.canExecute()) throw new IOException("Missing setsid. Install Termux util-linux.");
            List<String> command = new ArrayList<>(Arrays.asList(setsid.getPath(), new File(tools.prefix, "bin/bash").getPath(), runner.getPath()));
            List<String> arguments = new ArrayList<>(plan.command(git, template));
            if (resolution != null) { arguments.add(1, "-c"); arguments.add(2, "http.curloptResolve=" + resolution); }
            command.addAll(arguments.subList(1, arguments.size()));
            ProcessBuilder builder = new ProcessBuilder(command).directory(workspace.root).redirectErrorStream(true);
            builder.environment().clear(); builder.environment().putAll(tools.environment(this));
            IdeGitClone.environment(builder.environment(), new File(tools.prefix, "bin/ssh"));
            builder.environment().put("IDE_JOB_DIR", taskDirectory.getPath());
            if (cancelled) throw new InterruptedException(); process = builder.start(); process.getOutputStream().close();
            timer.schedule(() -> { expired.set(true); killGroup(ownedTask); }, 15, TimeUnit.MINUTES);
            if (cancelled) killWhenReady();
            try (IdeToolingLog log = new IdeToolingLog(taskDirectory); InputStream input = process.getInputStream()) {
                byte[] bytes = new byte[8192]; int count;
                while ((count = input.read(bytes)) != -1) log.write(bytes, count);
            }
            int code = process.waitFor(); state.setProperty("exit", Integer.toString(code));
            if (cancelled) throw new InterruptedException();
            if (expired.get()) throw new IOException(getString(R.string.ide_git_timeout));
            if (code != 0) throw new IOException(getString(R.string.ide_git_failed, code));
            synchronized (JOB_LOCK) {
                if (cancelled) throw new InterruptedException();
                plan.publish(); state.setProperty("state", "succeeded");
            }
        } finally {
            timer.shutdownNow(); killGroup(ownedTask);
            if (process != null) { process.destroy(); try { process.waitFor(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); } }
            try { plan.cleanup(); } catch (IOException cleanup) { state.setProperty("cloneCleanup", plan.staging.getName()); }
        }
    }
    /** Resolves the selected Gradle distribution with the native JDK. */
    private void synchronizeProject(File project, org.json.JSONObject selections, boolean explicitSelection,
                                    IdeToolchain tools, File gradleInstallation, IdeGradleNdk ndk) throws Exception {
        File java = new File(tools.javaHome, "bin/java");
        if (!java.canExecute()) throw new IOException("Missing native JDK. Prepare tools first.");
        if (gradleInstallation == null && (!new File(project, "gradle/wrapper/gradle-wrapper.properties").isFile()
            || !new File(project, "gradle/wrapper/gradle-wrapper.jar").isFile()))
            throw new IOException("Project Gradle Wrapper is incomplete.");
        String configurationFingerprint = IdeModelFingerprint.capture(project);
        File gradleUserHome = IdeGradleConfiguration.userHome(getFilesDir());
        String userHomeFingerprint = IdeGradleConfiguration.fingerprintUserHome(gradleUserHome);
        File configurationInit = IdeGradleConfiguration.prepare(this, taskDirectory, project);
        IdeProjectCapabilities capabilities = IdeProjectCapabilities.read(project);
        File resourceInit = capabilities.android() ? IdeGradleResourceInputs.prepare(this, taskDirectory, project, selections) : null;
        File jar;
        try (IdeToolingLog preparation = new IdeToolingLog(taskDirectory)) {
            final long[] lastPercent = {-1};
            jar = IdeToolingRuntime.prepare(this,
                () -> cancelled ? com.termux.ui.components.DownloadControl.Decision.CANCEL
                    : com.termux.ui.components.DownloadControl.Decision.CONTINUE,
                (downloaded, total) -> {
                    long percent = downloaded * 100 / total;
                    if (percent == lastPercent[0]) return;
                    lastPercent[0] = percent;
                    byte[] message = ("Preparing IDE component: " + percent + "%\n").getBytes(StandardCharsets.UTF_8);
                    preparation.write(message, message.length);
                });
        }
        File runner = new File(taskDirectory, "runner.sh");
        File script = new File(taskDirectory, "toolchain.sh");
        try (OutputStream out = new FileOutputStream(runner)) { out.write(IdeProcessIdentity.RUNNER_SCRIPT.getBytes(StandardCharsets.UTF_8)); }
        try (OutputStream out = new FileOutputStream(script)) {
            out.write(("set -eu\nexec " + IdeToolchain.quote(java.getPath()) + " -Xmx512m -jar "
                + IdeToolchain.quote(jar.getPath()) + "\n").getBytes(StandardCharsets.UTF_8));
        }
        File setsid = new File(tools.prefix, "bin/setsid");
        if (!setsid.canExecute()) setsid = new File("/system/bin/setsid");
        if (!setsid.canExecute()) throw new IOException("Missing setsid. Install Termux util-linux.");
        ProcessBuilder builder = new ProcessBuilder(setsid.getPath(), new File(tools.prefix, "bin/bash").getPath(), runner.getPath());
        builder.directory(project);
        builder.environment().clear(); builder.environment().putAll(tools.environment(this));
        capabilities.configureEnvironment(builder.environment());
        builder.environment().put("IDE_JOB_DIR", taskDirectory.getPath());
        if (cancelled) throw new InterruptedException();
        process = builder.start();
        try (IdeToolingLog log = new IdeToolingLog(taskDirectory)) {
            java.lang.Process child = process;
            Thread stderr = new Thread(() -> {
                try (InputStream input = child.getErrorStream()) {
                    byte[] bytes = new byte[4096]; int n;
                    while ((n = input.read(bytes)) != -1) log.write(bytes, n);
                } catch (IOException ignored) { }
            }, "ide-tooling-stderr");
            stderr.setDaemon(true); stderr.start();
            try (IdeToolingRpc rpc = new IdeToolingRpc(child.getInputStream(), child.getOutputStream(), new IdeToolingRpc.Client() {
                @Override public Object request(String method, Object params) throws Exception {
                    if (method.equals("client/checkGradleWrapperAvailability"))
                        return new org.json.JSONObject().put("isAvailable", true);
                    if (method.equals("client/getBuildArguments")) {
                        org.json.JSONArray arguments = new org.json.JSONArray()
                            .put("--console=plain").put("--max-workers=2").put("--no-watch-fs")
                            .put("--init-script").put(configurationInit.getPath())
                            .put("-Dorg.gradle.java.home=" + tools.javaHome.getPath());
                        if (resourceInit != null) arguments.put("--init-script").put(resourceInit.getPath())
                            .put("-Pandroid.aapt2FromMavenOverride=" + tools.aapt2.getPath());
                        if (ndk != null) arguments.put("--init-script").put(ndk.init.getPath());
                        for (String argument : tools.gradlePreferences.arguments()) arguments.put(argument);
                        return arguments;
                    }
                    throw new IOException("Unsupported tooling callback: " + method);
                }
                @Override public void notification(String method, Object params) {
                    try { log.notification(method, params); }
                    catch (IOException e) { child.destroy(); }
                }
            })) {
                toolingRpc = rpc;
                try {
                    if (cancelled) throw new InterruptedException();
                    rpc.call("server/metadata", null, 30);
                    org.json.JSONObject distribution = new org.json.JSONObject()
                        .put("type", gradleInstallation == null ? "GRADLE_WRAPPER" : "GRADLE_INSTALLATION")
                        .put("value", gradleInstallation == null ? "" : gradleInstallation.getPath());
                    org.json.JSONObject params = new org.json.JSONObject().put("directory", project.getCanonicalPath())
                        .put("gradleDistribution", distribution);
                    if (capabilities.android()) params.put("androidParams", new org.json.JSONObject().put("variantSelections", selections));
                    Object initialized = rpc.call("server/initialize", params, 900);
                    if (!(initialized instanceof org.json.JSONObject) || !((org.json.JSONObject) initialized).optBoolean("isSuccessful"))
                        throw new IOException("Gradle synchronization failed: " + initialized);
                    org.json.JSONObject model = IdeToolingModel.read((method, arguments) -> {
                        if (cancelled) throw new InterruptedException();
                        return rpc.call(method, arguments, 90);
                    }, project.getCanonicalPath());
                    if (capabilities.android()) IdeGradleResourceInputs.attach(model, taskDirectory);
                    if (explicitSelection) {
                        org.json.JSONObject actual = new IdeGradleTargets(model).selections();
                        Iterator<String> selectedModules = selections.keys();
                        while (selectedModules.hasNext()) {
                            String module = selectedModules.next();
                            if (!selections.getString(module).equals(actual.optString(module)))
                                throw new IOException("Gradle did not initialize the selected variant for " + module);
                        }
                    }
                    if (cancelled) throw new InterruptedException();
                    org.json.JSONObject external = IdeGradleConfiguration.observed(taskDirectory, project, userHomeFingerprint);
                    if (!configurationFingerprint.equals(IdeModelFingerprint.capture(project))
                            || !IdeGradleConfiguration.isCurrent(external, gradleUserHome))
                        throw new IOException("Gradle inputs changed during synchronization. Sync the project again.");
                    model.put("configurationFingerprint", configurationFingerprint)
                        .put("externalConfigurationInputs", external)
                        .put("toolchainIdentity", tools.identity());
                    model.put("languageContexts", new IdeModuleContexts(model).toJson());
                    FileOutputStream output = null;
                    android.util.AtomicFile file = new android.util.AtomicFile(new File(taskDirectory, "project-model.json"));
                    try {
                        output = file.startWrite(); output.write(model.toString(2).getBytes(StandardCharsets.UTF_8)); file.finishWrite(output);
                    } catch (Exception e) { file.failWrite(output); throw e; }
                    new IdeProjectModelStore(getFilesDir()).write(project, model);
                    String summary = "Gradle project synchronized: " + model.getJSONArray("modules").length() + " modules.\n";
                    byte[] bytes = summary.getBytes(StandardCharsets.UTF_8); log.write(bytes, bytes.length);
                } finally {
                    try { rpc.call("server/shutdown", null, 3); } catch (Exception ignored) { }
                    toolingRpc = null;
                }
            }
        }
    }
    private void killWhenReady() throws InterruptedException {
        String id;
        synchronized (JOB_LOCK) { id = ownedTask; }
        killWhenReady(id);
    }
    private void killWhenReady(String id) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            File directory;
            synchronized (JOB_LOCK) {
                if (!owned || id == null || !id.equals(ownedTask)) return;
                directory = taskDirectory;
                if (directory != null && !id.equals(directory.getName())) return;
            }
            if(directory!=null&&new File(directory,"linux-supervised").isFile()){IdeSupervisor.stop(directory);return;}
            if (directory != null && (new File(directory, "pid").isFile() || new File(directory,"supervisor.properties").isFile())) { killGroup(directory); return; }
            if (!owned) return;
            Thread.sleep(25);
        }
    }
    /** Validate this task's session leader before signalling its private process group. */
    private static void killGroup(File task) {
        if(new File(task,"linux-supervised").isFile()){IdeSupervisor.stop(task);return;}
        signalGroup(task, new File(task, "linux-native").isFile() ? OsConstants.SIGTERM : OsConstants.SIGKILL);
        if (new File(task, "linux-native").isFile()) {
            new Handler(Looper.getMainLooper()).postDelayed(() -> signalGroup(task, OsConstants.SIGKILL), 2000);
        }
    }
    private static void signalGroup(File task, int signal) {
        try {
            int pid = Integer.parseInt(readSmall(new File(task, "pid")).trim());
            if (pid <= 1) return;
            String command = readSmall(new File("/proc/" + pid + "/cmdline"));
            String stat = readSmall(new File("/proc/" + pid + "/stat"));
            if (IdeProcessIdentity.isTaskLeader(pid, command, stat, new File(task, "runner.sh")))
                Os.kill(-pid, signal);
        } catch (Exception ignored) { }
    }
    private static String readSmall(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) { byte[] bytes = new byte[16384]; int n = in.read(bytes); return n <= 0 ? "" : new String(bytes, 0, n, StandardCharsets.UTF_8); }
    }
    private void pruneHistory(File current) throws IOException {
        File[] dirs = store.root().listFiles(File::isDirectory);
        if (dirs == null) return;
        Arrays.sort(dirs, Comparator.comparingLong(File::lastModified).reversed());
        for (int i = 8; i < dirs.length; i++) if (!dirs[i].equals(current)) deletePrivate(dirs[i]);
    }
    private static void deletePrivate(File file) throws IOException {
        if (!file.getAbsoluteFile().equals(file.getCanonicalFile())) { if (!file.delete()) throw new IOException("Cannot remove link"); return; }
        if (file.isDirectory()) for (File child : Optional.ofNullable(file.listFiles()).orElse(new File[0])) deletePrivate(child);
        if (!file.delete()) throw new IOException("Cannot prune old task");
    }
    private static void copy(InputStream in, OutputStream out) throws IOException { byte[] b = new byte[32768]; int n; while ((n = in.read(b)) != -1) out.write(b, 0, n); }
    @Override public void onDestroy() { cancelled = true; if (taskDirectory != null) killGroup(taskDirectory); worker.shutdownNow(); super.onDestroy(); }
    @Override public IBinder onBind(Intent intent) { return null; }
}
