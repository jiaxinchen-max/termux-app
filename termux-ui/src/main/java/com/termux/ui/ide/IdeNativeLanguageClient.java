package com.termux.ui.ide;

import android.content.Context;
import android.system.Os;
import android.system.OsConstants;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;

/** One cancellable native language request, isolated from build tasks and from ART. */
public final class IdeNativeLanguageClient {
    private static final Semaphore REQUESTS = new Semaphore(1, true);
    private static final ThreadPoolExecutor WARMUP = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
        new LinkedBlockingQueue<>(), task -> {
            Thread thread = new Thread(task, "ide-language-warmup"); thread.setDaemon(true); return thread;
        });
    private static final ScheduledThreadPoolExecutor CLEANUP = new ScheduledThreadPoolExecutor(2, task -> {
        Thread thread = new Thread(task, "ide-language-cleanup");
        thread.setDaemon(true);
        return thread;
    });
    static { CLEANUP.setRemoveOnCancelPolicy(true); }
    private static final Set<String> CACHED_JAVA_OPERATIONS = new HashSet<>(
        Arrays.asList("diagnostics", "complete", "signature", "definition", "references", "expand-selection"));
    private final LanguageSession session;
    private final boolean warming;
    private volatile boolean cancelled;
    private volatile boolean superseded;
    private Worker active;

    public IdeNativeLanguageClient() { this(null); }
    public IdeNativeLanguageClient(LanguageSession session) { this(session, false); }
    private IdeNativeLanguageClient(LanguageSession session, boolean warming) {
        this.session = session; this.warming = warming;
    }

    public synchronized void cancel() {
        if (cancelled) return;
        cancelled = true;
        if (active != null) active.abort();
    }
    public boolean isCancelled() { return cancelled; }
    /** Discarded by the automatic scheduler, without destroying a healthy JVM mid-request. */
    public void supersede() { superseded = true; }
    public JSONObject mergeResources(Context context,IdeDiagnosticsSnapshot receipt,JSONArray groups)throws Exception{
        return request(context,receipt.project,receipt.file,receipt.text,receipt.version,0,new JSONArray(),"resources-merge",groups);
    }
    public JSONObject mergeManifests(Context context,IdeDiagnosticsSnapshot receipt,JSONObject graph)throws Exception{
        return request(context,receipt.project,receipt.file,receipt.text,receipt.version,0,new JSONArray(),"manifests-merge",new JSONArray().put(new JSONObject(graph.toString())));
    }
    public JSONObject resourceNamespaces(Context context,IdeDiagnosticsSnapshot receipt,JSONArray manifests)throws Exception{
        return request(context,receipt.project,receipt.file,receipt.text,receipt.version,0,new JSONArray(),"xml-resource-namespaces",new JSONArray(manifests.toString()));
    }
    /** Called on an IO worker. Documents must be an immutable UI-thread snapshot. */
    public JSONObject request(Context context, File project, File file, String text, long version,
                              int offset, JSONArray documents, String operation) throws Exception {
        return request(context,project,file,text,version,offset,documents,operation,null);
    }
    public JSONObject request(Context context, File project, File file, String text, long version,
                              int offset, JSONArray documents, String operation, JSONArray selectedFields) throws Exception {
        return request(context,project,file,text,version,offset,documents,operation,selectedFields,-1);
    }
    public JSONObject expandSelection(Context context,File project,File file,String text,long version,
                                      int start,int end,JSONArray documents)throws Exception {
        return request(context,project,file,text,version,start,documents,"expand-selection",null,end);
    }
    public JSONObject addThrows(Context context,File project,File file,String text,long version,
                                int offset,JSONArray documents,JSONObject diagnostic)throws Exception {
        return diagnosticFix(context,project,file,text,version,offset,documents,"add-throws",diagnostic);
    }
    public JSONObject diagnosticFix(Context context,File project,File file,String text,long version,
                                    int offset,JSONArray documents,String operation,JSONObject diagnostic)throws Exception {
        if(!operation.equals("add-import")&&!operation.equals("add-static-import")&&!operation.equals("add-throws")&&!operation.equals("suppress-unchecked")&&!operation.equals("remove-unused-throws")&&!operation.equals("create-missing-method")&&!unusedDeclarationAction(operation))throw new IOException("Unsupported diagnostic fix");
        return request(context,project,file,text,version,offset,documents,operation,null,-1,diagnostic);
    }
    private static boolean unusedDeclarationAction(String operation) {
        return operation.equals("variable-to-statement")||operation.equals("field-to-block")||operation.equals("remove-method")||operation.equals("remove-class");
    }
    private JSONObject request(Context context, File project, File file, String text, long version,
                               int offset, JSONArray documents, String operation, JSONArray selectedFields,int selectionEnd)throws Exception {
        return request(context,project,file,text,version,offset,documents,operation,selectedFields,selectionEnd,null);
    }
    private JSONObject request(Context context, File project, File file, String text, long version,
                               int offset, JSONArray documents, String operation, JSONArray selectedFields,int selectionEnd,JSONObject diagnostic)throws Exception {
        check();
        if (session != null) session.enter(this);
        boolean acquired = false;
        try {
            if (warming) {
                // Prewarming must never queue behind foreground work or replay an old snapshot after it.
                acquired = REQUESTS.tryAcquire(0, TimeUnit.MILLISECONDS);
                if (!acquired) throw new InterruptedIOException("Language prewarm deferred to foreground work");
                synchronized (session) {
                    if (session.idle != null || session.requests.size() > 1)
                        throw new InterruptedIOException("Language session already prepared or in use");
                }
            } else {
                while (!REQUESTS.tryAcquire(100, TimeUnit.MILLISECONDS)) checkQueued();
                acquired = true;
            }
            checkQueued();
            check(); return execute(context, project, file, text, version, offset, documents, operation, selectedFields,selectionEnd,diagnostic);
        } finally {
            if (acquired) REQUESTS.release();
            if (session != null) session.leave(this);
        }
    }
    private JSONObject execute(Context context, File project, File file, String text, long version,
                               int offset, JSONArray documents, String operation, JSONArray selectedFields,int selectionEnd,JSONObject diagnostic) throws Exception {
        boolean formatterStyle=operation.equals("format")||operation.equals("sort-imports");
        boolean xmlFormatting=operation.equals("xml-format");
        IdeXmlFormattingSettings xmlOptions=xmlFormatting?IdeXmlFormattingSettings.load(context):null;
        IdeEditorSettings formattingSettings=formatterStyle||xmlFormatting?IdeEditorSettings.load(context):null;
        boolean formatterGoogle=formatterStyle&&formattingSettings.googleJavaStyle;
        int xmlTabWidth=xmlFormatting?formattingSettings.tabWidth:4;
        boolean xmlSoftTabs=!xmlFormatting||formattingSettings.softTabs;
        boolean xml = operation.startsWith("xml-"),manifest=operation.equals("manifests-merge"),resources=operation.equals("resources-merge")||manifest;
        if (!unusedDeclarationAction(operation) && !Arrays.asList("diagnostics", "complete", "add-import", "add-static-import", "auto-imports", "apply-auto-imports", "create-missing-method", "definition", "references", "signature", "format", "xml-format", "xml-complete",
                "resources-merge", "manifests-merge", "xml-resource-namespaces", "sort-imports", "remove-unused-imports", "implement-methods", "accessor-fields", "generate-accessors", "constructor-fields", "generate-constructor", "to-string-fields", "generate-to-string", "overridable-methods", "generate-overrides", "expand-selection", "add-throws", "suppress-unchecked", "remove-unused-throws").contains(operation))
            throw new IOException("Unsupported Java language request");
        if(operation.equals("expand-selection")&&(offset<0||selectionEnd<offset||selectionEnd>text.length()))throw new IOException("Invalid selection range");
        IdeToolchain tools = new IdeToolchain(context);
        IdeProjectModelStore store = new IdeProjectModelStore(context.getFilesDir());
        JSONObject algorithmModule = !xml && !resources ? IdeAlgorithmLanguage.javaModule(project, file) : null;
        JSONObject model = algorithmModule != null || operation.equals("format") || operation.equals("xml-format") || IdeImportAction.supports(operation)
            ? null : store.readForLanguage(project, tools.identity());
        IdeModuleContexts contexts = model == null ? null : new IdeModuleContexts(model);
        IdeModuleContexts.Module module = contexts == null ? null : (resources || xml ? contexts.forResourceFile(file) : contexts.forJavaFile(file));
        if (model != null && module == null) throw new IOException("Document is outside the synchronized project");
        String identity = algorithmModule != null ? "algorithm:" + algorithmModule.toString() + ":" + tools.identity()
            : model == null ? "format:" + project.getCanonicalPath()
            : model.getString("configurationFingerprint") + ":" + model.getLong("syncedAt");
        check();
        DownloadControl control = () -> cancelled || Thread.currentThread().isInterrupted()
            ? DownloadControl.Decision.CANCEL : DownloadControl.Decision.CONTINUE;
        File[] xmlJars = xml ? IdeToolingRuntime.prepareXml(context, control, (done, total) -> { }) : null;
        File jar = resources?IdeToolingRuntime.prepareResources(context,control,(done,total)->{}):xml ? xmlJars[0] : IdeToolingRuntime.prepareJava(context, control, (done, total) -> { });
        boolean xmlCompletion = operation.equals("xml-complete");
        boolean reusable = xmlCompletion || CACHED_JAVA_OPERATIONS.contains(operation);
        String cacheKey = session != null && session.acceptsReuse() && (module != null || algorithmModule != null) && reusable
            ? project.getCanonicalPath() + "\n" + identity + "\n" + tools.identity() + "\n" + jar.getPath()
                + (xmlCompletion ? "\n" + xmlJars[1].getPath() : "") : null;
        if (superseded) throw new InterruptedIOException("Completion superseded before worker acquisition");
        Worker reused = cacheKey == null ? null : session.take(cacheKey);
        Worker worker = reused == null ? start(context, project, tools, jar, xmlJars, resources) : reused;
        if (session != null) session.track(worker);
        boolean keep = false;
        try {
            synchronized (this) {
                active = worker;
                check();
            }
            JSONObject metadata = worker.metadata(resources ? "resources/metadata" : xml ? "xml/metadata" : "language/metadata");
            if(manifest&&!"agp-helper-8.6.1-v1".equals(metadata.optString("manifestMerge")))throw new IOException("Update the resource component for original Manifest source merging");
            if(resources&&!"agp31.6.1-sourcesets-v1".equals(metadata.optString("resources")))throw new IOException("Unsupported resource merger component");
            if(resources&&!"source-set-v1".equals(metadata.optString("colorXml")))throw new IOException("Resource merger does not support color XML snapshots");
            if(resources&&!"source-set-v1".equals(metadata.optString("binaryImages")))throw new IOException("Resource merger does not support image snapshots");
            if(resources&&!"source-set-v1".equals(metadata.optString("fontResources")))throw new IOException("Resource merger does not support local fonts");
            if(resources&&!"agp-ordered-inputs-v1".equals(metadata.optString("dependencyResources")))throw new IOException("Update the resource merger for AGP dependency inputs");
            if (xmlCompletion && !"aapt-manifest-layout-v1".equals(metadata.optString("completion")))
                throw new IOException("XML component does not support resource completion; update its verified pin");
            if (xmlCompletion && !IdeCompletionSnapshot.isLayoutOrManifestXml(file)
                    && !"original-styleable-transforms-v1".equals(metadata.optString("resourceSchemas")))
                throw new IOException("Update the XML component for Android resource file completion");
            if (operation.equals("complete") && !"imports-v1".equals(metadata.optString("completion")))
                throw new IOException("Java component does not support import edits; update its verified pin");
            if (operation.equals("add-import") && !"exact-types-v1".equals(metadata.optString("diagnosticImports")))
                throw new IOException("Java component does not support exact diagnostic imports; update its verified pin");
            if (operation.equals("add-static-import") && !"exact-members-v1".equals(metadata.optString("diagnosticStaticImports")))
                throw new IOException(context.getString(com.termux.ui.R.string.ide_java_static_import_update));
            if ((operation.equals("auto-imports") || operation.equals("apply-auto-imports"))
                    && !"diagnostics-exact-v1".equals(metadata.optString("autoImports")))
                throw new IOException(context.getString(com.termux.ui.R.string.ide_java_auto_imports_update));
            if(unusedDeclarationAction(operation)&&!"original-visitor-rewrites-v1".equals(metadata.optString("unusedDeclarations")))
                throw new IOException(context.getString(com.termux.ui.R.string.ide_java_unused_update));
            if(operation.equals("create-missing-method")&&!"original-rewrite-v1".equals(metadata.optString("missingMethods")))
                throw new IOException(context.getString(com.termux.ui.R.string.ide_java_missing_method_update));
            if (operation.equals("signature") && !"overloads-v1".equals(metadata.optString("signatureHelp")))
                throw new IOException("Java component does not support overload help; update its verified pin");
            if (IdeImportAction.supports(operation) && !"google-v1".equals(metadata.optString("importActions")))
                throw new IOException("Java component does not support import actions; update its verified pin");
            if (operation.equals("definition") && !"attachments-v1".equals(metadata.optString("sourceNavigation")))
                throw new IOException("Java component does not support dependency source navigation; update its verified pin");
            if (operation.equals("implement-methods") && !"abstract-methods-v1".equals(metadata.optString("codeGeneration")))
                throw new IOException("Java component does not support method generation; update its verified pin");
            if ((operation.equals("accessor-fields")||operation.equals("generate-accessors")) && !"fields-v1".equals(metadata.optString("accessors")))
                throw new IOException("Java component does not support getters/setters; update its verified pin");
            if ((operation.equals("constructor-fields")||operation.equals("generate-constructor")) && !"fields-v1".equals(metadata.optString("constructors")))
                throw new IOException("Java component does not support constructors; update its verified pin");
            if ((operation.equals("to-string-fields")||operation.equals("generate-to-string")) && !"fields-v1".equals(metadata.optString("toStringGeneration")))
                throw new IOException("Java component does not support toString generation; update its verified pin");
            if ((operation.equals("overridable-methods")||operation.equals("generate-overrides")) && !"methods-v1".equals(metadata.optString("overrideGeneration")))
                throw new IOException("Java component does not support override selection; update its verified pin");
            if(xmlFormatting&&!"editor-indent-v1".equals(metadata.optString("formattingPreferences")))throw new IOException(context.getString(com.termux.ui.R.string.ide_xml_format_settings_update));
            if(xmlFormatting&&!"original-preferences-v1".equals(metadata.optString("xmlFormattingOptions")))throw new IOException(context.getString(com.termux.ui.R.string.ide_xml_options_update));
            if(operation.equals("xml-resource-namespaces")&&!"original-tooling-manifest-v1".equals(metadata.optString("resourceNamespaces")))throw new IOException("Update the XML component for dependency resource namespaces");
            if(formatterStyle&&!"original-google-aosp-v1".equals(metadata.optString("formattingStyle")))throw new IOException(context.getString(com.termux.ui.R.string.ide_java_format_style_update));
            if (metadata.optInt("protocol") != 1) throw new IOException("Unsupported Java language protocol");
            if(operation.equals("expand-selection")&&!"ast-v1".equals(metadata.optString("selectionExpansion")))
                throw new IOException("Java component does not support selection expansion; update its verified pin");
            if(operation.equals("add-throws")&&!"add-throws-v1".equals(metadata.optString("exceptionFix")))
                throw new IOException("Java component does not support throws fixes; update its verified pin");
            if(operation.equals("suppress-unchecked")&&!"suppress-unchecked-v1".equals(metadata.optString("warningFix")))
                throw new IOException("Java component does not support unchecked suppression; update its verified pin");
            if(operation.equals("remove-unused-throws")&&!"checked-v1".equals(metadata.optString("unusedThrows")))
                throw new IOException("Java component does not support unused throws; update its verified pin");
            JSONObject moduleInputs = algorithmModule != null ? algorithmModule : module == null ? null : module.toJson();
            if (module != null && (operation.equals("definition") || operation.equals("signature"))
                    && "exact-path-v1".equals(metadata.optString("sourceDirectories"))) {
                moduleInputs.put("sourceAttachments",
                    IdeJavaSourceAttachments.resolve(module, model, new File(tools.home, ".gradle/caches")));
            }
            JSONObject params = new JSONObject().put("module", moduleInputs == null ? JSONObject.NULL : moduleInputs).put("file", file.getCanonicalPath())
                .put("text", text).put("version", version).put("offset", offset)
                .put("documents", sourceDocuments(documents, xml ? ".xml" : ".java"))
                .put("projectIdentity", identity);
            Boolean matchLowercaseClasses = operation.equals("complete")
                && "upstream-match-levels-v1".equals(metadata.optString("identifierClassCompletion"))
                ? IdeEditorSettings.load(context).matchLowercaseJavaClasses : null;
            if (matchLowercaseClasses != null) params.put("matchLowercaseClasses", matchLowercaseClasses);
            if (operation.equals("complete") && "expression-imports-v1".equals(metadata.optString("staticMemberCompletion")))
                params.put("allowStaticMemberCompletion", true);
            boolean structuredValues = xmlCompletion && "original-resource-value-grammar-v1".equals(metadata.optString("structuredValues"));
            boolean themeValues = xmlCompletion && "attribute-and-fraction-v1".equals(metadata.optString("themeValues"));
            if (xmlCompletion && "model-package-uri-v1".equals(metadata.optString("packageCompletion"))
                    && (IdeResourcePackageInputs.hasExplicitPackage(text)
                        || structuredValues && IdeResourcePackageInputs.hasPartialReference(text, offset, themeValues))) {
                params.put("resourcePackages", IdeResourcePackageInputs.completionNamespaces(
                    project, new File(tools.home, ".gradle/caches"), contexts, module, model));
            }
            if (xmlCompletion && "original-class-trie-v1".equals(metadata.optString("layoutClassTags"))) {
                String tagPrefix = IdeCompletionSnapshot.layoutTagPrefix(file, text, offset);
                if (tagPrefix != null) {
                    IdeProjectIndex.LayoutTags tags = session == null ? new IdeProjectIndex.LayoutTags() : session.layoutTags();
                    try {
                        params.put("projectClassTags", tags.candidates(cacheKey == null ? identity : cacheKey, module, tagPrefix, documents));
                    } catch (InterruptedIOException cancelled) {
                        throw cancelled;
                    } catch (IOException unavailable) {
                        params.put("projectClassTags", new JSONObject().put("items", new JSONArray()).put("incomplete", true));
                    }
                }
            }
            if(formatterStyle)params.put("formatterStyle",formatterGoogle?"GOOGLE":"AOSP");
            if(xmlFormatting)params.put("tabWidth",xmlTabWidth).put("softTabs",xmlSoftTabs).put("formattingOptions",xmlOptions.json());
            if(manifest){if(selectedFields==null||selectedFields.length()!=1)throw new IOException("Invalid Manifest source snapshot");params.put("manifest",new JSONObject(selectedFields.getJSONObject(0).toString()));}
            else if(resources){if(selectedFields==null||selectedFields.length()<1||selectedFields.length()>16)throw new IOException("Invalid resource source sets");params.put("groups",new JSONArray(selectedFields.toString()));}
            if(operation.equals("xml-resource-namespaces")){if(selectedFields==null||selectedFields.length()<1||selectedFields.length()>64)throw new IOException("Invalid resource namespace snapshot");params.put("manifests",new JSONArray(selectedFields.toString()));}
            boolean cache = cacheKey != null && (xmlCompletion
                ? "aapt-file-snapshots-v1".equals(metadata.optString("projectCache"))
                : "snapshot-v1".equals(metadata.optString("compilationCache")));
            if (cache) params.put(xmlCompletion ? "reuseProjectResources" : "reuseCompiler", true);
            if(operation.equals("expand-selection"))params.put("selectionEnd",selectionEnd);
            if(operation.equals("diagnostics")&&"checked-v1".equals(metadata.optString("unusedThrows")))params.put("includeUnusedThrows",true);
            if(operation.equals("diagnostics")&&"original-visitor-rewrites-v1".equals(metadata.optString("unusedDeclarations")))params.put("includeUnusedDeclarations",true);
            if(operation.equals("add-import")||operation.equals("add-static-import")||operation.equals("add-throws")||operation.equals("suppress-unchecked")||operation.equals("remove-unused-throws")||operation.equals("create-missing-method")||unusedDeclarationAction(operation)) {
                if(diagnostic==null)throw new IOException("Select a current diagnostic first");
                params.put("diagnostic",new JSONObject(diagnostic.toString()));
            }
            if (operation.equals("implement-methods")||operation.equals("accessor-fields")||operation.equals("generate-accessors")||operation.equals("constructor-fields")||operation.equals("generate-constructor")||operation.equals("to-string-fields")||operation.equals("generate-to-string")||operation.equals("overridable-methods")||operation.equals("generate-overrides")||operation.equals("create-missing-method")) {
                IdeEditorSettings settings=IdeEditorSettings.load(context);
                params.put("tabWidth",settings.tabWidth).put("softTabs",settings.softTabs);
            }
            if(operation.equals("generate-accessors")||operation.equals("generate-constructor")||operation.equals("generate-to-string")) {
                if(selectedFields==null||selectedFields.length()==0||selectedFields.length()>100)throw new IOException("Select fields before generation");
                params.put("selectedFields",selectedFields);
            }
            if(operation.equals("generate-overrides")) {
                if(selectedFields==null||selectedFields.length()==0||selectedFields.length()>100)throw new IOException("Select methods before generation");
                params.put("selectedMethods",selectedFields);
            }
            if(operation.equals("apply-auto-imports")) {
                if(selectedFields==null||selectedFields.length()==0||selectedFields.length()>128)throw new IOException("Invalid import selection");
                params.put("selectedImports",new JSONArray(selectedFields.toString()));
            }
            if (operation.equals("xml-complete")) params.put("sdkCacheDirectory",
                new File(context.getFilesDir(), "ide-components/xml-sdk-index").getAbsolutePath());
            if (xmlCompletion && "xmlns-edit-v1".equals(metadata.optString("namespaceCompletion")))
                params.put("allowNamespaceEdits", true);
            if (xmlCompletion && "original-sdk-metadata-v1".equals(metadata.optString("manifestLiterals")))
                params.put("allowManifestLiterals", true);
            if (structuredValues) params.put("allowStructuredValues", true);
            if (themeValues) params.put("allowThemeValues", true);
            check();
            JSONObject result = (JSONObject) worker.rpc.call(resources?(manifest?"resources/manifest":"resources/merge"):xml ? "xml/" + operation.substring(4) : "language/" + operation, params, 90);
            check();
            JSONObject current = model == null ? null : store.readForLanguage(project, new IdeToolchain(context).identity());
            if (algorithmModule != null && !identity.equals("algorithm:"
                    + IdeAlgorithmLanguage.javaModule(project, file) + ":" + new IdeToolchain(context).identity()))
                throw new IOException("Algorithm language inputs changed during the request");
            check();
            if (!identity.equals(result.optString("projectIdentity")) || result.optLong("version", -1) != version
                    || !file.getCanonicalPath().equals(result.optString("file"))
                    || (current != null && current.getLong("syncedAt") != model.getLong("syncedAt")))
                throw new IOException("Java result belongs to an outdated document or project");
            if(xmlFormatting){IdeEditorSettings currentFormatting=IdeEditorSettings.load(context);if(currentFormatting.tabWidth!=xmlTabWidth||currentFormatting.softTabs!=xmlSoftTabs)throw new IOException(context.getString(com.termux.ui.R.string.ide_xml_format_settings_changed));}
            if(xmlFormatting&&!xmlOptions.identity().equals(IdeXmlFormattingSettings.load(context).identity()))throw new IOException(context.getString(com.termux.ui.R.string.ide_xml_options_changed));
            if(formatterStyle&&IdeEditorSettings.load(context).googleJavaStyle!=formatterGoogle)throw new IOException(context.getString(com.termux.ui.R.string.ide_java_format_style_changed));
            result.remove("identifierClassMatchPreference");
            if (matchLowercaseClasses != null) {
                if (matchLowercaseClasses != IdeEditorSettings.load(context).matchLowercaseJavaClasses)
                    throw new IOException(context.getString(com.termux.ui.R.string.ide_java_outdated));
                result.put("identifierClassMatchPreference", matchLowercaseClasses);
            }
            keep = cache;
            return result;
        } finally {
            synchronized (this) {
                active = null;
                keep &= !cancelled && !Thread.currentThread().isInterrupted();
            }
            if (keep) session.release(cacheKey, worker);
            else worker.close();
        }
    }

    private static JSONArray sourceDocuments(JSONArray documents, String extension) throws JSONException {
        JSONArray sources = new JSONArray();
        for (int i = 0; i < documents.length(); i++) {
            JSONObject document = documents.getJSONObject(i);
            if (document.getString("file").endsWith(extension)) sources.put(document);
        }
        return sources;
    }

    private Worker start(Context context, File project, IdeToolchain tools, File jar, File[] xmlJars,
                         boolean resources) throws IOException {
        check();
        File tasks = new File(context.getFilesDir(), "ide-language-tasks");
        if (!tasks.isDirectory() && !tasks.mkdirs() && !tasks.isDirectory())
            throw new IOException("Cannot create Java task storage");
        File directory = new File(tasks, UUID.randomUUID().toString());
        if (!directory.mkdir()) throw new IOException("Cannot create Java task directory");
        Process child = null;
        try {
            write(new File(directory, "runner.sh"), IdeProcessIdentity.RUNNER_SCRIPT);
            write(new File(directory, "toolchain.sh"), "set -eu\nexec " + IdeToolchain.quote(new File(tools.javaHome, "bin/java").getPath())
                + " -Xmx512m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8 "
                + (resources ? IdeToolchain.quote("-Djava.io.tmpdir=" + directory.getPath()) + " " : "")
                + (xmlJars != null
                    ? "-cp " + IdeToolchain.quote(jar.getPath() + File.pathSeparator + xmlJars[1].getPath()) + " com.termux.ide.xml.Main"
                    : "-jar " + IdeToolchain.quote(jar.getPath())) + "\n");
            File setsid = new File(tools.prefix, "bin/setsid");
            if (!setsid.canExecute()) setsid = new File("/system/bin/setsid");
            if (!setsid.canExecute()) throw new IOException("Missing setsid. Install Termux util-linux.");
            ProcessBuilder builder = new ProcessBuilder(setsid.getPath(), new File(tools.prefix, "bin/bash").getPath(),
                new File(directory, "runner.sh").getPath());
            builder.directory(project);
            builder.environment().clear();
            builder.environment().putAll(tools.environment(context));
            builder.environment().put("IDE_JOB_DIR", directory.getPath());
            check();
            child = builder.start();
            return new Worker(directory, child);
        } catch (IOException | RuntimeException error) {
            if (child != null) child.destroy();
            delete(directory);
            throw error;
        }
    }

    private void checkQueued() throws InterruptedIOException {
        check();
        if (superseded) throw new InterruptedIOException("Completion superseded before execution");
    }
    private void check() throws InterruptedIOException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Java request cancelled");
    }

    /** Retains one idle language worker per IDE Activity. An active request owns its cancellation. */
    public static final class LanguageSession implements AutoCloseable {
        private static final int IDLE_SECONDS = 120;
        private final IdeClangdSession nativeCompletions = new IdeClangdSession();
        IdeClangdSession nativeCompletions() { return nativeCompletions; }
        private Worker idle;
        private String key;
        private ScheduledFuture<?> timeout;
        private IdeProjectIndex.LayoutTags layoutTags;
        private boolean closed, paused;
        private Future<?> warmup;
        private IdeNativeLanguageClient warmingClient;
        private String warmingFile;
        private final Set<IdeNativeLanguageClient> requests = new HashSet<>();
        private final Set<Worker> workers = new HashSet<>();

        private synchronized void enter(IdeNativeLanguageClient client) throws InterruptedIOException {
            if (closed || paused) throw new InterruptedIOException("Language session closed or paused");
            requests.add(client);
        }
        private synchronized void leave(IdeNativeLanguageClient client) { requests.remove(client); notifyAll(); }
        private synchronized void track(Worker worker) {
            workers.removeIf(w -> w.reaped.getCount() == 0 && !alive(w));
            workers.add(worker);
            if (closed) worker.abort();
        }
        private static boolean alive(Worker worker) {
            try { worker.child.exitValue(); return false; }
            catch (IllegalThreadStateException running) { return true; }
        }
        public void awaitClosed(long deadline) throws Exception {
            close();
            nativeCompletions.awaitClosed(deadline);
            while (true) {
                Worker[] pending;
                synchronized (this) {
                    if (requests.isEmpty()) pending = workers.toArray(new Worker[0]);
                    else {
                        TimeUnit.NANOSECONDS.timedWait(this, IdeProjectClose.remaining(deadline));
                        continue;
                    }
                }
                for (Worker worker : pending) {
                    if (!worker.reaped.await(IdeProjectClose.remaining(deadline), TimeUnit.NANOSECONDS)
                            || alive(worker)) throw new IOException("Language process cleanup is pending");
                }
                return;
            }
        }

        private synchronized boolean acceptsReuse() { return !closed && !paused; }
        /** Called only for an enabled editor; no markers, popup or document changes are published. */
        public synchronized void prewarm(Context context, IdeCompletionSnapshot snapshot) {
            if (snapshot.nativeCode) { if (!closed && !paused) nativeCompletions.prewarm(context, snapshot); return; }
            String file = snapshot.sources.file.getPath();
            if (closed || paused || file.equals(warmingFile)) return;
            cancelWarmup();
            warmingFile = file;
            Context app = context.getApplicationContext();
            IdeNativeLanguageClient client = new IdeNativeLanguageClient(this, true);
            warmingClient = client;
            warmup = WARMUP.submit(() -> {
                try {
                    // execute() validates the synchronized model before any download or process launch.
                    client.request(app, snapshot.sources.project, snapshot.sources.file, snapshot.sources.text,
                        snapshot.sources.version, snapshot.offset, snapshot.sources.documents(),
                        snapshot.xml ? "xml-complete" : "complete");
                } catch (Exception unavailable) {
                    synchronized (this) { if (warmingClient == client) warmingFile = null; }
                }
            });
        }
        private void cancelWarmup() {
            if (warmingClient != null) { warmingClient.cancel(); warmingClient = null; }
            if (warmup != null) {
                warmup.cancel(true);
                if (warmup instanceof Runnable) WARMUP.remove((Runnable) warmup);
                warmup = null;
            }
        }
        private synchronized IdeProjectIndex.LayoutTags layoutTags() {
            if (closed || paused) return new IdeProjectIndex.LayoutTags();
            if (layoutTags == null) layoutTags = new IdeProjectIndex.LayoutTags();
            return layoutTags;
        }

        private Worker take(String requested) throws IOException {
            Worker worker;
            boolean compatible;
            synchronized (this) {
                if (closed) throw new InterruptedIOException("Language session closed");
                compatible = requested.equals(key);
                worker = detach();
            }
            if (worker == null) return null;
            if (compatible && worker.child.isAlive()) return worker;
            worker.close();
            return null;
        }

        private synchronized void release(String requested, Worker worker) {
            if (closed || paused || !worker.child.isAlive()) {
                worker.abort();
                return;
            }
            idle = worker;
            key = requested;
            timeout = CLEANUP.schedule(() -> expire(worker), IDLE_SECONDS, TimeUnit.SECONDS);
        }

        private synchronized void expire(Worker worker) {
            if (idle != worker) return;
            detach().abort();
        }

        private Worker detach() {
            if (timeout != null) timeout.cancel(false);
            timeout = null;
            Worker worker = idle;
            idle = null;
            return worker;
        }

        public synchronized void setPaused(boolean value) {
            paused = value;
            nativeCompletions.setPaused(value);
            if (paused) {
                cancelWarmup();
                warmingFile = null;
                layoutTags = null;
                Worker worker = detach();
                if (worker != null) worker.abort();
                for (IdeNativeLanguageClient client : requests) client.cancel();
            }
        }

        @Override public void close() {
            nativeCompletions.close();
            IdeNativeLanguageClient[] pending;
            synchronized (this) {
                closed = true; layoutTags = null;
                cancelWarmup();
                warmingFile = null;
                Worker worker = detach();
                if (worker != null) worker.abort();
                pending = requests.toArray(new IdeNativeLanguageClient[0]);
            }
            for (IdeNativeLanguageClient client : pending) client.cancel();
        }
    }

    private static final class Worker implements AutoCloseable {
        final Process child;
        final IdeToolingRpc rpc;
        final File directory;
        private final AtomicBoolean closing = new AtomicBoolean();
        private final CountDownLatch reaped = new CountDownLatch(1);
        private JSONObject metadata;

        Worker(File directory, Process child) {
            this.directory = directory;
            this.child = child;
            Thread errors = new Thread(() -> {
                try (InputStream input = child.getErrorStream()) {
                    byte[] bytes = new byte[8192];
                    while (input.read(bytes) != -1) { }
                } catch (IOException ignored) { }
            }, "ide-language-stderr");
            errors.setDaemon(true);
            errors.start();
            rpc = new IdeToolingRpc(child.getInputStream(), child.getOutputStream(), new IdeToolingRpc.Client() {
                public Object request(String method, Object params) throws IOException {
                    throw new IOException("Unexpected language callback: " + method);
                }
                public void notification(String method, Object params) { }
            });
        }

        JSONObject metadata(String method) throws Exception {
            if (metadata == null) metadata = (JSONObject) rpc.call(method, null, 20);
            return metadata;
        }

        void abort() {
            if (closing.compareAndSet(false, true)) CLEANUP.execute(this::reap);
        }

        @Override public void close() {
            if (closing.compareAndSet(false, true)) {
                reap();
            } else {
                boolean interrupted = Thread.interrupted();
                try { reaped.await(6, TimeUnit.SECONDS); }
                catch (InterruptedException cancelled) { interrupted = true; }
                finally { if (interrupted) Thread.currentThread().interrupt(); }
            }
        }

        private void reap() {
            // Kill the verified process group before closing the protocol pipe.
            try {
                int pid = Integer.parseInt(read(new File(directory, "pid")).trim());
                if (IdeProcessIdentity.isTaskLeader(pid, read(new File("/proc/" + pid + "/cmdline")),
                        read(new File("/proc/" + pid + "/stat")), new File(directory, "runner.sh"))) {
                    Os.kill(-pid, OsConstants.SIGKILL);
                }
            } catch (Exception ignored) { }
            boolean interrupted = Thread.interrupted();
            try {
                child.destroy();
                if (!child.waitFor(2, TimeUnit.SECONDS)) child.destroyForcibly().waitFor(2, TimeUnit.SECONDS);
            } catch (InterruptedException cancelled) {
                interrupted = true;
                child.destroyForcibly();
            } finally {
                try { rpc.close(); } catch (IOException ignored) { }
                delete(directory);
                reaped.countDown();
                if (interrupted) Thread.currentThread().interrupt();
            }
        }
    }

    private static void write(File file, String value) throws IOException {
        try (OutputStream output = new FileOutputStream(file)) { output.write(value.getBytes(StandardCharsets.UTF_8)); }
    }
    private static String read(File file) throws IOException {
        try (InputStream input = new FileInputStream(file)) {
            byte[] bytes = new byte[16384]; int count = input.read(bytes);
            return count <= 0 ? "" : new String(bytes, 0, count, StandardCharsets.UTF_8);
        }
    }
    private static void delete(File file) {
        try {
            if (file.getAbsoluteFile().equals(file.getCanonicalFile()) && file.isDirectory())
                for (File child : Optional.ofNullable(file.listFiles()).orElse(new File[0])) delete(child);
            file.delete();
        } catch (IOException ignored) { }
    }
}
