package com.termux.ui.ide;

import android.content.Context;
import com.termux.shared.termux.TermuxConstants;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** Adapts Universal Ctags' per-file JSON output to the editor's UTF-16 positions. */
final class IdeSymbolOutline {
    private static final int MAX_TAGS = 4000;
    private static final File CTAGS = new File(TermuxConstants.TERMUX_PREFIX_DIR_PATH, "bin/ctags");

    private enum Language {
        JAVA(".java", "."), C(".c", "::"), CPP(".cpp", "::");

        final String suffix, separator;
        Language(String suffix, String separator) { this.suffix = suffix; this.separator = separator; }
    }

    static final class Row {
        final String label, kind;
        final int offset, depth;

        Row(String label, String kind, int offset, int depth) {
            this.label = label;
            this.kind = kind;
            this.offset = offset;
            this.depth = depth;
        }
    }

    static final class Symbol {
        final String name, signature, kind, scope, scopeKind;
        final int offset;
        final boolean fileLocal;

        Symbol(JSONObject tag, int offset) {
            name = tag.optString("name");
            signature = tag.optString("signature");
            kind = tag.optString("kind");
            scope = tag.optString("scope");
            scopeKind = tag.optString("scopeKind");
            fileLocal = tag.optBoolean("file");
            this.offset = offset;
        }

        String key(String separator) { return scope.isEmpty() ? name : scope + separator + name; }
    }

    private static final class Node {
        final Symbol symbol;
        final String label, kind;
        final List<Node> children = new ArrayList<>();

        Node(Symbol symbol) {
            this.symbol = symbol;
            label = symbol.name + symbol.signature;
            kind = symbol.kind;
        }

        Node(String label, String kind) {
            symbol = null;
            this.label = label;
            this.kind = kind;
        }
    }

    static boolean supported(File file) { return file != null && language(file) != null; }
    static boolean installed() { return CTAGS.canExecute(); }

    static String nativeLanguage(File file) {
        Language language = file == null ? null : language(file);
        if (language == Language.C) return "c";
        if (language == Language.CPP) return "cpp";
        return null;
    }

    private static Language language(File file) {
        String name = file.getName();
        if (name.endsWith(".C") || name.endsWith(".H")) return Language.CPP;
        int dot = name.lastIndexOf('.');
        if (dot < 0) return null;
        switch (name.substring(dot + 1).toLowerCase(Locale.ROOT)) {
            case "java": return Language.JAVA;
            case "c": return Language.C;
            case "cc": case "cpp": case "cxx": case "c++": case "h": case "hh":
            case "hpp": case "hxx": case "h++": case "ipp": case "tpp": return Language.CPP;
            default: return null;
        }
    }

    static List<Row> scan(Context context, File file, String text) throws Exception {
        List<Symbol> symbols = scanSymbols(context, file, text);
        symbols.removeIf(symbol -> "package".equals(symbol.kind));
        return tree(symbols, language(file).separator);
    }

    static List<Symbol> scanSymbols(Context context, File file, String text) throws Exception {
        Language language = language(file);
        if (language == null || text.length() > IdeEditorBuffer.MAX_LENGTH) throw new IOException("Invalid outline input");
        File draft = File.createTempFile("ide-outline-", language.suffix, context.getCacheDir());
        File output = null;
        try {
            output = File.createTempFile("ide-outline-", ".jsonl", context.getCacheDir());
            // Keep the original offsets for jumps and give ctags consistent line separators.
            Files.write(draft.toPath(), text.replace("\r\n", "\n").replace('\r', '\n').getBytes(StandardCharsets.UTF_8));
            ProcessBuilder builder = new ProcessBuilder(CTAGS.getPath(), "--options=NONE", "--output-format=json",
                "--fields=+nKsS", "--sort=no", "--kinds-C=+p", "--kinds-C++=+p", "-f", "-", draft.getPath())
                .directory(context.getCacheDir()).redirectOutput(output).redirectError(new File("/dev/null"));
            builder.environment().clear();
            builder.environment().putAll(new IdeToolchain(context).environment(context));
            builder.environment().put("TMPDIR", context.getCacheDir().getPath());
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            Process process = builder.start();
            try {
                process.getOutputStream().close();
                if (!process.waitFor(4, TimeUnit.SECONDS)) throw new IOException("ctags timed out");
                if (process.exitValue() != 0 || output.length() > 4 * 1024 * 1024)
                    throw new IOException("ctags did not return a bounded symbol list");
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                    process.waitFor(1, TimeUnit.SECONDS);
                }
            }
            try (BufferedReader lines = Files.newBufferedReader(output.toPath(), StandardCharsets.UTF_8)) {
                return read(lines, text);
            }
        } finally {
            draft.delete();
            if (output != null) output.delete();
        }
    }

    private static List<Symbol> read(BufferedReader lines, String text) throws Exception {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') i++;
            if (text.charAt(i) == '\r' || text.charAt(i) == '\n') starts.add(i + 1);
        }
        List<Symbol> symbols = new ArrayList<>();
        Map<String, Integer> previousOnLine = new LinkedHashMap<>();
        int previousLine = -1;
        int start = 0;
        String sourceLine = "";
        for (String line; symbols.size() < MAX_TAGS && (line = lines.readLine()) != null;) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            JSONObject tag = new JSONObject(line);
            String name = tag.optString("name");
            int index = tag.optInt("line") - 1;
            if (!"tag".equals(tag.optString("_type")) || name.isEmpty()
                    || index < 0 || index >= starts.size()) continue;
            if (previousLine != index) {
                previousOnLine.clear();
                previousLine = index;
                start = starts.get(index);
                int end = index + 1 < starts.size() ? starts.get(index + 1) : text.length();
                sourceLine = text.substring(start, end);
            }
            int column = symbolColumn(sourceLine, name, previousOnLine.getOrDefault(name, 0));
            if (column < 0) column = symbolColumn(sourceLine, name, 0);
            if (column >= 0) previousOnLine.put(name, column + name.length());
            else {
                column = 0;
                while (column < sourceLine.length() && (sourceLine.charAt(column) == ' ' || sourceLine.charAt(column) == '\t')) column++;
                if (column == sourceLine.length()) column = 0;
            }
            symbols.add(new Symbol(tag, start + column));
        }
        return symbols;
    }

    private static int symbolColumn(String text, String name, int start) {
        for (int at = text.indexOf(name, start); at >= 0; at = text.indexOf(name, at + 1)) {
            int after = at + name.length();
            if ((at == 0 || !Character.isJavaIdentifierPart(text.codePointBefore(at)))
                    && (after == text.length() || !Character.isJavaIdentifierPart(text.codePointAt(after)))) return at;
        }
        return -1;
    }

    private static boolean container(String kind) {
        switch (kind) {
            case "namespace": case "class": case "struct": case "union": case "interface": case "enum": case "annotation": case "record":
                return true;
            default: return false;
        }
    }

    private static List<Row> tree(List<Symbol> symbols, String separator) {
        Map<String, Node> scopes = new LinkedHashMap<>();
        for (Symbol symbol : symbols) {
            if (container(symbol.kind)) scopes.putIfAbsent(symbol.key(separator), new Node(symbol));
        }
        List<Node> roots = new ArrayList<>();
        for (Symbol symbol : symbols) {
            Node node = scopes.get(symbol.key(separator));
            if (!container(symbol.kind)) node = new Node(symbol);
            if (node.symbol != symbol) continue;
            Node parent = scopes.get(symbol.scope);
            // Out-of-line C++ definitions can belong to a type declared in another file.
            if (parent == null && !symbol.scope.isEmpty() && container(symbol.scopeKind)) {
                parent = new Node(symbol.scope, symbol.scopeKind);
                scopes.put(symbol.scope, parent);
                roots.add(parent);
            }
            (parent == null ? roots : parent.children).add(node);
        }
        List<Row> rows = new ArrayList<>();
        for (Node root : roots) flatten(root, 0, rows);
        return rows;
    }

    private static void flatten(Node node, int depth, List<Row> rows) {
        if (depth > 64) return;
        rows.add(new Row(node.label, node.kind, node.symbol == null ? -1 : node.symbol.offset, depth));
        for (Node child : node.children) flatten(child, depth + 1, rows);
    }

    private IdeSymbolOutline() { }
}
