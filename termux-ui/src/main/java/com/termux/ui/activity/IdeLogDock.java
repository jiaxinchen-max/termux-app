package com.termux.ui.activity;

import android.content.Context;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.termux.ui.R;

/** Shared bottom pane for the project terminal, build output and app logs. */
final class IdeLogDock extends LinearLayout {
    private static final float MIN_HEIGHT = 1f / 3f;
    private static final float MAX_DRAG_HEIGHT = 0.92f;

    private final View workspace;
    final FrameLayout content;
    final Button filter, clear;
    private final Button maximize;
    private final FrameLayout terminalTabs;
    private final FrameLayout grip;
    private final LayoutParams dragHandle;
    private float height, dragStartY, dragStartHeight;
    private boolean maximized;

    IdeLogDock(Context context, View workspace, Runnable toggleFilter, Runnable clearLog) {
        super(context);
        this.workspace = workspace;
        setId(R.id.ide_log_dock);
        setOrientation(VERTICAL);
        setBackgroundResource(R.color.local_games_surface);
        setVisibility(GONE);

        View divider = new View(context);
        divider.setBackgroundResource(R.color.local_games_outline);
        addView(divider, new LayoutParams(-1, dp(1)));
        LinearLayout header = new LinearLayout(context);
        addView(header, new LayoutParams(-1, dp(40)));
        terminalTabs = new FrameLayout(context);
        terminalTabs.setVisibility(GONE);
        header.addView(terminalTabs, new LayoutParams(0, -1, 1));
        grip = new FrameLayout(context);
        grip.setId(R.id.ide_log_resize);
        grip.setContentDescription(context.getString(R.string.ide_log_resize));
        View gripMark = new View(context);
        gripMark.setBackgroundResource(R.drawable.ide_bg_log_grip);
        grip.addView(gripMark, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        dragHandle = new LayoutParams(0, -1, 1);
        header.addView(grip, dragHandle);
        grip.setOnTouchListener(this::drag);
        filter = action(header, R.id.ide_log_filter_toggle, R.string.ide_log_filter, R.drawable.ide_ic_filter, toggleFilter);
        clear = action(header, R.id.ide_log_clear, R.string.ide_log_clear, R.drawable.local_games_ic_delete, clearLog);
        maximize = action(header, R.id.ide_log_maximize, R.string.ide_log_maximize, R.drawable.ide_ic_fullscreen, () -> {
            maximized = !maximized;
            applyHeight();
        });
        content = new FrameLayout(context);
        addView(content, new LayoutParams(-1, 0, 1));
    }

    void setTerminalTabs(View tabs) {
        terminalTabs.removeAllViews();
        if (tabs != null) terminalTabs.addView(tabs, new FrameLayout.LayoutParams(-1, -1));
    }

    void show(boolean visible, boolean runtime, boolean logActions, boolean terminal) {
        if (visible && height == 0f) height = runtime ? 0.5f : MIN_HEIGHT;
        setVisibility(visible ? VISIBLE : GONE);
        terminalTabs.setVisibility(terminal ? VISIBLE : GONE);
        int gripWidth = terminal ? dp(44) : 0;
        if (dragHandle.width != gripWidth) {
            dragHandle.width = gripWidth;
            dragHandle.weight = terminal ? 0 : 1;
            grip.setLayoutParams(dragHandle);
        }
        filter.setVisibility(logActions ? VISIBLE : GONE);
        clear.setVisibility(logActions ? VISIBLE : GONE);
        applyHeight();
    }

    float savedHeight() { return height; }
    boolean isMaximized() { return maximized; }

    void restore(float height, boolean maximized) {
        this.height = height;
        this.maximized = maximized;
    }

    boolean restoreHeight() {
        if (!maximized) return false;
        maximized = false;
        applyHeight();
        return true;
    }

    private void applyHeight() {
        boolean full = maximized && getVisibility() == VISIBLE;
        workspace.setVisibility(full ? GONE : VISIBLE);
        float fraction = height > 0 ? height : MIN_HEIGHT;
        float weight = full ? 1f : fraction / (1f - fraction);
        LayoutParams params = (LayoutParams) getLayoutParams();
        if (params.weight != weight) {
            params.weight = weight;
            setLayoutParams(params);
        }
        if (maximize.isSelected() != full) {
            maximize.setSelected(full);
            int icon = full ? R.drawable.ide_ic_exit_fullscreen : R.drawable.ide_ic_fullscreen;
            maximize.setCompoundDrawablesRelative(IdeWorkspaceToolbar.icon(getContext(), icon, 24), null, null, null);
            IdeWorkspaceToolbar.describeButton(maximize, full ? R.string.ide_log_restore : R.string.ide_log_maximize);
        }
    }

    private boolean drag(View grip, MotionEvent event) {
        View parent = (View) getParent();
        if (parent == null || parent.getHeight() == 0) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragStartY = event.getRawY();
                dragStartHeight = getHeight() / (float) parent.getHeight();
                return true;
            case MotionEvent.ACTION_MOVE:
                float delta = dragStartY - event.getRawY();
                if (Math.abs(delta) > ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                    maximized = false;
                    height = Math.max(MIN_HEIGHT, Math.min(MAX_DRAG_HEIGHT, dragStartHeight + delta / parent.getHeight()));
                    applyHeight();
                }
                return true;
            default:
                return true;
        }
    }

    private Button action(LinearLayout row, int id, int label, int drawable, Runnable click) {
        Button button = IdeWorkspaceToolbar.iconButton(getContext(), label, drawable);
        button.setId(id);
        button.setPadding(dp(8), 0, dp(8), 0);
        button.setOnClickListener(view -> click.run());
        row.addView(button, new LayoutParams(dp(40), -1));
        return button;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
