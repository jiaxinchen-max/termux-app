package com.termux.ide.java;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Bounded, sequential stdio service. Closing stdin terminates the process, including compiler state. */
public final class Main {
    private static final int MAX_MESSAGE = 16 * 1024 * 1024;
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();
    public static void main(String[] args) throws Exception {
        InputStream input = new BufferedInputStream(System.in);
        OutputStream output = new BufferedOutputStream(System.out);
        // Reserve stdout exclusively for protocol frames, including third-party compiler output.
        System.setOut(System.err);
        serve(input, output);
    }
    static void serve(InputStream input, OutputStream output) throws Exception {
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            serve(input, output, cache);
        }
    }

    private static void serve(InputStream input, OutputStream output, JavaCompilationCache cache) throws Exception {
        byte[] frame;
        while ((frame = readFrame(input)) != null) {
            JsonObject request = JsonParser.parseString(new String(frame, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!request.has("id")) continue;
            JsonObject response = new JsonObject(); response.addProperty("jsonrpc", "2.0"); response.add("id", request.get("id"));
            String method = request.get("method").getAsString();
            try {
                if (method.equals("language/metadata")) {
                    JsonObject metadata = new JsonObject(); metadata.addProperty("protocol", 1);
                    metadata.addProperty("compiler", "AndroidIDE@77ee1a3");
                    metadata.addProperty("completion", "imports-v1");
                    metadata.addProperty("identifierClassCompletion", "upstream-match-levels-v1");
                    metadata.addProperty("diagnosticImports", "exact-types-v1");
                    metadata.addProperty("diagnosticStaticImports", "exact-members-v1");
                    metadata.addProperty("staticMemberCompletion", "expression-imports-v1");
                    metadata.addProperty("completionIndex", "background-static-v1");
                    metadata.addProperty("sourceDirectories", "exact-path-v1");
                    metadata.addProperty("autoImports", "diagnostics-exact-v1");
                    metadata.addProperty("unusedDeclarations", "original-visitor-rewrites-v1");
                    metadata.addProperty("missingMethods", "original-rewrite-v1");
                    metadata.addProperty("memberReferences", "original-provider-v1");
                    metadata.addProperty("compilationCache", "snapshot-v1");
                    metadata.addProperty("diagnosticWhitespaceReuse", "token-stable-v1");
                    metadata.addProperty("draftOverlays", "bounded-project-v1");
                    metadata.addProperty("apiInformation", "android-platform-v1");
                    metadata.addProperty("importActions", "google-v1");
                    metadata.addProperty("formattingStyle", "original-google-aosp-v1");
                    metadata.addProperty("sourceNavigation", "attachments-v1");
                    metadata.addProperty("codeGeneration", "abstract-methods-v1");
                    metadata.addProperty("accessors", "fields-v1");
                    metadata.addProperty("constructors", "fields-v1");
                    metadata.addProperty("toStringGeneration", "fields-v1");
                    metadata.addProperty("overrideGeneration", "methods-v1");
                    metadata.addProperty("selectionExpansion", "ast-v1");
                    metadata.addProperty("exceptionFix", "add-throws-v1");
                    metadata.addProperty("warningFix", "suppress-unchecked-v1");
                    metadata.addProperty("unusedThrows", "checked-v1");
                    metadata.addProperty("signatureDocumentation", "attached-first-sentence-v1");
                    metadata.addProperty("signatureHelp", "overloads-v1"); response.add("result", metadata);
                } else if (method.equals("language/shutdown")) { response.add("result", JsonNull.INSTANCE); }
                else if (Arrays.asList("language/diagnostics", "language/complete", "language/add-import", "language/add-static-import", "language/definition", "language/references", "language/signature", "language/format",
                        "language/create-missing-method", "language/variable-to-statement", "language/field-to-block", "language/remove-method", "language/remove-class", "language/auto-imports", "language/apply-auto-imports", "language/sort-imports", "language/remove-unused-imports", "language/implement-methods", "language/accessor-fields", "language/generate-accessors", "language/constructor-fields", "language/generate-constructor", "language/to-string-fields", "language/generate-to-string", "language/overridable-methods", "language/generate-overrides", "language/expand-selection", "language/add-throws", "language/suppress-unchecked", "language/remove-unused-throws").contains(method))
                    response.add("result", analyze(method, request.getAsJsonObject("params"), cache));
                else throw new IOException("Unsupported Java language method: " + method);
            } catch (Exception error) {
                try { cache.close(); } catch (IOException cleanup) { error.addSuppressed(cleanup); }
                JsonObject failure = new JsonObject(); failure.addProperty("code", -32000);
                failure.addProperty("message", error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage());
                response.add("error", failure);
            }
            writeFrame(output, GSON.toJson(response).getBytes(StandardCharsets.UTF_8));
            if (method.equals("language/shutdown")) return;
        }
    }
    private static com.google.googlejavaformat.java.JavaFormatterOptions formatterOptions(JsonObject params)throws IOException {
        String style="GOOGLE"; // Old clients retain the previously shipped wire default.
        if(params.has("formatterStyle")){
            JsonElement supplied=params.get("formatterStyle");
            if(!supplied.isJsonPrimitive()||!supplied.getAsJsonPrimitive().isString())throw new IOException("Invalid Java formatter style");
            style=supplied.getAsString();if(!style.equals("GOOGLE")&&!style.equals("AOSP"))throw new IOException("Invalid Java formatter style");
        }
        return new com.itsaky.androidide.lsp.java.models.JavaServerSettings(style.equals("GOOGLE")).getFormatterOptions();
    }
    private static JsonObject analyze(String method, JsonObject params, JavaCompilationCache cache) throws Exception {
        if (method.equals("language/format") || method.equals("language/sort-imports") || method.equals("language/remove-unused-imports")) {
            String text = params.get("text").getAsString();
            if (text.length() > 128 * 1024) throw new IOException("Invalid Java document");
            JsonObject result = new JsonObject(); result.add("version", params.get("version"));
            result.add("projectIdentity", params.get("projectIdentity"));
            result.addProperty("file", new File(params.get("file").getAsString()).getCanonicalPath());
            com.google.googlejavaformat.java.JavaFormatterOptions options=formatterOptions(params);
            String formatted = method.equals("language/sort-imports")
                ? com.google.googlejavaformat.java.ImportOrderer.reorderImports(text, options.style())
                : method.equals("language/remove-unused-imports")
                    ? com.google.googlejavaformat.java.RemoveUnusedImports.removeUnusedImports(text)
                    : new com.google.googlejavaformat.java.Formatter(options).formatSource(text);
            result.addProperty("formatted", formatted);
            return result;
        }
        JsonObject module = params.getAsJsonObject("module");
        List<File> roots = paths(module.getAsJsonArray("sources"));
        File file = new File(params.get("file").getAsString()).getCanonicalFile();
        if (roots.stream().noneMatch(root -> file.toPath().startsWith(root.toPath())))
            throw new IOException("Document is outside module source roots");
        TreeMap<String, JavaAnalysis.Input> sources = new TreeMap<>();
        long total = 0;
        for (File root : roots) {
            if (!root.exists()) continue;
            if (!root.isDirectory()) throw new IOException("Source root is not a directory: " + root);
            try (java.util.stream.Stream<Path> files = Files.walk(root.toPath())) {
                Iterator<Path> iterator = files.iterator();
                while (iterator.hasNext()) {
                    Path path = iterator.next();
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Java request cancelled");
                    if (Files.isSymbolicLink(path) || !path.toString().endsWith(".java") || !Files.isRegularFile(path)) continue;
                    long size = Files.size(path); total += size;
                    if (size > 2 * 1024 * 1024 || total > 32 * 1024 * 1024 || sources.size() >= 10000)
                        throw new IOException("Module exceeds Java analysis limits");
                    File canonical = path.toFile().getCanonicalFile();
                    sources.put(canonical.getPath(), new JavaAnalysis.Input(canonical, Files.readString(path, StandardCharsets.UTF_8)));
                }
            }
        }
        JsonArray documents = params.getAsJsonArray("documents");
        if (documents != null) {
            if (documents.size() > 512) throw new IOException("Too many Java draft overlays");
            long draftCharacters = 0;
            for (JsonElement value : documents) {
                JsonObject document = value.getAsJsonObject(); File path = new File(document.get("file").getAsString()).getCanonicalFile();
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Java request cancelled");
                if (path.getName().endsWith(".java") && roots.stream().anyMatch(root -> path.toPath().startsWith(root.toPath()))) {
                    String draft = document.get("text").getAsString();
                    draftCharacters += draft.length();
                    if (draft.length() > 128 * 1024 || draftCharacters > 8L * 1024 * 1024)
                        throw new IOException("Java draft overlays exceed the text limit");
                    sources.put(path.getPath(), new JavaAnalysis.Input(path, draft));
                }
            }
        }
        String text = params.get("text").getAsString();
        if (!file.getName().endsWith(".java") || text.length() > 128 * 1024) throw new IOException("Invalid Java document");
        sources.put(file.getPath(), new JavaAnalysis.Input(file, text));
        JsonObject result = new JsonObject(); result.add("version", params.get("version"));
        result.add("projectIdentity", params.get("projectIdentity")); result.addProperty("file", file.getPath());
        List<File> classpath = paths(module.getAsJsonArray("classpaths"));
        List<File> bootClasspath = paths(module.getAsJsonArray("bootClasspaths"));
        boolean reuse = params.has("reuseCompiler") && params.get("reuseCompiler").getAsBoolean()
                && Set.of("language/diagnostics", "language/complete", "language/signature",
                    "language/definition", "language/references", "language/expand-selection").contains(method);
        String scope = null;
        if (reuse) {
            JsonObject compilerInputs = module.deepCopy();
            compilerInputs.remove("sourceAttachments");
            scope = params.get("projectIdentity").getAsString() + "\n" + compilerInputs;
        }
        List<JavaAnalysis.Input> files = new ArrayList<>(sources.values());
        boolean diagnostics = method.equals("language/diagnostics");
        boolean unusedThrows = diagnostics && params.has("includeUnusedThrows") && params.get("includeUnusedThrows").getAsBoolean();
        boolean declarations = diagnostics && params.has("includeUnusedDeclarations") && params.get("includeUnusedDeclarations").getAsBoolean();
        if (reuse && diagnostics) {
            List<JavaAnalysis.Problem> mapped = cache.whitespaceDiagnostics(scope, files, classpath, bootClasspath, file, unusedThrows, declarations);
            String strategy = "whitespace";
            if (mapped == null) {
                mapped = cache.methodDiagnostics(scope, files, classpath, bootClasspath, file, unusedThrows, declarations);
                strategy = "method-body";
            }
            if (mapped != null) {
                result.addProperty("compilationCacheHit", true);
                result.addProperty("diagnosticReuse", strategy);
                result.add("diagnostics", GSON.toJsonTree(mapped));
                return result;
            }
        }
        String sourceVersion = module.get("sourceVersion").getAsString();
        boolean android = module.get("type").getAsString().equals("Android");
        boolean localQuery = reuse && (method.equals("language/complete") || method.equals("language/definition"));
        int queryOffset = localQuery ? params.get("offset").getAsInt() : -1;
        if (localQuery && (queryOffset < 0 || queryOffset > text.length())) throw new IOException("Invalid Java document offset");
        try (JavaCompilationCache.Lease lease = localQuery
                ? cache.borrowForQuery(scope, files, classpath, bootClasspath, sourceVersion, android, file, queryOffset)
                : cache.borrow(scope, files, classpath, bootClasspath, sourceVersion, android)) {
            JavaAnalysis compiler = lease.compiler;
            if (reuse) result.addProperty("compilationCacheHit", lease.hit);
            if (compiler.isMethodSnapshot()) result.addProperty("semanticReuse", "method-body");
            if (diagnostics) result.add("diagnostics", GSON.toJsonTree(compiler.diagnostics(file, unusedThrows, declarations)));
            else {
                int offset = params.get("offset").getAsInt();
                if (offset < 0 || offset > text.length()) throw new IOException("Invalid Java document offset");
                if(method.equals("language/expand-selection")) {
                    result.add("selection",GSON.toJsonTree(compiler.expandSelection(file,offset,params.get("selectionEnd").getAsInt())));
                }
                if(method.equals("language/add-throws")||method.equals("language/suppress-unchecked")||method.equals("language/remove-unused-throws")) {
                    JsonObject problem=params.getAsJsonObject("diagnostic");
                    if(problem==null||!file.getCanonicalPath().equals(problem.get("file").getAsString()))throw new IOException("Diagnostic file changed");
                    long start=problem.get("start").getAsLong(),end=problem.get("end").getAsLong();
                    String code=problem.get("code").getAsString(),message=problem.get("message").getAsString();
                    result.addProperty("formatted",method.equals("language/add-throws")?compiler.addThrows(file,start,end,code,message)
                        :method.equals("language/suppress-unchecked")?compiler.suppressUnchecked(file,start,end,code,message)
                        :compiler.removeUnusedThrows(file,start,end,code,message));
                }
                if (method.equals("language/implement-methods")) {
                    int width=params.has("tabWidth")?params.get("tabWidth").getAsInt():4;
                    if(width!=2&&width!=4&&width!=6&&width!=8)throw new IOException("Invalid indentation width");
                    String indent=params.has("softTabs")&&!params.get("softTabs").getAsBoolean()?"\t":" ".repeat(width);
                    JavaImplementMethods.Result generated=compiler.implementMethods(file,offset,indent);
                    result.addProperty("formatted",generated.formatted);result.add("generatedMethods",GSON.toJsonTree(generated.generatedMethods));
                }
                if(method.equals("language/accessor-fields")||method.equals("language/generate-accessors")) {
                    int width=params.has("tabWidth")?params.get("tabWidth").getAsInt():4;
                    if(width!=2&&width!=4&&width!=6&&width!=8)throw new IOException("Invalid indentation width");
                    String indent=params.has("softTabs")&&!params.get("softTabs").getAsBoolean()?"\t":" ".repeat(width);
                    Set<String> fields=null;
                    if(method.equals("language/generate-accessors")) {
                        JsonArray selected=params.getAsJsonArray("selectedFields");
                        if(selected==null||selected.size()>100)throw new IOException("Invalid field selection");
                        fields=new LinkedHashSet<>();
                        for(JsonElement field:selected)if(!fields.add(field.getAsString()))throw new IOException("Duplicate selected field");
                    }
                    JavaAccessors.Result generated=compiler.accessors(file,offset,indent,fields);
                    result.add("fields",GSON.toJsonTree(generated.fields));result.addProperty("formatted",generated.formatted);
                    result.add("generatedMethods",GSON.toJsonTree(generated.generatedMethods));
                }
                if(Arrays.asList("language/variable-to-statement","language/field-to-block","language/remove-method","language/remove-class").contains(method)) {
                    JsonObject problem=params.getAsJsonObject("diagnostic");
                    if(problem==null||!file.getCanonicalPath().equals(problem.get("file").getAsString())||!"INFO".equals(problem.get("severity").getAsString()))throw new IOException("Invalid unused diagnostic");
                    result.addProperty("formatted",compiler.fixUnusedDeclaration(file,problem.get("start").getAsLong(),problem.get("end").getAsLong(),problem.get("code").getAsString(),problem.get("message").getAsString(),method.substring("language/".length())));
                }
                if(method.equals("language/create-missing-method")) {
                    JsonObject problem=params.getAsJsonObject("diagnostic");
                    if(problem==null||!file.getCanonicalPath().equals(problem.get("file").getAsString())||!"ERROR".equals(problem.get("severity").getAsString()))throw new IOException("Invalid missing method diagnostic");
                    int width=params.has("tabWidth")?params.get("tabWidth").getAsInt():4;boolean soft=!params.has("softTabs")||params.get("softTabs").getAsBoolean();
                    JavaAnalysis.CreatedMethod generated=compiler.createMissingMethod(file,problem.get("start").getAsLong(),problem.get("end").getAsLong(),problem.get("code").getAsString(),problem.get("message").getAsString(),width,soft);
                    result.addProperty("targetFile",generated.targetFile);result.addProperty("targetBefore",generated.targetBefore);result.addProperty("formatted",generated.formatted);
                }
                if(method.equals("language/auto-imports"))result.add("groups",GSON.toJsonTree(compiler.autoImports(file)));
                if(method.equals("language/apply-auto-imports")) {
                    JsonArray values=params.getAsJsonArray("selectedImports");
                    if(values==null||values.size()>128)throw new IOException("Invalid import selection");
                    Map<String,String> selected=new LinkedHashMap<>();
                    for(JsonElement value:values) {
                        JsonObject choice=value.getAsJsonObject();
                        if(choice.size()!=2||!choice.has("name")||!choice.has("qualified")
                            ||!choice.get("name").isJsonPrimitive()||!choice.get("name").getAsJsonPrimitive().isString()
                            ||!choice.get("qualified").isJsonPrimitive()||!choice.get("qualified").getAsJsonPrimitive().isString()
                            ||selected.putIfAbsent(choice.get("name").getAsString(),choice.get("qualified").getAsString())!=null)
                            throw new IOException("Invalid or duplicate import choice");
                    }
                    result.addProperty("formatted",compiler.applyAutoImports(file,selected));
                    result.add("importedNames",GSON.toJsonTree(selected.values()));
                }
                if (method.equals("language/add-import") || method.equals("language/add-static-import")) {
                    JsonObject problem = params.getAsJsonObject("diagnostic");
                    if (problem == null || !file.getCanonicalPath().equals(problem.get("file").getAsString())
                            || !"ERROR".equals(problem.get("severity").getAsString())) throw new IOException("Invalid import diagnostic");
                    result.add("completions", GSON.toJsonTree(compiler.addImport(file, problem.get("start").getAsLong(),
                        problem.get("end").getAsLong(), problem.get("code").getAsString(), method.equals("language/add-static-import"))));
                }
                if (method.equals("language/complete")) {
                    JsonElement setting = params.get("matchLowercaseClasses");
                    if (setting != null && (!setting.isJsonPrimitive() || !setting.getAsJsonPrimitive().isBoolean()))
                        throw new IOException("Invalid Java class completion preference");
                    Boolean matchLowercase = setting == null ? null : setting.getAsBoolean();
                    boolean staticCompletions = params.has("allowStaticMemberCompletion")
                        && params.get("allowStaticMemberCompletion").getAsBoolean();
                    JavaStaticMemberIndex index = staticCompletions ? cache.staticMembers(lease) : null;
                    boolean indexPending = index != null && index.pending();
                    result.add("completions", GSON.toJsonTree(compiler.complete(file, offset, matchLowercase,
                        staticCompletions, index)));
                    result.addProperty("completionIndexPending", indexPending);
                }
                if(method.equals("language/constructor-fields")||method.equals("language/generate-constructor")) {
                    int width=params.has("tabWidth")?params.get("tabWidth").getAsInt():4;
                    if(width!=2&&width!=4&&width!=6&&width!=8)throw new IOException("Invalid indentation width");
                    String indent=params.has("softTabs")&&!params.get("softTabs").getAsBoolean()?"\t":" ".repeat(width);
                    Set<String> fields=null;
                    if(method.equals("language/generate-constructor")) {
                        JsonArray selected=params.getAsJsonArray("selectedFields");
                        if(selected==null||selected.size()>100)throw new IOException("Invalid constructor field selection");
                        fields=new LinkedHashSet<>();for(JsonElement field:selected)if(!fields.add(field.getAsString()))throw new IOException("Duplicate constructor field");
                    }
                    JavaConstructor.Result generated=compiler.constructor(file,offset,indent,fields);
                    result.add("fields",GSON.toJsonTree(generated.fields));result.addProperty("formatted",generated.formatted);
                    result.add("generatedMethods",GSON.toJsonTree(generated.generatedMethods));
                }
                if (method.equals("language/definition")) result.add("locations", GSON.toJsonTree(compiler.definition(file, offset, attachments(module))));
                if(method.equals("language/to-string-fields")||method.equals("language/generate-to-string")) {
                    int width=params.has("tabWidth")?params.get("tabWidth").getAsInt():4;
                    if(width!=2&&width!=4&&width!=6&&width!=8)throw new IOException("Invalid indentation width");
                    String indent=params.has("softTabs")&&!params.get("softTabs").getAsBoolean()?"\t":" ".repeat(width);
                    Set<String> fields=null;
                    if(method.equals("language/generate-to-string")) {
                        JsonArray values=params.getAsJsonArray("selectedFields");
                        if(values==null||values.size()>100)throw new IOException("Invalid toString field selection");
                        fields=new LinkedHashSet<>();for(JsonElement value:values)if(!fields.add(value.getAsString()))throw new IOException("Duplicate toString field");
                    }
                    JavaToString.Result generated=compiler.toStringMethod(file,offset,indent,fields);
                    result.add("fields",GSON.toJsonTree(generated.fields));result.addProperty("formatted",generated.formatted);
                    result.add("generatedMethods",GSON.toJsonTree(generated.generatedMethods));
                }
                if (method.equals("language/references")) result.add("locations", GSON.toJsonTree(compiler.references(file, offset)));
                if(method.equals("language/overridable-methods")||method.equals("language/generate-overrides")) {
                    int width=params.has("tabWidth")?params.get("tabWidth").getAsInt():4;
                    if(width!=2&&width!=4&&width!=6&&width!=8)throw new IOException("Invalid indentation width");
                    String indent=params.has("softTabs")&&!params.get("softTabs").getAsBoolean()?"\t":" ".repeat(width);
                    Set<String> methods=null;
                    if(method.equals("language/generate-overrides")) {
                        JsonArray values=params.getAsJsonArray("selectedMethods");
                        if(values==null||values.size()>100)throw new IOException("Invalid override selection");
                        methods=new LinkedHashSet<>();for(JsonElement value:values)if(!methods.add(value.getAsString()))throw new IOException("Duplicate override selection");
                    }
                    JavaOverrideMethods.Result generated=compiler.overrideMethods(file,offset,indent,methods);
                    result.add("methods",GSON.toJsonTree(generated.methods));result.addProperty("formatted",generated.formatted);
                    result.add("generatedMethods",GSON.toJsonTree(generated.generatedMethods));
                }
                if (method.equals("language/signature")) result.add("signatures", GSON.toJsonTree(compiler.signatures(file, offset, attachments(module))));
            }
            cache.verify(lease, classpath, bootClasspath);
        }
        return result;
    }
    private static List<JavaSourceNavigation.Attachment> attachments(JsonObject module) throws IOException {
        JsonArray values = module.getAsJsonArray("sourceAttachments");
        if (values == null) return Collections.emptyList();
        if (values.size() > 10000) throw new IOException("Too many source attachments");
        Set<File> binaries = new HashSet<>(paths(module.getAsJsonArray("classpaths")));
        binaries.addAll(paths(module.getAsJsonArray("bootClasspaths")));
        Map<File, File> seen = new LinkedHashMap<>();
        for (JsonElement value : values) {
            JsonObject item = value.getAsJsonObject();
            File binary = new File(item.get("binary").getAsString()), source = new File(item.get("sources").getAsString());
            if (!binary.isAbsolute() || !source.isAbsolute() || !binaries.contains(binary.getCanonicalFile()))
                throw new IOException("Source attachment is outside module classpath");
            binary = binary.getCanonicalFile(); source = source.getCanonicalFile();
            File previous = seen.putIfAbsent(binary, source);
            if (previous != null && !previous.equals(source)) throw new IOException("Conflicting source attachments");
        }
        List<JavaSourceNavigation.Attachment> result = new ArrayList<>();
        for (Map.Entry<File, File> entry : seen.entrySet()) result.add(new JavaSourceNavigation.Attachment(entry.getKey(), entry.getValue()));
        return result;
    }
    private static List<File> paths(JsonArray values) throws IOException {
        if (values == null || values.size() > 10000) throw new IOException("Invalid module paths");
        ArrayList<File> paths = new ArrayList<>();
        for (JsonElement value : values) {
            File file = new File(value.getAsString());
            if (!file.isAbsolute()) throw new IOException("Module path is not absolute");
            paths.add(file.getCanonicalFile());
        }
        return paths;
    }
    static byte[] readFrame(InputStream input) throws IOException {
        ByteArrayOutputStream header = new ByteArrayOutputStream(); int state = 0, ch;
        while ((ch = input.read()) != -1) {
            header.write(ch);
            if (header.size() > 8192) throw new IOException("Java protocol header exceeds limit");
            if ((state == 0 || state == 2) && ch == '\r') state++;
            else if ((state == 1 || state == 3) && ch == '\n') state++;
            else state = ch == '\r' ? 1 : 0;
            if (state == 4) break;
        }
        if (ch == -1) { if (header.size() == 0) return null; throw new EOFException("Incomplete Java protocol header"); }
        int length = -1;
        for (String line : header.toString(StandardCharsets.US_ASCII).split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon >= 0 && line.substring(0, colon).equalsIgnoreCase("Content-Length")) {
                if (length != -1) throw new IOException("Duplicate Java protocol length");
                try { length = Integer.parseInt(line.substring(colon + 1).trim()); }
                catch (NumberFormatException e) { throw new IOException("Invalid Java protocol length", e); }
                if (length < 1 || length > MAX_MESSAGE) throw new IOException("Java protocol message exceeds limit");
            }
        }
        if (length < 1 || length > MAX_MESSAGE) throw new IOException("Java protocol message exceeds limit");
        byte[] bytes = input.readNBytes(length);
        if (bytes.length != length) throw new EOFException("Incomplete Java protocol message");
        return bytes;
    }
    static void writeFrame(OutputStream output, byte[] bytes) throws IOException {
        if (bytes.length > MAX_MESSAGE) throw new IOException("Java response exceeds protocol limit");
        output.write(("Content-Length: " + bytes.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        output.write(bytes); output.flush();
    }
}
