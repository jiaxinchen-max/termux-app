package com.termux.ui.ide;

import android.content.Context;
import com.termux.shared.termux.TermuxConstants;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** A bounded clangd request over the current native editor drafts. */
public final class IdeClangdNavigation {
    private static final int LIMIT = 24;
    private static final File CLANGD = new File(TermuxConstants.TERMUX_PREFIX_DIR_PATH, "bin/clangd");
    private final IdeClangdSession session;
    public IdeClangdNavigation() { this(null); }
    public IdeClangdNavigation(IdeNativeLanguageClient.LanguageSession owner) { session = owner == null ? null : owner.nativeCompletions(); }
    private volatile boolean cancelled;
    private volatile Process process;

    public enum Query {
        DEFINITION("textDocument/definition"), REFERENCES("textDocument/references"),
        COMPLETION("textDocument/completion");

        final String method;
        Query(String method) { this.method = method; }
    }

    public static final class Location {
        public final File file;
        public final String snapshot;
        public final int offset, line;

        Location(File file, String snapshot, int offset, int line) {
            this.file = file;
            this.snapshot = snapshot;
            this.offset = offset;
            this.line = line;
        }
    }

    public static boolean supports(File file) { return IdeSymbolOutline.nativeLanguage(file) != null; }
    static boolean installed() { return CLANGD.canExecute(); }
    public boolean isCancelled() { return cancelled; }

    public void cancel() {
        cancelled = true;
        Process child = process;
        if (child != null) child.destroy();
    }

    public List<Location> find(Context context, IdeDiagnosticsSnapshot receipt, int caret, Query query) throws Exception {
        return find(context, receipt, receipt.file, receipt.text, Collections.singletonList(caret), query, true).get(caret);
    }

    Map<Integer, List<Location>> definitions(Context context, IdeDiagnosticsSnapshot receipt, File file, String source,
                                             List<Integer> offsets) throws Exception {
        if (offsets.isEmpty()) return Collections.emptyMap();
        return find(context, receipt, file, source, offsets, Query.DEFINITION, true);
    }

    Map<Integer, List<Location>> macroDefinitions(Context context, IdeDiagnosticsSnapshot receipt, File file, String source,
                                                  List<Integer> offsets) throws Exception {
        if (offsets.isEmpty()) return Collections.emptyMap();
        return find(context, receipt, file, source, offsets, Query.DEFINITION, false);
    }

    private Map<Integer, List<Location>> find(Context context, IdeDiagnosticsSnapshot receipt, File sourceFile, String text,
                                               List<Integer> offsets, Query query, boolean useIndex) throws Exception {
        File root = receipt.project.getCanonicalFile();
        return request(context, receipt, sourceFile, text, offsets, query, useIndex,
            (response, drafts) -> locations(response, root, drafts));
    }

    JSONObject complete(Context context, IdeCompletionSnapshot input) throws Exception {
        IdeDiagnosticsSnapshot sources = input.sources;
        return request(context, sources, sources.file, sources.text, Collections.singletonList(input.offset),
            Query.COMPLETION, false, (response, drafts) -> completionItems(input, response)).get(input.offset);
    }

    private interface Decoder<T> {
        T decode(Object response, Map<File, String> drafts) throws Exception;
    }

    private <T> Map<Integer, T> request(Context context, IdeDiagnosticsSnapshot receipt, File sourceFile, String text,
            List<Integer> offsets, Query query, boolean useIndex, Decoder<T> decoder) throws Exception {
        if (session != null) {
            Map<Integer, Object> responses = session.request(context, receipt, sourceFile, text, offsets, query, useIndex, () -> cancelled);
            Map<File, String> overlays = drafts(receipt.project.getCanonicalFile(), receipt.documents()); overlays.put(sourceFile.getCanonicalFile(), text);
            Map<Integer, T> decoded = new LinkedHashMap<>();
            for (Map.Entry<Integer, Object> response : responses.entrySet()) decoded.put(response.getKey(), decoder.decode(response.getValue(), overlays));
            return decoded;
        }
        File root = receipt.project.getCanonicalFile();
        File active = sourceFile.getCanonicalFile();
        if (!inside(root, active) || !supports(active)) throw new IOException("Invalid native source file");
        IdeToolchain tools = new IdeToolchain(context);
        if (!installed()) throw new IOException(context.getString(com.termux.ui.R.string.ide_native_missing_clangd));
        Map<File, String> drafts = drafts(root, receipt.documents());
        drafts.put(active, text);
        File database = IdeNativeCompilationDatabase.find(context, tools, root, active);
        File privateDatabase = database == null ? null : copyDatabase(context, database);
        boolean backgroundIndex = useIndex && privateDatabase != null;
        List<String> command = new ArrayList<>(Arrays.asList(CLANGD.getPath(), "--log=error", "--enable-config=false",
            "--offset-encoding=utf-16", "-j=2", "--limit-results=" + LIMIT,
            backgroundIndex ? "--background-index" : "--background-index=false"));
        if (query == Query.COMPLETION) {
            command.add("--header-insertion=never");
            // A short-lived clangd process can otherwise answer before its preamble is ready.
            command.add("--completion-parse=always");
            command.add("--completion-style=detailed");
            command.add("--function-arg-placeholders=true");
        }
        if (privateDatabase != null) command.add("--compile-commands-dir=" + privateDatabase.getPath());
        File errorLog = File.createTempFile("ide-clangd-", ".log", context.getCacheDir());
        ProcessBuilder builder = new ProcessBuilder(command).directory(root).redirectError(errorLog);
        builder.environment().clear();
        builder.environment().putAll(tools.environment(context));
        Process child;
        try { check(); child = builder.start(); }
        catch (IOException failure) { errorLog.delete(); throw failure; }
        process = child;
        CountDownLatch indexed = new CountDownLatch(1);
        IdeToolingRpc rpc = new IdeToolingRpc(child.getInputStream(), child.getOutputStream(), new IdeToolingRpc.Client() {
            public Object request(String method, Object params) {
                if (method.equals("window/workDoneProgress/create")) return null;
                throw new IllegalArgumentException(method);
            }
            public void notification(String method, Object params) {
                if (!method.equals("$/progress") || !(params instanceof JSONObject)) return;
                JSONObject progress = (JSONObject) params;
                JSONObject value = progress.optJSONObject("value");
                if (progress.optString("token").equals("backgroundIndexProgress") && value != null
                        && value.optString("kind").equals("end")) indexed.countDown();
            }
        });
        try {
            check();
            JSONObject capabilities = new JSONObject()
                .put("general", new JSONObject().put("positionEncodings", new JSONArray().put("utf-16")))
                .put("window", new JSONObject().put("workDoneProgress", true));
            if (query == Query.COMPLETION) capabilities.put("textDocument", new JSONObject()
                .put("completion", new JSONObject().put("completionItem", new JSONObject().put("snippetSupport", true))));
            JSONObject initialize = new JSONObject().put("processId", android.os.Process.myPid())
                .put("rootUri", uri(root)).put("capabilities", capabilities);
            JSONArray fallback = IdeAlgorithmLanguage.nativeFallbackFlags(root, active);
            if (fallback != null) initialize.put("initializationOptions", new JSONObject().put("fallbackFlags", fallback));
            rpc.call("initialize", initialize, 8);
            rpc.notifyServer("initialized", new JSONObject());
            for (Map.Entry<File, String> entry : drafts.entrySet()) {
                check();
                File file = entry.getKey();
                rpc.notifyServer("textDocument/didOpen", new JSONObject().put("textDocument", new JSONObject()
                    .put("uri", uri(file)).put("languageId", IdeSymbolOutline.nativeLanguage(file))
                    .put("version", 1).put("text", entry.getValue())));
            }
            // Wait for the in-memory index of other dirty tabs before using locations in those tabs.
            // A background index shard can still point to the on-disk columns for the same symbol.
            for (File file : drafts.keySet()) {
                if (useIndex && !file.equals(active) && receipt.hasDraft(file)) {
                    check();
                    rpc.call("textDocument/documentSymbol", new JSONObject()
                        .put("textDocument", new JSONObject().put("uri", uri(file))), 4);
                }
            }
            Map<Integer, Object> responses = new LinkedHashMap<>();
            for (int offset : offsets) {
                check();
                // Cold C++ standard-library preambles can exceed eight seconds on a device.
                responses.put(offset, query(rpc, query, active, text, offset, query == Query.COMPLETION ? 30 : 8));
            }
            if (backgroundIndex) {
                indexed.await(2500, TimeUnit.MILLISECONDS);
                for (Map.Entry<Integer, Object> entry : responses.entrySet()) {
                    check();
                    Object withIndex = query(rpc, query, active, text, entry.getKey(), 4);
                    if (withIndex instanceof JSONObject || withIndex instanceof JSONArray && ((JSONArray) withIndex).length() > 0)
                        entry.setValue(withIndex);
                }
            }
            check();
            Map<Integer, T> result = new LinkedHashMap<>();
            for (Map.Entry<Integer, Object> response : responses.entrySet())
                result.put(response.getKey(), decoder.decode(response.getValue(), drafts));
            rpc.call("shutdown", null, 2);
            rpc.notifyServer("exit", null);
            return result;
        } catch (Exception failure) {
            if (!cancelled && errorLog.length() > 0) {
                try (java.io.RandomAccessFile log = new java.io.RandomAccessFile(errorLog, "r")) {
                    int count = (int)Math.min(4096, log.length());
                    byte[] tail = new byte[count]; log.seek(log.length() - count); log.readFully(tail);
                    throw new IOException("Clangd: " + new String(tail, StandardCharsets.UTF_8).trim(), failure);
                }
            }
            throw failure;
        } finally {
            try {
                if (!child.waitFor(1, TimeUnit.SECONDS)) {
                    child.destroyForcibly();
                    child.waitFor(1, TimeUnit.SECONDS);
                }
            } catch (InterruptedException interrupted) {
                child.destroyForcibly();
                Thread.currentThread().interrupt();
            } finally {
                process = null;
                try { rpc.close(); } catch (IOException ignored) { }
                errorLog.delete();
            }
        }
    }

    static JSONObject completionItems(IdeCompletionSnapshot input, Object response) throws Exception {
        JSONArray items = response instanceof JSONObject ? ((JSONObject) response).optJSONArray("items")
            : response instanceof JSONArray ? (JSONArray) response : null;
        JSONArray candidates = new JSONArray();
        java.util.Set<String> seen = new java.util.HashSet<>();
        String text = input.sources.text;
        String prefix = text.substring(input.start, input.offset);
        for (int i = 0; items != null && i < Math.min(LIMIT, items.length()); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null) continue;
            int format = item.optInt("insertTextFormat", 1);
            if (format != 1 && format != 2) continue;
            JSONObject edit = item.optJSONObject("textEdit");
            String insertion = item.optString("insertText");
            if (edit != null) {
                JSONObject range = edit.optJSONObject("range");
                if (range == null) continue;
                int start = offset(text, range.optJSONObject("start")), end = offset(text, range.optJSONObject("end"));
                if (start != input.start || end < input.offset || end > input.end) continue;
                insertion = edit.optString("newText");
            }
            int nameEnd = 0;
            while (nameEnd < insertion.length() && Character.isJavaIdentifierPart(insertion.codePointAt(nameEnd)))
                nameEnd += Character.charCount(insertion.codePointAt(nameEnd));
            String name = insertion.substring(0, nameEnd);
            if (!name.matches("[\\p{L}_][\\p{L}\\p{N}_]{0,255}") || !name.startsWith(prefix)
                    || (long)text.length() - (input.end - input.start) + name.length() > IdeEditorBuffer.MAX_LENGTH) continue;
            String suffix = insertion.substring(nameEnd);
            IdeCompletionCall call = format == 2 || suffix.equals("()") ? IdeCompletionCall.clangd(suffix) : null;
            if (call == null && !suffix.isEmpty()) continue;
            String signature = item.optString("label").trim();
            String type = item.optString("detail").trim();
            if (!seen.add(call == null ? name : name + "\n" + signature + "\n" + type + "\n" + suffix)) continue;
            String detail = signature.equals(name) ? type : signature + (type.isEmpty() ? "" : " · " + type);
            JSONObject candidate = new JSONObject().put("name", name).put("detail", detail.substring(0, Math.min(320, detail.length())));
            if (call != null) candidate.put("typeArguments", new JSONArray(call.typeArguments))
                .put("callArguments", new JSONArray(call.arguments))
                .put("kind", "METHOD");
            candidates.put(candidate);
        }
        return new JSONObject().put("completions", candidates);
    }

    private static Object query(IdeToolingRpc rpc, Query query, File active, String text, int offset, int timeout)
            throws Exception {
        JSONObject params = new JSONObject().put("textDocument", new JSONObject().put("uri", uri(active)))
            .put("position", position(text, offset));
        if (query == Query.REFERENCES) params.put("context", new JSONObject().put("includeDeclaration", false));
        return rpc.call(query.method, params, timeout);
    }

    private void check() throws InterruptedException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    static Map<File, String> drafts(File root, JSONArray documents) throws Exception {
        Map<File, String> result = new LinkedHashMap<>();
        for (int i = 0; i < documents.length(); i++) {
            JSONObject document = documents.getJSONObject(i);
            File source = new File(document.getString("file")).getCanonicalFile();
            if (supports(source) && inside(root, source)) result.put(source, document.getString("text"));
        }
        return result;
    }

    static File copyDatabase(Context context, File database) throws Exception {
        // clangd stores index shards next to the database. Keep its cache outside the project.
        String hash = IdeModelFingerprint.hex(MessageDigest.getInstance("SHA-256")
            .digest(database.getPath().getBytes(StandardCharsets.UTF_8)));
        File directory = new File(context.getCacheDir(), "ide-clangd/" + hash);
        if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) throw new IOException("Cannot prepare clangd cache");
        File target = new File(directory, "compile_commands.json");
        byte[] contents;
        try (FileInputStream input = new FileInputStream(database)) {
            java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = input.read(buffer)) >= 0;) {
                if (data.size() + n > IdeNativeCompilationDatabase.MAX_BYTES) throw new IOException("Compilation database is too large");
                data.write(buffer, 0, n);
            }
            contents = data.toByteArray();
        }
        if (target.length() == contents.length && target.isFile() && Arrays.equals(contents, Files.readAllBytes(target.toPath()))) return directory;
        File temporary = File.createTempFile("commands-", ".json", directory);
        try {
            Files.write(temporary.toPath(), contents);
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally { Files.deleteIfExists(temporary.toPath()); }
        return directory;
    }

    private static List<Location> locations(Object response, File root, Map<File, String> drafts) throws Exception {
        JSONArray values = response instanceof JSONArray ? (JSONArray) response
            : response instanceof JSONObject ? new JSONArray().put(response) : null;
        if (values == null) return Collections.emptyList();
        Map<String, Location> results = new LinkedHashMap<>();
        for (int i = 0; i < Math.min(LIMIT, values.length()); i++) {
            JSONObject value = values.optJSONObject(i);
            if (value == null) continue;
            boolean link = value.has("targetUri");
            URI uri = new URI(value.optString(link ? "targetUri" : "uri"));
            if (!"file".equals(uri.getScheme()) || uri.getAuthority() != null) continue;
            File file = new File(uri).getCanonicalFile();
            if (!inside(root, file) || !supports(file)) continue;
            JSONObject range = value.optJSONObject(link ? "targetSelectionRange" : "range");
            JSONObject start = range == null ? null : range.optJSONObject("start");
            if (start == null) continue;
            String snapshot = drafts.get(file);
            if (snapshot == null) {
                if (!file.isFile() || file.length() > IdeEditorBuffer.MAX_LENGTH) continue;
                byte[] bytes = Files.readAllBytes(file.toPath());
                if (bytes.length > IdeEditorBuffer.MAX_LENGTH) continue;
                snapshot = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            }
            int line = start.optInt("line", -1), offset = offset(snapshot, line, start.optInt("character", -1));
            if (offset >= 0) results.put(file.getPath() + ':' + offset, new Location(file, snapshot, offset, line));
        }
        return new ArrayList<>(results.values());
    }

    static JSONObject position(String text, int offset) throws Exception {
        int line = 0, start = 0;
        for (int i = 0; i < offset; i++) {
            char ch = text.charAt(i);
            if (ch == '\r' && i + 1 < offset && text.charAt(i + 1) == '\n') i++;
            if (ch == '\r' || ch == '\n') { line++; start = i + 1; }
        }
        return new JSONObject().put("line", line).put("character", offset - start);
    }

    private static int offset(String text, int line, int column) {
        if (line < 0 || column < 0) return -1;
        int cursor = 0;
        for (int row = 0; row < line; row++) {
            while (cursor < text.length() && text.charAt(cursor) != '\n' && text.charAt(cursor) != '\r') cursor++;
            if (cursor == text.length()) return -1;
            if (text.charAt(cursor++) == '\r' && cursor < text.length() && text.charAt(cursor) == '\n') cursor++;
        }
        int limit = cursor;
        while (limit < text.length() && text.charAt(limit) != '\n' && text.charAt(limit) != '\r') limit++;
        return column <= limit - cursor ? cursor + column : -1;
    }
    private static int offset(String text, JSONObject position) {
        return position == null ? -1 : offset(text, position.optInt("line", -1), position.optInt("character", -1));
    }

    static String uri(File file) { return file.toURI().toASCIIString().replaceFirst("^file:/([^/])", "file:///$1"); }
    static boolean inside(File root, File file) { return file.getPath().startsWith(root.getPath() + File.separator); }
}
