package com.termux.ui.components.offline;

import com.termux.ui.runtime.RuntimeBackupSharedStorage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;

/** A borrowed, read-only source. Its path must never be used as a cleanup target. */
public final class OfflineBundleSource {
    private OfflineBundleSource() { }

    public static File readable(File sharedRoot, File source, long limit) throws IOException {
        try {
            if (source == null) throw new IOException("offline_source_unreadable_reselect");
            File file = source.getCanonicalFile();
            if (!RuntimeBackupSharedStorage.isWithin(sharedRoot, file) ||
                    !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) || !file.canRead())
                throw new IOException("offline_source_unreadable_reselect");
            if (file.length() < 6 || file.length() > limit) throw new IOException("offline_archive_limit");
            return file;
        } catch (SecurityException error) { throw new IOException("offline_source_unreadable_reselect"); }
    }

    static File capture(File sharedRoot, File source, long limit, OfflineBundleStore.Job job) throws IOException {
        File file = readable(sharedRoot, source, limit);
        job.sourcePath = file.getPath(); job.sourceBytes = file.length(); job.sourceModified = file.lastModified();
        return file;
    }

    static File verify(File sharedRoot, long limit, OfflineBundleStore.Job job) throws IOException {
        File file;
        try { file = readable(sharedRoot, job.sourcePath.isEmpty() ? null : new File(job.sourcePath), limit); }
        catch (IOException error) {
            if ("offline_archive_limit".equals(error.getMessage())) throw new IOException("offline_source_changed_reselect");
            throw error;
        }
        if (!file.getPath().equals(job.sourcePath) || file.length() != job.sourceBytes || file.lastModified() != job.sourceModified)
            throw new IOException("offline_source_changed_reselect");
        return file;
    }
}
