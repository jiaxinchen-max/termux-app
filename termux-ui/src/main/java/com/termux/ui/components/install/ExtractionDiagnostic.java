package com.termux.ui.components.install;

import java.io.IOException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Set;

/** Bounded public diagnostics. Never persist arbitrary exception text or host paths. */
final class ExtractionDiagnostic {
    private ExtractionDiagnostic() { }

    static ComponentInstallException failure(String phase, String entry, IOException error) {
        String category = "io_error";
        String causeType = "IOException";
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
        Throwable current = error;
        for (int depth = 0; current != null && depth < 8 && seen.add(current); depth++, current = current.getCause()) {
            String message = String.valueOf(current.getMessage()).toLowerCase(Locale.ROOT);
            String type = current.getClass().getSimpleName();
            if (type.matches("[A-Za-z0-9_]{1,64}")) causeType = type;
            if (message.contains("enospc") || message.contains("no space left")) { category = "no_space"; break; }
            if (message.contains("eacces") || message.contains("eperm") || message.contains("permission denied")) {
                category = "permission_denied"; break;
            }
            if (message.contains("erofs") || message.contains("read-only file system")) { category = "read_only"; break; }
            if (type.equals("CorruptedInputException") || type.equals("EOFException") || type.equals("ZipException")) {
                category = "corrupt_or_truncated";
            } else if (type.equals("UnsupportedOptionsException")) category = "unsupported_compression";
        }
        return new ComponentInstallException("extract_" + category,
            "Unable to extract component: " + category + "; phase=" + phase + "; entry=" + safeEntry(entry) + "; cause=" + causeType, error);
    }

    private static String safeEntry(String entry) {
        if (entry == null || entry.startsWith("/") || entry.startsWith("\\") || entry.contains(":")
            || entry.contains("..")) return "<archive>";
        // Only an archive-relative path, restricted even when the package is untrusted.
        String result = entry.replaceAll("[^A-Za-z0-9_./+ -]", "?");
        return result.length() <= 160 ? result : result.substring(0, 157) + "...";
    }
}
