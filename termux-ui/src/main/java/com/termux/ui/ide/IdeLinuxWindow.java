package com.termux.ui.ide;

import java.io.File;
import java.io.IOException;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Geometry shared by the display host and the private Linux runner. All sizes are X pixels. */
public final class IdeLinuxWindow {
    public static final String DEFAULT_SIZE = "640x480";
    public static final String GEOMETRY_FILE = "linux-window.size";
    public static final int MAX_DIMENSION = 4096;
    private static final Pattern SIZE = Pattern.compile("([1-9][0-9]{0,3})x([1-9][0-9]{0,3})");

    private IdeLinuxWindow() { }

    public static int[] parse(String value) {
        if (value == null) return null;
        Matcher match = SIZE.matcher(value.trim());
        if (!match.matches()) return null;
        int width = Integer.parseInt(match.group(1)), height = Integer.parseInt(match.group(2));
        return width <= MAX_DIMENSION && height <= MAX_DIMENSION ? new int[]{width, height} : null;
    }

    public static String read(File job) throws IOException {
        File geometry = new File(job, GEOMETRY_FILE);
        if (!geometry.isFile() || geometry.length() > 32) return null;
        byte[] bytes = new byte[33];
        int length = 0;
        try (FileInputStream input = new FileInputStream(geometry)) {
            for (int count; length < bytes.length && (count = input.read(bytes, length, bytes.length - length)) != -1;)
                length += count;
        }
        if (length > 32) return null;
        String value = new String(bytes, 0, length, StandardCharsets.US_ASCII).trim();
        return parse(value) == null ? null : value;
    }

    /** Scale down to the available content box, never distort or exceed its bounds. */
    public static int[] fit(int width, int height, int availableWidth, int availableHeight) {
        if (width < 1 || height < 1 || availableWidth < 1 || availableHeight < 1)
            throw new IllegalArgumentException("Invalid Linux window bounds");
        double scale = Math.min(1d, Math.min((double) availableWidth / width, (double) availableHeight / height));
        return new int[]{Math.max(1, (int) Math.floor(width * scale)), Math.max(1, (int) Math.floor(height * scale))};
    }
}
