package com.termux.ui.wine.activity;

import android.app.Activity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.termux.ui.R;
import com.termux.x11.session.metrics.PerformanceMetricsSampler;
import com.termux.x11.LorieViewRuntimeApi;
import com.termux.x11.session.TaskManagerPanel;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class GameSessionFpsOverlayTest {
    private ActivityController<Activity> host;
    private FrameLayout root;
    private View layer;
    private TextView label;
    private PerformanceMetricsSampler sampler;
    private GameSessionFpsOverlay overlay;

    @Before public void setup() {
        host = Robolectric.buildActivity(Activity.class).setup().visible();
        root = new FrameLayout(host.get());
        host.get().setContentView(root);
        layer = LayoutInflater.from(host.get()).inflate(R.layout.view_game_session_fps, root, false);
        label = layer.findViewById(R.id.game_session_fps);
        root.addView(layer);
        sampler = new PerformanceMetricsSampler();
    }

    @After public void close() {
        if (overlay != null) overlay.close();
        host.pause().stop().destroy();
    }

    private void sample(double fps) { sampler.addSample(fps, 10, 20, 1, 5); }

    @Test public void disabledSettingStaysHiddenWhilePerformanceMetricsContinue() {
        overlay = new GameSessionFpsOverlay(layer, label, sampler, false);
        overlay.setActive(true);
        sample(60);
        assertEquals(View.GONE, layer.getVisibility());
        assertEquals(60, sampler.fps().latest(), 0);
    }

    @Test public void enabledOverlayWaitsForConnectedForegroundThenShowsOutputFps() {
        overlay = new GameSessionFpsOverlay(layer, label, sampler, true);
        sample(120);
        assertEquals(View.GONE, layer.getVisibility());
        overlay.setActive(true);
        assertEquals(View.VISIBLE, layer.getVisibility());
        assertEquals("FPS —", label.getText().toString());
        sample(59.6);
        assertEquals("FPS 60", label.getText().toString());
        sample(23.9);
        assertEquals("FPS 24", label.getText().toString());
    }

    @Test public void zeroFramesAreZeroButMissingOrInvalidFramesAreUnavailable() {
        overlay = new GameSessionFpsOverlay(layer, label, sampler, true);
        overlay.setActive(true);
        sample(0);
        assertEquals("FPS 0", label.getText().toString());
        for (double invalid : new double[] {Double.NaN, -1, Double.POSITIVE_INFINITY}) {
            sample(invalid);
            assertEquals("FPS —", label.getText().toString());
        }
    }

    @Test public void pauseOrDisconnectHidesAndReconnectWaitsForFreshSample() {
        overlay = new GameSessionFpsOverlay(layer, label, sampler, true);
        overlay.setActive(true);
        sample(60);
        overlay.setActive(false);
        sample(7);
        assertEquals(View.GONE, layer.getVisibility());
        assertEquals("FPS 60", label.getText().toString());
        overlay.setActive(true);
        assertEquals("FPS —", label.getText().toString());
        sample(30);
        assertEquals("FPS 30", label.getText().toString());
        overlay.setActive(true); // Repeated connection reports must not clear a valid reading.
        assertEquals("FPS 30", label.getText().toString());
    }

    @Test public void performanceObserverDoesNotReplaceOverlayAndReleaseIsIndependent() {
        overlay = new GameSessionFpsOverlay(layer, label, sampler, true);
        overlay.setActive(true);
        final int[] panelUpdates = {0};
        PerformanceMetricsSampler.Listener panel = () -> panelUpdates[0]++;
        sampler.addListener(panel);
        sample(60);
        assertEquals("FPS 60", label.getText().toString());
        assertEquals(1, panelUpdates[0]);
        sampler.removeListener(panel);
        sample(30);
        assertEquals("FPS 30", label.getText().toString());
        sampler.addListener(panel);
        overlay.close();
        sample(10);
        assertEquals(View.GONE, layer.getVisibility());
        assertEquals("FPS 30", label.getText().toString());
        assertEquals(2, panelUpdates[0]);
        overlay.setActive(true);
        assertEquals(View.GONE, layer.getVisibility());
    }

    @Test public void recreatedOverlayStartsWithNoStaleReading() {
        overlay = new GameSessionFpsOverlay(layer, label, sampler, true);
        overlay.setActive(true);
        sample(60);
        overlay.close();
        overlay = new GameSessionFpsOverlay(layer, label, sampler, true);
        overlay.setActive(true);
        assertEquals("FPS —", label.getText().toString());
        sample(45);
        assertEquals("FPS 45", label.getText().toString());
    }

    @Test public void actualPerformancePanelCanBindRebindAndReleaseAlongsideOverlay() {
        overlay = new GameSessionFpsOverlay(layer, label, sampler, true);
        overlay.setActive(true);
        LorieViewRuntimeApi.WinHandlerHost bridge = (LorieViewRuntimeApi.WinHandlerHost)
            java.lang.reflect.Proxy.newProxyInstance(LorieViewRuntimeApi.WinHandlerHost.class.getClassLoader(),
                new Class<?>[] {LorieViewRuntimeApi.WinHandlerHost.class}, (proxy, method, args) ->
                    "getActivity".equals(method.getName()) ? host.get() : null);
        View panelView = TaskManagerPanel.inflateContent(host.get(), root);
        TaskManagerPanel panel = new TaskManagerPanel(bridge, panelView, null,
            new TaskManagerPanel.Listener() {
                @Override public void onProcessCountChanged(int count) { }
                @Override public void onBringToFront() { }
            });
        try {
            panel.setMetricsSampler(sampler);
            panel.setMetricsSampler(sampler);
            sample(60);
            assertEquals("FPS 60", label.getText().toString());
            TextView panelFps = panelView.findViewById(com.termux.x11.R.id.TVFpsInfo);
            assertTrue(panelFps.getText().toString().contains("60"));
            overlay.close();
            sample(30);
            assertTrue(panelFps.getText().toString().contains("30"));
            overlay = new GameSessionFpsOverlay(layer, label, sampler, true);
            overlay.setActive(true);
            panel.setMetricsSampler(null);
            panel.release();
            sample(45);
            assertEquals("FPS 45", label.getText().toString());
        } finally { panel.release(); }
    }

    @Test public void realOverlayLayoutPassesTapsAtTheFpsLabelToGameContent() {
        final int[] taps = {0};
        View game = new View(host.get());
        game.setOnTouchListener((view, event) -> {
            if (event.getAction() == MotionEvent.ACTION_UP) taps[0]++;
            return true;
        });
        root.addView(game, 0, new FrameLayout.LayoutParams(-1, -1));
        overlay = new GameSessionFpsOverlay(layer, label, sampler, true);
        overlay.setActive(true);
        sample(60);
        root.measure(View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 800, 600);
        assertTrue(label.getWidth() > 0);
        float x = layer.getLeft() + label.getLeft() + label.getWidth() / 2f;
        float y = layer.getTop() + label.getTop() + label.getHeight() / 2f;
        MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0);
        MotionEvent up = MotionEvent.obtain(0, 20, MotionEvent.ACTION_UP, x, y, 0);
        try {
            assertTrue(root.dispatchTouchEvent(down));
            assertTrue(root.dispatchTouchEvent(up));
        } finally { down.recycle(); up.recycle(); }
        assertEquals(1, taps[0]);
        assertFalse(layer.isFocusable());
        assertFalse(label.isFocusable());
    }
}
