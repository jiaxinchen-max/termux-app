package com.termux.ui.ide;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Ephemeral per-job progress. Never participates in task state or the persistent log cursor. */
public final class IdeInstallProgress {
    private static final int LIMIT = 512;
    // Activity readers and service writers use separate instances in the same process.
    // Older AtomicFile implementations restore .bak during openRead(), so serialize I/O too.
    private static final Object DISK_LOCK = new Object();
    private final AtomicFile file;
    private long lastWrite;
    private String previous = "";

    public IdeInstallProgress(File directory) { file = new AtomicFile(new File(directory, "progress.txt")); }

    public synchronized void update(String value) throws IOException {
        String text = value.replaceAll("[\\p{Cntrl}&&[^\\t]]", " ").trim();
        if (text.length() > LIMIT) text = text.substring(0, LIMIT);
        long now = android.os.SystemClock.uptimeMillis();
        if (text.equals(previous) || lastWrite != 0 && now - lastWrite < 200) return;
        synchronized (DISK_LOCK) {
            FileOutputStream output = null;
            try {
                output = file.startWrite();
                output.write(text.getBytes(StandardCharsets.UTF_8));
                file.finishWrite(output);
                previous = text; lastWrite = now;
            } catch (IOException error) { file.failWrite(output); throw error; }
        }
    }

    public synchronized void clear() {
        synchronized (DISK_LOCK) { file.delete(); }
        previous = ""; lastWrite = 0;
    }

    public static String read(File directory) {
        synchronized (DISK_LOCK) { return readLocked(directory); }
    }

    private static String readLocked(File directory) {
        AtomicFile file = new AtomicFile(new File(directory, "progress.txt"));
        try (InputStream input = file.openRead()) {
            byte[] bytes = new byte[LIMIT * 4 + 1];
            int count = 0, n;
            while (count < bytes.length && (n = input.read(bytes, count, bytes.length - count)) > 0) count += n;
            if (count == bytes.length) return "";
            return new String(bytes, 0, count, StandardCharsets.UTF_8).trim();
        } catch (IOException ignored) { return ""; }
    }

    /** Only recognized progress meters are collapsed; diagnostics containing percentages survive. */
    static void collect(InputStream input, IdeToolingLog log, IdeInstallProgress progress) throws IOException {
        Pattern meter = Pattern.compile("(?i)^(?:\\[[= >.\\-]*\\]\\s*|(?:Downloading|Installing|Unzipping|Computing updates|Loading local repository|Fetching remote repository|Progress:|\\(Reading database)[^%]*?)\\d+(?:\\.\\d+)?%.*$");
        Reader reader = new InputStreamReader(input, StandardCharsets.UTF_8);
        char[] buffer = new char[2048];
        StringBuilder line = new StringBuilder();
        boolean afterCr = false, overflow = false;
        for (int n; (n = reader.read(buffer)) != -1;) {
            for (int i = 0; i < n; i++) {
                char c = buffer[i];
                if (c == '\n' && afterCr) { afterCr = false; continue; }
                afterCr = c == '\r';
                if (c == '\r' || c == '\n') {
                    emit(line.toString(), !overflow && meter.matcher(line.toString().trim()).matches(), log, progress);
                    line.setLength(0); overflow = false;
                } else {
                    line.append(c);
                    // Bound even a broken tool's unbounded unterminated output. Preserve its diagnostics.
                    if (line.length() >= 4096 && !Character.isHighSurrogate(c)) {
                        emit(line.toString(), false, log, progress); line.setLength(0); overflow = true;
                    }
                }
            }
        }
        if (line.length() > 0) emit(line.toString(), !overflow && meter.matcher(line.toString().trim()).matches(), log, progress);
    }

    private static void emit(String text, boolean meter, IdeToolingLog log, IdeInstallProgress progress) throws IOException {
        if (meter) progress.update(text);
        else if (!text.isEmpty()) {
            byte[] bytes = (text + "\n").getBytes(StandardCharsets.UTF_8);
            log.write(bytes, bytes.length);
        }
    }
}
