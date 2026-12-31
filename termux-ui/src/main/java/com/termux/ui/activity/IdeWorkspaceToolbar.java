package com.termux.ui.activity;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckedTextView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Toast;

import androidx.appcompat.content.res.AppCompatResources;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.content.ContextCompat;

import com.termux.ui.R;
import com.termux.ui.ide.IdeProjectCapabilities;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/** Project actions shared by the shortcut rail, overflow and shortcut picker. */
final class IdeWorkspaceToolbar extends LinearLayout {
    enum Action {
        FILES(R.string.ide_files, R.drawable.local_games_ic_folder, true),
        AGENT(R.string.ide_agent, R.drawable.ui_agent_icon, true),
        PROJECT_SEARCH(R.string.ide_project_search, R.drawable.ide_ic_search, true),
        OUTLINE(R.string.ide_symbol_outline, R.drawable.ide_ic_symbol_outline, true),
        PRACTICE(R.string.ide_practice_notebook, R.drawable.ide_ic_practice, true),
        PROJECT_INDEX(R.string.ide_project_index, R.drawable.local_games_ic_library, true),
        BUILD(R.string.ide_build, R.drawable.ide_ic_build, true),
        DEBUG(R.string.ide_debug, R.drawable.ide_ic_debug, true),
        RUN(R.string.ide_linux_run, R.drawable.local_games_ic_play, true),
        RUN_PANEL(R.string.ide_linux_program, R.drawable.local_games_ic_play, true),
        DEBUG_PANEL(R.string.ide_debug, R.drawable.ide_ic_debug, true),
        STOP(R.string.ide_linux_stop, R.drawable.ide_ic_close, true),
        GRADLE_TASKS(R.string.ide_gradle_tasks, R.drawable.ide_ic_gradle, true),
        TERMINAL(R.string.ide_terminal, R.drawable.local_games_ic_terminal, true),
        BUILD_LOG(R.string.ide_task, R.drawable.ide_ic_log, true),
        RUN_LOGS(R.string.ide_run_logs, R.drawable.local_games_ic_view_list, true),
        GRADLE_VARIANTS(R.string.ide_gradle_variants, R.drawable.local_games_ic_component, true),
        SYNC(R.string.ide_sync_project, R.drawable.local_games_ic_refresh, true),
        LAUNCH_APP(R.string.ide_launch_installed_app, R.drawable.local_games_ic_play, true),
        EXPORT_APK(R.string.ide_export_apk, R.drawable.local_games_ic_download, true),
        EXPORT_LOG(R.string.ide_export_build_log, R.drawable.local_games_ic_download, true),
        UNDO_REPLACEMENT(R.string.ide_project_replace_undo, R.drawable.ide_ic_undo, true),
        PROJECTS(R.string.ide_projects, R.drawable.local_games_ic_library, true),
        TOOLS(R.string.ide_preferences, R.drawable.local_games_ic_settings, true),
        DELETE_PROJECT(R.string.ide_delete_project, R.drawable.local_games_ic_delete, true),

        SAVE(R.string.ide_save, R.drawable.ide_ic_save),
        CLOSE_TAB(R.string.ide_close_tab, R.drawable.ide_ic_close),
        UNDO(R.string.ide_undo, R.drawable.ide_ic_undo),
        REDO(R.string.ide_redo, R.drawable.ide_ic_redo),
        JAVA_COMPLETE(R.string.ide_java_complete, R.drawable.ide_ic_code),
        JAVA_DEFINITION(R.string.ide_java_definition, R.drawable.ide_ic_navigation_forward),
        NATIVE_DEFINITION(R.string.ide_native_definition, R.drawable.ide_ic_navigation_forward),
        NATIVE_REFERENCES(R.string.ide_native_references, R.drawable.ide_ic_search),
        JNI_NAVIGATION(R.string.ide_jni_navigation, R.drawable.ide_ic_navigation_forward),
        JAVA_REFERENCES(R.string.ide_java_references, R.drawable.ide_ic_search),
        JAVA_DIAGNOSTICS(R.string.ide_java_diagnostics, R.drawable.local_games_ic_warning),
        JAVA_SIGNATURE(R.string.ide_java_signature, R.drawable.local_games_ic_help),
        JAVA_FORMAT(R.string.ide_java_format, R.drawable.ide_ic_format),
        XML_FORMAT(R.string.ide_xml_format, R.drawable.ide_ic_format),
        BACK(R.string.ide_navigation_back, R.drawable.local_games_ic_back),
        FORWARD(R.string.ide_navigation_forward, R.drawable.ide_ic_navigation_forward),
        FIND(R.string.ide_find_file, R.drawable.ide_ic_search),
        FORMAT(R.string.ide_format_file, R.drawable.ide_ic_format),
        FIND_REPLACE(R.string.ide_find_replace, R.drawable.ide_ic_search),
        XML_COMPLETE(R.string.ide_xml_complete, R.drawable.ide_ic_code),
        CLOSE_OTHERS(R.string.ide_close_other_files, R.drawable.ide_ic_close),
        CLOSE_ALL(R.string.ide_close_all_files, R.drawable.ide_ic_close),
        EDITOR_SETTINGS(R.string.ide_editor_settings, R.drawable.local_games_ic_settings),
        SORT_IMPORTS(R.string.ide_java_sort_imports, R.drawable.ide_ic_format),
        REMOVE_IMPORTS(R.string.ide_java_remove_unused_imports, R.drawable.ide_ic_format),
        IMPLEMENT_METHODS(R.string.ide_java_implement_methods, R.drawable.ide_ic_code),
        GENERATE_ACCESSORS(R.string.ide_java_generate_accessors, R.drawable.ide_ic_code),
        GENERATE_CONSTRUCTOR(R.string.ide_java_generate_constructor, R.drawable.ide_ic_code),
        GENERATE_TO_STRING(R.string.ide_java_generate_to_string, R.drawable.ide_ic_code),
        OVERRIDE_METHODS(R.string.ide_java_override_methods, R.drawable.ide_ic_code),
        COMMENT_LINES(R.string.ide_java_comment_lines, R.drawable.ide_ic_code),
        UNCOMMENT_LINES(R.string.ide_java_uncomment_lines, R.drawable.ide_ic_code),
        EXPAND_SELECTION(R.string.ide_java_expand_selection, R.drawable.ide_ic_selection),
        SELECT_ALL(android.R.string.selectAll, R.drawable.ide_ic_selection),
        CUT(android.R.string.cut, io.github.rosemoe.sora.R.drawable.round_content_cut_20),
        COPY(android.R.string.copy, io.github.rosemoe.sora.R.drawable.round_content_copy_20),
        PASTE(android.R.string.paste, io.github.rosemoe.sora.R.drawable.round_content_paste_20),
        LONG_SELECT(R.string.ide_begin_long_select, R.drawable.ide_ic_selection),
        RELOAD_COLORS(R.string.ide_editor_colors_reload, R.drawable.local_games_ic_refresh),
        DESIGNER(R.string.ide_layout_designer, R.drawable.local_games_ic_view_grid),
        AUTO_IMPORTS(R.string.ide_java_auto_imports, R.drawable.ide_ic_code),
        XML_OPTIONS(R.string.ide_xml_options, R.drawable.local_games_ic_settings);

        final int title, icon;
        final boolean project;
        Action(int title, int icon) { this(title, icon, false); }
        Action(int title, int icon, boolean project) {
            this.title = title; this.icon = icon; this.project = project;
        }
        boolean canPin() { return project && this != SYNC && this != DEBUG && this != RUN && this != STOP
            && this != RUN_PANEL && this != DEBUG_PANEL && this != PRACTICE; }
        boolean supports(IdeProjectCapabilities kind) {
            switch (this) {
                case RUN: return kind.linux;
                case DEBUG: case RUN_PANEL: case DEBUG_PANEL: return kind.usesNativeTasks();
                case STOP: return kind.usesNativeTasks();
                case SYNC: case GRADLE_TASKS: case PROJECT_INDEX: return kind.gradle;
                case GRADLE_VARIANTS: case LAUNCH_APP: case EXPORT_APK: case RUN_LOGS: return kind.android();
                default: return true;
            }
        }
        boolean fileMenu() {
            switch (this) {
                case SAVE: case CLOSE_TAB: case CLOSE_OTHERS: case CLOSE_ALL: case UNDO: case REDO:
                case FIND: case FIND_REPLACE: case BACK: case FORWARD: case FORMAT:
                case JAVA_COMPLETE: case XML_COMPLETE: case JAVA_DIAGNOSTICS:
                case SORT_IMPORTS: case REMOVE_IMPORTS: case AUTO_IMPORTS:
                case EDITOR_SETTINGS: case RELOAD_COLORS: case XML_OPTIONS: case DESIGNER: return true;
                default: return false;
            }
        }
    }

    private static final int LIMIT = 8;
    static final int RAIL_WIDTH_DP = 44;
    private static final String KEY = "workspace_shortcuts";
    private static final String DEFAULT_SHORTCUTS = "FILES,AGENT,PROJECT_SEARCH,OUTLINE,BUILD,GRADLE_TASKS,TERMINAL,BUILD_LOG";
    private final SharedPreferences preferences;
    private final EnumSet<Action> pinned = EnumSet.noneOf(Action.class);
    private final EnumMap<Action, Button> buttons = new EnumMap<>(Action.class);
    private final LinearLayout shortcuts;
    private final Button pin, overflow;
    private IdeProjectCapabilities capabilities = IdeProjectCapabilities.ANDROID;
    private boolean algorithm;
    private final Predicate<Action> enabled, selected;
    private final Consumer<Action> run;

    IdeWorkspaceToolbar(Context context, Predicate<Action> enabled, Predicate<Action> selected,
                        Consumer<Action> run, Runnable togglePin, Runnable openOverflow) {
        super(context);
        this.enabled = enabled;
        this.selected = selected;
        this.run = run;
        preferences = context.getSharedPreferences("termux_ide", Context.MODE_PRIVATE);
        setId(R.id.ide_workspace_toolbar);
        setOrientation(VERTICAL);
        setBackgroundResource(R.color.local_games_surface);

        ScrollView scroll = new ScrollView(context);
        scroll.setId(R.id.ide_workspace_shortcuts);
        shortcuts = new LinearLayout(context);
        shortcuts.setOrientation(VERTICAL);
        scroll.addView(shortcuts, new ScrollView.LayoutParams(-1, -2));
        addView(scroll, new LayoutParams(-1, 0, 1));

        View divider = new View(context);
        divider.setBackgroundResource(R.color.local_games_outline);
        LayoutParams dividerParams = new LayoutParams(-1, dp(1));
        dividerParams.setMargins(dp(10), 0, dp(10), 0);
        addView(divider, dividerParams);
        pin = railButton(R.string.ide_pin_sidebar, R.drawable.ide_ic_sidebar_pin_outline);
        pin.setId(R.id.ide_workspace_sidebar_pin);
        pin.setCompoundDrawablesRelative(icon(context, R.drawable.ide_ic_sidebar_pin_outline, 20), null, null, null);
        pin.setPadding(dp(12), 0, dp(12), 0);
        pin.setOnClickListener(view -> togglePin.run());
        addView(pin, new LayoutParams(-1, dp(RAIL_WIDTH_DP)));
        overflow = railButton(R.string.ide_more, R.drawable.ide_ic_more_horizontal);
        overflow.setId(R.id.ide_workspace_overflow);
        overflow.setOnClickListener(view -> openOverflow.run());
        addView(overflow, new LayoutParams(-1, dp(RAIL_WIDTH_DP)));

        String stored = preferences.getString(KEY, DEFAULT_SHORTCUTS);
        boolean migratedBuild = false;
        for (String name : stored.split(",")) {
            if (pinned.size() == LIMIT) break;
            if (name.isEmpty()) continue;
            if ("BUILD_ACTIONS".equals(name)) { name = "BUILD"; migratedBuild = true; }
            try {
                Action action = Action.valueOf(name);
                if (action.canPin()) pinned.add(action);
            }
            catch (IllegalArgumentException ignored) { /* A previously pinned action may have been removed. */ }
        }
        if (migratedBuild) saveShortcuts();
        renderShortcuts();
    }

    private void saveShortcuts() {
        StringBuilder value = new StringBuilder();
        for (Action item : pinned) {
            if (value.length() != 0) value.append(',');
            value.append(item.name());
        }
        preferences.edit().putString(KEY, value.toString()).apply();
    }

    boolean isPinned(Action action) { return buttons.containsKey(action); }
    void setAlgorithm(boolean value) {
        if (algorithm == value) return;
        algorithm = value; renderShortcuts();
    }
    void setCapabilities(IdeProjectCapabilities kind) {
        if (capabilities == kind) return;
        capabilities = kind;
        renderShortcuts();
    }
    View overflowAnchor() { return overflow; }

    void setSidebarPinned(boolean pinned) {
        if (pin.isSelected() == pinned) return;
        pin.setSelected(pinned);
        int drawable = pinned ? R.drawable.ide_ic_sidebar_pin : R.drawable.ide_ic_sidebar_pin_outline;
        pin.setCompoundDrawablesRelative(icon(getContext(), drawable, 20), null, null, null);
        describeButton(pin, pinned ? R.string.ide_unpin_sidebar : R.string.ide_pin_sidebar);
    }

    void refresh() {
        for (Map.Entry<Action, Button> entry : buttons.entrySet()) {
            Action action = entry.getKey();
            Button button = entry.getValue();
            button.setEnabled(enabled.test(action));
            button.setSelected(selected.test(action));
            button.setAlpha(button.isEnabled() ? 1f : 0.4f);
        }
    }

    private void renderShortcuts() {
        shortcuts.removeAllViews();
        buttons.clear();
        EnumSet<Action> visible = pinned.clone();
        visible.removeIf(action -> !action.supports(capabilities));
        if (algorithm) visible.add(Action.PRACTICE);
        if (capabilities.usesNativeTasks()) { visible.add(Action.DEBUG_PANEL); visible.add(Action.RUN_PANEL); }
        if (algorithm) {
            // Keep the notebook visible within the existing eight-tool limit.
            // Spilled tools stay in More; the user's saved pins are unchanged.
            if (visible.size() > LIMIT) visible.remove(Action.GRADLE_TASKS);
            if (visible.size() > LIMIT) visible.remove(Action.DEBUG_PANEL);
            Action[] order = Action.values();
            for (int i = order.length - 1; i >= 0 && visible.size() > LIMIT; i--)
                if (order[i] != Action.FILES && order[i] != Action.PRACTICE && order[i] != Action.RUN_PANEL)
                    visible.remove(order[i]);
        }
        for (Action action : visible) {
            Button button = railButton(action.title, action.icon);
            button.setOnClickListener(view -> run.accept(action));
            buttons.put(action, button);
            shortcuts.addView(button, new LayoutParams(-1, dp(RAIL_WIDTH_DP)));
        }
        refresh();
    }

    private Button railButton(int title, int drawable) {
        Button button = iconButton(getContext(), title, drawable);
        button.setPadding(dp(10), 0, dp(10), 0);
        return button;
    }

    View createShortcutPicker() {
        Context context = getContext();
        Action[] candidates = java.util.Arrays.stream(Action.values()).filter(Action::canPin)
            .filter(action -> action.supports(capabilities))
            .toArray(Action[]::new);
        ArrayAdapter<Action> rows = new ArrayAdapter<Action>(context, android.R.layout.simple_list_item_multiple_choice, candidates) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                CheckedTextView row = (CheckedTextView) super.getView(position, convertView, parent);
                Action action = getItem(position);
                row.setText(action.title);
                row.setCompoundDrawablesRelative(icon(context, action.icon, 22), null, null, null);
                row.setCompoundDrawablePadding(dp(16));
                return row;
            }
        };
        ListView list = new ListView(context);
        list.setId(R.id.ide_workspace_shortcut_picker);
        list.setAdapter(rows);
        list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Action action = candidates[position];
            if (!pinned.remove(action)) {
                if (pinned.size() == LIMIT) {
                    list.setItemChecked(position, false);
                    Toast.makeText(context, context.getString(R.string.ide_sidebar_shortcut_limit, LIMIT), Toast.LENGTH_SHORT).show();
                    return;
                }
                pinned.add(action);
            }
            saveShortcuts();
            renderShortcuts();
        });
        for (int i = 0; i < candidates.length; i++) list.setItemChecked(i, pinned.contains(candidates[i]));
        return list;
    }

    static Button iconButton(Context context, int title, int icon) {
        Button button = new Button(context);
        describeButton(button, title);
        button.setGravity(Gravity.CENTER);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setCompoundDrawablesRelative(icon(context, icon, 24), null, null, null);
        button.setBackgroundResource(R.drawable.ide_bg_sidebar_button);
        int inset = Math.round(12 * context.getResources().getDisplayMetrics().density);
        button.setPadding(inset, 0, inset, 0);
        button.setStateListAnimator(null);
        return button;
    }

    static void describeButton(Button button, int title) {
        String description = button.getContext().getString(title);
        button.setContentDescription(description);
        TooltipCompat.setTooltipText(button, description);
    }

    static Drawable actionIcon(Context context, int resource) {
        Drawable drawable = AppCompatResources.getDrawable(context, resource).mutate();
        drawable.setTint(ContextCompat.getColor(context, R.color.local_games_on_surface));
        return drawable;
    }

    static Drawable icon(Context context, int resource, int size) {
        Drawable drawable = actionIcon(context, resource);
        int pixels = Math.round(size * context.getResources().getDisplayMetrics().density);
        drawable.setBounds(0, 0, pixels, pixels);
        return drawable;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
