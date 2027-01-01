package com.termux.x11;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.FragmentManager;

import com.termux.x11.session.DialogPalette;
import com.termux.x11.controller.winhandler.ProcessInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Standalone X11 session widget for non-terminal products.
 *
 * <p>The widget owns the legacy runtime adapter internally and exposes only session-level
 * operations. Its host Activity does not implement terminal/X11 integration callbacks.</p>
 */
public final class X11SessionView extends FrameLayout {
    public static final String PREFERENCE_NAMESPACE = "games_x11_session_preferences";

    public interface Listener {
        default void onConnectionChanged(boolean connected) { }
        default void onFirstFramePresented() { }
        default void onControlCenterRequested() { }
        default void onExitRequested() { }
        /**
         * The process manager was requested. Return true after showing it inside the host UI (via
         * {@link #createTaskManagerPanel}); false keeps the default task manager dialog.
         */
        default boolean onProcessManagerRequested() { return false; }
    }

    public static final class ProcessSummary {
        private final int processCount;
        private final long memoryBytes;

        ProcessSummary(int processCount, long memoryBytes) {
            this.processCount = processCount;
            this.memoryBytes = memoryBytes;
        }

        public int getProcessCount() { return processCount; }
        public long getMemoryBytes() { return memoryBytes; }
    }

    /**
     * Id, display name and screen orientation of one on-screen controller layout; ids are the stable
     * profile ids.
     */
    public static final class InputProfile {
        private final int id;
        private final String name;
        private final boolean portrait;

        InputProfile(int id, @NonNull String name, boolean portrait) {
            this.id = id;
            this.name = name;
            this.portrait = portrait;
        }

        public int getId() { return id; }
        @NonNull public String getName() { return name; }
        /** True for a portrait layout, false for a landscape one (the default of older layouts). */
        public boolean isPortrait() { return portrait; }
    }

    @Nullable private AppCompatActivity activity;
    @Nullable private LorieViewRuntimeController runtime;
    @Nullable private com.termux.x11.controller.winhandler.GamepadSession gamepadSession;
    @Nullable private Runnable gamepadReady;
    private boolean gamepadXinput = true, gamepadDinput = true;
    private byte gamepadMapper = 1;

    /** Games-only opt-in. Other X11 widgets retain their existing device discovery policy. */
    public void configureGamepadSession(@Nullable com.termux.x11.controller.winhandler.GamepadSession session,
                                       boolean xinput, boolean dinput, byte mapper, @NonNull Runnable ready) {
        if (runtime != null) throw new IllegalStateException("Configure input before bind");
        gamepadSession = session;
        gamepadXinput = xinput;
        gamepadDinput = dinput;
        gamepadMapper = mapper;
        gamepadReady = ready;
    }
    @Nullable private HostAdapter hostAdapter;
    @Nullable private DialogPalette.Provider dialogPaletteProvider;
    private boolean immersive = false;
    private boolean manageHostWindow = true;
    private boolean embeddedHost;
    @Nullable private X11TouchInputMode touchInputModeOverride;
    @NonNull private Listener listener = new Listener() { };
    private TermuxScreenView displayView;

    public X11SessionView(@NonNull Context context) {
        super(context);
        initialize(context);
    }

    public X11SessionView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        initialize(context);
    }

    public X11SessionView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        initialize(context);
    }

    private void initialize(@NonNull Context context) {
        displayView = new TermuxScreenView(context, TermuxScreenView.IdlePresentation.UI);
        addView(displayView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /**
     * Lets the embedding product style the task manager dialogs. Without a provider the dialogs
     * keep the stock termux-x11 look.
     */
    public void setDialogPaletteProvider(@Nullable DialogPalette.Provider provider) {
        this.dialogPaletteProvider = provider;
    }

    public void bind(@NonNull AppCompatActivity activity,
                     @NonNull String displayResolution,
                     @Nullable Listener listener) {
        bindInternal(activity, displayResolution, null, listener);
    }

    /** Pins every window-change callback to this session's explicitly selected output rate. */
    public void bind(@NonNull AppCompatActivity activity,
                     @NonNull String displayResolution,
                     int refreshRate,
                     @Nullable Listener listener) {
        bindInternal(activity, displayResolution, refreshRate, listener);
    }

    private void bindInternal(@NonNull AppCompatActivity activity,
                              @NonNull String displayResolution,
                              @Nullable Integer refreshRate,
                              @Nullable Listener listener) {
        X11RefreshRatePolicy.validateExplicit(refreshRate);
        applyDisplayResolution(displayResolution);
        if (runtime != null) {
            if (this.activity != activity)
                throw new IllegalStateException("X11SessionView is already bound to another Activity");
            this.listener = listener == null ? new Listener() { } : listener;
            runtime.setExplicitRefreshRate(refreshRate);
            runtime.applyX11PreferenceChange("displayResolutionCustom");
            return;
        }
        this.activity = activity;
        this.listener = listener == null ? new Listener() { } : listener;
        hostAdapter = new HostAdapter();
        runtime = new LorieViewRuntimeController(hostAdapter, PREFERENCE_NAMESPACE, embeddedHost);
        if (gamepadReady != null)
            runtime.configureGamepadSession(gamepadSession, gamepadXinput, gamepadDinput, gamepadMapper, gamepadReady);
        bindKeyboard();
        runtime.setTouchInputModeOverride(touchInputModeOverride);
        displayView.setVisibility(VISIBLE);
        runtime.setX11ActivityIntegration(hostAdapter);
        runtime.setManageHostOrientation(false);
        runtime.setManageHostWindow(manageHostWindow);
        runtime.setImmersive(immersive);
        runtime.setTerminalToolbarEnabled(false);
        runtime.setExplicitRefreshRate(refreshRate);
        runtime.attachTermuxScreenView(displayView);
        if (embeddedHost || automationEnabled) runtime.getLorieView().setAutomationInvalidation(this::invalidateAutomation);
        runtime.setX11ConnectionStateListener(this.listener::onConnectionChanged);
        runtime.setX11FirstFrameListener(this.listener::onFirstFramePresented);
    }

    private void applyDisplayResolution(@NonNull String resolution) {
        String[] dimensions = resolution.split("x", -1);
        if (dimensions.length != 2)
            throw new IllegalArgumentException("Invalid X11 display resolution");
        try {
            int width = Integer.parseInt(dimensions[0]);
            int height = Integer.parseInt(dimensions[1]);
            if (width <= 0 || height <= 0 || width > Short.MAX_VALUE || height > Short.MAX_VALUE)
                throw new IllegalArgumentException("Invalid X11 display resolution");
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("Invalid X11 display resolution", error);
        }

        boolean stored = getSessionPreferences().edit()
            .putString("displayResolutionMode", "custom")
            .putString("displayResolutionCustom", resolution)
            .putBoolean("displayStretch", false)
            .putBoolean("adjustResolution", false)
            .commit();
        if (!stored) throw new IllegalStateException("Cannot store X11 display resolution");
    }

    /** Must be selected before bind. Isolates Intent and keyboard focus from the containing IDE. */
    public void setEmbeddedHost(boolean embedded) {
        if (runtime != null) throw new IllegalStateException("Select embedding before bind");
        embeddedHost = embedded;
    }

    public void setEmbeddedViewport(boolean fit, int x, int y) {
        displayView.getLorieView().setEmbeddedViewport(fit, x, y);
    }

    public android.graphics.Point getPointerPosition() {
        return runtime == null ? null : runtime.embeddedPointerPosition();
    }

    public View inputView() { return displayView.getLorieView(); }

    private boolean automationEnabled;
    private X11Automation automation;

    /** Allows root capture and input without changing the host window or focus mode. */
    public void enableAutomation() {
        X11Automation.mainThread();
        if (embeddedHost || automationEnabled) return;
        automationEnabled = true;
        if (runtime != null) runtime.getLorieView().setAutomationInvalidation(this::invalidateAutomation);
    }
    private long automationEpoch;
    private void invalidateAutomation() {
        automationEpoch++;
        if (automation != null) automation.close();
    }
    /** Snapshot tokens are local objects tied to the runtime, connection and manual-input epoch. */
    public final class AutomationFrame {
        public final X11RootGeometry geometry;
        public final boolean compositor;
        private final LorieViewRuntimeController bound;
        private final long connection,nativeConnection,epoch;
        private AutomationFrame(LorieViewRuntimeController bound,long connection,long nativeConnection,long epoch,
                X11RootGeometry geometry,boolean compositor) {
            this.bound=bound;this.connection=connection;this.nativeConnection=nativeConnection;
            this.epoch=epoch;this.geometry=geometry;this.compositor=compositor;
        }
        public boolean current() {
            return invalidReason()==null;
        }
        /** Explicit invalidation cause; never substitutes for the guard at dispatch time. */
        public String invalidReason() {
            X11Automation.mainThread();
            if(!connectionCurrent())return "connection_changed";
            if(epoch!=automationEpoch)return "input_epoch_changed";
            if(!readyForAutomation())return "run_unavailable";
            try {long[] root=LorieView.rootGeometryNative(compositor);return root!=null&&geometry.same(new X11RootGeometry((int)root[0],(int)root[1],root[2]))?null:"geometry_changed";}
            catch(IllegalStateException resizing) {return "geometry_changed";}
        }
        private boolean connectionCurrent() {
            return runtime==bound && bound.isActiveX11Display() && LorieView.connected()
                && connection==bound.automationConnection() && nativeConnection==LorieView.serverEventGeneration();
        }
    }
    private boolean readyForAutomation() {
        return (embeddedHost || automationEnabled) && runtime!=null && activity!=null && !activity.isFinishing() && !activity.isDestroyed()
            && runtime.isActiveX11Display() && LorieView.connected();
    }
    public X11Automation beginAutomation(AutomationFrame frame) {
        X11Automation.mainThread();
        if(frame==null||frame.bound!=runtime||!frame.current())throw new IllegalStateException("截图已失效，请重新截图");
        if(automation!=null)throw new IllegalStateException("已有图形输入动作正在执行");
        if(runtime.getLorieView().automationManualBusy())throw new IllegalStateException("请等人工输入释放后重新截图");
        automationEpoch++;
        AutomationFrame execution=new AutomationFrame(runtime,frame.connection,frame.nativeConnection,automationEpoch,frame.geometry,frame.compositor);
        automation=new X11Automation(runtime.getLorieView(),execution::current,execution::connectionCurrent,()->{automation=null;automationEpoch++;});
        return automation;
    }

    // The independent X server may outlive this App process. A restarted client must
    // not reuse serial 1 and mistake shared metadata from its previous connection for
    // the new main-thread barrier. Android's boot clock also survives process restarts.
    private static final java.util.concurrent.atomic.AtomicLong rootCaptureSerial =
        new java.util.concurrent.atomic.AtomicLong(android.os.SystemClock.elapsedRealtimeNanos());
    private static final java.util.concurrent.ExecutorService rootCaptureWorker = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread thread=new Thread(r,"x11-root-capture");thread.setDaemon(true);return thread;
    });
    public final class RootFrame {
        public final android.graphics.Bitmap bitmap;
        public final AutomationFrame frame;
        private RootFrame(android.graphics.Bitmap bitmap,AutomationFrame frame){this.bitmap=bitmap;this.frame=frame;}
    }
    /** Fresh native root frame; the presentation Surface is never read or made visible. */
    public java.util.concurrent.CompletableFuture<RootFrame> captureRootFrame(int maxEdge, java.util.function.BooleanSupplier cancelled) {
        return captureRootFrame(maxEdge,false,cancelled);
    }
    public java.util.concurrent.CompletableFuture<RootFrame> captureRootFrame(int maxEdge, boolean allowCompositor,
            java.util.function.BooleanSupplier cancelled) {
        X11Automation.mainThread();
        java.util.concurrent.CompletableFuture<RootFrame> result=new java.util.concurrent.CompletableFuture<>();
        if(maxEdge<256||maxEdge>1600||automation!=null||!readyForAutomation()) {
            result.completeExceptionally(new IllegalStateException("当前 X11 根画面不可用或输入正在执行"));return result;
        }
        LorieViewRuntimeController bound=runtime;
        long connection=bound.automationConnection(),epoch=automationEpoch,nativeConnection=LorieView.serverEventGeneration();
        long serial=rootCaptureSerial.incrementAndGet();
        java.util.concurrent.atomic.AtomicBoolean nativeCancelled=new java.util.concurrent.atomic.AtomicBoolean();
        android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable poll=new Runnable(){public void run(){
            if(result.isDone())return;
            if(cancelled.getAsBoolean()||runtime!=bound||connection!=bound.automationConnection()||!readyForAutomation()) {
                nativeCancelled.set(true);
                result.completeExceptionally(new java.io.IOException("X11 root capture cancelled or connection changed"));
            }else handler.postDelayed(this,50);
        }};
        handler.post(poll);
        result.whenComplete((value,error)->{handler.removeCallbacks(poll);if(error!=null)nativeCancelled.set(true);});
        rootCaptureWorker.execute(()->{
            android.graphics.Bitmap bitmap=null;
            try {
                if(result.isDone())return;
                int[] data=LorieView.captureRootNative(maxEdge,serial,nativeConnection,allowCompositor,nativeCancelled);
                if(data==null||data.length<9||data[0]<1||data[1]<1||data[0]>maxEdge||data[1]>maxEdge||data.length!=9+data[0]*data[1])throw new java.io.IOException("Invalid native root frame");
                long generation=(data[4]&0xffffffffL)|((long)data[5]<<32);
                long returnedSerial=(data[6]&0xffffffffL)|((long)data[7]<<32);
                if(returnedSerial!=serial)throw new java.io.IOException("X11 capture request changed");
                X11RootGeometry geometry=new X11RootGeometry(data[2],data[3],generation);
                boolean compositor=data[8]!=0;
                bitmap=android.graphics.Bitmap.createBitmap(data,9,data[0],data[0],data[1],android.graphics.Bitmap.Config.ARGB_8888);
                android.graphics.Bitmap captured=bitmap;
                handler.post(()->{
                    AutomationFrame frame=new AutomationFrame(bound,connection,nativeConnection,epoch,geometry,compositor);
                    if(result.isDone()||cancelled.getAsBoolean()||!frame.current()) {
                        captured.recycle();result.completeExceptionally(new java.io.IOException("X11 geometry, input or connection changed during capture"));
                    }else if(!result.complete(new RootFrame(captured,frame)))captured.recycle();
                });
            }catch(Throwable error){if(bitmap!=null)bitmap.recycle();result.completeExceptionally(error);}
        });
        return result;
    }

    /** Copies only this session's presented GPU surface, without capturing host UI or other apps. */
    @androidx.annotation.RequiresApi(26)
    public java.util.concurrent.CompletableFuture<android.graphics.Bitmap> captureFrame(int maxEdge) {
        java.util.concurrent.CompletableFuture<android.graphics.Bitmap> result=new java.util.concurrent.CompletableFuture<>();
        if(maxEdge<256||maxEdge>1600){result.completeExceptionally(new IllegalArgumentException("Capture edge must be 256–1600"));return result;}
        android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
        LorieViewRuntimeController bound=runtime;
        long deadline=android.os.SystemClock.uptimeMillis()+6000;
        handler.post(new Runnable(){
            private void retry(String reason){
                if(result.isDone())return;
                if(android.os.SystemClock.uptimeMillis()>=deadline)result.completeExceptionally(new java.io.IOException(reason));
                else handler.postDelayed(this,100);
            }
            @Override public void run(){
                if(result.isDone())return;
                if(bound==null||runtime!=bound){result.completeExceptionally(new java.io.IOException("X11 session changed or closed"));return;}
                LorieView view=displayView.getLorieView();
                if(!bound.isActiveX11Display()||!LorieView.connected()||!view.isShown()||view.getWidth()<1||view.getHeight()<1||!view.getHolder().getSurface().isValid()){
                    retry("X11 surface is not ready; run a graphical target first");return;
                }
                X11FrameGeometry geometry;
                // Only IDE embedded captures participate in the input-frame protocol. Desktop/Wine
                // can deliberately use a fixed-size Surface independent of their Android view.
                try { geometry=embeddedHost?view.automationGeometry():null; } catch(IllegalStateException resizing) { retry(resizing.getMessage());return; }
                long connection=bound.automationConnection();
                float scale=Math.min(1f,maxEdge/(float)Math.max(view.getWidth(),view.getHeight()));
                android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(Math.max(1,Math.round(view.getWidth()*scale)),Math.max(1,Math.round(view.getHeight()*scale)),android.graphics.Bitmap.Config.ARGB_8888);
                try{
                    android.view.PixelCopy.request(view,bitmap,status->{
                        if(result.isDone()||runtime!=bound||!bound.isActiveX11Display()||connection!=bound.automationConnection()||!view.isShown()||geometry!=null&&!sameGeometry(view,geometry)){
                            bitmap.recycle();if(!result.isDone())result.completeExceptionally(new java.io.IOException("X11 presentation changed during capture"));return;
                        }
                        if(status==android.view.PixelCopy.SUCCESS){if(!result.complete(bitmap))bitmap.recycle();}
                        else {bitmap.recycle();retry("X11 frame copy failed ("+status+")");}
                    },handler);
                }catch(Exception error){bitmap.recycle();retry("X11 frame copy failed: "+error.getMessage());}
            }
        });return result;
    }

    private static boolean sameGeometry(LorieView view,X11FrameGeometry expected) {
        try { return expected.same(view.automationGeometry()); } catch(IllegalStateException resizing) { return false; }
    }

    public void noteManualInput() {
        if (embeddedHost || automationEnabled) displayView.getLorieView().invalidateAutomation();
    }

    public void releaseEmbeddedInput() {
        noteManualInput();
        invalidateAutomation();
        if (runtime != null) runtime.releaseEmbeddedInput();
        displayView.getLorieView().releaseEmbeddedInput();
    }

    public void setPresentationVisible(boolean visible) {
        if (!visible && runtime != null) {
            // Release actual manual input without broadcasting releases for an automation lease.
            if (runtime.getLorieView().automationManualBusy()) releaseEmbeddedInput();
            runtime.releaseEmbeddedInput(); inputView().clearFocus();
            runtime.getLorieView().releaseDisplaySurface();
        }
        displayView.setVisibility(visible ? VISIBLE : GONE);
        if (visible && runtime != null) runtime.getLorieView().refreshDisplaySurface();
    }

    public void unbind() {
        com.termux.floatingime.AppKeyboard.invalidate(inputView());
        invalidateAutomation();
        if (embeddedHost) setPresentationVisible(false);
        if (runtime != null) runtime.destroy();
        runtime = null;
        hostAdapter = null;
        activity = null;
        listener = new Listener() { };
    }

    public void onHostResume() {
        if (runtime != null) runtime.onResume();
    }

    public void onHostPause() {
        com.termux.floatingime.AppKeyboard.invalidate(inputView());
        if (!embeddedHost && automationEnabled) invalidateAutomation();
        if (runtime != null) runtime.onPause();
    }

    /**
     * Runs the host window immersive while it has focus: status and navigation bars hidden (a swipe
     * from the screen edge shows them transiently) and the content laid out under the display cutout.
     * Off by default; takes effect with the next window focus change.
     */
    public void setImmersive(boolean immersive) {
        this.immersive = immersive;
        if (runtime != null) runtime.setImmersive(immersive);
    }

    /** False leaves the embedding Activity's dialog, insets and IME policy untouched. */
    public void setManageHostWindow(boolean manage) {
        manageHostWindow = manage;
        if (runtime != null) runtime.setManageHostWindow(manage);
    }

    public void onHostWindowFocusChanged(boolean hasFocus) {
        if (runtime != null) runtime.onWindowFocusChanged(hasFocus);
    }

    public void onHostConfigurationChanged(@NonNull Configuration configuration) {
        if (runtime != null) runtime.onConfigurationChanged(configuration);
    }

    /** Direct manual input for the in-app keyboard, scoped to the current runtime and server. */
    @Nullable
    public android.view.inputmethod.InputConnection createKeyboardInputConnection(android.view.inputmethod.EditorInfo info) {
        return createKeyboardInputConnection(info,false);
    }

    public android.view.inputmethod.InputConnection createKeyboardInputConnection(android.view.inputmethod.EditorInfo info,boolean wine) {
        if(runtime==null)return null;
        LorieViewRuntimeController bound=runtime;
        return bound.createKeyboardInputConnection(info,()->runtime==bound,this::noteManualInput,wine);
    }

    private boolean keyboardWine;
    public void setKeyboardWine(boolean wine) { keyboardWine=wine; }
    private void bindKeyboard() {
        com.termux.floatingime.AppKeyboard.bind(inputView(),new com.termux.floatingime.AppKeyboard.Provider() {
            public android.view.inputmethod.InputConnection connect(android.view.inputmethod.EditorInfo info){return createKeyboardInputConnection(info,keyboardWine);}
            public boolean current(){return runtime!=null&&isAttachedToWindow()&&isShown();}
        });
    }
    public void toggleKeyboard() {
        bindKeyboard();
        com.termux.floatingime.AppKeyboard.toggle(activity,
            inputView(),()->requireRuntime().toggleSystemKeyboardVisibility());
    }

    public void showInputControls() {
        requireRuntime().showInputControlsDialog();
    }

    public void showProcessManager() {
        requireRuntime().showProcessManagerDialog();
    }

    /**
     * Creates the embeddable task manager over a view inflated with
     * {@link com.termux.x11.session.TaskManagerPanel#inflateContent}; the caller owns
     * start()/stop() and must stop it when leaving the page.
     */
    @NonNull
    public com.termux.x11.session.TaskManagerPanel createTaskManagerPanel(
        @NonNull View panelRoot,
        @NonNull com.termux.x11.session.TaskManagerPanel.Listener panelListener) {
        return requireRuntime().createTaskManagerPanel(panelRoot, panelListener);
    }

    /**
     * Cumulative number of frames the X11/Lorie renderer has presented (-1 when unavailable). A
     * once-per-second difference is the presented frame rate of the X11 surface.
     */
    public static long getRenderedFrameCount() {
        return LorieView.renderedFrameCount();
    }

    public void setInputApis(boolean xinput, boolean dinput) {
        requireRuntime().setGamepadInputApis(xinput, dinput);
    }

    public boolean applyInputProfile(@NonNull String profileId) {
        return requireRuntime().applyGameInputProfile(profileId);
    }

    /**
     * Forwards an Activity result of the controller editor. Returns true when the result belonged to
     * the editor and the profile list / overlay were refreshed.
     */
    public boolean onHostActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        return runtime != null && runtime.onActivityResult(requestCode, resultCode, data);
    }

    /** Shows or hides the on-screen controller overlay while keeping the active profile. */
    public void setInputControlsVisible(boolean visible) {
        requireRuntime().setInputControlsVisible(visible);
    }

    public boolean isInputControlsVisible() {
        return runtime != null && runtime.isInputControlsVisible();
    }

    /** Reloads and returns the selectable on-screen controller profiles (id + name). */
    @NonNull
    public List<InputProfile> getInputControlsProfiles() {
        List<InputProfile> result = new ArrayList<>();
        if (runtime == null) return result;
        for (com.termux.x11.controller.inputcontrols.ControlsProfile profile : runtime.getInputControlsProfiles()) {
            String name = profile.getName();
            result.add(new InputProfile(profile.id, name == null ? "" : name,
                profile.getOrientation() == com.termux.x11.controller.inputcontrols.ControlsOrientation.PORTRAIT));
        }
        return result;
    }

    /** Id of the profile shown by the overlay, or 0 when the overlay has no active profile. */
    public int getActiveInputProfileId() {
        return runtime == null ? 0 : runtime.getActiveInputControlsProfileId();
    }

    /** How touches are interpreted while a controller profile is active. */
    public enum PointerMode {
        /** Touches move a pointer like a touchpad. */
        TOUCHPAD,
        /** Touches act directly where the screen is touched. */
        TOUCH_SCREEN,
        /** The pointer is captured, for games that need relative mouse movement. */
        LOCKED_CURSOR
    }

    /** Current pointer mode (touch screen, the default, while the session is not bound). */
    @NonNull
    public PointerMode getPointerMode() {
        if (runtime == null) return PointerMode.TOUCH_SCREEN;
        switch (runtime.getTouchMode()) {
            case TRACK_PAD: return PointerMode.TOUCHPAD;
            case LOCKED_CURSOR: return PointerMode.LOCKED_CURSOR;
            default: return PointerMode.TOUCH_SCREEN;
        }
    }

    /** Installs per-game intent; actual cursor locking waits for an interactive host. */
    public boolean setGameControllerOptions(@NonNull PointerMode mode, boolean show) {
        com.termux.x11.controller.widget.TouchpadView.TouchMode touchMode;
        switch (mode) {
            case TOUCHPAD: touchMode = com.termux.x11.controller.widget.TouchpadView.TouchMode.TRACK_PAD; break;
            case LOCKED_CURSOR: touchMode = com.termux.x11.controller.widget.TouchpadView.TouchMode.LOCKED_CURSOR; break;
            default: touchMode = com.termux.x11.controller.widget.TouchpadView.TouchMode.TOUCH_SCREEN; break;
        }
        return runtime != null && runtime.applyGameControllerOptions(touchMode, show);
    }

    @NonNull public PointerMode getGameControllerPointerMode() {
        if (runtime == null) return PointerMode.TOUCH_SCREEN;
        switch (runtime.getGameControllerPointerMode()) {
            case TRACK_PAD: return PointerMode.TOUCHPAD;
            case LOCKED_CURSOR: return PointerMode.LOCKED_CURSOR;
            default: return PointerMode.TOUCH_SCREEN;
        }
    }

    public boolean getGameControllerShowControls() {
        return runtime == null || runtime.getGameControllerShowControls();
    }

    /** Applies a pointer mode; false (nothing changed) while no controller profile is active. */
    public boolean setPointerMode(@NonNull PointerMode mode) {
        com.termux.x11.controller.widget.TouchpadView.TouchMode touchMode;
        switch (mode) {
            case TOUCHPAD: touchMode = com.termux.x11.controller.widget.TouchpadView.TouchMode.TRACK_PAD; break;
            case LOCKED_CURSOR: touchMode = com.termux.x11.controller.widget.TouchpadView.TouchMode.LOCKED_CURSOR; break;
            default: touchMode = com.termux.x11.controller.widget.TouchpadView.TouchMode.TOUCH_SCREEN; break;
        }
        return requireRuntime().applyTouchMode(touchMode);
    }

    /** Makes the desktop repaint (see {@link LorieViewRuntimeController#nudgePointer()}). */
    public void nudgeDisplay() {
        if (runtime != null) runtime.nudgePointer();
    }

    /** The global X11 touch mode value: "1" trackpad, "2" simulated touch screen, "3" direct touch. */
    @NonNull
    public String getTouchModeValue() {
        return getSessionPreferences().getString("touchMode", "1");
    }

    /** Stores a touch mode value (see {@link #getTouchModeValue()}) and applies it to the live session. */
    public void setTouchModeValue(@NonNull String value) {
        getSessionPreferences().edit().putString("touchMode", value).commit();
        if (runtime != null) runtime.applyX11PreferenceChange("touchMode");
    }

    /** The ordinary GUI mode for this view, including a local override when selected. */
    @NonNull public X11TouchInputMode getEffectiveTouchInputMode() {
        if (runtime != null) return runtime.getEffectiveTouchInputMode();
        if (touchInputModeOverride != null) return touchInputModeOverride;
        try { return X11TouchInputMode.resolve(getTouchModeValue()); }
        catch (ClassCastException corruptPreference) { return X11TouchInputMode.TOUCHPAD; }
    }

    /** Instance-only choice, retained across bind/unbind; null resumes following shared settings. */
    public void setTouchInputModeOverride(@Nullable X11TouchInputMode mode) {
        X11Automation.mainThread();
        releaseEmbeddedInput();
        if (runtime != null) runtime.setTouchInputModeOverride(mode);
        touchInputModeOverride = mode;
    }

    /** Whether the active profile's touchscreen controls are shown (true while not bound). */
    public boolean isShowTouchscreenControls() {
        return runtime == null || runtime.isShowTouchscreenControls();
    }

    /** Shows or hides the active profile's touchscreen controls; false while no profile is active. */
    public boolean setShowTouchscreenControls(boolean show) {
        return requireRuntime().applyShowTouchscreenControls(show);
    }

    /** Opens the controller editor; the result must be forwarded to {@link #onHostActivityResult}. */
    public void openInputControlsEditor() {
        requireRuntime().openInputControlsEditor();
    }

    @NonNull
    public ProcessSummary collectProcessSummary() {
        List<ProcessInfo> processes = ProcessInfo.collectFromProc();
        if (processes == null) return new ProcessSummary(0, 0);
        long memoryBytes = 0;
        for (ProcessInfo process : processes) memoryBytes += process.memoryUsage;
        return new ProcessSummary(processes.size(), memoryBytes);
    }

    public boolean isMouseHelperEnabled() {
        return getSessionPreferences().getBoolean("showMouseHelper", false);
    }

    public void setMouseHelperEnabled(boolean enabled) {
        getSessionPreferences().edit().putBoolean("showMouseHelper", enabled).apply();
        requireRuntime().applyX11PreferenceChange("showMouseHelper");
    }

    public int getTouchSensitivity() {
        return getSessionPreferences().getInt("touch_sensitivity", 1);
    }

    public void setTouchSensitivity(int sensitivity) {
        int normalized = Math.max(1, Math.min(20, sensitivity));
        getSessionPreferences().edit()
            .putInt("touch_sensitivity", normalized)
            .apply();
        requireRuntime().setTouchSensitivity(normalized);
    }

    @NonNull
    private android.content.SharedPreferences getSessionPreferences() {
        return getContext().getSharedPreferences(PREFERENCE_NAMESPACE, Context.MODE_PRIVATE);
    }

    @NonNull
    private LorieViewRuntimeController requireRuntime() {
        if (runtime == null) throw new IllegalStateException("X11SessionView is not bound");
        return runtime;
    }

    private final class HostAdapter implements LorieViewRuntimeApi.Host,
        LorieViewRuntimeApi.ActivityIntegration {

        @NonNull @Override public Activity getActivity() { return requireActivity(); }
        @NonNull @Override public FragmentManager getSupportFragmentManager() {
            return requireActivity().getSupportFragmentManager();
        }
        @Override public void openX11Preferences(boolean open) { }
        @Override public void requestX11Focus(boolean focused) {
            if (runtime != null) runtime.setX11FocusedChanged(focused);
        }
        @Override public void openSoftKeyboard() { toggleKeyboard(); }
        @Override public void showProcessManager() { X11SessionView.this.showProcessManager(); }
        @Override public boolean showEmbeddedProcessManager() { return listener.onProcessManagerRequested(); }
        @NonNull @Override public Prefs getX11Prefs() { return requireRuntime().getX11Prefs(); }
        @Nullable @Override public LorieViewRuntimeApi.ActivityIntegration getX11ActivityIntegration() {
            return this;
        }
        @Override public void openPreference(boolean open) { }
        @Override public void showInputControlsDialog() { X11SessionView.this.showInputControls(); }
        @Override public void installX11ServerBridge() { }
        @Override public void stopDesktop() { listener.onExitRequested(); }
        @Override public void onX11PreferenceChanged(String key) {
            if (runtime != null) runtime.applyX11PreferenceChange(key);
        }
        @Nullable @Override public DialogPalette getDialogPalette() {
            DialogPalette.Provider provider = dialogPaletteProvider;
            return provider == null ? null : provider.getDialogPalette();
        }
        @Override public void onX11PreferenceSwitchChange(boolean isOpen) { }
        @Override public void releaseSlider(boolean open) {
            if (open) listener.onControlCenterRequested();
        }
        @Override public void onChangeOrientation(int landscape) { }
        @Override public void reInstallX11StartScript(Activity activity) { }
        @Override public void openSoftwareKeyboard() { toggleKeyboard(); }
        @Override public List<ProcessInfo> collectProcessorInfo(String tag) {
            return ProcessInfo.collectFromProc();
        }
        @Override public void setFloatBallMenu(boolean enabled, boolean global) { }
        @Override public void onExitApp() { listener.onExitRequested(); }
        @Override public void changePreference(String key) { onX11PreferenceChanged(key); }

        @NonNull
        private AppCompatActivity requireActivity() {
            if (activity == null) throw new IllegalStateException("X11SessionView is not bound");
            return activity;
        }
    }
}
