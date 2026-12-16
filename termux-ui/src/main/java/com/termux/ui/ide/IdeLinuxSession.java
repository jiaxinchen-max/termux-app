package com.termux.ui.ide;

import android.content.Context;
import android.os.Process;
import com.termux.ui.desktop.api.DesktopOperationGate;
import com.termux.ui.desktop.api.DesktopTasks;
import com.termux.ui.desktop.domain.DesktopDistro;
import java.io.*;
import java.util.*;

/** One display lease, reserved before binding a view and released by its foreground task. */
public final class IdeLinuxSession {
    private static String owner;
    private IdeLinuxSession() { }
    public static void acquire(Context context, String request) throws Exception {
        if (request == null || !request.matches("[0-9a-f-]{36}")) throw new IOException("Invalid Linux run request.");
        synchronized (DesktopOperationGate.LOCK) {
            if (request.equals(owner)) return;
            DesktopOperationGate.requireAvailable();
            DesktopTasks desktops = new DesktopTasks(context);
            for (DesktopDistro desktop : desktops.list()) if (desktops.sessionState(desktop).isActive())
                throw new IOException(context.getString(com.termux.ui.R.string.ide_linux_display_busy));
            for (com.termux.ui.wine.domain.LaunchTask task : new com.termux.ui.wine.data.FileLaunchTaskRepository(
                    new com.termux.ui.data.GameStoragePaths(context.getFilesDir()).getLaunchTasksDirectory()).list())
                if (!task.getState().isTerminal())
                    throw new IOException(context.getString(com.termux.ui.R.string.ide_linux_display_busy));
            // Also respect servers started from a terminal or by the game launcher.
            for (File directory : Optional.ofNullable(new File("/proc").listFiles()).orElse(new File[0])) {
                if (!directory.getName().matches("[0-9]+") || directory.getName().equals(Integer.toString(Process.myPid()))) continue;
                try {
                    String name = IdeLinuxProject.read(new File(directory, "comm"), 16384).trim();
                    if (Arrays.asList("Xlorie", "Xwayland", "kwin_wayland", "gnome-shell", "Hyprland").contains(name))
                        throw new DisplayBusy();
                    if (name.startsWith("app_process") || name.startsWith("termux-x11")) {
                        String command = IdeLinuxProject.read(new File(directory, "cmdline"), 16384);
                        if (command.contains("com.termux.x11")) throw new DisplayBusy();
                    }
                } catch (DisplayBusy busy) { throw new IOException(context.getString(com.termux.ui.R.string.ide_linux_display_busy)); }
                catch (IOException disappearedOrInaccessible) { /* An unrelated process may exit or be hidden. */ }
            }
            DesktopOperationGate.reserveIdeRun(); owner = request;
        }
    }
    public static boolean owns(String request) {
        synchronized (DesktopOperationGate.LOCK) { return request != null && request.equals(owner); }
    }
    public static void release(String request) {
        synchronized (DesktopOperationGate.LOCK) {
            if (request != null && request.equals(owner)) { owner = null; DesktopOperationGate.releaseIdeRun(); }
        }
    }
    private static final class DisplayBusy extends Exception { }
}
