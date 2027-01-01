package com.termux.app.terminal;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.RequiresApi;

import com.termux.R;
import com.termux.terminal.TerminalBuffer;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.WcWidth;
import com.termux.ui.ide.agent.IdeAgentSettings;
import com.termux.ui.ide.agent.TerminalWishAgent;
import com.termux.view.TerminalRenderer.AnimatedDots;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Routes one Bash prompt's dialogue and local actions through its own PTY. */
@RequiresApi(26)
public final class TerminalWishSession {
    public enum Action {
        RUN(R.string.terminal_wish_execute),
        EDIT(R.string.terminal_wish_edit),
        REJECT(R.string.terminal_wish_reject);

        final int label;
        Action(int label) { this.label = label; }
    }

    private static final Map<TerminalSession, TerminalWishSession> sessions = new HashMap<>();
    private static final String STAGE_KEY = "\033[?777;2~";
    private static final String PRINT_KEY = "\033[?777;4~";
    private static final String ELLIPSIS = "...";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private final TerminalSession terminal;
    private final File directory;
    private final File actionFile;
    private final File displayFile;
    private final String oscPrefix;
    private final ArrayDeque<Output> output = new ArrayDeque<>();
    private final EnumMap<Action, Cell> cells = new EnumMap<>(Action.class);
    private TerminalWishAgent agent;
    private long prompt;
    private long answerPrompt;
    private boolean ready;
    private boolean waiting;
    private String answerCwd;
    private String command = "";
    private Output printing;
    private Output thinkingLine;
    private AnimatedDots animatedDots;
    private Stage stage;

    private static final class Output {
        final String id = UUID.randomUUID().toString();
        final String text;
        final String suggestion;
        final long proposalPrompt;

        Output(String text, String suggestion, long proposalPrompt) {
            this.text = text;
            this.suggestion = suggestion;
            this.proposalPrompt = proposalPrompt;
        }
    }

    private static final class Cell {
        final Object row;
        final int column;
        final int width;
        final String label;

        Cell(Object row, int column, String label) {
            this.row = row;
            this.column = column;
            this.width = width(label);
            this.label = label;
        }
    }

    private static final class Stage {
        final String id = UUID.randomUUID().toString();
        final boolean run;
        long inputGeneration;

        Stage(boolean run) { this.run = run; }
    }

    public static File disabledFlag(Context context) {
        return new File(context.getNoBackupFilesDir(), "terminal-wish-disabled");
    }

    public static boolean isEnabled(Context context) {
        return !disabledFlag(context).exists();
    }

    /** Stores the switch for both Java and the running Bash hooks, then clears in-flight AI state. */
    public static void setEnabled(Context context, boolean enabled) throws IOException {
        File flag = disabledFlag(context);
        if (enabled) {
            Files.deleteIfExists(flag.toPath());
        } else {
            flag.createNewFile();
            for (TerminalWishSession wish : sessions.values()) wish.cancelInteraction();
        }
    }

    public static void register(Context context, TerminalSession terminal, File directory) {
        sessions.put(terminal, new TerminalWishSession(context, terminal, directory));
    }

    public static TerminalWishSession get(TerminalSession terminal) {
        return sessions.get(terminal);
    }

    AnimatedDots animatedDots() { return animatedDots; }

    public static void release(TerminalSession terminal) {
        TerminalWishSession wish = sessions.remove(terminal);
        if (wish == null) return;
        terminal.setPrivateOscListener(null);
        wish.ready = false;
        wish.cancelInteraction();
    }

    private void cancelInteraction() {
        main.removeCallbacksAndMessages(null);
        clearStage();
        clearProposal();
        displayFile.delete();
        output.clear();
        printing = null;
        waiting = false;
        stopThinking();
        if (agent != null) {
            agent.close();
            agent = null;
        }
    }

    private TerminalWishSession(Context context, TerminalSession terminal, File directory) {
        this.context = context.getApplicationContext();
        this.terminal = terminal;
        this.directory = directory;
        actionFile = new File(directory, "action");
        displayFile = new File(directory, "display");
        oscPrefix = "termux-wish;" + directory.getName() + ";";
        terminal.setPrivateOscListener(this::receive);
    }

    private boolean canAct() {
        return ready && !command.isEmpty() && !cells.isEmpty() && stage == null && answerPrompt == prompt
            && terminal.isRunning() && !terminal.getEmulator().isAlternateBufferActive()
            && answerCwd != null && Objects.equals(answerCwd, terminal.getCwd()) && terminal.isShellForeground();
    }

    public Action actionAt(int column, int row) {
        if (!canAct() || column < 0) return null;
        TerminalEmulator emulator = terminal.getEmulator();
        TerminalBuffer screen = emulator.getScreen();
        Object identity = screen.getRowIdentity(row);
        if (identity == null) return null;
        for (Map.Entry<Action, Cell> entry : cells.entrySet()) {
            Cell cell = entry.getValue();
            int end = cell.column + cell.width - 1;
            if (identity == cell.row && column >= cell.column && column <= end && end < emulator.mColumns
                && cell.label.equals(screen.getSelectedText(cell.column, row, end, row))) return entry.getKey();
        }
        return null;
    }

    public boolean activate(Action action) {
        if (action == null || !canAct()) return false;
        if (action == Action.REJECT) {
            clearProposal();
            print(context.getString(R.string.terminal_wish_declined), "", false);
        } else {
            stage(action == Action.RUN);
        }
        return true;
    }

    private void receive(String value) {
        if (!value.startsWith(oscPrefix)) return;
        String[] event = value.substring(oscPrefix.length()).split(";", 3);
        if (event.length != 3) return;
        long generation;
        try { generation = Long.parseLong(event[1]); }
        catch (NumberFormatException invalid) { return; }
        if (generation < prompt || generation > prompt + 1) return;
        switch (event[0]) {
            case "ready":
                if (generation != prompt + 1) return;
                prompt = generation;
                ready = true;
                if (answerPrompt != prompt) clearProposal();
                main.post(this::flushOutput);
                break;
            case "busy":
                if (generation != prompt) return;
                ready = false;
                clearProposal();
                clearStage();
                break;
            case "question":
                if (!ready || generation != prompt || !isEnabled(context) || !terminal.isShellForeground()) return;
                ready = false;
                clearStage();
                ask(event[2]);
                break;
            case "action":
                if (printing != null && answerPrompt == prompt && generation == prompt) rememberCell(event[2]);
                break;
            case "thinking":
                if (thinkingLine != null && printing == thinkingLine && thinkingLine.id.equals(event[2])) {
                    TerminalEmulator emulator = terminal.getEmulator();
                    Object row = emulator.getScreen().getRowIdentity(emulator.getCursorRow());
                    int column = emulator.getCursorCol() - AnimatedDots.COUNT;
                    if (row != null && column >= 0) animatedDots = new AnimatedDots(row, column, SystemClock.uptimeMillis());
                }
                break;
            case "printed":
                if (printing != null && printing.id.equals(event[2])) finishPrint();
                break;
            case "staged":
            case "rejected":
                if (stage != null && stage.id.equals(event[2])) finishStage(generation, event[0].equals("staged"));
                break;
            default: break;
        }
    }

    private void ask(String question) {
        question = question.trim();
        if (question.isEmpty() || question.length() > 2000 || question.chars().anyMatch(Character::isISOControl)) return;
        clearProposal();
        if (waiting) {
            print(context.getString(R.string.terminal_wish_pending), "", false);
            return;
        }
        answerPrompt = prompt + 1;
        answerCwd = terminal.getCwd();
        waiting = true;
        try {
            if (!IdeAgentSettings.load(context).configured()) {
                completed(context.getString(R.string.terminal_wish_configure), "");
                return;
            }
            startThinking();
            if (agent == null || agent.isClosed()) {
                if (agent != null) agent.close();
                agent = new TerminalWishAgent(context, directory, new TerminalWishAgent.Listener() {
                    @Override public void reply(String text, String suggestion) { completed(text, suggestion); }
                    @Override public void failure() { completed(context.getString(R.string.terminal_wish_failed), ""); }
                });
            }
            agent.ask(question);
        } catch (Exception unavailable) {
            completed(context.getString(R.string.terminal_wish_failed), "");
        }
    }

    private void completed(String text, String suggestion) {
        if (!waiting) return;
        waiting = false;
        stopThinking();
        boolean actionable = !suggestion.isEmpty() && prompt <= answerPrompt && answerCwd != null
            && Objects.equals(answerCwd, terminal.getCwd());
        if (actionable) command = suggestion;
        print(text, suggestion, actionable);
    }

    private void print(String text, String suggestion, boolean actionable) {
        String message = context.getString(R.string.terminal_wish_reply, plain(text)) + "\n";
        output.add(new Output(message, plain(suggestion), actionable ? answerPrompt : -1));
        main.post(this::flushOutput);
    }

    private void startThinking() {
        String text = context.getString(R.string.terminal_wish_reply, context.getString(R.string.terminal_wish_thinking));
        thinkingLine = new Output(text + ELLIPSIS + "\n", "", -1);
        output.add(thinkingLine);
        main.post(this::flushOutput);
    }

    private void stopThinking() {
        if (thinkingLine != null) output.remove(thinkingLine);
        thinkingLine = null;
        animatedDots = null;
    }

    private void flushOutput() {
        if (!ready || printing != null || output.isEmpty() || !terminal.isShellForeground()
            || terminal.getEmulator().isAlternateBufferActive()) return;
        Output next = output.remove();
        StringBuilder body = new StringBuilder(next.id).append('\n');
        int columns = terminal.getEmulator().mColumns;
        if (next == thinkingLine) {
            String label = next.text.substring(0, next.text.length() - ELLIPSIS.length() - 1);
            body.append(label);
            int column = width(label) % columns;
            if (column == 0 || column + AnimatedDots.COUNT >= columns) body.append('\n');
            body.append(ELLIPSIS).append("\033]777;").append(oscPrefix).append("thinking;").append(prompt)
                .append(';').append(next.id).append('\007').append('\n');
        } else {
            body.append(next.text);
            if (!next.suggestion.isEmpty()) {
                boolean actionable = next.proposalPrompt == prompt && !command.isEmpty() && Objects.equals(answerCwd, terminal.getCwd());
                appendSuggestion(body, next, columns, actionable);
            }
        }
        try {
            writeFile(displayFile, body.toString());
            printing = next;
            if (terminal.stageShellInput(PRINT_KEY) < 0) {
                output.addFirst(next);
                printing = null;
                displayFile.delete();
                return;
            }
            main.postDelayed(() -> {
                if (printing == next) finishPrint();
            }, 2500);
        } catch (IOException unavailable) {
            printing = null;
            displayFile.delete();
        }
    }

    private void finishPrint() {
        printing = null;
        displayFile.delete();
        main.post(this::flushOutput);
    }

    private void appendSuggestion(StringBuilder body, Output next, int columns, boolean actionable) {
        int buttonsWidth = 0;
        int minimumWidth = 2; // Leave room for one double-width character.
        if (actionable) {
            for (Action action : Action.values()) {
                int labelWidth = width(label(action));
                if (buttonsWidth > 0) buttonsWidth++;
                buttonsWidth += labelWidth;
                minimumWidth = Math.max(minimumWidth, labelWidth);
            }
        }

        // Reserve both borders, two padding cells, and a blank cell to avoid automatic line wrapping.
        int available = columns - 5;
        if (available < minimumWidth) {
            body.append("  ").append(next.suggestion).append('\n');
            if (actionable) appendActions(body, next.id, columns - 1, false);
            return;
        }
        int innerWidth = Math.min(available, Math.max(buttonsWidth, width(next.suggestion)));
        char[] rule = new char[innerWidth + 2];
        Arrays.fill(rule, '─');
        body.append('┌').append(rule).append("┐\n│ ");

        int offset = 0;
        for (int i = 0; i < next.suggestion.length();) {
            int codePoint = next.suggestion.codePointAt(i);
            i += Character.charCount(codePoint);
            int cellWidth = WcWidth.width(codePoint);
            if (offset + cellWidth > innerWidth) {
                endSuggestionRow(body, innerWidth - offset, true);
                body.append("│ ");
                offset = 0;
            }
            body.appendCodePoint(codePoint);
            offset += cellWidth;
        }
        endSuggestionRow(body, innerWidth - offset, true);

        if (actionable) {
            body.append('├').append(rule).append("┤\n");
            appendActions(body, next.id, innerWidth, true);
        }
        body.append('└').append(rule).append("┘\n");
    }

    private void appendActions(StringBuilder body, String id, int rowWidth, boolean framed) {
        int offset = 0;
        for (Action action : Action.values()) {
            String label = label(action);
            int space = width(label);
            if (space > rowWidth) continue;
            if (offset > 0 && offset + 1 + space > rowWidth) {
                endSuggestionRow(body, rowWidth - offset, framed);
                offset = 0;
            }
            if (offset > 0) {
                body.append(' ');
                offset++;
            } else if (framed) {
                body.append("│ ");
            }
            body.append("\033[7m").append(label).append("\033[0m")
                .append("\033]777;").append(oscPrefix).append("action;").append(prompt).append(';')
                .append(id).append(':').append(action.name()).append('\007');
            offset += space;
        }
        if (offset > 0) endSuggestionRow(body, rowWidth - offset, framed);
    }

    private static void endSuggestionRow(StringBuilder body, int padding, boolean framed) {
        if (framed) {
            for (int i = 0; i < padding; i++) body.append(' ');
            body.append(" │");
        }
        body.append('\n');
    }

    private void rememberCell(String marker) {
        String prefix = printing.id + ":";
        if (!marker.startsWith(prefix) || printing.proposalPrompt != prompt) return;
        for (Action action : Action.values()) {
            if (!action.name().equals(marker.substring(prefix.length()))) continue;
            TerminalEmulator emulator = terminal.getEmulator();
            Object row = emulator.getScreen().getRowIdentity(emulator.getCursorRow());
            String label = label(action);
            int column = emulator.getCursorCol() - width(label);
            if (row != null && column >= 0) cells.put(action, new Cell(row, column, label));
            return;
        }
    }

    private String label(Action action) { return "[" + context.getString(action.label) + "]"; }

    private static int width(String text) { return text.codePoints().map(WcWidth::width).sum(); }

    private static String plain(String text) {
        StringBuilder safe = new StringBuilder();
        text.codePoints().forEach(c -> {
            if (c == '\t') safe.append(' ');
            else if (c == '\n' || (!Character.isISOControl(c) && Character.getType(c) != Character.FORMAT))
                safe.appendCodePoint(c);
        });
        return safe.toString();
    }

    private void writeFile(File file, String content) throws IOException {
        File temporary = new File(directory, file.getName() + ".tmp");
        try {
            Files.write(temporary.toPath(), content.getBytes(StandardCharsets.UTF_8));
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        } finally {
            temporary.delete();
        }
    }

    private void stage(boolean run) {
        Stage request = new Stage(run);
        try {
            writeFile(actionFile, prompt + "\n" + request.id + "\n" + command + "\n");
            stage = request;
            request.inputGeneration = terminal.stageShellInput(STAGE_KEY);
            if (request.inputGeneration < 0) throw new IOException("Shell left the foreground");
            main.postDelayed(() -> {
                if (stage == request) rejectedStage();
            }, 2000);
        } catch (IOException error) {
            rejectedStage();
        }
    }

    private void finishStage(long generation, boolean staged) {
        Stage request = stage;
        if (!staged || !ready || generation != prompt || generation != answerPrompt
            || !Objects.equals(answerCwd, terminal.getCwd())) {
            rejectedStage();
        } else if (!request.run || terminal.acceptStagedInput(request.inputGeneration)) {
            clearStage();
            clearProposal();
        } else {
            clearProposal();
            rejectedStage();
        }
    }

    private void rejectedStage() {
        clearStage();
        print(context.getString(R.string.terminal_wish_prompt_changed), "", false);
    }

    private void clearProposal() {
        command = "";
        cells.clear();
    }

    private void clearStage() {
        if (stage == null) return;
        stage = null;
        actionFile.delete();
    }
}
