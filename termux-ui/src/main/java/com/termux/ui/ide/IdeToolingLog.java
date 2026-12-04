package com.termux.ui.ide;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Two bounded files shared by RPC output and stderr. */
final class IdeToolingLog implements Closeable {
    private final File directory;
    private OutputStream output;
    private long size;
    private boolean closed;
    IdeToolingLog(File directory) throws IOException {
        this.directory = directory;
        File current = new File(directory, "output.log");
        size = current.length(); output = new FileOutputStream(current, true);
    }
    void notification(String method, Object params) throws IOException {
        if (!"client/logOutput".equals(method) && !"client/logMessage".equals(method)) return;
        // RPC params are already decoded. Serializing them here escapes paths and newlines again.
        if (params instanceof JSONArray) {
            JSONArray arguments = (JSONArray) params;
            if (arguments.length() != 1) return;
            params = arguments.opt(0);
        }
        String text;
        if ("client/logOutput".equals(method)) {
            if (!(params instanceof String)) return;
            text = (String) params;
        } else {
            if (!(params instanceof JSONObject)) return;
            JSONObject message = (JSONObject) params;
            Object body = message.opt("message");
            if (!(body instanceof String)) return;
            Object level = message.opt("level"), tag = message.opt("tag");
            String prefix = level instanceof String ? (String) level : "";
            if (tag instanceof String && !((String) tag).isEmpty()) {
                prefix += (prefix.isEmpty() ? "" : "/") + tag;
            }
            text = (prefix.isEmpty() ? "" : prefix + ": ") + body;
        }
        if (!text.endsWith("\n") && !text.endsWith("\r")) text += "\n";
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        write(bytes, bytes.length);
    }
    synchronized void write(byte[] bytes, int length) throws IOException {
        if (closed) return;
        if (size + length > 2 * 1024 * 1024) {
            output.close();
            File previous = new File(directory, "output.previous.log"), current = new File(directory, "output.log");
            if (previous.exists() && !previous.delete()) throw new IOException("Cannot rotate tooling log");
            if (!current.renameTo(previous)) throw new IOException("Cannot rotate tooling log");
            output = new FileOutputStream(current); size = 0;
        }
        // A single protocol log notification may itself be larger than the log budget.
        int count = Math.min(length, 2 * 1024 * 1024);
        output.write(bytes, length - count, count); output.flush(); size += count;
    }
    @Override public synchronized void close() throws IOException { closed = true; output.close(); }
}
