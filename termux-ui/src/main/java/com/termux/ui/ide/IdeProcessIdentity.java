package com.termux.ui.ide;

import java.io.File;

/** Checks /proc identity before signalling a negative (process-group) PID. */
public final class IdeProcessIdentity {
    public static final String RUNNER_SCRIPT = "set -eu\nprintf '%s' \"$$\" > \"$IDE_JOB_DIR/pid\"\nbash \"$IDE_JOB_DIR/toolchain.sh\" \"$@\"\n";
    /** Keep the group leader alive while a Linux child's TERM cleanup runs, allowing a checked KILL fallback. */
    public static final String LINUX_RUNNER_SCRIPT = "set -u\nprintf '%s' \"$$\" > \"$IDE_JOB_DIR/pid\"\n"
        + "cancelled=0\ntrap 'cancelled=1' TERM INT HUP\nbash \"$IDE_JOB_DIR/toolchain.sh\" \"$@\" &\nchild=$!\ncode=0\n"
        + "while true; do wait \"$child\"; code=$?; kill -0 \"$child\" 2>/dev/null || break; done\nif [ \"$cancelled\" = 1 ]; then sleep 3; fi\nexit \"$code\"\n";
    /** PTY already supplies setsid and a controlling terminal; keep the program in its foreground group. */
    public static final String CONSOLE_RUNNER_SCRIPT = "set -u\nprintf '%s' \"$$\" > \"$IDE_JOB_DIR/pid\"\n"
        + "cancelled=0\ntrap 'cancelled=1' TERM HUP\ntrap ':' INT\n\"$@\"\ncode=$?\n"
        + "if [ \"$cancelled\" = 1 ]; then sleep 3; fi\nexit \"$code\"\n";
    public static boolean isTaskLeader(int pid, String command, String stat, File runner) {
        if (pid <= 1) return false;
        try {
            String[] fields = stat.substring(stat.lastIndexOf(')') + 2).split(" +");
            boolean scriptArgument = java.util.Arrays.asList(command.split("\u0000")).contains(runner.getPath());
            return scriptArgument && Integer.parseInt(stat.substring(0, stat.indexOf(' '))) == pid
                && Integer.parseInt(fields[2]) == pid && Integer.parseInt(fields[3]) == pid;
        } catch (RuntimeException ignored) { return false; }
    }
    private IdeProcessIdentity() { }
}
