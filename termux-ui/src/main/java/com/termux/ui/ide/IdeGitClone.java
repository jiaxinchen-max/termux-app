package com.termux.ui.ide;

import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.regex.*;

/** Git argument policy and a hidden checkout which becomes visible only after successful cloning. */
public final class IdeGitClone {
    private static final Pattern SCP = Pattern.compile("(?:([A-Za-z_][A-Za-z0-9._-]*)@)?([A-Za-z0-9][A-Za-z0-9.-]*):(.+)");
    public static String remote(String input) throws IOException {
        if (input == null || input.isEmpty() || input.length() > 2048 || !input.equals(input.trim())) throw new IOException("Invalid repository address");
        java.nio.charset.StandardCharsets.UTF_8.newEncoder().encode(java.nio.CharBuffer.wrap(input));
        for (int i = 0; i < input.length(); i++) if (Character.isISOControl(input.charAt(i)) || input.charAt(i) == '\\')
            throw new IOException("Invalid repository address");
        if (!input.contains("://")) {
            Matcher scp = SCP.matcher(input);
            if (!scp.matches() || scp.group(3).isEmpty() || scp.group(3).contains(":")) throw new IOException("Use an HTTP(S) or SSH repository address");
            return input;
        }
        try {
            URI uri = new URI(input);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            boolean ssh = "ssh".equals(scheme);
            if (!ssh && !"http".equals(scheme) && !"https".equals(scheme)) throw new IOException("Use an HTTP(S) or SSH repository address");
            if (uri.isOpaque() || uri.getHost() == null || uri.getHost().isEmpty() || uri.getRawQuery() != null || uri.getRawFragment() != null
                || uri.getPort() == 0 || uri.getPort() > 65535 || uri.getPort() < -1 || uri.getPath() == null || uri.getPath().equals("/") || uri.getPath().isEmpty())
                throw new IOException("Invalid repository address");
            String user = uri.getUserInfo();
            if (user != null && (!ssh || !user.matches("[A-Za-z_][A-Za-z0-9._-]*"))) throw new IOException("Use SSH keys instead of credentials in the address");
            for (int i = 0; i < uri.getPath().length(); i++) if (Character.isISOControl(uri.getPath().charAt(i))) throw new IOException("Invalid repository path");
            return scheme + input.substring(input.indexOf(':'));
        } catch (URISyntaxException malformed) { throw new IOException("Invalid repository address"); }
    }
    public static File target(IdeWorkspace workspace, String name) throws IOException {
        File target = workspace.project(name), raw = new File(workspace.root, name);
        if (!target.equals(raw) || Files.exists(raw.toPath(), LinkOption.NOFOLLOW_LINKS)) throw new IOException("Project name already exists");
        return target;
    }
    public static final class Plan {
        public final File target, staging, checkout;
        public final String remote;
        private final IdeWorkspace workspace;
        private Plan(IdeWorkspace workspace, File target, String remote, File staging) {
            this.workspace = workspace; this.target = target; this.remote = remote; this.staging = staging;
            checkout = new File(staging, "repository");
        }
        public List<String> command(File git, File emptyTemplate) {
            return Arrays.asList(git.getPath(), "-c", "core.hooksPath=/dev/null", "-c", "credential.helper=",
                "clone", "--progress", "--no-recurse-submodules", "--template=" + emptyTemplate.getPath(), "--", remote, checkout.getPath());
        }
        public File publish() throws IOException {
            if (!staging.equals(staging.getCanonicalFile()) || !checkout.equals(checkout.getCanonicalFile())
                || !Files.isDirectory(checkout.toPath(), LinkOption.NOFOLLOW_LINKS)
                || !Files.isDirectory(new File(checkout, ".git").toPath(), LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(new File(checkout, ".git/HEAD").toPath(), LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Clone checkout is incomplete");
            target(workspace, target.getName());
            Files.move(checkout.toPath(), target.toPath()); // No REPLACE_EXISTING.
            return target;
        }
        public void cleanup() throws IOException { discard(workspace, staging.getName()); }
    }
    public static Plan begin(IdeWorkspace workspace, String name, String address) throws IOException {
        String remote = remote(address); File target = target(workspace, name);
        File staging = new File(workspace.root, ".clone-" + UUID.randomUUID());
        Files.createDirectory(staging.toPath()); return new Plan(workspace, target, remote, staging);
    }
    /** Remove only this reserved staging name, without traversing any links in the checkout. */
    public static void discard(IdeWorkspace workspace, String name) throws IOException {
        if (name == null || !name.matches("\\.clone-[0-9a-f-]{36}") || !workspace.root.equals(workspace.root.getCanonicalFile()))
            throw new IOException("Invalid clone staging directory");
        File staging = new File(workspace.root, name);
        if (!Files.exists(staging.toPath(), LinkOption.NOFOLLOW_LINKS)) return;
        final int[] visited = {0};
        Files.walkFileTree(staging.toPath(), new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult preVisitDirectory(Path path, BasicFileAttributes attributes) throws IOException {
                if (++visited[0] > 200000 || staging.toPath().relativize(path).getNameCount() > 128) throw new IOException("Clone cleanup exceeds limits");
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path path, BasicFileAttributes attributes) throws IOException {
                if (++visited[0] > 200000) throw new IOException("Clone cleanup exceeds limits");
                Files.delete(path); return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path path, IOException failure) throws IOException {
                if (failure != null) throw failure; Files.delete(path); return FileVisitResult.CONTINUE;
            }
        });
    }
    public static String script(File git) { return "set -eu\nexec " + IdeToolchain.quote(git.getPath()) + " \"$@\"\n"; }
    /** Per-process libcurl DNS cache entry; the URL/SNI/certificate hostname stays unchanged. */
    public static String curlResolve(String remote, InetAddress[] addresses) throws IOException {
        if (!remote.startsWith("http://") && !remote.startsWith("https://")) return null;
        try {
            URI uri = new URI(remote); String host = uri.getHost();
            if (host == null || host.contains(":") || addresses.length == 0) return null;
            int port = uri.getPort() < 0 ? ("https".equals(uri.getScheme()) ? 443 : 80) : uri.getPort();
            StringJoiner values = new StringJoiner(",");
            for (int i = 0; i < Math.min(addresses.length, 8); i++) {
                String address = addresses[i].getHostAddress(); values.add(address.contains(":") ? "[" + address + "]" : address);
            }
            return host + ":" + port + ":" + values;
        } catch (URISyntaxException invalid) { throw new IOException("Invalid repository address"); }
    }
    public static void environment(Map<String, String> environment, File ssh) {
        environment.keySet().removeIf(key -> key.startsWith("GIT_") || key.startsWith("GCM_") || key.equals("SSH_ASKPASS"));
        environment.put("GIT_TERMINAL_PROMPT", "0"); environment.put("GIT_ASKPASS", "/system/bin/false");
        environment.put("SSH_ASKPASS", "/system/bin/false");
        environment.put("GIT_CONFIG_NOSYSTEM", "1"); environment.put("GIT_CONFIG_SYSTEM", "/dev/null");
        environment.put("GIT_CONFIG_GLOBAL", "/dev/null"); environment.put("GIT_ALLOW_PROTOCOL", "http:https:ssh");
        environment.put("GIT_SSH_COMMAND", IdeToolchain.quote(ssh.getPath())
            + " -oBatchMode=yes -oStrictHostKeyChecking=yes -oControlMaster=no -oControlPath=none");
    }
    private IdeGitClone() { }
}
