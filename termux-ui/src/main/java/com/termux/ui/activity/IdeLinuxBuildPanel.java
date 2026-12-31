package com.termux.ui.activity;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.termux.ui.R;
import com.termux.ui.ide.IdeLinuxProject;
import com.termux.ui.ide.IdeLinuxProfile;
import com.termux.ui.ide.IdeHelp;
import java.util.*;
import java.util.function.BiConsumer;

/** CMake executable selection with the same compact action rows as Android Build. */
final class IdeLinuxBuildPanel extends ScrollView {
    IdeLinuxBuildPanel(Context context, IdeLinuxProject project, List<IdeLinuxProject.Target> targets,
                       BiConsumer<String,String> execute) {
        this(context, project, targets, null, execute);
    }
    IdeLinuxBuildPanel(Context context, IdeLinuxProject project, List<IdeLinuxProject.Target> targets,
                       IdeLinuxProject.TargetException targetFailure, BiConsumer<String,String> execute) {
        super(context);
        LinearLayout body = new LinearLayout(context); body.setOrientation(LinearLayout.VERTICAL); addView(body);
        TextView title = new TextView(context); title.setText(R.string.ide_linux_target); title.setTextSize(13);
        body.addView(title);
        Spinner selector = new Spinner(context); selector.setContentDescription(context.getString(R.string.ide_linux_target));
        boolean configured;
        try { configured = project.profile == IdeLinuxProfile.JAVA || project.hasTargetModel(); }
        catch (java.io.IOException error) { configured = false; }
        final boolean noTargets = targetFailure == null && configured && targets.isEmpty();
        final int failureLabel = targetFailure != null && targetFailure.problem == IdeLinuxProject.TargetProblem.INVALID_NAME
            ? R.string.ide_linux_target_invalid : R.string.ide_linux_target_model_invalid;
        List<String> labels = new ArrayList<>(); labels.add(context.getString(targetFailure != null ? failureLabel : noTargets ? R.string.ide_linux_no_targets
            : targets.isEmpty() ? R.string.ide_linux_select_target : R.string.ide_linux_choose_target));
        for (IdeLinuxProject.Target target : targets) labels.add(target.name);
        selector.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, labels));
        String key = "linux-target:" + project.root.getPath();
        String selected = context.getSharedPreferences("termux_ide", 0).getString(key, "");
        int index = labels.indexOf(selected);
        if (selected.isEmpty() && targets.size() == 1) {
            index = 1;
            context.getSharedPreferences("termux_ide", 0).edit().putString(key, targets.get(0).name).apply();
        }
        selector.setSelection(Math.max(0,index));
        final int initial = Math.max(0,index);
        selector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            private boolean first = true;
            public void onNothingSelected(AdapterView<?> parent) { }
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (first && position == initial) { first = false; return; }
                first = false;
                context.getSharedPreferences("termux_ide",0).edit().putString(key,position == 0 ? "" : labels.get(position)).apply();
            }
        });
        IdeHelp.label(title, project.profile.summary());
        body.addView(selector);
        String[] commands = {"configure","clean","make","build","rebuild","run","debug","stop"};
        int[] names = {R.string.ide_linux_configure,R.string.ide_clean_project,R.string.ide_make_project,
            R.string.ide_build_project,R.string.ide_rebuild_project,R.string.ide_linux_run,R.string.ide_debug_wine,R.string.ide_linux_stop};
        for (int i=0;i<commands.length;i++) {
            final String command=commands[i];
            if("configure".equals(command)&&project.profile==IdeLinuxProfile.JAVA)continue;
            if("run".equals(command)&&project.profile==IdeLinuxProfile.WINDOWS)continue;
            if("debug".equals(command)&&project.profile!=IdeLinuxProfile.WINDOWS)continue;
            LinearLayout row = new LinearLayout(context); row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = new TextView(context); label.setText(names[i]); label.setTextSize(13);
            label.setTextColor(androidx.core.content.ContextCompat.getColor(context,R.color.local_games_on_surface));
            label.setPadding(dp(12),dp(8),0,dp(8));
            row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            int icon="stop".equals(command)?R.drawable.ide_ic_close:"debug".equals(command)?R.drawable.ide_ic_debug:R.drawable.local_games_ic_play;
            Button run=IdeWorkspaceToolbar.iconButton(context,names[i],icon);
            run.setOnClickListener(view -> {
                int position=selector.getSelectedItemPosition();
                if (targetFailure != null && !Arrays.asList("configure","clean","stop").contains(command)) {
                    Toast.makeText(context,failureLabel,Toast.LENGTH_LONG).show(); return;
                }
                if (position==0 && targets.size()>1 && !Arrays.asList("configure","clean","stop").contains(command)) {
                    Toast.makeText(context,R.string.ide_linux_target_required,Toast.LENGTH_LONG).show(); return;
                }
                if (noTargets && !Arrays.asList("configure","clean","stop").contains(command)) {
                    Toast.makeText(context,R.string.ide_linux_no_targets,Toast.LENGTH_LONG).show(); return;
                }
                if (position == 0 && !selected.isEmpty() && !Arrays.asList("configure","clean","stop").contains(command)) {
                    Toast.makeText(context,R.string.ide_linux_target_changed,Toast.LENGTH_LONG).show(); return;
                }
                execute.accept(command,position>0?targets.get(position-1).name:null);
            });
            row.addView(run,new LinearLayout.LayoutParams(dp(48),dp(48))); body.addView(row);
        }

    }
    private int dp(int size) { return Math.round(size*getResources().getDisplayMetrics().density); }
}
