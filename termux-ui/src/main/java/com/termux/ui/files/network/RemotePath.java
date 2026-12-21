package com.termux.ui.files.network;

import java.io.IOException;

/** Protocol paths, never local java.io.File paths. Server names are untrusted. */
public final class RemotePath {
    private RemotePath() {}

    public static String normalize(String value) throws IOException {
        if (value == null || !value.startsWith("/") || value.indexOf('\\') >= 0)
            throw new IOException("invalid_path");
        StringBuilder out = new StringBuilder();
        for (String part : value.split("/", -1)) {
            if (part.isEmpty()) continue;
            name(part);
            out.append('/').append(part);
        }
        return out.length() == 0 ? "/" : out.toString();
    }

    public static String name(String value) throws IOException {
        if (value == null
                || value.trim().isEmpty()
                || value.equals(".")
                || value.equals("..")
                || value.indexOf('/') >= 0
                || value.indexOf('\\') >= 0) throw new IOException("invalid_name");
        for (int i = 0; i < value.length(); i++)
            if (Character.isISOControl(value.charAt(i))) throw new IOException("invalid_name");
        return value;
    }

    public static String child(String parent, String name) throws IOException {
        name(name);
        return normalize(parent) + ("/".equals(normalize(parent)) ? "" : "/") + name;
    }

    public static boolean within(String root, String path) {
        return root.equals("/") || path.equals(root) || path.startsWith(root + "/");
    }

    public static String scoped(String root, String path) throws IOException {
        String value = normalize(path);
        if (!within(normalize(root), value)) throw new IOException("outside_root");
        return value;
    }

    public static String parent(String path) throws IOException {
        String p = normalize(path);
        int slash = p.lastIndexOf('/');
        return slash <= 0 ? "/" : p.substring(0, slash);
    }

    public static String basename(String path) throws IOException {
        String p = normalize(path);
        return p.substring(p.lastIndexOf('/') + 1);
    }
}
