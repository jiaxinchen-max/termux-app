package com.termux.ui.ide;

import android.content.Context;
import android.text.*;
import android.view.View;
import android.widget.*;
import com.termux.ui.R;
import io.github.rosemoe.sora.event.*;
import io.github.rosemoe.sora.util.IntPair;
import io.github.rosemoe.sora.widget.EditorSearcher;
import io.github.rosemoe.sora.widget.IdeSearchMatches;
import java.util.regex.PatternSyntaxException;

/** Inline host UI around Sora's original asynchronous matcher. Replacements edit only the draft. */
public final class IdeEditorSearch implements AutoCloseable {
    private final IdeCodeEditor editor;
    private final LinearLayout panel;
    private final View overlay;
    private final IdeSearchState state;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final TextView count;
    private final EditText query, replacement;
    private final Button replace, replaceAll;
    private final ImageButton previous, next;
    private final ImageButton showReplacement;
    private final CheckBox groups;
    private final TextView groupHint;
    private final boolean supportsGroups = android.os.Build.VERSION.SDK_INT >= 26;
    private final SubscriptionReceipt<?> published, changed, selection;
    private boolean closed;
    private String matchedText;
    private String queryError;
    private String replacementError;
    private long[] matches;
    private IdeRegexReplacement pendingReplacement;
    private final Runnable refreshQuery = this::search;
    private final Runnable refreshReplacement = this::finishReplacement;

    public IdeEditorSearch(IdeCodeEditor editor, LinearLayout panel, View overlay, IdeSearchState state) {
        this.editor = editor; this.panel = panel; this.overlay = overlay; this.state = state;
        Context context = editor.getContext();
        panel.removeAllViews(); panel.setOrientation(LinearLayout.VERTICAL);
        query = field(context, R.id.ide_search_query, R.string.ide_search_query, state.query);
        replacement = field(context, R.id.ide_search_replacement, R.string.ide_search_replacement, state.replacement);
        LinearLayout queryRow = new LinearLayout(context);
        queryRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        queryRow.addView(query, new LinearLayout.LayoutParams(0, -2, 1));
        showReplacement = icon(queryRow, R.id.ide_search_toggle_replacement, R.string.ide_search_show_replacement,
            R.drawable.local_games_ic_edit, () -> setReplacementVisible(!state.replaceVisible));
        icon(queryRow, R.id.ide_search_close, R.string.ide_search_close, R.drawable.ide_ic_close, this::hide);
        panel.addView(queryRow);
        panel.addView(replacement);
        LinearLayout options = new LinearLayout(context);
        CheckBox matchCase = new CheckBox(context); matchCase.setId(R.id.ide_search_case);
        matchCase.setText(R.string.ide_search_case); matchCase.setChecked(state.matchCase); options.addView(matchCase);
        CheckBox word = new CheckBox(context); word.setId(R.id.ide_search_word);
        word.setText(R.string.ide_search_word); word.setChecked(state.wholeWord); options.addView(word);
        CheckBox regex = new CheckBox(context); regex.setId(R.id.ide_search_regex);
        regex.setText(R.string.ide_search_regex); regex.setChecked(state.regex); options.addView(regex);
        groups = new CheckBox(context); groups.setId(R.id.ide_search_groups);
        groups.setText(supportsGroups ? R.string.ide_search_groups : R.string.ide_search_groups_requires_26);
        groups.setChecked(state.expandGroups); groups.setEnabled(supportsGroups && state.regex);
        word.setEnabled(!state.regex);
        count = new TextView(context); count.setId(R.id.ide_search_count);
        HorizontalScrollView optionScroll = new HorizontalScrollView(context); optionScroll.addView(options);
        panel.addView(optionScroll);
        panel.addView(groups);
        TextView regexHint = new TextView(context); regexHint.setText(R.string.ide_search_regex_hint);
        regexHint.setVisibility(state.regex ? View.VISIBLE : View.GONE); panel.addView(regexHint); panel.addView(count);
        groupHint = new TextView(context); groupHint.setText(R.string.ide_search_groups_hint); panel.addView(groupHint);
        replacement.setHint(state.regex && state.expandGroups && supportsGroups ? R.string.ide_search_group_replacement : R.string.ide_search_replacement);
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        LinearLayout actions = new LinearLayout(context); scroll.addView(actions); panel.addView(scroll);
        previous = icon(actions, R.id.ide_search_previous, R.string.ide_search_previous, R.drawable.ide_ic_navigation_forward,
            () -> navigate(false));
        previous.setRotation(-90);
        next = icon(actions, R.id.ide_search_next, R.string.ide_search_next, R.drawable.ide_ic_navigation_forward,
            () -> navigate(true));
        next.setRotation(90);
        replace = button(actions, R.id.ide_search_replace, R.string.ide_search_replace, () -> replace(false));
        replaceAll = button(actions, R.id.ide_search_replace_all, R.string.ide_search_replace_all, () -> replace(true));
        query.addTextChangedListener(watcher(() -> { state.query = query.getText().toString(); requestSearch(); }));
        replacement.addTextChangedListener(watcher(() -> {
            cancelReplacement(); replacementError = null; state.replacement = replacement.getText().toString(); renderStatus();
        }));
        matchCase.setOnCheckedChangeListener((b, checked) -> { state.matchCase = checked; requestSearch(); });
        word.setOnCheckedChangeListener((b, checked) -> { state.wholeWord = checked; requestSearch(); });
        regex.setOnCheckedChangeListener((b, checked) -> {
            state.regex = checked; word.setEnabled(!checked);
            groups.setEnabled(checked && supportsGroups);
            updateReplacementVisibility();
            replacement.setHint(checked && state.expandGroups && supportsGroups ? R.string.ide_search_group_replacement : R.string.ide_search_replacement);
            regexHint.setVisibility(checked ? View.VISIBLE : View.GONE); requestSearch();
        });
        groups.setOnCheckedChangeListener((b, checked) -> {
            cancelReplacement(); replacementError = null; state.expandGroups = checked;
            updateReplacementVisibility();
            replacement.setHint(state.regex && checked && supportsGroups ? R.string.ide_search_group_replacement : R.string.ide_search_replacement);
            renderStatus();
        });
        published = editor.subscribeEvent(PublishSearchResultEvent.class, (e, unsubscribe) -> {
            // Sora clears currentThread after dispatching this event. Copy only after that callback.
            handler.post(this::receiveMatches);
        });
        changed = editor.subscribeEvent(ContentChangeEvent.class, (e, unsubscribe) -> { cancelReplacement(); invalidateMatches(); });
        selection = editor.subscribeEvent(SelectionChangeEvent.class, (e, unsubscribe) -> {
            if (pendingReplacement != null && (editor.getSelectionStart() != pendingReplacement.selectionStart
                || editor.getCursor().getRight() != pendingReplacement.selectionEnd)) cancelReplacement();
            renderStatus();
        });
        updateReplacementVisibility();
        overlay.setVisibility(state.visible ? View.VISIBLE : View.GONE);
        invalidateMatches();
        if (state.visible) editor.whenLayoutReady(this::search);
    }
    public void show(boolean replace) {
        if (closed) return;
        setReplacementVisible(replace);
        state.visible = true;
        overlay.setVisibility(View.VISIBLE);
        query.requestFocus();
        editor.whenLayoutReady(this::search);
    }

    public boolean hide() {
        if (closed || !state.visible) return false;
        state.visible = false;
        handler.removeCallbacks(refreshQuery);
        cancelReplacement();
        editor.getSearcher().stopSearch();
        invalidateMatches();
        overlay.setVisibility(View.GONE);
        editor.requestFocus();
        return true;
    }

    private void setReplacementVisible(boolean visible) {
        if (!visible) cancelReplacement();
        state.replaceVisible = visible;
        updateReplacementVisibility();
        renderStatus();
    }

    private void updateReplacementVisibility() {
        int visibility = state.replaceVisible ? View.VISIBLE : View.GONE;
        replacement.setVisibility(visibility);
        groups.setVisibility(visibility);
        replace.setVisibility(visibility);
        replaceAll.setVisibility(visibility);
        groupHint.setVisibility(state.replaceVisible && state.regex && state.expandGroups && supportsGroups
            ? View.VISIBLE : View.GONE);
        if (state.replaceVisible != showReplacement.isSelected() || showReplacement.getContentDescription() == null) {
            showReplacement.setSelected(state.replaceVisible);
            String label = editor.getContext().getString(state.replaceVisible
                ? R.string.ide_search_hide_replacement : R.string.ide_search_show_replacement);
            showReplacement.setContentDescription(label);
            androidx.appcompat.widget.TooltipCompat.setTooltipText(showReplacement, label);
        }
    }

    private int type() {
        return state.regex ? EditorSearcher.SearchOptions.TYPE_REGULAR_EXPRESSION
            : state.wholeWord ? EditorSearcher.SearchOptions.TYPE_WHOLE_WORD : EditorSearcher.SearchOptions.TYPE_NORMAL;
    }
    private void requestSearch() {
        handler.removeCallbacks(refreshQuery); cancelReplacement(); queryError = null; replacementError = null; invalidateMatches();
        if (!closed && state.visible) handler.postDelayed(refreshQuery, 150);
    }
    private void search() {
        if (closed || !state.visible) return;
        queryError = null; invalidateMatches();
        if (state.query.isEmpty()) { editor.getSearcher().stopSearch(); renderStatus(); return; }
        try {
            editor.getSearcher().search(state.query, new EditorSearcher.SearchOptions(type(), !state.matchCase));
        } catch (PatternSyntaxException invalid) {
            editor.getSearcher().stopSearch();
            queryError = editor.getContext().getString(R.string.ide_search_invalid_regex, invalid.getDescription());
            renderStatus();
        }
    }
    private void receiveMatches() {
        if (closed || !state.visible || state.query.isEmpty()) return;
        long[] result = IdeSearchMatches.copy(editor.getSearcher(), state.query, type(), !state.matchCase);
        if (result == null) return;
        matches = result; matchedText = editor.getText().toString(); renderStatus();
    }
    private void invalidateMatches() { matches = null; matchedText = null; renderStatus(); }
    private boolean ready() {
        return !closed && pendingReplacement == null && state.visible && matches != null && matchedText != null
            && matchedText.contentEquals(editor.getText());
    }
    private int selected() {
        if (matches == null) return -1;
        for (int i = 0; i < matches.length; i++)
            if (IntPair.getFirst(matches[i]) == editor.getCursor().getLeft()
                    && IntPair.getSecond(matches[i]) == editor.getCursor().getRight()) return i;
        return -1;
    }
    private void renderStatus() {
        if (closed) return;
        boolean ready = ready(), found = ready && matches.length > 0;
        previous.setEnabled(found); next.setEnabled(found); replace.setEnabled(found && editor.isEditable()); replaceAll.setEnabled(found && editor.isEditable());
        previous.setAlpha(found ? 1f : .4f);
        next.setAlpha(found ? 1f : .4f);
        count.setText(pendingReplacement != null ? editor.getContext().getString(R.string.ide_search_replacing)
            : queryError != null ? queryError : replacementError != null ? replacementError : state.query.isEmpty() ? "" : !ready ? editor.getContext().getString(R.string.ide_search_working)
            : editor.getContext().getString(R.string.ide_search_count, selected() + 1, matches.length));
    }
    private void navigate(boolean forward) {
        if (!ready() || matches.length == 0) return;
        if (forward) editor.getSearcher().gotoNext(); else editor.getSearcher().gotoPrevious();
        renderStatus();
    }
    private void replace(boolean all) {
        if (!editor.isEditable() || !ready() || matches.length == 0) return;
        int selected = selected();
        if (!all && selected < 0) { navigate(true); return; }
        if (state.regex && state.expandGroups && android.os.Build.VERSION.SDK_INT >= 26) {
            replacementError = null;
            IdeRegexReplacement operation = new IdeRegexReplacement(matchedText, matches, state.query, state.matchCase,
                state.replacement, all ? -1 : selected, editor.getSelectionStart(), editor.getCursor().getRight());
            pendingReplacement = operation; renderStatus();
            new Thread(operation, "ide-regex-replacement").start(); handler.postDelayed(refreshReplacement, 25);
            return;
        }
        try {
            String original = matchedText;
            long[] regions = all ? matches : new long[] { matches[selected] };
            String updated = replacement(original, regions, state.replacement);
            int cursor = all ? editor.getSelectionStart() : IntPair.getFirst(regions[0]) + state.replacement.length();
            // No worker mutation: one synchronous replacement, validated against this exact buffer.
            editor.getText().replace(0, editor.length(), updated);
            editor.setSelection(Math.min(cursor, editor.length()));
        } catch (IllegalArgumentException tooLarge) {
            Toast.makeText(editor.getContext(), R.string.ide_search_too_large, Toast.LENGTH_LONG).show();
        }
    }
    private void cancelReplacement() {
        if (pendingReplacement != null) { pendingReplacement.cancel(); pendingReplacement = null; }
        handler.removeCallbacks(refreshReplacement);
    }
    private void finishReplacement() {
        IdeRegexReplacement operation = pendingReplacement;
        if (closed || operation == null) return;
        if (!operation.done) { handler.postDelayed(refreshReplacement, 25); return; }
        pendingReplacement = null;
        if (operation.cancelled || !editor.isEditable() || !ready() || !operation.original.contentEquals(editor.getText())
            || !state.regex || !state.expandGroups || !operation.query.equals(state.query)
            || operation.matchCase != state.matchCase || !operation.replacement.equals(state.replacement)
            || editor.getSelectionStart() != operation.selectionStart || editor.getCursor().getRight() != operation.selectionEnd) {
            renderStatus(); return;
        }
        if (operation.failure != null) {
            replacementError = editor.getContext().getString(operation.failure instanceof IdeRegexReplacement.SizeLimitException
                ? R.string.ide_search_too_large : operation.failure instanceof IdeRegexReplacement.MatchChangedException
                ? R.string.ide_search_replacement_changed : R.string.ide_search_invalid_replacement);
            renderStatus(); return;
        }
        editor.getText().replace(0, editor.length(), operation.result.text);
        editor.setSelection(operation.result.cursor);
    }
    static String replacement(String text, long[] matches, String value) {
        return IdeTextReplacement.literal(text, matches, value);
    }
    @Override public void close() {
        if (closed) return;
        closed = true; cancelReplacement(); handler.removeCallbacksAndMessages(null);
        published.unsubscribe(); changed.unsubscribe(); selection.unsubscribe();
        editor.getSearcher().stopSearch(); panel.removeAllViews(); overlay.setVisibility(View.GONE);
    }
    private static EditText field(Context context, int id, int hint, String value) {
        EditText result = new EditText(context); result.setId(id); result.setHint(hint); result.setSingleLine();
        result.setFilters(new InputFilter[] { new InputFilter.LengthFilter(id == R.id.ide_search_query ? 1024 : IdeEditorBuffer.MAX_LENGTH) });
        result.setText(value);
        result.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        result.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        return result;
    }
    private static Button button(LinearLayout row, int id, int text, Runnable action) {
        Button button = new Button(row.getContext()); button.setId(id); button.setText(text); button.setAllCaps(false);
        button.setOnClickListener(v -> action.run()); row.addView(button); return button;
    }
    private static ImageButton icon(LinearLayout row, int id, int label, int drawable, Runnable action) {
        Context context = row.getContext();
        ImageButton button = new ImageButton(context);
        button.setId(id);
        button.setImageDrawable(androidx.appcompat.content.res.AppCompatResources.getDrawable(context, drawable));
        button.setBackgroundResource(R.drawable.ide_bg_sidebar_button);
        button.setContentDescription(context.getString(label));
        androidx.appcompat.widget.TooltipCompat.setTooltipText(button, context.getString(label));
        button.setOnClickListener(view -> action.run());
        int size = Math.round(48 * context.getResources().getDisplayMetrics().density);
        row.addView(button, new LinearLayout.LayoutParams(size, size));
        return button;
    }
    private static TextWatcher watcher(Runnable changed) { return new TextWatcher() {
        public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
        public void onTextChanged(CharSequence s, int start, int before, int count) { changed.run(); }
        public void afterTextChanged(Editable value) { }
    }; }
}
