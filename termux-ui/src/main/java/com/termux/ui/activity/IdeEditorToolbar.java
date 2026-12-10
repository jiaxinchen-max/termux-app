package com.termux.ui.activity;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

import com.termux.ui.R;
import com.termux.ui.ide.IdeProjectCapabilities;
import com.termux.ui.ide.IdeHelp;
import com.termux.ui.activity.IdeWorkspaceToolbar.Action;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Editor headers reserve space for the active tab and keep essential actions reachable on phones. */
final class IdeEditorToolbar extends LinearLayout {
    private final Map<Action, Button> actions = new LinkedHashMap<>();
    private final Button enterFullscreen, exitFullscreen;
    private final HorizontalScrollView shortcuts;
    private final int buttonWidth, maxExecutionWidth;
    private final HorizontalScrollView execution;

    IdeEditorToolbar(Context context, View tabStrip, Consumer<Action> run,
                     Runnable toggleFullscreen, View.OnClickListener overflow) {
        super(context);
        setId(R.id.ide_editor_toolbar);
        setOrientation(VERTICAL);
        setBackgroundResource(R.color.local_games_surface);
        buttonWidth = Math.round(48 * getResources().getDisplayMetrics().density);
        LinearLayout header = new LinearLayout(context);
        addView(header, new LayoutParams(-1, Math.round(24 * getResources().getDisplayMetrics().density)));
        header.addView(tabStrip, new LayoutParams(0, -1, 1));
        exitFullscreen = button(header, R.id.ide_editor_exit_fullscreen, R.string.ide_editor_exit_fullscreen,
            R.drawable.ide_ic_exit_fullscreen, toggleFullscreen);
        execution = new HorizontalScrollView(context);
        execution.setHorizontalScrollBarEnabled(false);
        LinearLayout commands = new LinearLayout(context);
        execution.addView(commands, new HorizontalScrollView.LayoutParams(-2, -1));
        // Bound the commands on small phones; the tab strip retains space and commands scroll.
        int width = Math.min(192, Math.max(96, context.getResources().getConfiguration().screenWidthDp - 176));
        maxExecutionWidth = Math.round(width * getResources().getDisplayMetrics().density);
        header.addView(execution, new LayoutParams(maxExecutionWidth, -1));
        for (Action action : new Action[]{Action.RUN, Action.DEBUG, Action.STOP, Action.SYNC}) {
            actions.put(action, button(commands, action == Action.SYNC ? R.id.ide_editor_sync : View.NO_ID,
                action.title, action.icon, () -> run.accept(action)));
        }
        IdeHelp.bind(actions.get(Action.RUN), R.string.ide_run_help);
        IdeHelp.bind(actions.get(Action.DEBUG), R.string.ide_debug_help);
        Button more = button(header, R.id.ide_editor_overflow, R.string.ide_editor_actions, R.drawable.ide_ic_more_horizontal, null);
        more.setOnClickListener(overflow);

        shortcuts = new HorizontalScrollView(context);
        shortcuts.setFillViewport(true);
        shortcuts.setHorizontalScrollBarEnabled(false);
        shortcuts.setVisibility(GONE);
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.END);
        shortcuts.addView(row, new HorizontalScrollView.LayoutParams(-2, -1));
        addView(shortcuts, new LayoutParams(-1, buttonWidth));
        for (Action action : new Action[] {Action.FIND, Action.SAVE, Action.UNDO, Action.REDO, Action.FORMAT}) {
            int id = action == Action.FIND ? R.id.ide_editor_find : View.NO_ID;
            actions.put(action, button(row, id, action.title, action.icon, () -> run.accept(action)));
        }
        enterFullscreen = button(row, R.id.ide_editor_fullscreen, R.string.ide_editor_fullscreen, R.drawable.ide_ic_fullscreen, toggleFullscreen);
    }

    void capabilities(IdeProjectCapabilities kind) {
        int count = 0;
        for (Map.Entry<Action, Button> item : actions.entrySet()) {
            boolean visible = item.getKey().supports(kind);
            item.getValue().setVisibility(visible ? VISIBLE : GONE);
            if (visible && (item.getKey() == Action.RUN || item.getKey() == Action.DEBUG
                || item.getKey() == Action.STOP || item.getKey() == Action.SYNC)) count++;
        }
        execution.getLayoutParams().width = Math.min(maxExecutionWidth, count * buttonWidth);
        execution.requestLayout();
    }

    void refresh(Predicate<Action> enabled, boolean hasEditor, boolean fullscreen, boolean expanded) {
        for (Map.Entry<Action, Button> item : actions.entrySet()) {
            boolean available = enabled.test(item.getKey());
            item.getValue().setEnabled(available);
            item.getValue().setAlpha(available ? 1f : .4f);
        }
        shortcuts.setVisibility(hasEditor && expanded ? VISIBLE : GONE);
        enterFullscreen.setVisibility(fullscreen ? GONE : VISIBLE);
        exitFullscreen.setVisibility(fullscreen ? VISIBLE : GONE);
    }

    private Button button(LinearLayout row, int id, int label, int icon, Runnable onClick) {
        Button button = IdeWorkspaceToolbar.iconButton(getContext(), label, icon);
        button.setId(id);
        if (onClick != null) button.setOnClickListener(view -> onClick.run());
        row.addView(button, new LayoutParams(buttonWidth, -1));
        return button;
    }
}
