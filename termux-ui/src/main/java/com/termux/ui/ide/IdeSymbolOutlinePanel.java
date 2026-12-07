package com.termux.ui.ide;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import com.termux.ui.R;
import java.io.File;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Owns the live outline for the visible file. Superseded drafts never supply jump targets. */
public final class IdeSymbolOutlinePanel implements AutoCloseable {
    public interface Jump { void to(File file, String snapshot, int offset); }

    private final LinearLayout view;
    private final TextView filename, message;
    private final Button retry;
    private final ListView list;
    private final Rows adapter = new Rows();
    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Runnable schedule = this::scan;
    private File file;
    private String text = "", displayedText;
    private long revision;
    private Future<?> task;
    private boolean missingTool, closed;

    public IdeSymbolOutlinePanel(Context context, Runnable openToolchain, Jump jump) {
        app = context.getApplicationContext();
        view = new LinearLayout(context);
        view.setId(R.id.ide_symbol_outline_panel);
        view.setOrientation(LinearLayout.VERTICAL);
        filename = new TextView(context);
        filename.setPadding(dp(12), dp(6), dp(12), dp(6));
        filename.setTextSize(12);
        filename.setTextColor(ContextCompat.getColor(context, R.color.local_games_on_surface_secondary));
        filename.setSingleLine(true);
        filename.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        view.addView(filename);
        message = new TextView(context);
        message.setPadding(dp(12), dp(8), dp(12), dp(8));
        message.setTextColor(ContextCompat.getColor(context, R.color.local_games_on_surface));
        view.addView(message);
        retry = new Button(context);
        retry.setOnClickListener(v -> {
            if (missingTool && !IdeSymbolOutline.installed()) openToolchain.run();
            else refresh();
        });
        view.addView(retry);
        list = new ListView(context);
        list.setId(R.id.ide_symbol_outline_list);
        list.setDivider(null);
        list.setAdapter(adapter);
        view.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        list.setOnItemClickListener((parent, row, position, id) -> {
            IdeSymbolOutline.Row selected = adapter.getItem(position);
            if (selected.offset >= 0 && text.equals(displayedText)) jump.to(file, displayedText, selected.offset);
        });
        update(null, "");
    }

    public View view() { return view; }

    public void update(File next, String snapshot) {
        if (closed || Objects.equals(file, next) && text.equals(snapshot) && revision != 0) return;
        boolean switched = !Objects.equals(file, next);
        file = next;
        text = snapshot;
        if (switched) {
            displayedText = null;
            adapter.set(Collections.emptyList());
            list.setSelection(0);
        }
        enqueue(switched ? 0 : 200);
    }

    public void stop() { update(null, ""); }

    public void toolInstalled() {
        if (missingTool && IdeSymbolOutline.installed()) refresh();
    }

    public void refresh() { enqueue(0); }

    private void enqueue(long delay) {
        if (closed) return;
        cancel();
        boolean supported = IdeSymbolOutline.supported(file);
        filename.setVisibility(supported ? View.VISIBLE : View.GONE);
        filename.setText(supported ? file.getName() : "");
        missingTool = supported && !IdeSymbolOutline.installed();
        if (!supported) state(R.string.ide_outline_choose_file, 0);
        else if (missingTool) state(R.string.ide_outline_missing, R.string.ide_outline_install);
        else {
            if (adapter.getCount() == 0) state(R.string.ide_outline_loading, 0);
            main.postDelayed(schedule, delay);
        }
    }

    private void cancel() {
        revision++;
        main.removeCallbacks(schedule);
        if (task != null) { task.cancel(true); task = null; }
    }

    private void scan() {
        long request = revision;
        File source = file;
        String snapshot = text;
        task = worker.submit(() -> {
            try {
                List<IdeSymbolOutline.Row> rows = IdeSymbolOutline.scan(app, source, snapshot);
                main.post(() -> {
                    if (closed || request != revision) return;
                    displayedText = snapshot;
                    adapter.set(rows);
                    state(rows.isEmpty() ? R.string.ide_outline_empty : 0, 0);
                });
            } catch (InterruptedException cancelled) {
                Thread.currentThread().interrupt();
            } catch (Exception error) {
                main.post(() -> {
                    if (closed || request != revision) return;
                    displayedText = null;
                    adapter.set(Collections.emptyList());
                    missingTool = !IdeSymbolOutline.installed();
                    state(missingTool ? R.string.ide_outline_missing : R.string.ide_outline_error,
                        missingTool ? R.string.ide_outline_install : R.string.ide_outline_retry);
                    android.util.Log.w("IdeSymbolOutline", "Cannot list symbols", error);
                });
            }
        });
    }

    private void state(int info, int action) {
        message.setVisibility(info == 0 ? View.GONE : View.VISIBLE);
        if (info != 0) message.setText(info);
        retry.setVisibility(action == 0 ? View.GONE : View.VISIBLE);
        if (action != 0) retry.setText(action);
    }

    @Override public void close() {
        closed = true;
        cancel();
        worker.shutdownNow();
    }

    public ExecutorService closeWorker() { close(); return worker; }
    private int dp(int value) { return Math.round(value * view.getResources().getDisplayMetrics().density); }

    private final class Rows extends BaseAdapter {
        private List<IdeSymbolOutline.Row> items = Collections.emptyList();

        void set(List<IdeSymbolOutline.Row> rows) { items = rows; notifyDataSetChanged(); }
        @Override public int getCount() { return items.size(); }
        @Override public IdeSymbolOutline.Row getItem(int position) { return items.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return getItem(position).offset >= 0; }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            Context context = parent.getContext();
            TextView row = recycled instanceof TextView ? (TextView) recycled : new TextView(context);
            IdeSymbolOutline.Row item = getItem(position);
            row.setText(item.label);
            row.setTextSize(13);
            row.setTextColor(ContextCompat.getColor(context, R.color.local_games_on_surface));
            row.setTypeface(Typeface.MONOSPACE);
            row.setPaddingRelative(dp(10 + Math.min(item.depth, 7) * 12), 0, dp(8), 0);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinHeight(dp(36));
            row.setSingleLine(true);
            row.setEllipsize(TextUtils.TruncateAt.END);
            Drawable icon = ContextCompat.getDrawable(context, icon(item.kind));
            icon.setBounds(0, 0, dp(14), dp(14));
            icon.setTint(ContextCompat.getColor(context, R.color.local_games_on_surface_secondary));
            row.setCompoundDrawablesRelative(icon, null, null, null);
            row.setCompoundDrawablePadding(dp(6));
            return row;
        }

        private int icon(String kind) {
            switch (kind) {
                case "namespace": return R.drawable.local_games_ic_folder;
                case "class": case "struct": case "union": case "interface": case "enum": case "annotation": case "record":
                    return R.drawable.local_games_ic_component;
                case "method": case "function": case "prototype": return R.drawable.ide_ic_code;
                default: return R.drawable.local_games_ic_view_list;
            }
        }
    }
}
