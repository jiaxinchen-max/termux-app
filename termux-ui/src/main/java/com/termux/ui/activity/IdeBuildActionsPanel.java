package com.termux.ui.activity;

import android.content.Context;
import android.view.View;
import android.widget.*;
import com.termux.ui.R;
import com.termux.ui.ide.IdeGradleBuildPlan;
import java.io.IOException;
import java.util.function.Consumer;

/** Project and selected-module build operations, with their exact synchronized targets. */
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
        int padding = Math.round(8 * getResources().getDisplayMetrics().density);
        body.setPadding(padding, padding, padding, padding);
        addView(body);
        label(body, context.getString(R.string.ide_build_actions_help));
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
        body.addView(label, new LinearLayout.LayoutParams(-1, -2));
    }
    private void actions(LinearLayout body, IdeGradleBuildPlan targets, String module,
                         Consumer<IdeGradleBuildPlan.Plan> execute, int[] labels, int[] ids) {
        for (IdeGradleBuildPlan.Action action : IdeGradleBuildPlan.Action.values()) {
            Button button = new Button(getContext());
            button.setId(ids[action.ordinal()]); button.setText(labels[action.ordinal()]); button.setAllCaps(false);
            body.addView(button, new LinearLayout.LayoutParams(-1, -2));
            try {
                IdeGradleBuildPlan.Plan plan = targets.plan(action, module);
                label(body, plan.summary());
                button.setOnClickListener(view -> execute.accept(plan));
            } catch (IOException unavailable) {
                button.setEnabled(false);
                label(body, getContext().getString(R.string.ide_build_action_unavailable));
            }
        }
    }
}
