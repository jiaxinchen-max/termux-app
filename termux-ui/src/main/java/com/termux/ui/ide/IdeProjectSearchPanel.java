package com.termux.ui.ide;

import android.content.Context;
import android.os.*;
import android.text.*;
import android.view.View;
import android.widget.*;
import com.termux.ui.R;
import com.termux.ui.activity.FrostedDialogBuilder;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.PatternSyntaxException;

/** Search work is cancellable, off the UI thread, and owned by the workspace tab. */
public final class IdeProjectSearchPanel implements AutoCloseable {
    public interface Open { void accept(IdeProjectSearch.Match match); }
    public interface Apply { void accept(IdeProjectReplacement.Plan plan); }
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinearLayout layout;
    private final Runnable search;
    private androidx.appcompat.app.AlertDialog previewDialog;
    private Future<?> request;
    private boolean closed;
    private long generation;
    public IdeProjectSearchPanel(Context context, File project, java.util.function.Supplier<Map<File, IdeProjectReplacement.Draft>> drafts, Open open, Apply apply) {
        layout = new LinearLayout(context); layout.setOrientation(LinearLayout.VERTICAL);
        layout.setId(R.id.ide_project_search_panel);
        EditText query = new EditText(context); query.setId(R.id.ide_project_search_query);
        query.setSingleLine(); query.setHint(R.string.ide_search_query);
        query.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        query.setFilters(new InputFilter[] {new InputFilter.LengthFilter(1024)}); layout.addView(query);
        EditText replacement = new EditText(context); replacement.setId(R.id.ide_project_replace_text);
        replacement.setSingleLine(); replacement.setHint(R.string.ide_search_replacement);
        replacement.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        replacement.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        replacement.setFilters(new InputFilter[] {new InputFilter.LengthFilter(IdeEditorBuffer.MAX_LENGTH)}); layout.addView(replacement);
        LinearLayout options = new LinearLayout(context);
        CheckBox matchCase = new CheckBox(context); matchCase.setId(R.id.ide_project_search_case);
        matchCase.setText(R.string.ide_search_case); options.addView(matchCase);
        CheckBox regex = new CheckBox(context); regex.setId(R.id.ide_project_search_regex);
        regex.setText(R.string.ide_search_regex); options.addView(regex);
        CheckBox groups = new CheckBox(context); groups.setId(R.id.ide_project_replace_groups);
        groups.setText(R.string.ide_search_groups); groups.setEnabled(false); options.addView(groups);
        HorizontalScrollView optionScroll = new HorizontalScrollView(context); optionScroll.addView(options); layout.addView(optionScroll);
        TextView regexHint = new TextView(context); regexHint.setText(R.string.ide_project_search_regex_hint);
        regexHint.setVisibility(View.GONE); layout.addView(regexHint);
        TextView status = new TextView(context); status.setId(R.id.ide_project_search_status); layout.addView(status);
        Button preview = new Button(context); preview.setId(R.id.ide_project_replace_preview);
        preview.setText(R.string.ide_project_replace_preview); preview.setAllCaps(false); preview.setEnabled(false); layout.addView(preview);
        ListView list = new ListView(context); list.setId(R.id.ide_project_search_results);
        ArrayAdapter<IdeProjectSearch.Match> adapter = new ArrayAdapter<>(context, android.R.layout.simple_list_item_1);
        list.setAdapter(adapter); layout.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        search = () -> {
            long token = ++generation;
            if (request != null) request.cancel(true);
            handler.removeCallbacksAndMessages(null); adapter.clear(); preview.setEnabled(false);
            String value = query.getText().toString(); boolean sensitive = matchCase.isChecked(), regular = regex.isChecked();
            if (value.isEmpty()) { status.setText(""); return; }
            status.setText(R.string.ide_search_working);
            Map<File, String> texts = new HashMap<>();
            drafts.get().forEach((file, draft) -> texts.put(file, draft.text));
            handler.postDelayed(() -> request = worker.submit(() -> {
                try {
                    IdeProjectSearch.Result result = IdeProjectSearch.search(project, value, sensitive, regular, texts);
                    handler.post(() -> {
                        if (closed || token != generation) return;
                        adapter.addAll(result.matches);
                        preview.setEnabled(!result.limited && !result.matches.isEmpty());
                        status.setText(context.getString(R.string.ide_project_search_summary, result.matches.size(), result.files, result.skipped)
                            + (result.limited ? "\n" + context.getString(R.string.ide_project_search_limited) : ""));
                    });
                } catch (Exception error) {
                    if (!Thread.currentThread().isInterrupted()) handler.post(() -> {
                        if (!closed && token == generation) status.setText(error instanceof PatternSyntaxException
                            ? context.getString(R.string.ide_search_invalid_regex, ((PatternSyntaxException) error).getDescription())
                            : error.getMessage());
                    });
                }
            }), 250);
        };
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { search.run(); }
            public void afterTextChanged(Editable e) { }
        });
        matchCase.setOnCheckedChangeListener((button, checked) -> search.run());
        regex.setOnCheckedChangeListener((button, checked) -> {
            groups.setEnabled(checked);
            replacement.setHint(checked && groups.isChecked() ? R.string.ide_search_group_replacement : R.string.ide_search_replacement);
            regexHint.setVisibility(checked ? View.VISIBLE : View.GONE); search.run();
        });
        groups.setOnCheckedChangeListener((button, checked) -> {
            replacement.setHint(regex.isChecked() && checked ? R.string.ide_search_group_replacement : R.string.ide_search_replacement); search.run();
        });
        replacement.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { search.run(); }
            public void afterTextChanged(Editable e) { }
        });
        preview.setOnClickListener(view -> {
            long token = ++generation;
            if (request != null) request.cancel(true);
            handler.removeCallbacksAndMessages(null); preview.setEnabled(false); status.setText(R.string.ide_search_replacing);
            String value = query.getText().toString(), template = replacement.getText().toString();
            boolean sensitive = matchCase.isChecked(), regular = regex.isChecked(), expand = groups.isChecked();
            Map<File, IdeProjectReplacement.Draft> snapshot = drafts.get();
            request = worker.submit(() -> {
                try {
                    IdeProjectReplacement.Plan plan = IdeProjectReplacement.prepare(project, value, sensitive, regular, expand, template, snapshot);
                    handler.post(() -> {
                        if (closed || generation != token) return;
                        preview.setEnabled(true);
                        status.setText(context.getString(R.string.ide_project_replace_ready, plan.matches, plan.entries.size()));
                        ListView files = new ListView(context); files.setId(R.id.ide_project_replace_files);
                        files.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_list_item_1, plan.entries));
                        LinearLayout previewContent = new LinearLayout(context);
                        previewContent.addView(files, new LinearLayout.LayoutParams(-1, Math.round(220 * context.getResources().getDisplayMetrics().density)));
                        previewDialog = new FrostedDialogBuilder(context, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                            .setTitle(R.string.ide_project_replace_preview)
                            .setMessage(context.getString(R.string.ide_project_replace_confirm, plan.matches, plan.entries.size(), plan.skipped))
                            .setView(previewContent).setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.ide_project_replace_apply, (d, which) -> {
                                if (closed || token != generation) return;
                                apply.accept(plan);
                            }).create();
                        previewDialog.show(); previewDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setEnabled(!plan.entries.isEmpty());
                    });
                } catch (Exception error) {
                    if (!Thread.currentThread().isInterrupted()) handler.post(() -> {
                        if (closed || generation != token) return;
                        status.setText(replacementError(context, error)); preview.setEnabled(true);
                    });
                }
            });
        });
        list.setOnItemClickListener((parent, view, position, id) -> {
            IdeProjectSearch.Match match = adapter.getItem(position); open.accept(match);
        });
    }
    public View view() { return layout; }
    public void refresh() { if (!closed) search.run(); }
    @Override public void close() {
        if (closed) return;
        closed = true; generation++;
        if (request != null) request.cancel(true);
        handler.removeCallbacksAndMessages(null); worker.shutdownNow();
        if (previewDialog != null) previewDialog.dismiss();
    }
    public ExecutorService closeWorker() { close(); return worker; }
    public static String replacementError(Context context, Exception error) {
        if (error instanceof IdeProjectReplacement.ChangedException || error instanceof IdeRegexReplacement.MatchChangedException)
            return context.getString(R.string.ide_project_replace_changed);
        if (error instanceof IdeProjectReplacement.LimitException)
            return context.getString(((IdeProjectReplacement.LimitException) error).drafts ? R.string.ide_project_replace_capacity : R.string.ide_project_replace_limited);
        if (error instanceof IdeRegexReplacement.SizeLimitException) return context.getString(R.string.ide_search_too_large);
        if (error instanceof PatternSyntaxException) return context.getString(R.string.ide_search_invalid_regex, ((PatternSyntaxException) error).getDescription());
        if (error instanceof IllegalArgumentException) return context.getString(R.string.ide_search_invalid_replacement);
        return error.getMessage() == null ? context.getString(R.string.ide_io_error) : error.getMessage();
    }
}
