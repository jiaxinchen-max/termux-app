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
    final View dividerView;
    private boolean program, side;
    private float programHeight = 0.4f, programWidth = 0.5f;
    private float dragStartX;
    private Button picker;

    final FrameLayout content;
    final Button filter, clear;
    private final Button maximize;
    private final FrameLayout terminalTabs;
    private final FrameLayout grip;
    private final LayoutParams dragHandle;
    private float height, dragStartY, dragStartHeight;
    private boolean maximized, programMaximized;

    IdeLogDock(Context context, View workspace, Runnable toggleFilter, Runnable clearLog) {
        super(context);
        this.workspace = workspace;
        programHeight = context.getSharedPreferences("termux_ide",0).getFloat("program_pane_height",0.4f);
        programWidth = context.getSharedPreferences("termux_ide",0).getFloat("program_pane_width",0.5f);
        dividerView = new View(context);
        dividerView.setBackgroundResource(R.color.local_games_outline);
        dividerView.setContentDescription(context.getString(R.string.ide_log_resize));
        dividerView.setOnTouchListener(this::drag);
        dividerView.setVisibility(GONE);
        setId(R.id.ide_log_dock);
        setOrientation(VERTICAL);
        setBackgroundResource(R.color.local_games_surface);
        setVisibility(GONE);

        View divider = new View(context);
        divider.setBackgroundResource(R.color.local_games_outline);
        addView(divider, new LayoutParams(-1, dp(1)));
        LinearLayout header = new LinearLayout(context);
        addView(header, new LayoutParams(-1, dp(40)));
        picker = action(header, View.NO_ID, R.string.ide_linux_program, R.drawable.ide_ic_bottom_panel, () -> { });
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
            if (program) programMaximized = !programMaximized; else maximized = !maximized;
            applyHeight();
        });
        content = new FrameLayout(context);
        addView(content, new LayoutParams(-1, 0, 1));
    }

    void setTerminalTabs(View tabs) {
        terminalTabs.removeAllViews();
        if (tabs != null) terminalTabs.addView(tabs, new FrameLayout.LayoutParams(-1, -1));
    }

    void picker(int label, Runnable choose) {
        IdeWorkspaceToolbar.describeButton(picker,label);picker.setOnClickListener(v->choose.run());
    }
    void adapt(int availableWidth) {
        boolean next = program && availableWidth >= dp(720);
        LinearLayout parent = (LinearLayout)getParent();
        if (parent == null) return;
        if (side != next || parent.getOrientation() != (next ? HORIZONTAL : VERTICAL)) {
            side = next; parent.setOrientation(side ? HORIZONTAL : VERTICAL);
            workspace.setLayoutParams(new LayoutParams(side ? 0 : -1, side ? -1 : 0, 1));
            setLayoutParams(new LayoutParams(side ? 0 : -1, side ? -1 : 0, 0.5f));
        }
        int dividerWidth=side?dp(6):-1,dividerHeight=side?-1:dp(6);
        android.view.ViewGroup.LayoutParams dividerParams=dividerView.getLayoutParams();
        if(dividerParams==null||dividerParams.width!=dividerWidth||dividerParams.height!=dividerHeight)
            dividerView.setLayoutParams(new LayoutParams(dividerWidth,dividerHeight));
        applyHeight();
    }
    void show(boolean visible, boolean runtime, boolean logActions, boolean terminal) {
        show(visible, runtime, logActions, terminal, false);
    }

    void show(boolean visible, boolean runtime, boolean logActions, boolean terminal, boolean program) {
        this.program = program;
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
        View parent = (View)getParent();
        adapt(parent == null ? 0 : Math.max(0,parent.getWidth() - projectWidth()));
        applyHeight();
    }
    private int projectWidth() {
        View project = workspace.findViewById(R.id.ide_workspace_tool_host);
        View panel = project == null ? null : (View)project.getParent();
        return panel != null && panel.getVisibility() == VISIBLE ? panel.getWidth() : 0;
    }

    float savedHeight() { return height; }
    boolean isMaximized() { return program ? programMaximized : maximized; }
    boolean savedLogMaximized() { return maximized; }
    boolean savedProgramMaximized() { return programMaximized; }
    void programMaximized(boolean value) { programMaximized = value; if (getLayoutParams() != null) applyHeight(); }

    void restore(float height, boolean maximized) {
        this.height = height;
        this.maximized = maximized;
    }

    boolean restoreHeight() {
        if (!isMaximized()) return false;
        if (program) programMaximized = false; else maximized = false;
        applyHeight();
        return true;
    }

    private void applyHeight() {
        boolean full = isMaximized() && getVisibility() == VISIBLE;
        workspace.setVisibility(full ? GONE : VISIBLE);
        dividerView.setVisibility(getVisibility() == VISIBLE && !full ? VISIBLE : GONE);
        float fraction = program ? (side ? programWidth : programHeight) : height > 0 ? height : MIN_HEIGHT;
        fraction = Math.max(0.25f, Math.min(program ? 0.75f : MAX_DRAG_HEIGHT, fraction));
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
        if (parent == null || parent.getHeight() == 0 || side && parent.getWidth() == 0) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragStartY = event.getRawY(); dragStartX = event.getRawX();
                dragStartHeight = side ? getWidth() / (float)parent.getWidth() : getHeight() / (float) parent.getHeight();
                parent.getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                float delta = side ? dragStartX - event.getRawX() : dragStartY - event.getRawY();
                if (Math.abs(delta) > ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                    if (program) programMaximized = false; else maximized = false;
                    float dimension = side ? parent.getWidth() : parent.getHeight();
                    float min = program ? Math.min(0.5f, Math.max(0.25f, dp(120) / dimension)) : MIN_HEIGHT;
                    float fraction = Math.max(min, Math.min(program ? 1f - min : MAX_DRAG_HEIGHT, dragStartHeight + delta / dimension));
                    if (!program) height = fraction; else if (side) programWidth = fraction; else programHeight = fraction;
                    applyHeight();
                }
                return true;
            default:
                parent.getParent().requestDisallowInterceptTouchEvent(false);
                if (program) getContext().getSharedPreferences("termux_ide",0).edit()
                    .putFloat("program_pane_width",programWidth).putFloat("program_pane_height",programHeight).apply();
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
