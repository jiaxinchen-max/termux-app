package com.termux.ui.ide;

import android.content.Context;
import com.termux.ui.R;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Matches JNI exports and source-defined registrations with declarations from the current project. */
public final class IdeJniNavigation {
    private static final int LIMIT = 24, MAX_CANDIDATE_FILES = 32;
    private static final int MAX_EXTERNAL_FILES = 4, MAX_EXTERNAL_POINTERS = 8;
    private static final String HEADER_MACRO = "^\\h*#\\h*define\\h+[\\w$]+\\([^\\r\\n()]*\\)"
        + "(?:[^\\r\\n]*?\\\\\\r?\\n){0,4}[^\\r\\n]*?"
        + "(?:\\bRegisterNatives\\b|\\bsizeof\\h*\\(|std::size\\h*\\(|\\{\\h*#?\\h*[\\w$]+\\h*,)";
    private static final Pattern NATIVE = Pattern.compile("(?<![\\p{javaJavaIdentifierPart}])native(?![\\p{javaJavaIdentifierPart}])");
    private static final Pattern PARAMETER_NAME = Pattern.compile("[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*(\\s*(?:\\[\\s*\\]\\s*)*)$");
    private static final Pattern IMPORT = Pattern.compile("\\bimport\\s+([\\p{javaJavaIdentifierPart}.$]+)\\s*;");
    private static final String JAVA_NAME = "[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*";
    private static final Pattern RETURN_TYPE = Pattern.compile(
        "(?<![\\p{javaJavaIdentifierPart}.])" + JAVA_NAME + "(?:\\s*\\.\\s*" + JAVA_NAME + ")*(?:\\s*\\[\\s*\\])*\\s*$");
    private static final String PRIMITIVES = "ZBCSIJFD";
    private static final String[] JAVA_PRIMITIVES = {"boolean", "byte", "char", "short", "int", "long", "float", "double"};
    private volatile boolean cancelled;
    private Thread worker;

    public static boolean supports(File file) { return isJava(file) || IdeClangdNavigation.supports(file); }
    public boolean isCancelled() { return cancelled; }
    public synchronized void cancel() {
        cancelled = true;
        if (worker != null) worker.interrupt();
    }

    public List<IdeClangdNavigation.Location> find(Context context, IdeDiagnosticsSnapshot receipt, int caret) throws Exception {
        synchronized (this) {
            if (cancelled) return Collections.emptyList();
            worker = Thread.currentThread();
        }
        try {
            if (!IdeSymbolOutline.installed()) throw new IOException(context.getString(R.string.ide_native_missing_ctags));
            return lookup(context, receipt, caret);
        } finally {
            synchronized (this) { worker = null; }
        }
    }

    private List<IdeClangdNavigation.Location> lookup(Context context, IdeDiagnosticsSnapshot receipt, int caret) throws Exception {
        File root = receipt.project.getCanonicalFile();
        File active = receipt.file.getCanonicalFile();
        if (!active.getPath().startsWith(root.getPath() + File.separator) || !supports(active)) return Collections.emptyList();
        boolean toNative = isJava(active);
        List<IdeSymbolOutline.Symbol> symbols = IdeSymbolOutline.scanSymbols(context, active, receipt.text);
        Map<File, String> drafts = new LinkedHashMap<>();
        JSONArray documents = receipt.documents();
        for (int i = 0; i < documents.length(); i++) {
            JSONObject document = documents.getJSONObject(i);
            drafts.put(new File(document.getString("file")).getCanonicalFile(), document.getString("text"));
        }
        drafts.put(active, receipt.text);
        HeaderMacros headers = new HeaderMacros(context, receipt, root);
        JavaMethod method = null;
        Export export = null;
        List<IdeJniRegistrations.Binding> registrations = new ArrayList<>();
        if (toNative) {
            for (JavaMethod candidate : javaMethods(symbols, receipt.text)) {
                if (onSymbol(candidate.symbol, caret)) { method = candidate; break; }
            }
            if (method == null) return Collections.emptyList();
        } else {
            IdeSymbolOutline.Symbol selected = null;
            for (IdeSymbolOutline.Symbol symbol : symbols) {
                if (("function".equals(symbol.kind) || "prototype".equals(symbol.kind)) && onSymbol(symbol, caret)) {
                    export = parseExport(symbol.name);
                    if ("function".equals(symbol.kind)) selected = symbol;
                    break;
                }
            }
            NativeSource current = new NativeSource(receipt.text, symbols);
            boolean jniSource = receipt.text.contains("JNINativeMethod");
            if (jniSource) headers.resolve(active, current);
            for (IdeJniRegistrations.Binding binding : current.registrations.localBindings(symbols)) {
                if (binding.function == selected && selected != null || onPointer(binding, active, active, caret))
                    registrations.add(binding);
            }
            if (IdeClangdNavigation.installed()) {
                IdeSymbolOutline.Symbol function = selected;
                Predicate<IdeJniRegistrations.Row> rowMatches = row -> row.contains(caret) || function != null && row.names(function);
                if (function != null || current.hasTable(rowMatches) || jniSource && registrations.isEmpty())
                    registrations.addAll(crossFileRegistrations(context, receipt, root, active, current, function, caret, drafts, headers));
            }
            if (export == null && registrations.isEmpty()) return Collections.emptyList();
        }

        String needle;
        if (toNative) {
            String name = method.symbol.name;
            needle = Pattern.quote(method.base) + '|' + Pattern.quote('"' + name + '"')
                + "|(?<![\\w$])" + Pattern.quote(name) + "\\s*,\\s*\"\\(";
        } else {
            Set<String> names = new LinkedHashSet<>();
            if (export != null) names.add(Pattern.quote(export.method));
            for (IdeJniRegistrations.Binding binding : registrations) names.add(Pattern.quote(binding.method));
            needle = NATIVE.pattern() + "[^;{}]{0,1024}?(?:" + String.join("|", names) + ")\\s*\\(";
            if (needle.length() > 1024) needle = NATIVE.pattern();
        }
        IdeProjectSearch.Result search = IdeProjectSearch.search(root, needle, true, true, drafts, file ->
            toNative ? nativeCandidate(file) : isJava(file) && !generatedNativeFile(file));
        List<IdeClangdNavigation.Location> matches = new ArrayList<>(), exports = new ArrayList<>(),
            shortExports = new ArrayList<>();
        Set<File> visited = new LinkedHashSet<>();
        Map<File, NativeSource> nativeSources = new LinkedHashMap<>();
        Map<File, NativeSource> referencedSources = new LinkedHashMap<>();
        Map<File, List<IdeJniRegistrations.Binding>> unresolved = new LinkedHashMap<>();
        Set<String> tableNames = new LinkedHashSet<>();
        for (IdeProjectSearch.Match hit : search.matches) {
            check();
            if (!visited.add(hit.file)) continue;
            if (visited.size() > MAX_CANDIDATE_FILES) break;
            String source = candidateText(hit, drafts);
            if (source == null) continue;
            if (toNative && !source.contains(method.base) && !source.contains("JNINativeMethod")) continue;
            List<IdeSymbolOutline.Symbol> declarations = IdeSymbolOutline.scanSymbols(context, hit.file, source);
            if (toNative) {
                NativeSource nativeSource = new NativeSource(source, declarations);
                if (source.contains("JNINativeMethod")) headers.resolve(hit.file, nativeSource);
                nativeSources.put(hit.file, nativeSource);
                for (IdeJniRegistrations.Table table : nativeSource.registrations.tables) {
                    if (matchesRow(table, method::matchesRow)) tableNames.add(table.name);
                }
                for (IdeSymbolOutline.Symbol symbol : declarations) {
                    if (!"function".equals(symbol.kind) || symbol.fileLocal || !symbol.name.startsWith(method.base)) continue;
                    Export candidate = parseExport(symbol.name);
                    if (candidate != null && candidate.matches(method)) {
                        add(candidate.parameters == null ? shortExports : exports, hit.file, source, symbol.offset);
                    }
                }
                for (IdeJniRegistrations.Binding binding : nativeSource.registrations.localBindings(declarations)) {
                    if (!method.matches(binding)) continue;
                    addNativeBinding(matches, unresolved, referencedSources, hit.file, nativeSource, binding);
                }
            } else {
                for (JavaMethod candidate : javaMethods(declarations, source)) {
                    if (export != null && export.matches(candidate)
                            || registrations.stream().anyMatch(candidate::matches))
                        add(matches, hit.file, source, candidate.symbol.offset);
                }
            }
        }
        if (toNative && IdeClangdNavigation.installed()) {
            if (nativeSources.values().stream().anyMatch(source -> source.text.contains("JNINativeMethod"))) {
                Map<File, NativeSource> callers = registrationSources(root, drafts, headers.callerSearch(), nativeSources, headers);
                JavaMethod targetMethod = method;
                for (Map.Entry<File, NativeSource> entry : callers.entrySet()) {
                    if (nativeSources.containsKey(entry.getKey())) continue;
                    for (IdeJniRegistrations.Binding binding : entry.getValue().registrations.localBindings(Collections.emptyList())) {
                        if (method.matches(binding)) addNativeBinding(matches, unresolved, referencedSources,
                            entry.getKey(), entry.getValue(), binding);
                    }
                }
                Map<File, List<IdeJniRegistrations.Binding>> split = splitRegistrations(context, receipt, callers,
                    nativeSources, tableNames, call -> call.owner.equals(targetMethod.owner));
                for (Map.Entry<File, List<IdeJniRegistrations.Binding>> entry : split.entrySet()) {
                    for (IdeJniRegistrations.Binding binding : entry.getValue()) {
                        if (method.matches(binding)) addNativeBinding(matches, unresolved, referencedSources, entry.getKey(),
                            nativeSources.get(entry.getKey()), binding);
                    }
                }
                nativeSources.putAll(callers);
            }
            nativeSources.putAll(referencedSources);
            addExternalDefinitions(context, receipt, matches, nativeSources, unresolved);
        }
        // The VM tries the short export before the long one. A registration is a separate binding.
        for (IdeClangdNavigation.Location candidate : shortExports.isEmpty() ? exports : shortExports)
            add(matches, candidate.file, candidate.snapshot, candidate.offset);
        return matches;
    }

    private Map<File, NativeSource> registrationSources(File root, Map<File, String> drafts, String needle,
                                                        Map<File, NativeSource> known, HeaderMacros headers) throws Exception {
        IdeProjectSearch.Result search = IdeProjectSearch.search(root, needle, true, true, drafts, IdeJniNavigation::nativeCandidate);
        Set<File> visited = new LinkedHashSet<>();
        Map<File, NativeSource> result = new LinkedHashMap<>(known);
        for (IdeProjectSearch.Match hit : search.matches) {
            check();
            if (!visited.add(hit.file)) continue;
            if (visited.size() > MAX_CANDIDATE_FILES) break;
            if (known.containsKey(hit.file)) continue;
            String source = candidateText(hit, drafts);
            if (source == null) continue;
            NativeSource candidate = new NativeSource(source, null);
            headers.resolve(hit.file, candidate);
            result.put(hit.file, candidate);
        }
        return result;
    }

    private List<IdeJniRegistrations.Binding> crossFileRegistrations(Context context, IdeDiagnosticsSnapshot receipt,
            File root, File active, NativeSource current, IdeSymbolOutline.Symbol selected, int caret,
            Map<File, String> drafts, HeaderMacros headers) throws Exception {
        boolean externalFunction = selected != null && !selected.fileLocal;
        String needle = headers.callerSearch();
        if (externalFunction) needle += "|JNINativeMethod";
        Map<File, NativeSource> sources = registrationSources(root, drafts, needle,
            Collections.singletonMap(active, current), headers);
        Map<File, List<IdeJniRegistrations.Binding>> unresolved = new LinkedHashMap<>();
        Map<File, NativeSource> tableSources = new LinkedHashMap<>();
        Map<File, NativeSource> referencedSources = new LinkedHashMap<>();
        Set<String> tableNames = new LinkedHashSet<>();
        List<IdeJniRegistrations.Binding> result = new ArrayList<>();
        for (Map.Entry<File, NativeSource> entry : sources.entrySet()) {
            File file = entry.getKey();
            NativeSource source = entry.getValue();
            boolean isActive = file.equals(active);
            if (isActive || externalFunction) {
                for (IdeJniRegistrations.Table table : source.registrations.tables) {
                    if (matchesRow(table, row -> isActive && row.contains(caret) || selected != null && row.names(selected))) {
                        tableSources.put(file, source);
                        tableNames.add(table.name);
                    }
                }
            }
            for (IdeJniRegistrations.Binding binding : source.registrations.localBindings(Collections.emptyList())) {
                if (binding.rowFile != null && onPointer(binding, file, active, caret)) {
                    result.add(binding);
                } else if (selected != null && (externalFunction && !isActive || active.equals(binding.rowFile))
                        && binding.names(selected)) {
                    File reference = rowSource(binding, file, referencedSources);
                    unresolved.computeIfAbsent(reference, key -> new ArrayList<>()).add(binding);
                }
            }
        }
        Map<File, List<IdeJniRegistrations.Binding>> split = splitRegistrations(context, receipt, sources,
            tableSources, tableNames, call -> true);
        for (Map.Entry<File, List<IdeJniRegistrations.Binding>> entry : split.entrySet()) {
            boolean isActive = entry.getKey().equals(active);
            for (IdeJniRegistrations.Binding binding : entry.getValue()) {
                if (isActive && (binding.function == selected && selected != null
                        || caret >= binding.pointerStart && caret < binding.pointerEnd)) {
                    result.add(binding);
                } else if (selected != null && binding.names(selected)) {
                    unresolved.computeIfAbsent(entry.getKey(), key -> new ArrayList<>()).add(binding);
                }
            }
        }
        if (selected == null) return result;
        sources.putAll(referencedSources);
        int files = 0;
        for (Map.Entry<File, List<IdeJniRegistrations.Binding>> entry : unresolved.entrySet()) {
            if (++files > MAX_EXTERNAL_FILES) break;
            Map<Integer, List<IdeClangdNavigation.Location>> definitions = resolveBindings(context, receipt,
                entry.getKey(), sources.get(entry.getKey()), entry.getValue());
            for (IdeJniRegistrations.Binding binding : entry.getValue()) {
                if (definitions.getOrDefault(binding.symbolOffset, Collections.emptyList()).stream().anyMatch(
                        target -> target.file.equals(active) && target.offset == selected.offset && target.snapshot.equals(receipt.text)))
                    result.add(binding);
            }
        }
        return result;
    }

    private Map<File, List<IdeJniRegistrations.Binding>> splitRegistrations(Context context, IdeDiagnosticsSnapshot receipt,
            Map<File, NativeSource> sources, Map<File, NativeSource> tableSources, Set<String> tableNames,
            Predicate<IdeJniRegistrations.Call> matches) throws Exception {
        Map<File, List<IdeJniRegistrations.Binding>> result = new LinkedHashMap<>();
        if (tableNames.isEmpty()) return result;
        int files = 0;
        for (Map.Entry<File, NativeSource> entry : sources.entrySet()) {
            List<IdeJniRegistrations.Call> calls = new ArrayList<>();
            List<Integer> offsets = new ArrayList<>();
            for (IdeJniRegistrations.Call call : entry.getValue().registrations.calls) {
                if (call.local != null || !tableNames.contains(call.simpleTableName()) || !matches.test(call)) continue;
                calls.add(call);
                offsets.add(call.tableOffset);
                if (offsets.size() == MAX_EXTERNAL_POINTERS) break;
            }
            if (calls.isEmpty()) continue;
            if (++files > MAX_EXTERNAL_FILES) break;
            Map<Integer, List<IdeClangdNavigation.Location>> definitions = resolve(context, receipt,
                entry.getKey(), entry.getValue(), offsets);
            for (IdeJniRegistrations.Call call : calls) {
                for (IdeClangdNavigation.Location location : definitions.getOrDefault(call.tableOffset, Collections.emptyList())) {
                    NativeSource target = tableSources.get(location.file);
                    if (target == null || !target.text.equals(location.snapshot)) continue;
                    for (IdeJniRegistrations.Table table : target.registrations.tables) {
                        if (table.offset != location.offset || !table.name.equals(call.simpleTableName())) continue;
                        result.computeIfAbsent(location.file, key -> new ArrayList<>())
                            .addAll(IdeJniRegistrations.bind(call, table, target.symbols(context, location.file)));
                        break;
                    }
                }
            }
        }
        return result;
    }

    private static boolean matchesRow(IdeJniRegistrations.Table table, Predicate<IdeJniRegistrations.Row> matches) {
        for (IdeJniRegistrations.Row row : table.rows) if (row != null && matches.test(row)) return true;
        return false;
    }

    private static void addNativeBinding(List<IdeClangdNavigation.Location> matches,
            Map<File, List<IdeJniRegistrations.Binding>> unresolved, Map<File, NativeSource> references,
            File file, NativeSource source,
            IdeJniRegistrations.Binding binding) {
        if (binding.function != null) add(matches, file, source.text, binding.function.offset);
        else unresolved.computeIfAbsent(rowSource(binding, file, references), key -> new ArrayList<>()).add(binding);
    }

    private static File rowSource(IdeJniRegistrations.Binding binding, File table, Map<File, NativeSource> references) {
        if (binding.rowFile == null) return table;
        references.computeIfAbsent(binding.rowFile, file -> new NativeSource(binding.rowSource, null));
        return binding.rowFile;
    }

    private static boolean onPointer(IdeJniRegistrations.Binding binding, File table, File active, int caret) {
        return active.equals(binding.rowFile == null ? table : binding.rowFile)
            && caret >= binding.pointerStart && caret < binding.pointerEnd;
    }

    private void addExternalDefinitions(Context context, IdeDiagnosticsSnapshot receipt, List<IdeClangdNavigation.Location> matches,
            Map<File, NativeSource> sources, Map<File, List<IdeJniRegistrations.Binding>> unresolved) throws Exception {
        Map<File, NativeSource> definitions = new LinkedHashMap<>();
        int files = 0;
        for (Map.Entry<File, List<IdeJniRegistrations.Binding>> entry : unresolved.entrySet()) {
            if (++files > MAX_EXTERNAL_FILES) break;
            Map<Integer, List<IdeClangdNavigation.Location>> locations = resolveBindings(context, receipt,
                entry.getKey(), sources.get(entry.getKey()), entry.getValue());
            for (IdeJniRegistrations.Binding binding : entry.getValue()) {
                for (IdeClangdNavigation.Location target : locations.getOrDefault(binding.symbolOffset, Collections.emptyList())) {
                    NativeSource source = definitions.get(target.file);
                    if (source == null || !source.text.equals(target.snapshot)) {
                        source = new NativeSource(target.snapshot, IdeSymbolOutline.scanSymbols(context, target.file, target.snapshot));
                        definitions.put(target.file, source);
                    }
                    for (IdeSymbolOutline.Symbol symbol : source.symbols) {
                        if ("function".equals(symbol.kind) && symbol.offset == target.offset && binding.names(symbol))
                            add(matches, target.file, target.snapshot, target.offset);
                    }
                }
            }
        }
    }

    private Map<Integer, List<IdeClangdNavigation.Location>> resolveBindings(Context context, IdeDiagnosticsSnapshot receipt,
            File file, NativeSource source, List<IdeJniRegistrations.Binding> bindings) throws Exception {
        Set<Integer> offsets = new LinkedHashSet<>();
        for (IdeJniRegistrations.Binding binding : bindings) {
            if (binding.symbolOffset < 0) continue;
            offsets.add(binding.symbolOffset);
            if (offsets.size() == MAX_EXTERNAL_POINTERS) break;
        }
        return resolve(context, receipt, file, source, new ArrayList<>(offsets));
    }

    private Map<Integer, List<IdeClangdNavigation.Location>> resolve(Context context, IdeDiagnosticsSnapshot receipt,
            File file, NativeSource source, List<Integer> offsets) throws Exception {
        check();
        try {
            return new IdeClangdNavigation().definitions(context, receipt, file, source.text, offsets);
        } catch (IOException | TimeoutException unavailable) {
            check();
            return Collections.emptyMap();
        }
    }

    private static final class NativeSource {
        final String text;
        IdeJniRegistrations registrations;
        Map<Integer, IdeJniRegistrations.Macro> macros = Collections.emptyMap();
        List<IdeSymbolOutline.Symbol> symbols;

        NativeSource(String text, List<IdeSymbolOutline.Symbol> symbols) {
            this.text = text;
            this.symbols = symbols;
            registrations = IdeJniRegistrations.inspect(text);
        }

        List<IdeSymbolOutline.Symbol> symbols(Context context, File file) throws Exception {
            if (symbols == null) symbols = IdeSymbolOutline.scanSymbols(context, file, text);
            return symbols;
        }

        boolean hasTable(Predicate<IdeJniRegistrations.Row> matches) {
            for (IdeJniRegistrations.Table table : registrations.tables) if (matchesRow(table, matches)) return true;
            return false;
        }
    }

    private final class HeaderMacros {
        private final Context context;
        private final IdeDiagnosticsSnapshot receipt;
        private final File root;
        private final Map<File, String> savedHeaders = new LinkedHashMap<>();
        private Map<String, Boolean> candidates;
        private int queriedFiles;
        private int helperFiles;

        HeaderMacros(Context context, IdeDiagnosticsSnapshot receipt, File root) {
            this.context = context; this.receipt = receipt; this.root = root;
        }

        private Map<String, Boolean> candidates() throws Exception {
            if (candidates != null) return candidates;
            candidates = new LinkedHashMap<>();
            if (!IdeClangdNavigation.installed()) return candidates;
            IdeProjectSearch.Result search = IdeProjectSearch.search(root, HEADER_MACRO, true, true, Collections.emptyMap(),
                IdeJniNavigation::isHeader);
            Set<File> visited = new LinkedHashSet<>();
            for (IdeProjectSearch.Match hit : search.matches) {
                check();
                if (!visited.add(hit.file)) continue;
                if (visited.size() > MAX_CANDIDATE_FILES) break;
                String text = candidateText(hit, Collections.emptyMap());
                if (text == null) continue;
                IdeJniRegistrations.headerCandidates(text).forEach((name, wrapper) ->
                    candidates.merge(name, wrapper, (previous, next) -> previous || next));
            }
            return candidates;
        }

        String callerSearch() throws Exception {
            StringBuilder regex = new StringBuilder("RegisterNatives");
            for (Map.Entry<String, Boolean> candidate : candidates().entrySet()) {
                if (!candidate.getValue()) continue;
                String wrapper = "|(?<![\\w$])" + Pattern.quote(candidate.getKey()) + "\\s*\\(";
                if (regex.length() + wrapper.length() > 980) break;
                regex.append(wrapper);
            }
            return regex.toString();
        }

        void resolve(File file, NativeSource source) throws Exception {
            resolveMacros(file, source);
            resolveHelpers(file, source);
        }

        private void resolveMacros(File file, NativeSource source) throws Exception {
            if (queriedFiles == MAX_EXTERNAL_FILES || candidates().keySet().stream().noneMatch(source.text::contains)) return;
            Map<Integer, String> uses = IdeJniRegistrations.macroUses(source.text, candidates.keySet(), LIMIT);
            if (uses.isEmpty()) return;
            queriedFiles++;
            Map<Integer, List<IdeClangdNavigation.Location>> definitions;
            try {
                definitions = new IdeClangdNavigation().macroDefinitions(context, receipt, file, source.text,
                    new ArrayList<>(uses.keySet()));
            } catch (IOException | TimeoutException unavailable) {
                check();
                return;
            }
            Map<Integer, IdeJniRegistrations.Macro> resolved = new LinkedHashMap<>();
            for (Map.Entry<Integer, List<IdeClangdNavigation.Location>> entry : definitions.entrySet()) {
                if (entry.getValue().size() != 1) continue;
                IdeClangdNavigation.Location target = entry.getValue().get(0);
                if (!isHeader(target.file) || target.file.equals(file)) continue;
                if (!savedHeaders.containsKey(target.file)) savedHeaders.put(target.file, savedText(target.file));
                // clangd reads included headers from disk. An independent header draft may have different definitions.
                if (!target.snapshot.equals(savedHeaders.get(target.file))) continue;
                IdeJniRegistrations.Macro macro = IdeJniRegistrations.headerDefinition(target.snapshot, target.offset,
                    uses.get(entry.getKey()));
                if (macro != null) resolved.put(entry.getKey(), macro);
            }
            if (!resolved.isEmpty()) {
                source.macros = resolved;
                source.registrations = IdeJniRegistrations.inspect(source.text, resolved);
            }
        }

        private void resolveHelpers(File file, NativeSource source) throws Exception {
            if (helperFiles == MAX_EXTERNAL_FILES || source.registrations.unresolvedHelpers.isEmpty()
                    || !IdeClangdNavigation.installed()) return;
            helperFiles++;
            Map<Integer, IdeJniTableFlow.Helper> helpers = new LinkedHashMap<>();
            Set<Integer> queried = new LinkedHashSet<>();
            while (queried.size() < MAX_EXTERNAL_POINTERS) {
                Map<Integer, String> pending = source.registrations.unresolvedHelpers;
                List<Integer> offsets = new ArrayList<>();
                for (int offset : pending.keySet()) {
                    if (queried.add(offset)) offsets.add(offset);
                    if (queried.size() == MAX_EXTERNAL_POINTERS) break;
                }
                if (offsets.isEmpty()) break;
                Map<Integer, List<IdeClangdNavigation.Location>> definitions = IdeJniNavigation.this.resolve(
                    context, receipt, file, source, offsets);
                int before = helpers.size();
                for (int offset : offsets) {
                    IdeJniTableFlow.Helper selected = null;
                    for (IdeClangdNavigation.Location target : definitions.getOrDefault(offset, Collections.emptyList())) {
                        IdeJniTableFlow.Helper candidate = IdeJniRegistrations.helperDefinition(
                            target.file, target.snapshot, target.offset, pending.get(offset));
                        if (candidate == null) continue;
                        if (selected != null) { selected = null; break; }
                        selected = candidate;
                    }
                    if (selected != null) helpers.put(offset, selected);
                }
                if (helpers.size() == before) break;
                source.registrations = IdeJniRegistrations.inspect(source.text, source.macros, helpers);
            }
        }
    }

    private static boolean isHeader(File file) {
        return nativeCandidate(file) && file.getName().toLowerCase(Locale.ROOT).matches(".*\\.(?:h|hh|hpp|hxx|h\\+\\+|ipp|tpp)");
    }

    private static String candidateText(IdeProjectSearch.Match hit, Map<File, String> drafts) throws IOException {
        String source = drafts.get(hit.file);
        if (source == null) source = savedText(hit.file);
        if (source == null) return null;
        return hit.accepts(source) ? source : null;
    }

    private static String savedText(File file) throws IOException {
        if (!file.isFile() || file.length() > IdeEditorBuffer.MAX_LENGTH) return null;
        byte[] bytes = Files.readAllBytes(file.toPath());
        if (bytes.length > IdeEditorBuffer.MAX_LENGTH) return null;
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString();
    }

    private void check() throws InterruptedException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedException();
    }

    private static boolean generatedNativeFile(File file) {
        return file.getPath().contains(File.separator + ".cxx" + File.separator);
    }

    private static boolean nativeCandidate(File file) {
        return !generatedNativeFile(file) && IdeClangdNavigation.supports(file);
    }

    private static boolean isJava(File file) {
        return file != null && file.getName().toLowerCase(Locale.ROOT).endsWith(".java");
    }

    private static boolean onSymbol(IdeSymbolOutline.Symbol symbol, int caret) {
        return caret >= symbol.offset && caret <= symbol.offset + symbol.name.length();
    }

    private static void add(List<IdeClangdNavigation.Location> matches, File file, String source, int offset) {
        if (matches.size() == LIMIT) return;
        for (IdeClangdNavigation.Location existing : matches) {
            if (existing.file.equals(file) && existing.offset == offset) return;
        }
        matches.add(location(file, source, offset));
    }

    private static IdeClangdNavigation.Location location(File file, String source, int offset) {
        int line = 0;
        for (int i = 0; i < offset; i++) {
            char c = source.charAt(i);
            if (c == '\r' && i + 1 < offset && source.charAt(i + 1) == '\n') i++;
            if (c == '\r' || c == '\n') line++;
        }
        return new IdeClangdNavigation.Location(file, source, offset, line);
    }

    private static List<JavaMethod> javaMethods(List<IdeSymbolOutline.Symbol> symbols, String source) {
        String packageName = "";
        for (IdeSymbolOutline.Symbol symbol : symbols) if ("package".equals(symbol.kind)) { packageName = symbol.name; break; }
        String code = IdeSyntaxTokens.withoutLiterals(source, false);
        Map<String, String> imports = new LinkedHashMap<>();
        Matcher imported = IMPORT.matcher(code);
        while (imported.find()) {
            String name = imported.group(1);
            imports.put(name.substring(name.lastIndexOf('.') + 1), name);
        }
        List<JavaMethod> methods = new ArrayList<>();
        for (IdeSymbolOutline.Symbol symbol : symbols) {
            if (!"method".equals(symbol.kind) || symbol.scope.isEmpty()) continue;
            int start = symbol.offset;
            while (start > 0 && ";{}".indexOf(code.charAt(start - 1)) < 0) start--;
            if (!NATIVE.matcher(code).region(start, symbol.offset).find()) continue;
            String owner = (packageName.isEmpty() ? "" : packageName.replace('.', '/') + '/') + symbol.scope.replace('.', '$');
            methods.add(new JavaMethod(symbol, owner, returnType(code.substring(start, symbol.offset)), imports));
        }
        return methods;
    }

    private static final class JavaMethod {
        final IdeSymbolOutline.Symbol symbol;
        final String owner, base, returnType;
        final Map<String, String> imports;

        JavaMethod(IdeSymbolOutline.Symbol symbol, String owner, String returnType, Map<String, String> imports) {
            this.symbol = symbol;
            this.owner = owner;
            this.base = "Java_" + encode(owner) + '_' + encode(symbol.name);
            this.returnType = returnType;
            this.imports = imports;
        }

        boolean matches(IdeJniRegistrations.Binding binding) {
            return owner.equals(binding.owner) && matches(binding.method, binding.descriptor);
        }

        boolean matchesRow(IdeJniRegistrations.Row row) { return matches(row.method, row.descriptor); }

        private boolean matches(String name, String descriptor) {
            return symbol.name.equals(name) && registrationMatches(owner, symbol.signature, returnType, imports, descriptor);
        }
    }

    static final class Export {
        final String base, method;
        final List<String> parameters;

        Export(String base, String method, List<String> parameters) {
            this.base = base;
            this.method = method;
            this.parameters = parameters;
        }

        boolean matches(JavaMethod candidate) {
            if (!base.equals(candidate.base)) return false;
            if (parameters == null) return true;
            List<String> types = parameterTypes(candidate.symbol.signature);
            if (types == null || types.size() != parameters.size()) return false;
            for (int i = 0; i < types.size(); i++) {
                if (!typeMatches(types.get(i), parameters.get(i), candidate.imports)) return false;
            }
            return true;
        }
    }

    static Export parseExport(String symbol) {
        if (!symbol.startsWith("Java_")) return null;
        for (int at = symbol.indexOf("__", 5); at >= 0; at = symbol.indexOf("__", at + 1)) {
            String base = symbol.substring(0, at);
            String method = decodeMethod(base.substring(5));
            List<String> parameters = descriptorTypes(decode(symbol.substring(at + 2)));
            if (method != null && parameters != null) return new Export(base, method, parameters);
        }
        String method = decodeMethod(symbol.substring(5));
        return method == null ? null : new Export(symbol, method, null);
    }

    static String encode(String name) {
        StringBuilder encoded = new StringBuilder();
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9') encoded.append(c);
            else switch (c) {
                case '/': encoded.append('_'); break;
                case '_': encoded.append("_1"); break;
                case ';': encoded.append("_2"); break;
                case '[': encoded.append("_3"); break;
                default: encoded.append(String.format(Locale.ROOT, "_0%04x", (int) c));
            }
        }
        return encoded.toString();
    }

    private static String decode(String encoded) {
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < encoded.length(); i++) {
            char c = encoded.charAt(i);
            if (c != '_') { value.append(c); continue; }
            char escape = i + 1 < encoded.length() ? encoded.charAt(i + 1) : 0;
            if (escape >= '1' && escape <= '3') {
                value.append("_;[".charAt(escape - '1'));
                i++;
            } else if (escape == '0') {
                if (i + 5 >= encoded.length()) return null;
                try { value.append((char) Integer.parseInt(encoded.substring(i + 2, i + 6), 16)); }
                catch (NumberFormatException error) { return null; }
                i += 5;
            } else value.append('/');
        }
        return value.toString();
    }

    private static String decodeMethod(String encoded) {
        String name = decode(encoded);
        if (name == null || name.indexOf('/') < 0) return null;
        String[] parts = name.split("/", -1);
        for (String part : parts) {
            if (part.isEmpty() || !Character.isJavaIdentifierStart(part.codePointAt(0))
                    || !part.codePoints().allMatch(Character::isJavaIdentifierPart)) return null;
        }
        return parts[parts.length - 1];
    }

    private static List<String> descriptorTypes(String descriptor) {
        if (descriptor == null) return null;
        List<String> types = new ArrayList<>();
        for (int i = 0; i < descriptor.length();) {
            int start = i;
            while (i < descriptor.length() && descriptor.charAt(i) == '[') i++;
            if (i == descriptor.length()) return null;
            char type = descriptor.charAt(i++);
            if (type == 'L') {
                int end = descriptor.indexOf(';', i);
                if (end <= i || !descriptor.substring(i, end).matches("[\\p{javaJavaIdentifierPart}/]+")) return null;
                i = end + 1;
            } else if (PRIMITIVES.indexOf(type) < 0) return null;
            types.add(descriptor.substring(start, i));
        }
        return types;
    }

    static boolean registrationMatches(String owner, String signature, String returnType,
                                       Map<String, String> imports, String descriptor) {
        int close = descriptor.indexOf(')');
        if (!descriptor.startsWith("(") || close < 0) return false;
        List<String> parameters = descriptorTypes(descriptor.substring(1, close));
        List<String> types = parameterTypes(signature);
        if (parameters == null || types == null || parameters.size() != types.size()) return false;
        for (int i = 0; i < types.size(); i++) {
            if (!typeMatches(types.get(i), parameters.get(i), imports, owner)) return false;
        }
        String result = descriptor.substring(close + 1);
        if ("V".equals(result)) return "void".equals(returnType);
        List<String> results = descriptorTypes(result);
        return results != null && results.size() == 1
            && typeMatches(returnType.replaceAll("\\s+", ""), result, imports, owner);
    }

    private static String eraseTypeArguments(String text) {
        StringBuilder erased = new StringBuilder();
        int generics = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '<') generics++;
            else if (c == '>') {
                if (generics == 0) return null;
                generics--;
            }
            else if (generics == 0) erased.append(c);
        }
        return generics == 0 ? erased.toString() : null;
    }

    static String returnType(String declaration) {
        String erased = eraseTypeArguments(declaration);
        if (erased == null) return "";
        Matcher result = RETURN_TYPE.matcher(erased);
        return result.find() ? result.group().replaceAll("\\s+", "") : "";
    }

    private static List<String> parameterTypes(String signature) {
        if (!signature.startsWith("(") || !signature.endsWith(")")) return null;
        String erased = eraseTypeArguments(signature.substring(1, signature.length() - 1));
        if (erased == null) return null;
        List<String> types = new ArrayList<>();
        if (erased.trim().isEmpty()) return types;
        for (String parameter : erased.split(",", -1)) {
            String clean = parameter.trim().replaceFirst("^final\\s+", "");
            Matcher name = PARAMETER_NAME.matcher(clean);
            if (!name.find() || name.start() == 0) return null;
            String type = (clean.substring(0, name.start()) + name.group(1)).replaceAll("\\s+", "").replace("...", "[]");
            if (!type.matches("[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}.]*(?:\\[\\])*")) return null;
            types.add(type);
        }
        return types;
    }

    private static boolean typeMatches(String sourceType, String descriptor, Map<String, String> imports) {
        return typeMatches(sourceType, descriptor, imports, null);
    }

    private static boolean typeMatches(String sourceType, String descriptor, Map<String, String> imports, String owner) {
        while (sourceType.endsWith("[]") && descriptor.startsWith("[")) {
            sourceType = sourceType.substring(0, sourceType.length() - 2);
            descriptor = descriptor.substring(1);
        }
        if (sourceType.endsWith("[]") || descriptor.startsWith("[")) return false;
        if (descriptor.length() == 1) return sourceType.equals(JAVA_PRIMITIVES[PRIMITIVES.indexOf(descriptor.charAt(0))]);
        String qualified = descriptor.substring(1, descriptor.length() - 1).replace('/', '.').replace('$', '.');
        int dot = sourceType.indexOf('.');
        String first = dot < 0 ? sourceType : sourceType.substring(0, dot);
        String imported = imports.get(first);
        if (imported != null) return qualified.equals(imported + sourceType.substring(first.length()));
        if (qualified.equals(sourceType)) return true;
        if (owner == null) return qualified.endsWith('.' + sourceType);
        String packagePrefix = owner.substring(0, owner.lastIndexOf('/') + 1).replace('/', '.');
        return qualified.equals(packagePrefix + sourceType) || qualified.equals("java.lang." + sourceType)
            || qualified.equals(owner.replace('/', '.').replace('$', '.') + '.' + sourceType);
    }
}
