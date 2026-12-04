package com.termux.ui.ide;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.MessageDigest;
import java.util.*;
import org.json.*;

/** Immutable model identities and admitted snapshots; package names are parsed by original tooling. */
final class IdeResourcePackageInputs {
    private static final java.util.regex.Pattern PACKAGE_URI = java.util.regex.Pattern.compile(
        "http://schemas\\.android\\.com/apk/res/(?!android['\"])[A-Za-z_][A-Za-z0-9_.]*['\"]"
            + "|[@?](?!android:)[A-Za-z_][A-Za-z0-9_.]*:");

    static boolean hasExplicitPackage(String text) {
        return PACKAGE_URI.matcher(text).find();
    }

    static boolean hasPartialReference(String text, int offset) {
        return hasPartialReference(text, offset, false);
    }
    static boolean hasPartialReference(String text, int offset, boolean themeValues) {
        if (offset < 1 || offset > text.length()) return false;
        int start = offset;
        boolean entry = false;
        while (start > 0) {
            char ch = text.charAt(start - 1);
            if (themeValues && ch == '/') entry = true;
            else if (!Character.isLetterOrDigit(ch) && ch != '.' && ch != '_' && ch != ':') break;
            start--;
            if (offset - start > 255) return false;
        }
        return start >= 2 && (!entry && text.charAt(start - 1) == '@' || themeValues && text.charAt(start - 1) == '?')
            && (text.charAt(start - 2) == '\'' || text.charAt(start - 2) == '"');
    }

    static final class Scope {
        final String id, namespace;
        final boolean source;
        final IdeLayoutSourceSets roots;
        final File manifest;
        Scope(String id, String namespace, boolean source, IdeLayoutSourceSets roots, File manifest) {
            this.id=id; this.namespace=namespace; this.source=source; this.roots=roots; this.manifest=manifest;
        }
    }
    final List<Scope> scopes;
    private final File project, cache;
    private IdeResourcePackageInputs(File project, File cache, List<Scope> scopes) {
        this.project=project; this.cache=cache; this.scopes=Collections.unmodifiableList(scopes);
    }

    static JSONObject completionNamespaces(File project, File cache, IdeModuleContexts contexts,
            IdeModuleContexts.Module owner, JSONObject model) throws Exception {
        project = project.getCanonicalFile();
        cache = cache.getCanonicalFile();
        Map<File, Set<String>> sourceOwners = new LinkedHashMap<>();
        Set<String> reachable = new HashSet<>(owner.dependencies);
        reachable.add(owner.path);
        for (IdeModuleContexts.Module module : contexts.modules) {
            if (!reachable.contains(module.path)) continue;
            for (File root : module.ownedResourceRoots) {
                sourceOwners.computeIfAbsent(root, ignored -> new LinkedHashSet<>()).add(module.namespace);
            }
        }

        Map<File, Set<File>> aarOwners = new LinkedHashMap<>();
        JSONArray modules = model.getJSONArray("modules");
        for (int i = 0; i < modules.length(); i++) {
            JSONObject module = modules.getJSONObject(i);
            if (!reachable.contains(module.getJSONObject("metadata").getString("projectPath"))) continue;
            JSONObject libraries = module.optJSONObject("libraries");
            if (libraries == null) continue;
            for (Iterator<String> keys = libraries.keys(); keys.hasNext();) {
                JSONObject library = libraries.getJSONObject(keys.next());
                if (!"ANDROID_LIBRARY".equals(IdeModuleContexts.libraryType(library.get("type")))) continue;
                JSONObject android = library.optJSONObject("androidLibraryData");
                if (android == null || android.optString("resFolder").isEmpty()) continue;
                File root = new File(android.getString("resFolder")).getCanonicalFile();
                if (!owner.resources.contains(root)) continue;
                aarOwners.computeIfAbsent(root, ignored -> new LinkedHashSet<>())
                    .add(new File(android.optString("manifest")));
            }
        }

        JSONObject roots = new JSONObject(), aarRoots = new JSONObject();
        JSONArray manifests = new JSONArray();
        Map<File, String> manifestIds = new HashMap<>();
        int manifestBytes = 0;
        for (File root : owner.resources) {
            Set<String> sources = sourceOwners.getOrDefault(root, Collections.emptySet());
            Set<File> aars = aarOwners.getOrDefault(root, Collections.emptySet());
            if (sources.size() == 1 && aars.isEmpty()) {
                String namespace = sources.iterator().next();
                if (!namespace.isEmpty() && !"android".equals(namespace)) roots.put(root.getPath(), namespace);
            } else if (sources.isEmpty() && aars.size() == 1) {
                File candidate = aars.iterator().next();
                String id = manifestIds.get(candidate);
                if (id == null && candidate.isAbsolute() && manifests.length() < 64) {
                    byte[] bytes;
                    try { bytes = manifestBytes(admit(project, cache, candidate)); }
                    catch (IOException unavailable) { continue; }
                    if (manifestBytes + bytes.length > 1024 * 1024) continue;
                    String content;
                    try { content = decodeManifest(bytes); }
                    catch (CharacterCodingException invalid) { continue; }
                    manifestBytes += bytes.length;
                    id = Integer.toString(manifests.length());
                    manifests.put(new JSONObject().put("id", id).put("text", content));
                    manifestIds.put(candidate, id);
                }
                if (id != null) aarRoots.put(root.getPath(), id);
            }
        }
        return new JSONObject().put("sourceRoots", roots).put("aarRoots", aarRoots).put("manifests", manifests);
    }
    static IdeResourcePackageInputs fromModel(File project, File file, JSONObject model, File cache) throws Exception {
        project=project.getCanonicalFile(); cache=cache==null?null:cache.getCanonicalFile();
        IdeModuleContexts contexts=new IdeModuleContexts(model);
        IdeModuleContexts.Module owner=contexts.forResourceFile(file);
        if(owner==null||!"Android".equals(owner.type))throw new IOException("Missing resource package owner");
        Map<String,JSONObject> raw=new LinkedHashMap<>(); JSONArray all=model.getJSONArray("modules");
        for(int i=0;i<all.length();i++){JSONObject module=all.getJSONObject(i);raw.put(module.getJSONObject("metadata").getString("projectPath"),module);}
        List<IdeModuleContexts.Module> sources=new ArrayList<>();
        for(IdeModuleContexts.Module module:contexts.modules)
            if(owner.dependencies.contains(module.path)&&"Android".equals(module.type))sources.add(module);
        sources.sort(Comparator.comparing(module->module.path));
        List<IdeModuleContexts.Module> reachable=new ArrayList<>(sources);reachable.add(0,owner);boolean aar=false;
        for(IdeModuleContexts.Module module:reachable){JSONObject libraries=raw.get(module.path).optJSONObject("libraries");if(libraries!=null)for(Iterator<String> keys=libraries.keys();keys.hasNext();)if("ANDROID_LIBRARY".equals(IdeModuleContexts.libraryType(libraries.getJSONObject(keys.next()).get("type"))))aar=true;}
        if(sources.isEmpty()&&!aar)return new IdeResourcePackageInputs(project,cache,new ArrayList<>());
        JSONObject profile=raw.get(owner.path).getJSONObject("gradleResourceInputs");String agp=profile.optString("agp");
        if(!"ok".equals(profile.optString("status"))||!IdeGradleResourceInputs.supportsAgp(agp)||!owner.variant.equals(profile.optString("variant")))
            throw new IdeProjectModelStore.StaleModelException();
        if(owner.namespace.isEmpty())throw new IOException("Missing current resource namespace");
        List<Scope> scopes=new ArrayList<>();
        for(IdeModuleContexts.Module module:sources){
            if(module.namespace.isEmpty())throw new IOException("Missing source resource namespace");
            scopes.add(new Scope("project:"+module.path,module.namespace,true,
                IdeLayoutSourceSets.moduleValues(project,module,raw.get(module.path),model,cache),null));
        }
        sources.add(0,owner); Set<String> external=new HashSet<>();
        for(IdeModuleContexts.Module module:sources){
            JSONObject libraries=raw.get(module.path).optJSONObject("libraries"); if(libraries==null)continue;
            List<String> keys=new ArrayList<>();for(Iterator<String> it=libraries.keys();it.hasNext();)keys.add(it.next());Collections.sort(keys);
            for(String key:keys){
                JSONObject lib=libraries.getJSONObject(key);
                if(!"ANDROID_LIBRARY".equals(IdeModuleContexts.libraryType(lib.get("type"))))continue;
                JSONObject android=lib.getJSONObject("androidLibraryData");
                File res=new File(android.getString("resFolder")),manifest=admit(project,cache,new File(android.getString("manifest")));
                String identity=res.getCanonicalPath()+"\n"+manifest.getPath();if(!external.add(identity))continue;
                StringBuilder digest=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8)))digest.append(String.format(Locale.ROOT,"%02x",b&255));
                scopes.add(new Scope("aar:"+digest,"",false,IdeLayoutSourceSets.dependencyValues(project,owner,res,model,cache,agp),manifest));
            }
        }
        if(scopes.size()>32)throw new IOException("Resource package scope limit");
        return new IdeResourcePackageInputs(project,cache,scopes);
    }
    /** Stable payload can be compared again after native work to reject changed files/drafts. */
    JSONObject snapshot(IdeDiagnosticsSnapshot receipt) throws Exception {
        return snapshot(receipt,false);
    }
    JSONObject snapshot(IdeDiagnosticsSnapshot receipt,boolean archiveFiles) throws Exception {
        JSONArray packages=new JSONArray(),manifests=new JSONArray();long total=0;
        for(Scope scope:scopes){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Resource packages cancelled");
            IdeDiagnosticsSnapshot draft=scope.source?receipt:null;
            JSONArray groups=archiveFiles?scope.roots.snapshot(draft):scope.roots.snapshotValues(draft);
            JSONObject item=new JSONObject().put("id",scope.id).put("namespace",scope.namespace).put("source",scope.source).put("groups",groups);
            packages.put(item);total+=groups.toString().getBytes(StandardCharsets.UTF_8).length;
            if(scope.manifest!=null){
                File manifest=admit(project,cache,scope.manifest);
                byte[] bytes=manifestBytes(manifest);
                manifests.put(new JSONObject().put("id",scope.id).put("text",decodeManifest(bytes)));total+=bytes.length;
            }
            if(total>8*1024*1024)throw new IOException("Resource packages snapshot byte limit");
        }
        return new JSONObject().put("packages",packages).put("manifests",manifests);
    }
    List<File> watchRoots(){Set<File> result=new LinkedHashSet<>();for(Scope scope:scopes)result.addAll(scope.roots.watchRoots());return Collections.unmodifiableList(new ArrayList<>(result));}
    List<File> watchManifests(){Set<File> result=new LinkedHashSet<>();for(Scope scope:scopes)if(scope.manifest!=null)result.add(scope.manifest);return Collections.unmodifiableList(new ArrayList<>(result));}
    List<com.termux.ide.plugin.api.ResourcePlugin.PackageValues> compile(android.content.Context context,IdeDiagnosticsSnapshot receipt,JSONObject snapshot,
            com.termux.ide.plugin.api.ResourcePlugin selector,android.content.res.Configuration requested,boolean archiveFiles)throws Exception{
        JSONArray manifests=snapshot.getJSONArray("manifests"),packages=snapshot.getJSONArray("packages");
        JSONObject namespaces=manifests.length()==0?new JSONObject():new IdeNativeLanguageClient().resourceNamespaces(context,receipt,manifests).getJSONObject("namespaces");
        if(namespaces.length()!=manifests.length())throw new IOException("Resource namespace result count mismatch");
        Set<String> expected=new HashSet<>();for(int i=0;i<manifests.length();i++)expected.add(manifests.getJSONObject(i).getString("id"));
        for(Iterator<String> keys=namespaces.keys();keys.hasNext();)if(!expected.contains(keys.next()))throw new IOException("Unexpected resource namespace identity");
        List<com.termux.ide.plugin.api.ResourcePlugin.PackageValues> result=new ArrayList<>();
        for(int i=0;i<packages.length();i++){
            JSONObject scope=packages.getJSONObject(i);String id=scope.getString("id"),namespace=scope.getBoolean("source")?scope.getString("namespace"):namespaces.getString(id);
            if(namespace.isEmpty()||!com.termux.ide.plugin.api.ResourcePlugin.Namespace.valid(namespace))throw new IOException("Invalid resource package namespace");
            JSONObject merged=new IdeNativeLanguageClient().mergeResources(context,receipt,scope.getJSONArray("groups"));
            if(!"agp-sdk-common-31.6.1".equals(merged.optString("engine")))throw new IOException("Invalid package resource merge engine");
            JSONObject files=merged.getJSONObject("files");Map<String,String> xml=new TreeMap<>();
            for(Iterator<String> keys=files.keys();keys.hasNext();){String path=keys.next();if(path.matches("values(?:-[A-Za-z0-9_+.-]+)?/[A-Za-z0-9_.-]+\\.xml"))xml.put(path,files.getString(path));}
            List<String> warnings=new ArrayList<>(),folders=IdeLayoutConfigurations.folders(xml,"values",selector,requested,warnings);
            Map<String,String> selected=new LinkedHashMap<>();for(String folder:folders)for(Map.Entry<String,String> file:xml.entrySet())if(file.getKey().startsWith(folder+"/"))selected.put(file.getKey(),file.getValue());
            result.add(archiveFiles?new com.termux.ide.plugin.api.ResourcePlugin.PackageValues(id,namespace,scope.getBoolean("source"),selected,files)
                :new com.termux.ide.plugin.api.ResourcePlugin.PackageValues(id,namespace,scope.getBoolean("source"),selected));
        }
        if(!snapshot.toString().equals(snapshot(receipt,archiveFiles).toString()))throw new IOException("Resource package inputs changed during preparation");
        return Collections.unmodifiableList(result);
    }
    private static byte[] manifestBytes(File manifest) throws IOException {
        if (!manifest.isFile() || manifest.length() > 65536) throw new IOException("Resource package Manifest unavailable or oversized");
        try (InputStream input = java.nio.file.Files.newInputStream(manifest.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > 65536) throw new IOException("Resource Manifest byte limit");
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }
    private static String decodeManifest(byte[] bytes) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
    }
    private static File admit(File project,File cache,File file)throws IOException{
        File absolute=file.getAbsoluteFile(),real=absolute.getCanonicalFile();File boundary=null;
        if(real.getPath().startsWith(project.getPath()+File.separator))boundary=project;
        else if(cache!=null&&real.getPath().startsWith(cache.getPath()+File.separator))boundary=cache;
        if(boundary==null)throw new IOException("Dependency resource Manifest outside project or Gradle cache");
        File lexical=absolute;while(lexical!=null&&!lexical.getCanonicalFile().equals(boundary))lexical=lexical.getParentFile();
        if(lexical==null||!new File(boundary,lexical.toPath().relativize(absolute.toPath()).toString()).getAbsoluteFile().equals(real))throw new IOException("Symlinked dependency resource Manifest");
        return real;
    }
}
