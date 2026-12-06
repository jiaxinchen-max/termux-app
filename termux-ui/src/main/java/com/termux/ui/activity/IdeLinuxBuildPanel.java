package com.termux.ui.activity;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.termux.ui.R;
import com.termux.ui.ide.IdeLinuxProject;
import com.termux.ui.ide.IdeLinuxProfile;
import java.util.*;
import java.util.function.BiConsumer;

/** CMake executable selection with the same compact action rows as Android Build. */
final class IdeLinuxBuildPanel extends ScrollView {
    IdeLinuxBuildPanel(Context context, IdeLinuxProject project, List<IdeLinuxProject.Target> targets,
                       BiConsumer<String,String> execute) {
        super(context);
        LinearLayout body = new LinearLayout(context); body.setOrientation(LinearLayout.VERTICAL); addView(body);
        TextView title = new TextView(context); title.setText(R.string.ide_linux_target); title.setTextSize(13);
        body.addView(title);
        Spinner selector = new Spinner(context); selector.setContentDescription(context.getString(R.string.ide_linux_target));
        List<String> labels = new ArrayList<>(); labels.add(context.getString(R.string.ide_linux_select_target));
        for (IdeLinuxProject.Target target : targets) labels.add(target.name);
        selector.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, labels));
        String key = "linux-target:" + project.root.getPath();
        String selected = context.getSharedPreferences("termux_ide", 0).getString(key, "");
        int index = labels.indexOf(selected); if (index < 1 && targets.size() == 1) index = 1;
        selector.setSelection(Math.max(0,index));
        selector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onNothingSelected(AdapterView<?> parent) { }
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                context.getSharedPreferences("termux_ide",0).edit().putString(key,position == 0 ? "" : labels.get(position)).apply();
            }
        });
        TextView profile = new TextView(context); profile.setText(project.profile.summary());
        profile.setTextSize(13);profile.setPadding(dp(12),dp(8),dp(12),dp(8));
        body.addView(profile);body.addView(selector);
        String[] commands = {"configure","clean","make","build","rebuild","run","stop"};
        int[] names = {R.string.ide_linux_configure,R.string.ide_clean_project,R.string.ide_make_project,
            R.string.ide_build_project,R.string.ide_rebuild_project,R.string.ide_linux_run,R.string.ide_linux_stop};
        for (int i=0;i<commands.length;i++) {
            final String command=commands[i];
            if("configure".equals(command)&&project.profile==IdeLinuxProfile.JAVA)continue;
            LinearLayout row = new LinearLayout(context); row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label = new TextView(context); label.setText(names[i]); label.setTextSize(13);
            label.setTextColor(androidx.core.content.ContextCompat.getColor(context,R.color.local_games_on_surface));
            label.setPadding(dp(12),dp(8),0,dp(8));
            row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            Button run=IdeWorkspaceToolbar.iconButton(context,names[i],"stop".equals(command)?R.drawable.ide_ic_close:R.drawable.local_games_ic_play);
            run.setOnClickListener(view -> {
                int position=selector.getSelectedItemPosition();
                if (position==0 && targets.size()>1 && !Arrays.asList("configure","clean","stop").contains(command)) {
                    Toast.makeText(context,R.string.ide_linux_select_target,Toast.LENGTH_LONG).show(); return;
                }
                execute.accept(command,position>0?targets.get(position-1).name:null);
            });
            row.addView(run,new LinearLayout.LayoutParams(dp(48),dp(48))); body.addView(row);
        }

    }
    private int dp(int size) { return Math.round(size*getResources().getDisplayMetrics().density); }
}
