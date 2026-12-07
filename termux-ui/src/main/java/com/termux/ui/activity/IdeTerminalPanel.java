package com.termux.ui.activity;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.widget.TooltipCompat;
import androidx.core.content.ContextCompat;

import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.shell.command.environment.TermuxShellEnvironment;
import com.termux.shared.termux.terminal.TermuxTerminalSessionClientBase;
import com.termux.shared.termux.terminal.TermuxTerminalViewClientBase;
import com.termux.terminal.TerminalSession;
import com.termux.ui.R;
import com.termux.ui.ide.IdeTerminalSessions;
import com.termux.ui.ide.IdeTerminalSessions.Tab;
import com.termux.ui.platform.UiTerminalTheme;
import com.termux.view.TerminalView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/** Terminal content and the tab controls mounted in the shared bottom panel header. */
final class IdeTerminalPanel extends FrameLayout {
    private final IdeTerminalSessions sessions;
    private final File project;
    final LinearLayout header;
    private final HorizontalScrollView scroll;
    private final LinearLayout tabs;
    private final Button add;
    private final TextView empty;
    private final Map<Tab, TerminalView> views = new HashMap<>();
    private File bashrc;
    private TerminalView active;

    IdeTerminalPanel(Context context, File project, IdeTerminalSessions sessions) {
        super(context);
        this.project = project;
        this.sessions = sessions;
        setBackgroundResource(R.color.local_games_terminal_background);

        header = new LinearLayout(context);
        scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(context);
        tabs.setId(R.id.ide_terminal_tabs);
        scroll.addView(tabs, new HorizontalScrollView.LayoutParams(-2, -1));
        header.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1));
        add = IdeWorkspaceToolbar.iconButton(context, R.string.ide_terminal_add, R.drawable.local_games_ic_add);
        add.setId(R.id.ide_terminal_add);
        add.setPadding(dp(8), 0, dp(8), 0);
        add.setOnClickListener(view -> open(true));
        header.addView(add, new LinearLayout.LayoutParams(dp(40), -1));

        empty = new TextView(context);
        empty.setTextColor(ContextCompat.getColor(context, R.color.local_games_on_surface));
        empty.setGravity(Gravity.CENTER);
        empty.setTextSize(13);
        addView(empty, new LayoutParams(-1, -1));
        if (!sessions.hasOpened()) open(false);
        else render();
    }

    private void open(boolean userInitiated) {
        Context context = getContext();
        if(android.os.Build.VERSION.SDK_INT<26){Toast.makeText(context,R.string.ide_android_version,Toast.LENGTH_LONG).show();return;}
        if (sessions.isFull()) {
            Toast.makeText(context, R.string.ide_terminal_limit, Toast.LENGTH_SHORT).show();
            return;
        }
        File bin = TermuxConstants.TERMUX_BIN_PREFIX_DIR;
        File shell = new File(bin, "bash");
        if (!shell.canExecute()) shell = new File(bin, "sh");
        if (!shell.canExecute()) {
            if (sessions.tabs().isEmpty()) empty.setText(R.string.ide_runtime_missing);
            if (userInitiated) Toast.makeText(context, R.string.ide_runtime_missing, Toast.LENGTH_SHORT).show();
            return;
        }
        Map<String, String> env = new HashMap<>(new TermuxShellEnvironment().getEnvironment(context, false));
        env.put("TERM", "xterm-256color");
        env.put("PWD", project.getPath());
        String[] environment = env.entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue()).toArray(String[]::new);
        try {sessions.open(context,shell.getPath(), project.getPath(), shellArguments(shell), environment);}
        catch(Exception error){Toast.makeText(context,error.getMessage(),Toast.LENGTH_LONG).show();return;}
        render();
    }

    private String[] shellArguments(File shell) {
        String name = shell.getName();
        if ("bash".equals(name)) {
            if (bashrc == null || !bashrc.isFile()) bashrc = writeBashrc();
            if (bashrc != null) return new String[]{name, "--rcfile", bashrc.getPath(), "-i"};
        }
        return new String[]{name, "-i"};
    }

    private File writeBashrc() {
        File script = new File(getContext().getCacheDir(), "ide-terminal.bashrc");
        AtomicFile file = new AtomicFile(script);
        FileOutputStream output = null;
        try (InputStream input = getResources().openRawResource(R.raw.ide_terminal_bashrc)) {
            output = file.startWrite();
            byte[] buffer = new byte[1024];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        } catch (IOException error) {
            file.failWrite(output);
            Log.w("IdeTerminalPanel", "Unable to prepare the IDE Bash startup file", error);
            return null;
        }
        file.finishWrite(output);
        return script;
    }

    private void render() {
        Context context = getContext();
        Tab selected = sessions.selected();
        views.keySet().removeIf(tab->tab.shell==null||!sessions.tabs().contains(tab));
        TerminalView next = selected == null || selected.shell==null ? null : views.computeIfAbsent(selected, this::createTerminal);
        if (next != active) {
            if (active != null) {
                releaseInput();
                removeView(active);
            }
            active = next;
            if (active != null) addView(active, new LayoutParams(-1, -1));
        }
        empty.setVisibility(active == null ? VISIBLE : GONE);
        empty.setText(selected!=null&&selected.shell==null?selected.output+"\n\n"+context.getString(R.string.ide_linux_exit_code,selected.exit):context.getString(R.string.ide_terminal_empty));
        empty.setTextIsSelectable(true);
        add.setAlpha(sessions.isFull() ? .55f : 1f);
        IdeWorkspaceToolbar.describeButton(add, sessions.isFull() ? R.string.ide_terminal_limit : R.string.ide_terminal_add);

        tabs.removeAllViews();
        for (Tab tab : sessions.tabs()) {
            String label = context.getString(R.string.ide_terminal_tab, tab.number);
            LinearLayout chip = new LinearLayout(context);
            chip.setBackgroundResource(R.drawable.ide_bg_sidebar_button);
            chip.setSelected(tab == selected);
            Button title = new Button(context);
            title.setText(label);
            title.setTextSize(13);
            title.setTextColor(ContextCompat.getColor(context, R.color.local_games_on_surface));
            title.setAllCaps(false);
            title.setMinWidth(0);
            title.setMinimumWidth(0);
            title.setPadding(dp(10), 0, dp(4), 0);
            title.setBackgroundResource(R.drawable.ide_bg_sidebar_button);
            title.setStateListAnimator(null);
            title.setOnClickListener(view -> {
                if (sessions.selected() == tab) return;
                sessions.select(tab);
                render();
            });
            chip.addView(title, new LinearLayout.LayoutParams(-2, -1));
            Button close = IdeWorkspaceToolbar.iconButton(context, R.string.ide_log_clear, R.drawable.ide_ic_close);
            String closeLabel = context.getString(R.string.ide_terminal_close, label);
            close.setContentDescription(closeLabel);
            TooltipCompat.setTooltipText(close, closeLabel);
            close.setCompoundDrawablesRelative(IdeWorkspaceToolbar.icon(context, R.drawable.ide_ic_close, 16), null, null, null);
            close.setPadding(dp(10), 0, dp(10), 0);
            close.setOnClickListener(view -> {
                sessions.close(tab).whenComplete((done,error)->post(()->{
                    if(error!=null)Toast.makeText(context,error.getMessage(),Toast.LENGTH_LONG).show();
                    views.remove(tab);render();
                }));
            });
            chip.addView(close, new LinearLayout.LayoutParams(dp(36), -1));
            tabs.addView(chip, new LinearLayout.LayoutParams(-2, -1));
            if (tab == selected) chip.addOnLayoutChangeListener(new OnLayoutChangeListener() {
                @Override public void onLayoutChange(android.view.View view, int left, int top, int right, int bottom,
                    int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    view.removeOnLayoutChangeListener(this);
                    scroll.post(() -> {
                        if (chip.getParent() != tabs) return;
                        int x = scroll.getScrollX();
                        if (left < x) scroll.scrollTo(left, 0);
                        else if (right > x + scroll.getWidth()) scroll.scrollTo(right - scroll.getWidth(), 0);
                    });
                }
            });
        }
    }

    void show(boolean visible) {
        if (!visible) releaseInput();
        setVisibility(visible ? VISIBLE : GONE);
    }

    private void releaseInput() {
        if (active == null) return;
        active.stopTextSelectionMode();
        if (active.hasFocus()) {
            getContext().getSystemService(InputMethodManager.class).hideSoftInputFromWindow(active.getWindowToken(), 0);
            active.clearFocus();
        }
    }

    private TerminalView createTerminal(Tab tab) {
        Context context = getContext();
        InputMethodManager keyboard = context.getSystemService(InputMethodManager.class);
        ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
        TerminalView terminal = new TerminalView(context, null);
        terminal.setId(R.id.ide_project_terminal);
        terminal.setFocusableInTouchMode(true);
        terminal.setTextSize(Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 13, getResources().getDisplayMetrics())));
        UiTerminalTheme.apply(terminal);
        terminal.setTerminalViewClient(new TermuxTerminalViewClientBase() {
                @Override public boolean onCodePoint(int point, boolean control, com.termux.terminal.TerminalSession session) {
                    IdeKeyboard.input(terminal); return false;
                }
                @Override public boolean onKeyDown(int code, android.view.KeyEvent event, com.termux.terminal.TerminalSession session) {
                    if (!event.isSystem() && !(event.isShiftPressed() && (code == android.view.KeyEvent.KEYCODE_PAGE_UP || code == android.view.KeyEvent.KEYCODE_PAGE_DOWN))) IdeKeyboard.input(terminal);
                    return false;
                }
            @Override public void onSingleTapUp(MotionEvent event) {
                IdeKeyboard.show(terminal);
            }
        });
        tab.attach(new TermuxTerminalSessionClientBase() {
            @Override public void onTextChanged(TerminalSession changed) {
                terminal.onScreenUpdated(!terminal.isShown() || terminal.getTopRow() < 0);
            }
            @Override public void onColorsChanged(TerminalSession changed) { terminal.invalidate(); }
            @Override public void onSessionFinished(TerminalSession changed) {views.remove(tab);render();}
            @Override public void onCopyTextToClipboard(TerminalSession changed, String text) {
                clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.ide_terminal), text));
            }
            @Override public void onPasteTextFromClipboard(TerminalSession changed) {
                ClipData clip = clipboard.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0 && changed.getEmulator() != null)
                    changed.getEmulator().paste(clip.getItemAt(0).coerceToText(context).toString());
            }
        });
        terminal.attachSession(tab.shell);
        return terminal;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
