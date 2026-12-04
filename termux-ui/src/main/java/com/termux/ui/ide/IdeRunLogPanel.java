package com.termux.ui.ide;

import android.content.Context;
import android.graphics.Typeface;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import com.termux.ui.R;

/** Bounded session viewer; the application-scoped receiver survives view recreation. */
public final class IdeRunLogPanel {
    public static final class State { public String filter=""; public int priority; }
    private final State state;
    private final Button export;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final TextView status,text;private final EditText query;private final Spinner priority;
    private final LinearLayout body, filters;
    private boolean visible;
    private final Runnable poll=new Runnable(){public void run(){refresh();handler.postDelayed(this,750);}};
    public IdeRunLogPanel(Context context,State state,Runnable launch,
                          java.util.function.Consumer<IdeRunLogs.Snapshot> save,Runnable hide){
        this.state=state;
        body=new LinearLayout(context);body.setOrientation(LinearLayout.VERTICAL);
        body.setBackgroundResource(R.color.local_games_surface);
        CheckBox inject=new CheckBox(context);inject.setId(R.id.ide_run_logs_inject);inject.setText(R.string.ide_run_logs_inject);inject.setChecked(IdeLogInjection.enabled(context));
        inject.setOnCheckedChangeListener((v,on)->context.getSharedPreferences(IdeLogInjection.PREFERENCES,0).edit().putBoolean(IdeLogInjection.ENABLED,on).apply());
        LinearLayout controls=new LinearLayout(context);
        button(controls, R.string.ide_hide_log, hide);
        button(controls, R.string.ide_run_logs_launch, launch);
        button(controls, R.string.ide_run_logs_stop, () -> { IdeRunLogs.stop(); refresh(); });
        export=button(controls, R.string.ide_run_logs_export, () -> {
            capture();save.accept(IdeRunLogs.snapshot(state.filter,state.priority==0?0:state.priority-1));
        });
        controls.addView(inject);
        HorizontalScrollView horizontal=new HorizontalScrollView(context);horizontal.addView(controls);body.addView(horizontal);
        filters=new LinearLayout(context);priority=new Spinner(context);priority.setId(R.id.ide_run_logs_priority);priority.setAdapter(new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,new String[]{"ALL","V","D","I","W","E","F"}));filters.addView(priority);
        query=new EditText(context);query.setId(R.id.ide_run_logs_filter);query.setSingleLine(true);query.setHint(R.string.ide_run_logs_filter);query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});filters.addView(query,new LinearLayout.LayoutParams(0,-2,1));body.addView(filters);priority.setSelection(Math.max(0,Math.min(6,state.priority)));query.setText(state.filter);
        status=new TextView(context);status.setId(R.id.ide_run_logs_status);status.setMaxLines(2);
        status.setEllipsize(TextUtils.TruncateAt.END);body.addView(status);
        text=new TextView(context);text.setId(R.id.ide_run_logs_text);text.setTextIsSelectable(true);text.setTypeface(Typeface.MONOSPACE);text.setTextSize(12);
        FrameLayout output = new FrameLayout(context);
        ScrollView scroll=new ScrollView(context);scroll.addView(text);output.addView(scroll, new FrameLayout.LayoutParams(-1,-1));
        ScrollView help = new ScrollView(context);
        TextView scope = new TextView(context);scope.setText(R.string.ide_run_logs_scope);help.addView(scope);
        help.setVisibility(View.GONE);output.addView(help, new FrameLayout.LayoutParams(-1,-1));
        button(controls, R.string.local_games_help, () -> {
            boolean showHelp = help.getVisibility() != View.VISIBLE;
            help.setVisibility(showHelp ? View.VISIBLE : View.GONE);
            scroll.setVisibility(showHelp ? View.GONE : View.VISIBLE);
        });
        body.addView(output,new LinearLayout.LayoutParams(-1,0,1));
        body.setId(R.id.ide_runtime_log_panel);
    }
    private static Button button(LinearLayout row, int label, Runnable action) {
        Button button = new Button(row.getContext());
        button.setText(label);
        button.setTextSize(11);
        button.setAllCaps(false);
        button.setOnClickListener(v -> action.run());
        row.addView(button);
        return button;
    }
    public View view() { return body; }
    public void showFilters(boolean show) { filters.setVisibility(show ? View.VISIBLE : View.GONE); }
    public View filterInput() { return query; }
    public void clear() { IdeRunLogs.clear(); refresh(); }
    public void setVisible(boolean visible) {
        if (this.visible == visible) return;
        this.visible = visible;
        handler.removeCallbacks(poll);
        if (visible) handler.post(poll);
        else capture();
    }
    private void capture(){state.filter=query.getText().toString();state.priority=priority.getSelectedItemPosition();}
    private void refresh(){int selected=priority.getSelectedItemPosition();IdeRunLogs.Snapshot current=IdeRunLogs.snapshot(query.getText().toString(),selected==0?0:selected-1);export.setEnabled(!current.sessionId.isEmpty());status.setText(status.getContext().getString(current.active?R.string.ide_run_logs_active:R.string.ide_run_logs_stopped,current.applicationId,current.connections,current.dropped));if(!text.getText().toString().equals(current.text))text.setText(current.text);}
    public void close(){ setVisible(false); }
}
