package com.termux.ui.ide;

import android.content.Context;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;
import org.json.*;

/** Admits the original AGP task's immutable Manifest inputs; merging stays in the optional JVM. */
final class IdeManifestSources {
    static final String ENGINE="AGP ManifestProcessorTask.inputs";
    final File project,cache;final String owner,identity,variant;final long syncedAt;
    private final Map<String,JSONObject> modules;
    private List<File> inputFiles=Collections.emptyList();
    private IdeManifestSources(File project,File cache,String owner,String variant,JSONObject model,Map<String,JSONObject> modules)throws Exception{
        this.project=project;this.cache=cache;this.owner=owner;this.variant=variant;this.modules=modules;
        identity=model.getString("configurationFingerprint");syncedAt=model.getLong("syncedAt");
    }
    static IdeManifestSources fromModel(File project,File layout,JSONObject model,File cache)throws Exception{
        IdeModuleContexts.Module selected=new IdeModuleContexts(model).forResourceFile(layout);if(selected==null||!selected.type.equals("Android"))return null;
        Map<String,JSONObject> modules=new LinkedHashMap<>();JSONArray all=model.getJSONArray("modules");
        if(all.length()>128)throw new IOException("Manifest module metadata limit");
        for(int i=0;i<all.length();i++){JSONObject raw=all.getJSONObject(i);String id=raw.getJSONObject("metadata").getString("projectPath");if(modules.put(id,new JSONObject(raw.toString()))!=null)throw new IOException("Duplicate Manifest module metadata");}
        JSONObject raw=modules.get(selected.path),inputs=raw==null?null:raw.optJSONObject("gradleResourceInputs");
        if(inputs==null||!inputs.has("manifestSources"))return null;
        IdeManifestSources result=new IdeManifestSources(project.getCanonicalFile(),cache==null?null:cache.getCanonicalFile(),selected.path,selected.variant,model,modules);result.profile(selected.path);return result;
    }
    private JSONObject profile(String id)throws Exception{
        JSONObject raw=modules.get(id);if(raw==null||!"Android".equals(raw.optString("type")))throw new IOException("Missing Android Manifest producer");
        JSONObject inputs=raw.getJSONObject("gradleResourceInputs"),source=inputs.getJSONObject("manifestSources");
        if(!"ok".equals(inputs.optString("status"))||!IdeGradleResourceInputs.supportsAgp(inputs.optString("agp"))||!raw.getString("variant").equals(inputs.optString("variant")))throw new IdeProjectModelStore.StaleModelException();
        if(!"ok".equals(source.optString("status")))throw new IOException("Manifest sources unavailable: "+source.optString("message","Synchronize the selected variant"));
        if(source.optInt("schemaVersion")!=1||!ENGINE.equals(source.optString("engine"))||!raw.getString("variant").equals(source.optString("variant")))throw new IOException("Unsupported Manifest source metadata");
        if(!source.getString("namespace").equals(raw.getJSONObject("metadata").getString("namespace")))throw new IOException("Manifest namespace does not match its producer");
        if(!Arrays.asList("APPLICATION","LIBRARY").contains(source.getString("type")))throw new IOException("Unsupported Manifest merge type");return source;
    }
    private static final class Budget{int files,bytes;final Set<File> inputs=new LinkedHashSet<>();}
    JSONObject snapshot(IdeDiagnosticsSnapshot receipt)throws Exception{
        Budget budget=new Budget();JSONObject graph=new JSONObject(),result=new JSONObject().put("schemaVersion",1).put("root",owner).put("modules",graph);
        try {
            append(owner,graph,new LinkedHashSet<>(),budget,receipt);
            if(bytes(result.toString()).length>6*1024*1024)throw new IOException("Manifest snapshot JSON limit");
            return result;
        } finally {
            inputFiles=Collections.unmodifiableList(new ArrayList<>(budget.inputs));
        }
    }
    private void append(String id,JSONObject graph,Set<String> visiting,Budget budget,IdeDiagnosticsSnapshot receipt)throws Exception{
        check();if(visiting.contains(id)||visiting.size()>=8)throw new IOException("Manifest producer cycle/depth limit");if(graph.has(id))return;if(graph.length()>=32)throw new IOException("Manifest producer count limit");visiting.add(id);
        JSONObject source=profile(id),out=new JSONObject().put("type",source.getString("type")).put("namespace",source.getString("namespace"));graph.put(id,out);
        JSONObject main=source.getJSONObject("main");
        if(main.has("generated")){
            if(!Boolean.TRUE.equals(main.get("generated"))||!"LIBRARY".equals(source.getString("type"))||main.has("path"))throw new IOException("Invalid generated library Manifest");
            File expected=admit(main.getString("sourcePath"),false);budget.inputs.add(expected);
            out.put("main",expected.isFile()?read(main.getString("sourcePath"),false,true,budget,receipt):text(main.getString("text"),budget));
        }else out.put("main",read(main.getString("path"),false,true,budget,receipt));
        JSONArray overlays=source.getJSONArray("overlays"),overlayText=new JSONArray();if(overlays.length()>32)throw new IOException("Manifest overlay limit");for(int i=0;i<overlays.length();i++)overlayText.put(read(overlays.getString(i),false,true,budget,receipt));out.put("overlays",overlayText);
        JSONArray navigation=source.getJSONArray("navigation"),navigationText=new JSONArray();
        if(navigation.length()>32)throw new IOException("Manifest navigation limit");
        JSONObject navigationSources = source.optJSONObject("navigationSources");
        for(int i=0;i<navigation.length();i++) {
            String path = navigation.getString(i);
            JSONArray folders = navigationSources == null ? null : navigationSources.optJSONArray(path);
            File output = admit(path, true);
            budget.inputs.add(output);
            if (output.isFile()) navigationText.put(read(path,true,false,budget,receipt));
            else if (folders != null && navigationEmpty(folders, budget)) navigationText.put(text("[]", budget));
            else throw new IOException("Build the selected variant to generate its Manifest navigation inputs.");
        }
        out.put("navigation",navigationText);
        JSONArray libraries=source.getJSONArray("libraries"),libraryText=new JSONArray();if(libraries.length()>64)throw new IOException("Manifest library limit");
        for(int i=0;i<libraries.length();i++){
            JSONObject provider=libraries.getJSONObject(i);String producer=provider.optString("projectPath",""),resolved=provider.optString("variant","");JSONObject nested=modules.get(producer);boolean recursive=false;
            if(!producer.isEmpty()&&nested!=null){
                JSONObject nestedInputs=nested.optJSONObject("gradleResourceInputs"),nestedSource=nestedInputs==null?null:nestedInputs.optJSONObject("manifestSources");
                recursive=nestedSource!=null&&"ok".equals(nestedSource.optString("status"))&&resolved.equals(nested.optString("variant"))&&"LIBRARY".equals(nestedSource.optString("type"));
                if(!recursive&&receipt!=null&&receipt.manifestDraftUnder(new File(nested.getJSONObject("metadata").getString("projectDir"))))throw new IOException("Synchronize the actual dependency Manifest variant before previewing its drafts");
            }
            JSONObject entry;
            if(recursive){append(producer,graph,visiting,budget,receipt);entry=new JSONObject().put("module",producer);}
            else entry=read(provider.getString("path"),true,false,budget,receipt);
            String name=provider.getString("name");if(name.length()>512)throw new IOException("Manifest provider name limit");entry.put("name",name);libraryText.put(entry);
        }
        out.put("libraries",libraryText).put("placeholders",new JSONObject(source.getJSONObject("placeholders").toString())).put("options",new JSONObject(source.getJSONObject("options").toString()));visiting.remove(id);
    }
    private JSONObject text(String text,Budget budget)throws Exception{
        byte[] data=bytes(text);if(data.length>65536||++budget.files>128||(budget.bytes+=data.length)>1048576)throw new IOException("Manifest source byte/file limit");return new JSONObject().put("text",text);
    }
    private JSONObject read(String path,boolean dependency,boolean source,Budget budget,IdeDiagnosticsSnapshot receipt)throws Exception{
        check();File file=admit(path,dependency);budget.inputs.add(file);
        if(!file.isFile())throw new IOException("Manifest input missing. Build the selected variant before previewing.");
        if(file.length()>65536)throw new IOException("Manifest input file limit");
        try(InputStream in=source?IdeResourceInputs.open(file,receipt,65536):new FileInputStream(file);ByteArrayOutputStream output=new ByteArrayOutputStream()){
            byte[] buffer=new byte[4096];int count;while((count=in.read(buffer))!=-1){check();if(output.size()+count>65536)throw new IOException("Manifest input byte limit");output.write(buffer,0,count);}
            String value=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(output.toByteArray())).toString();return text(value,budget);
        }
    }
    private boolean navigationEmpty(JSONArray folders, Budget budget) throws Exception {
        if (folders.length()>32) throw new IOException("Manifest navigation source limit");
        boolean empty = true;
        for (int i = 0; i < folders.length(); i++) {
            check();
            File directory = resolveInput(folders.getString(i), false);
            budget.inputs.add(directory);
            if (!directory.exists()) continue;
            if (!directory.isDirectory()) throw new IOException("Manifest navigation source is not a directory");
            try (java.nio.file.DirectoryStream<java.nio.file.Path> matches =
                     java.nio.file.Files.newDirectoryStream(directory.toPath(), "*.xml")) {
                if (matches.iterator().hasNext()) empty = false;
            }
        }
        return empty;
    }

    File transformedOutput() throws Exception {
        JSONObject inputs = modules.get(owner).getJSONObject("gradleResourceInputs");
        JSONObject artifact = inputs.optJSONObject("manifestInput");
        String reference = profile(owner).optString("referencePath");
        if (artifact == null || reference.isEmpty() || !"ok".equals(artifact.optString("status"))
            || !"AGP SingleArtifact.MERGED_MANIFEST".equals(artifact.optString("engine"))
            || !variant.equals(artifact.optString("variant"))) return null;
        File output = admit(artifact.getString("path"), false);
        return output.equals(admit(reference, false)) ? null : output;
    }

    private File admit(String path,boolean dependency)throws Exception{
        File real = resolveInput(path, dependency);
        if(real.exists()&&!real.isFile())throw new IOException("Manifest input is not a regular file");
        return real;
    }
    private File resolveInput(String path,boolean dependency)throws Exception{
        if(path.isEmpty()||path.length()>4096)throw new IOException("Manifest input path limit");File file=new File(path).getAbsoluteFile(),real=file.getCanonicalFile(),anchor=project;
        if(!real.getPath().startsWith(project.getPath()+File.separator)){
            if(!dependency||cache==null||!real.getPath().startsWith(cache.getPath()+File.separator))throw new IOException("Manifest input outside project or Gradle dependency cache");anchor=cache;
        }
        File lexical=file;while(lexical!=null&&!lexical.getCanonicalFile().equals(anchor))lexical=lexical.getParentFile();
        if(lexical==null||!new File(anchor,lexical.toPath().relativize(file.toPath()).toString()).getAbsoluteFile().equals(real))throw new IOException("Manifest input is symlinked");
        if(java.nio.file.Files.isSymbolicLink(file.toPath()))throw new IOException("Manifest input is symlinked");
        return real;
    }
    List<File> inputFiles(){return inputFiles;}
    void assertCurrent(Context context)throws Exception{
        JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());
        if(model.getLong("syncedAt")!=syncedAt||!identity.equals(model.getString("configurationFingerprint")))throw new IdeProjectModelStore.StaleModelException();
    }
    private static byte[] bytes(String text)throws IOException{ByteBuffer encoded=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(text));byte[] bytes=new byte[encoded.remaining()];encoded.get(bytes);return bytes;}
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Manifest input snapshot cancelled");}
}
