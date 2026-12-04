package com.termux.ui.activity;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.termux.ui.R;
import com.termux.ui.ide.IdeGradleBuildPlan;
import java.io.IOException;
import java.util.function.Consumer;

/** Project and selected-module operations in the workspace's compact build-row format. */
final class IdeBuildActionsPanel extends ScrollView {
    private static final int[] PROJECT_LABELS = { R.string.ide_clean_project, R.string.ide_make_project,
        R.string.ide_build_project, R.string.ide_rebuild_project };
    private static final int[] MODULE_LABELS = { R.string.ide_clean_module, R.string.ide_make_module,
        R.string.ide_build_module, R.string.ide_rebuild_module };
    private static final int[] PROJECT_IDS = { R.id.ide_clean_project, R.id.ide_make_project,
        R.id.ide_build_project, R.id.ide_rebuild_project };
    private static final int[] MODULE_IDS = { R.id.ide_clean_module, R.id.ide_make_module,
        R.id.ide_build_module, R.id.ide_rebuild_module };

    IdeBuildActionsPanel(Context context, IdeGradleBuildPlan targets, Consumer<IdeGradleBuildPlan.Plan> execute) {
        super(context);
        LinearLayout body = column();
        addView(body);
        label(body, context.getString(R.string.ide_build_scope_project));
        actions(body, targets, null, execute, PROJECT_LABELS, PROJECT_IDS);
        label(body, context.getString(R.string.ide_build_scope_module));
        Spinner selector = new Spinner(context);
        selector.setId(R.id.ide_build_module_selector);
        selector.setContentDescription(context.getString(R.string.ide_build_scope_module));
        selector.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, targets.modules));
        body.addView(selector, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout moduleActions = column();
        body.addView(moduleActions);
        if (targets.modules.isEmpty()) {
            selector.setEnabled(false);
            label(moduleActions, context.getString(R.string.ide_gradle_no_targets));
        } else {
            actions(moduleActions, targets, targets.modules.get(0), execute, MODULE_LABELS, MODULE_IDS);
            selector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                public void onNothingSelected(AdapterView<?> parent) { }
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    moduleActions.removeAllViews();
                    actions(moduleActions, targets, targets.modules.get(position), execute, MODULE_LABELS, MODULE_IDS);
                }
            });
        }
    }
    private LinearLayout column() {
        LinearLayout result = new LinearLayout(getContext()); result.setOrientation(LinearLayout.VERTICAL); return result;
    }
    private void label(LinearLayout body, String text) {
        TextView label = new TextView(getContext()); label.setText(text);
        label.setTextSize(13);
        label.setPadding(dp(12), dp(8), dp(12), dp(8));
        label.setTextColor(androidx.core.content.ContextCompat.getColor(getContext(), R.color.local_games_on_surface));
        body.addView(label, new LinearLayout.LayoutParams(-1, -2));
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void actions(LinearLayout body, IdeGradleBuildPlan targets, String module,
                         Consumer<IdeGradleBuildPlan.Plan> execute, int[] labels, int[] ids) {
        for (IdeGradleBuildPlan.Action action : IdeGradleBuildPlan.Action.values()) {
            LinearLayout row = new LinearLayout(getContext());
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = new TextView(getContext());
            title.setText(labels[action.ordinal()]); title.setTextSize(13);
            title.setTextColor(androidx.core.content.ContextCompat.getColor(getContext(), R.color.local_games_on_surface));
            title.setPadding(dp(12), dp(8), 0, dp(8));
            title.setMaxLines(2); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            Button button = IdeWorkspaceToolbar.iconButton(getContext(), labels[action.ordinal()], R.drawable.local_games_ic_play);
            button.setId(ids[action.ordinal()]);
            if (module != null) button.setContentDescription(getContext().getString(labels[action.ordinal()]) + " · " + module);
            row.addView(button, new LinearLayout.LayoutParams(dp(48), dp(48)));
            body.addView(row, new LinearLayout.LayoutParams(-1, -2));
            try {
                IdeGradleBuildPlan.Plan plan = targets.plan(action, module);
                button.setOnClickListener(view -> execute.accept(plan));
            } catch (IOException unavailable) {
                button.setEnabled(false);
                row.setAlpha(0.4f);
                androidx.appcompat.widget.TooltipCompat.setTooltipText(title,
                    getContext().getString(R.string.ide_build_action_unavailable));
            }
        }
    }
}
