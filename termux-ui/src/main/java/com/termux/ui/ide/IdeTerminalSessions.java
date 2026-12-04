package com.termux.ui.ide;

import com.termux.shared.termux.terminal.TermuxTerminalSessionClientBase;
import com.termux.terminal.TerminalSession;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Project shells retained across configuration changes without references to views. */
public final class IdeTerminalSessions {
    public static final int LIMIT = 4;
    private static final TermuxTerminalSessionClientBase DETACHED = new TermuxTerminalSessionClientBase();

    public static final class Tab {
        public final int number;
        public final TerminalSession shell;

        private Tab(int number, TerminalSession shell) {
            this.number = number;
            this.shell = shell;
        }
    }

    private final List<Tab> tabs = new ArrayList<>();
    private int nextNumber = 1;
    private Tab selected;

    public List<Tab> tabs() { return Collections.unmodifiableList(tabs); }
    public Tab selected() { return selected; }
    public boolean hasOpened() { return nextNumber > 1; }
    public boolean isFull() { return tabs.size() >= LIMIT; }

    public void open(String shellPath, String directory, String[] args, String[] environment) {
        if (isFull()) return;
        selected = new Tab(nextNumber++, new TerminalSession(shellPath, directory, args, environment, null, DETACHED));
        tabs.add(selected);
    }

    public void select(Tab tab) { selected = tab; }

    public void close(Tab tab) {
        int index = tabs.indexOf(tab);
        tabs.remove(index);
        stop(tab);
        if (selected == tab) selected = tabs.isEmpty() ? null : tabs.get(Math.min(index, tabs.size() - 1));
    }

    public void detachViews() {
        for (Tab tab : tabs) tab.shell.updateTerminalSessionClient(DETACHED);
    }

    public void clear() {
        for (Tab tab : tabs) stop(tab);
        tabs.clear();
        selected = null;
        nextNumber = 1;
    }

    private static void stop(Tab tab) {
        tab.shell.updateTerminalSessionClient(DETACHED);
        if (tab.shell.getPid() > 0) tab.shell.finishIfRunning();
    }
}
