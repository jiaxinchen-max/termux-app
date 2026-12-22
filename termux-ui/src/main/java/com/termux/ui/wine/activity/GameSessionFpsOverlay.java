package com.termux.ui.wine.activity;

import android.view.View;
import android.widget.TextView;

import com.termux.ui.R;
import com.termux.x11.session.metrics.PerformanceMetricsSampler;

/** Renderer-independent, non-interactive X11 output FPS display. Main thread only. */
final class GameSessionFpsOverlay implements AutoCloseable {
    private final View layer;
    private final TextView label;
    private final PerformanceMetricsSampler sampler;
    private final boolean enabled;
    private final PerformanceMetricsSampler.Listener listener = this::update;
    private boolean active;
    private boolean closed;

    GameSessionFpsOverlay(View layer, TextView label, PerformanceMetricsSampler sampler,
                          boolean enabled) {
        this.layer = layer;
        this.label = label;
        this.sampler = sampler;
        this.enabled = enabled;
        layer.setVisibility(View.GONE);
        if (enabled) sampler.addListener(listener);
    }

    void setActive(boolean active) {
        if (closed || this.active == active) return;
        this.active = active;
        if (active) showValue(Double.NaN);
        layer.setVisibility(enabled && active ? View.VISIBLE : View.GONE);
    }

    private void update() {
        if (!closed && enabled && active) showValue(sampler.fps().latest());
    }

    private void showValue(double value) {
        String text = Double.isNaN(value) || Double.isInfinite(value) || value < 0
            ? "—" : Long.toString(Math.round(value));
        label.setText(label.getResources().getString(R.string.local_game_session_fps_value, text));
    }

    @Override public void close() {
        closed = true;
        active = false;
        sampler.removeListener(listener);
        layer.setVisibility(View.GONE);
    }
}
