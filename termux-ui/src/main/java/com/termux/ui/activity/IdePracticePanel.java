package com.termux.ui.activity;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.core.content.ContextCompat;
import androidx.appcompat.widget.TooltipCompat;
import com.termux.ui.R;
import com.google.android.material.button.MaterialButton;
import com.termux.ui.ide.IdePracticeHistory;
import java.io.File;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Compact project pane: persistent records with a separate, on-demand brainstorming dialog. */
@androidx.annotation.RequiresApi(26)
final class IdePracticePanel extends LinearLayout implements AutoCloseable {
    private final File project;
    private final Consumer<File> open;
    private final BooleanSupplier canDraw;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final TextView progress, message, selection;
    private final Button spin, launch;
    private final Spinner filter;
    private final Rows rows = new Rows();
    private IdePracticeDrawDialog drawDialog;
    private IdePracticeHistory history;
    private IdePracticeHistory.Problem picked;
    private boolean loading, spinning, closed;
    private long revision;

    IdePracticePanel(Context context, File project, BooleanSupplier canDraw, Consumer<File> open) {
        super(context); this.project = project; this.open = open; this.canDraw = canDraw;
        setId(R.id.ide_practice_panel); setOrientation(VERTICAL);
        setBackgroundResource(R.color.local_games_surface);
        LinearLayout header = new LinearLayout(context); header.setGravity(Gravity.CENTER_VERTICAL);
        progress = label(12); TooltipCompat.setTooltipText(progress, context.getString(R.string.ide_practice_counting)); header.addView(progress, new LayoutParams(0, -2, 1));
        Button refresh = IdeWorkspaceToolbar.iconButton(context, R.string.ide_practice_refresh, R.drawable.local_games_ic_refresh);
        refresh.setOnClickListener(v -> refresh()); header.addView(refresh, new LayoutParams(dp(36), dp(36)));
        MaterialButton random = new MaterialButton(context);
        random.setId(R.id.ide_practice_spin); random.setText(R.string.ide_practice_spin);
        random.setAllCaps(false); random.setTextSize(12); random.setSingleLine(true);
        random.setMinWidth(0); random.setMinimumWidth(0); random.setMinHeight(0); random.setMinimumHeight(0);
        random.setInsetTop(0); random.setInsetBottom(0); random.setCornerRadius(getResources().getDimensionPixelSize(R.dimen.ui_corner_radius_bubble));
        random.setPadding(dp(10), 0, dp(10), 0); random.setStateListAnimator(null);
        int accent = ContextCompat.getColor(context, R.color.local_games_primary_text);
        random.setTextColor(accent); random.setIconResource(R.drawable.ide_ic_brain); random.setIconSize(dp(17));
        random.setIconPadding(dp(5)); random.setIconTint(ColorStateList.valueOf(accent));
        random.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(context, R.color.local_games_selected_surface)));
        spin = random; spin.setOnClickListener(v -> draw());
        header.addView(spin, 1, new LayoutParams(-2, dp(34)));
        progress.setMaxLines(2);
        addView(header, new LayoutParams(-1, -2));
        message = label(11); message.setVisibility(GONE); addView(message, new LayoutParams(-1, -2));
        selection = label(12); selection.setId(R.id.ide_practice_selection); selection.setMaxLines(2); selection.setVisibility(GONE);
        addView(selection, new LayoutParams(-1, -2));
        MaterialButton reopen = new MaterialButton(context);
        reopen.setId(R.id.ide_practice_open); reopen.setText(R.string.ide_practice_open);
        reopen.setAllCaps(false); reopen.setTextSize(12); reopen.setTextColor(accent);
        reopen.setMinWidth(0); reopen.setMinimumWidth(0); reopen.setMinHeight(0); reopen.setMinimumHeight(0);
        reopen.setInsetTop(0); reopen.setInsetBottom(0); reopen.setPadding(dp(8),0,dp(8),0);
        reopen.setBackgroundTintList(ColorStateList.valueOf(Color.TRANSPARENT)); reopen.setStateListAnimator(null);
        reopen.setIconResource(R.drawable.ide_ic_navigation_forward); reopen.setIconSize(dp(16));
        reopen.setIconTint(ColorStateList.valueOf(accent)); reopen.setIconGravity(MaterialButton.ICON_GRAVITY_TEXT_END);
        launch = reopen; launch.setVisibility(GONE);
        launch.setOnClickListener(v -> { if (picked != null) open.accept(picked.document); });
        LayoutParams reopenParams = new LayoutParams(-2, dp(34)); reopenParams.gravity = Gravity.END;
        reopenParams.rightMargin = dp(6); addView(launch, reopenParams);
        filter = new Spinner(context); filter.setId(R.id.ide_practice_filter);
        TooltipCompat.setTooltipText(filter, context.getString(R.string.ide_practice_filter_help));
        TooltipCompat.setTooltipText(launch, context.getString(R.string.ide_practice_start_help));
        filter.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item,
            new String[]{context.getString(R.string.ide_practice_wrong), context.getString(R.string.ide_practice_solved), context.getString(R.string.ide_practice_all)}));
        filter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int position, long id) { renderRows(); }
            @Override public void onNothingSelected(AdapterView<?> p) { }
        });
        addView(filter, new LayoutParams(-1, dp(40)));
        ListView list = new ListView(context); list.setId(R.id.ide_practice_rows); list.setAdapter(rows);
        list.setOnItemClickListener((p,v,position,id) -> open.accept(rows.items.get(position).document));
        addView(list, new LayoutParams(-1, 0, 1));
        refresh();
    }

    void refresh() { if (!loading && !spinning && !closed) load(false); }
    private void draw() {
        if (loading || spinning || closed) return;
        if (!canDraw.getAsBoolean()) { Toast.makeText(getContext(), R.string.ide_practice_task_active, Toast.LENGTH_SHORT).show(); return; }
        load(true);
    }
    private void load(boolean draw) {
        loading = true; updateSpin(); final long ticket = ++revision;
        worker.execute(() -> {
            try {
                IdePracticeHistory snapshot = IdePracticeHistory.read(project);
                main.post(() -> {
                    if (closed || ticket != revision) return;
                    loading = false; history = snapshot;
                    progress.setText(getContext().getString(R.string.ide_practice_progress, history.solved, history.problems.size(), history.attempts));
                    List<IdePracticeHistory.Problem> pool = history.unsolved();
                    message.setVisibility(GONE);
                    TooltipCompat.setTooltipText(spin, pool.isEmpty() ? getContext().getString(R.string.ide_practice_all_solved)
                        : getContext().getString(R.string.ide_practice_pool, pool.size()));
                    renderRows(); updateSpin();
                    if (draw && !pool.isEmpty() && canDraw.getAsBoolean()) {
                        int index = new SecureRandom().nextInt(pool.size());
                        spinning = true; picked = null; launch.setVisibility(GONE); updateSpin();
                        selection.setText(""); selection.setVisibility(GONE);
                        drawDialog = new IdePracticeDrawDialog(getContext(), pool, index, winner -> {
                            if (closed) return;
                            picked = winner;
                            selection.setText(getContext().getString(R.string.ide_practice_picked, picked.id, picked.title));
                            selection.setVisibility(VISIBLE);
                            launch.setVisibility(VISIBLE);
                        }, winner -> { if (!closed) open.accept(winner.document); });
                        drawDialog.setOnDismissListener(ignored -> {
                            drawDialog = null; spinning = false; updateSpin();
                        });
                        if (isAttachedToWindow()) drawDialog.show();
                        else { drawDialog = null; spinning = false; updateSpin(); }
                    }
                });
            } catch (Exception error) {
                main.post(() -> {
                    if (closed || ticket != revision) return;
                    loading = false; history = null; updateSpin();
                    message.setText(error.getMessage()); message.setVisibility(VISIBLE);
                });
            }
        });
    }
    private void updateSpin() {
        spin.setText(R.string.ide_practice_spin);
        spin.setEnabled(!closed && !loading && !spinning && history != null && history.solved < history.problems.size());
        spin.setAlpha(spin.isEnabled() ? 1f : .45f);
    }
    private void renderRows() {
        rows.items.clear();
        if (history != null) for (IdePracticeHistory.Problem problem : history.problems) {
            int choice = filter.getSelectedItemPosition();
            if (choice == 0 ? problem.failures > 0 : choice != 1 || problem.solved()) rows.items.add(problem);
        }
        rows.items.sort((a,b) -> a.solved() != b.solved() ? (a.solved() ? 1 : -1) : Integer.compare(b.failures, a.failures));
        rows.notifyDataSetChanged();
        String filterHelp = getContext().getString(R.string.ide_practice_filter_help);
        if (rows.items.isEmpty() && history != null && filter.getSelectedItemPosition() != 2)
            filterHelp += "\n" + getContext().getString(filter.getSelectedItemPosition() == 0
                ? R.string.ide_practice_no_mistakes : R.string.ide_practice_no_solved);
        TooltipCompat.setTooltipText(filter, filterHelp);
        if (picked != null) {
            selection.setText(getContext().getString(R.string.ide_practice_picked, picked.id, picked.title));
            selection.setVisibility(VISIBLE);
        } else { selection.setText(""); selection.setVisibility(GONE); }
    }
    @Override protected void onDetachedFromWindow() {
        if (loading) { revision++; loading = false; }
        dismissDraw(); super.onDetachedFromWindow();
    }
    @Override public void close() {
        closed = true; revision++; dismissDraw(); worker.shutdownNow(); main.removeCallbacksAndMessages(null);
    }
    private void dismissDraw() {
        if (drawDialog != null) drawDialog.dismiss();
        drawDialog = null; spinning = false; updateSpin();
    }
    private TextView label(int size) {
        TextView text = new TextView(getContext()); text.setTextSize(size);
        text.setTextColor(ContextCompat.getColor(getContext(), R.color.local_games_on_surface));
        text.setPadding(dp(8), dp(3), dp(8), dp(3)); return text;
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    private final class Rows extends BaseAdapter {
        final List<IdePracticeHistory.Problem> items = new ArrayList<>();
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return items.get(position).id; }
        @Override public View getView(int position, View recycled, ViewGroup parent) {
            IdePracticeHistory.Problem problem = items.get(position);
            TextView row = recycled instanceof TextView ? (TextView) recycled : label(12);
            StringBuilder text = new StringBuilder(problem.solved()
                ? getContext().getString(R.string.ide_practice_solved_badge, problem.id, problem.title)
                : problem.id + ". " + problem.title);
            text.append('\n').append(getContext().getString(R.string.ide_practice_attempts, problem.attempts, problem.failures, problem.pendingAttempts));
            if (problem.attempts != 0) text.append('\n').append(getContext().getString(R.string.ide_practice_last_rate, problem.lastPassRate));
            if (problem.solved()) {
                StringBuilder rounds = new StringBuilder();
                for (int attempts : problem.successAttempts) { if (rounds.length() > 0) rounds.append(" / "); rounds.append(attempts); }
                text.append('\n').append(getContext().getString(R.string.ide_practice_successes, rounds));
            }
            String help = getContext().getString(R.string.ide_practice_counting)
                + (problem.imported ? "\n" + getContext().getString(R.string.ide_practice_legacy) : "");
            TooltipCompat.setTooltipText(row, help);
            row.setText(text); row.setPadding(dp(8), dp(8), dp(8), dp(8)); return row;
        }
    }

}
