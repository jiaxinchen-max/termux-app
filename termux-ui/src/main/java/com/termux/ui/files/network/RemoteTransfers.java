package com.termux.ui.files.network;

import java.io.*;
import java.util.*;

/** Streaming tree operations. A failed batch retains completed results; retries never merge. */
public final class RemoteTransfers {
    public static final class PartialUpload extends IOException {
        public final String path;

        PartialUpload(String path, IOException cause) {
            super("operation_failed_check_target", cause);
            this.path = path;
        }
    }

    public interface LocalGuard {
        void check(File file) throws IOException;

        boolean link(File file) throws IOException;
    }

    private final RemoteFileClient client;
    private final LocalGuard guard;
    private final RemoteFileClient.Progress progress;
    private final boolean consent;
    private final String task;

    public RemoteTransfers(
            RemoteFileClient client,
            LocalGuard guard,
            RemoteFileClient.Progress progress,
            boolean consent,
            String task) {
        this.client = client;
        this.guard = guard;
        this.progress = progress;
        this.consent = consent;
        this.task = task;
    }

    private void interrupted() throws IOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("cancelled");
    }

    public void upload(File source, String target) throws IOException {
        upload(source, target, 0);
    }

    private void upload(File source, String target, int depth) throws IOException {
        interrupted();
        guard.check(source);
        if (depth > 128) throw new IOException("directory_too_deep");
        if (guard.link(source)) throw new IOException("link_not_followed");
        if (client.stat(target) != null) throw new IOException("destination_exists");
        if (source.isDirectory()) {
            client.mkdir(target);
            File[] children = source.listFiles();
            if (children == null) throw new IOException("source_unreadable");
            for (File child : children)
                upload(child, RemotePath.child(target, child.getName()), depth + 1);
        } else if (source.isFile()) {
            String stage =
                    RemotePath.child(
                            RemotePath.parent(target),
                            ".network-" + task + "-" + UUID.randomUUID() + ".part");
            try (FileInputStream in = new FileInputStream(source)) {
                client.upload(stage, in, consent, progress);
                interrupted();
                client.rename(stage, target, consent);
            } catch (IOException e) {
                // Do not reconnect/replay after an uncertain server result. Report the owned stage
                // for inspection.
                throw new PartialUpload(stage, e);
            }
        } else throw new IOException("not_regular_file");
    }

    public void download(String source, File target) throws IOException {
        download(source, target, 0);
    }

    private void download(String source, File target, int depth) throws IOException {
        interrupted();
        guard.check(target);
        if (depth > 128) throw new IOException("directory_too_deep");
        if (target.exists() || guard.link(target)) throw new IOException("destination_exists");
        RemoteEntry entry = client.stat(source);
        if (entry == null) throw new IOException("source_missing");
        if (entry.link) throw new IOException("link_not_followed");
        if (entry.directory) {
            if (!target.mkdir()) throw new IOException("destination_exists");
            for (RemoteEntry child : client.list(source))
                download(child.path, new File(target, RemotePath.name(child.name)), depth + 1);
        } else {
            File stage =
                    new File(
                            target.getParentFile(),
                            ".network-" + task + "-" + UUID.randomUUID() + ".part");
            guard.check(stage);
            if (!stage.createNewFile()) throw new IOException("destination_exists");
            boolean published = false, claimed = false;
            try {
                try (FileOutputStream out = new FileOutputStream(stage)) {
                    client.download(source, out, progress);
                    out.getFD().sync();
                }
                interrupted();
                guard.check(target);
                if (guard.link(target) || !target.createNewFile())
                    throw new IOException("destination_exists");
                claimed = true;
                if (!stage.renameTo(target)) throw new IOException("publish_failed");
                published = true;
            } finally {
                if (!published) {
                    if (claimed) target.delete();
                    stage.delete();
                }
            }
        }
    }

    /** Never follows a link; encountering one stops and reports the partial operation. */
    public void delete(String source) throws IOException {
        client.checkMutable(source);
        delete(source, 0);
    }

    private void delete(String source, int depth) throws IOException {
        interrupted();
        if (depth > 128) throw new IOException("directory_too_deep");
        RemoteEntry entry = client.stat(source);
        if (entry == null) throw new IOException("source_missing");
        if (entry.link) throw new IOException("link_not_followed");
        if (entry.directory)
            for (RemoteEntry child : client.list(source)) delete(child.path, depth + 1);
        client.delete(source, entry.directory);
    }
}
