package com.termux.ui.desktop.api;

import java.io.IOException;

/** Serializes archive reservation with the desktop command submission boundary. */
public final class DesktopOperationGate {
    public static final Object LOCK = new Object();
    private static boolean archive;
    private static boolean ideRun;
    private DesktopOperationGate() {}

    public static void requireAvailable() throws IOException {
        if (archive) throw new IOException("desktop_archive_busy");
        if (ideRun) throw new IOException("Stop the IDE Linux program before starting a desktop.");
    }

    public static void reserveIdeRun() throws IOException {
        requireAvailable();
        ideRun = true;
    }

    public static void releaseIdeRun() { ideRun = false; }

    public static void reserveArchive() throws IOException {
        requireAvailable();
        archive = true;
    }

    public static void releaseArchive() { archive = false; }
    public static boolean isArchiveActive() { synchronized (LOCK) { return archive; } }
}
