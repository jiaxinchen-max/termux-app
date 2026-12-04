package com.termux.ui.ide;

import android.content.Context;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import org.json.*;

/** Ordered source sets from the verified AGP model; resource merge rules stay in the optional engine. */
public final class IdeLayoutSourceSets {
    final File project;
    final String identity;
    final long syncedAt;
    public final String variant,namespace;
    final IdeLinkedResourceIds linkedIds;
    final Set<File> activitySources;
    private final List<List<File>> groups;
    private final Set<Integer> dependencies;
    public final boolean needed;
    private IdeLayoutSourceSets(File project,String identity,long syncedAt,String variant,List<List<File>> groups,boolean needed){
        this(project,identity,syncedAt,variant,groups,needed,Collections.emptySet());
    }
    private IdeLayoutSourceSets(File project,String identity,long syncedAt,String variant,List<List<File>> groups,boolean needed,Set<Integer> dependencies){this(project,identity,syncedAt,variant,groups,needed,dependencies,"");}
    private IdeLayoutSourceSets(File project,String identity,long syncedAt,String variant,List<List<File>> groups,boolean needed,Set<Integer> dependencies,String namespace){this(project,identity,syncedAt,variant,groups,needed,dependencies,namespace,null,Collections.emptySet());}
    private IdeLayoutSourceSets(File project,String identity,long syncedAt,String variant,List<List<File>> groups,boolean needed,Set<Integer> dependencies,String namespace,IdeLinkedResourceIds linkedIds,Set<File> activitySources){
        this.namespace=namespace;
        this.linkedIds=linkedIds;
        this.activitySources=activitySources;
        this.project=project;this.identity=identity;this.syncedAt=syncedAt;this.variant=variant;this.groups=Collections.unmodifiableList(groups);this.needed=needed;this.dependencies=Collections.unmodifiableSet(dependencies);
    }
    public static IdeLayoutSourceSets detect(Context context,File project,File layout)throws Exception{
        IdeProjectModelStore store=new IdeProjectModelStore(context.getFilesDir());
        if(store.read(project)==null)return null;
        IdeToolchain tools=new IdeToolchain(context);
        return fromModel(project,layout,store.readForLanguage(project,tools.identity()),new File(tools.home,".gradle/caches"));
    }
    static JSONObject resourceSnapshot(Context app,IdeDiagnosticsSnapshot receipt)throws Exception{
        IdeLayoutSourceSets sets=detect(app,receipt.project,receipt.file);
        if(sets==null||!sets.needed)return singleRootSnapshot(receipt.project,receipt.file,receipt);
        sets.assertCurrent(app);JSONArray input=sets.snapshot(receipt);JSONObject merged=new IdeNativeLanguageClient().mergeResources(app,receipt,input);
        sets.assertCurrent(app);if(!input.toString().equals(sets.snapshot(receipt).toString()))throw new IOException("Resources changed while preparing preview");
        return merged.getJSONObject("files");
    }
    static IdeLayoutSourceSets fromModel(File project,File layout,JSONObject model)throws Exception{
        return fromModel(project,layout,model,null);
    }
    static IdeLayoutSourceSets fromModel(File project,File layout,JSONObject model,File dependencyCache)throws Exception{
        File canonical=project.getCanonicalFile(),current=layout.getParentFile().getParentFile().getCanonicalFile();
        IdeModuleContexts.Module owner=new IdeModuleContexts(model).forResourceFile(layout);
        if(owner==null||!owner.type.equals("Android"))return null;
        JSONObject raw=null;JSONArray modules=model.getJSONArray("modules");
        for(int i=0;i<modules.length();i++)if(modules.getJSONObject(i).getJSONObject("metadata").getString("projectPath").equals(owner.path))raw=modules.getJSONObject(i);
        if(raw==null)throw new IOException("Missing layout module");
        JSONObject inputs=raw.optJSONObject("gradleResourceInputs");
        JSONObject libraries=raw.optJSONObject("libraries");
        boolean resourceDependencies=false;
        if(libraries!=null)for(Iterator<String> keys=libraries.keys();keys.hasNext();){String type=IdeModuleContexts.libraryType(libraries.getJSONObject(keys.next()).get("type"));if(type.equals("ANDROID_LIBRARY")||type.equals("PROJECT"))resourceDependencies=true;}
        if(inputs!=null&&("ok".equals(inputs.optString("status"))||resourceDependencies))return fromInputs(canonical,current,owner,model,inputs,dependencyCache);
        if(resourceDependencies)throw new IdeProjectModelStore.StaleModelException();
        JSONArray providers=raw.getJSONArray("selectedSourceSets");if(providers.length()<1||providers.length()>16)throw new IOException("Source-set limit");
        JSONObject artifact=raw.optJSONObject("artifact");if(artifact!=null)artifact=artifact.optJSONObject("mainArtifact");
        JSONArray generated=artifact==null?null:artifact.optJSONArray("generatedResourceFolders");
        if(generated!=null&&generated.length()>0){
            boolean grouped=false;for(int i=0;i<providers.length();i++)if(providers.getJSONObject(i).optBoolean("ideGeneratedResources"))grouped=true;
            if(!grouped)throw new IdeProjectModelStore.StaleModelException();
        }
        List<List<File>> groups=new ArrayList<>();int roots=0,existing=0;boolean selected=false;
        for(int i=0;i<providers.length();i++){
            JSONArray dirs=providers.getJSONObject(i).optJSONArray("resDirectories");if(dirs==null||dirs.length()==0)continue;
            if(dirs.length()>16)throw new IOException("Source-set root limit");List<File> group=new ArrayList<>();
            for(int j=0;j<dirs.length();j++){
                if(++roots>64)throw new IOException("Resource root limit");File file=new File(dirs.getString(j)).getAbsoluteFile(),real=file.getCanonicalFile();
                if(!real.getPath().startsWith(canonical.getPath()+File.separator))throw new IOException("Variant resource roots outside project are not supported");
                // Android /data/data and macOS /var may alias ancestors of the project.
                // Permit that root alias, while rejecting links below the project boundary.
                File anchor=file;while(anchor!=null&&!anchor.getCanonicalFile().equals(canonical))anchor=anchor.getParentFile();
                if(anchor==null||!new File(canonical,anchor.toPath().relativize(file.toPath()).toString()).getAbsoluteFile().equals(real))throw new IOException("Symlinked variant resource root");
                if(real.exists()&&!real.isDirectory())throw new IOException("Resource root is not a directory");
                if(real.isDirectory())existing++;if(real.equals(current))selected=true;group.add(real);
            }
            groups.add(Collections.unmodifiableList(group));
        }
        return new IdeLayoutSourceSets(canonical,model.getString("configurationFingerprint"),model.getLong("syncedAt"),owner.variant,groups,existing>1||existing>0&&!selected,Collections.emptySet(),owner.namespace,null,owner.ownedSourceRoots);
    }
    private static IdeLayoutSourceSets fromInputs(File project,File current,IdeModuleContexts.Module owner,JSONObject model,JSONObject inputs,File cache)throws Exception{
        if(!"ok".equals(inputs.optString("status")))throw new IOException("AGP resource inputs unavailable: "+inputs.optString("message","Synchronize again"));
        if(!IdeGradleResourceInputs.supportsAgp(inputs.optString("agp"))||!owner.variant.equals(inputs.optString("variant")))throw new IdeProjectModelStore.StaleModelException();
        JSONArray layers=inputs.getJSONArray("layers");if(layers.length()<1||layers.length()>16)throw new IOException("Resource layer limit");
        List<List<File>> groups=new ArrayList<>();Set<Integer> dependencies=new HashSet<>();int count=0,existing=0;boolean selected=false;
        for(int i=0;i<layers.length();i++){
            JSONObject layer=layers.getJSONObject(i);Object marker=layer.get("dependency");if(!(marker instanceof Boolean))throw new IOException("Invalid resource dependency marker");boolean dependency=(Boolean)marker;
            JSONArray roots=layer.getJSONArray("roots");if(roots.length()>16)throw new IOException("Resource root limit");if(roots.length()==0)continue;
            List<File> group=new ArrayList<>();
            for(int j=0;j<roots.length();j++){
                if(++count>64)throw new IOException("Resource root limit");String path=roots.getString(j);if(path.length()>4096)throw new IOException("Resource path limit");
                File root=new File(path).getAbsoluteFile(),real=root.getCanonicalFile(),anchor=project;
                if(!real.getPath().startsWith(project.getPath()+File.separator)){
                    if(!dependency||cache==null||!real.getPath().startsWith(cache.getCanonicalPath()+File.separator))throw new IOException("Resource root outside project or Gradle dependency cache");anchor=cache.getCanonicalFile();
                }
                File lexical=root;while(lexical!=null&&!lexical.getCanonicalFile().equals(anchor))lexical=lexical.getParentFile();
                if(lexical==null||!new File(anchor,lexical.toPath().relativize(root.toPath()).toString()).getAbsoluteFile().equals(real))throw new IOException("Symlinked resource input root");
                if(real.exists()&&!real.isDirectory())throw new IOException("Resource input root is not a directory");
                if(dependency&&!real.isDirectory())throw new MissingDependencyResourcesException();
                if(real.isDirectory())existing++;if(real.equals(current))selected=true;group.add(real);
            }
            if(dependency)dependencies.add(groups.size());groups.add(Collections.unmodifiableList(group));
        }
        if(groups.isEmpty())throw new IOException("No resource input groups");
        IdeLinkedResourceIds linkedIds=IdeLinkedResourceIds.fromModel(project,inputs.optJSONObject("linkedResourceIds"),owner.variant);
        return new IdeLayoutSourceSets(project,model.getString("configurationFingerprint"),model.getLong("syncedAt"),owner.variant,groups,existing>1||existing>0&&!selected,dependencies,owner.namespace,linkedIds,owner.ownedSourceRoots);
    }
    /** Retain AGP ordering/grouping for this module's sources without flattening dependency packages. */
    static IdeLayoutSourceSets moduleValues(File project, IdeModuleContexts.Module owner, JSONObject raw, JSONObject model, File cache) throws Exception {
        JSONObject original = raw.getJSONObject("gradleResourceInputs"), inputs = new JSONObject(original.toString());
        JSONArray layers = original.getJSONArray("layers"), own = new JSONArray();
        for (int i = 0; i < layers.length(); i++) {
            JSONObject layer = layers.getJSONObject(i);
            Object dependency=layer.get("dependency");if(!(dependency instanceof Boolean))throw new IOException("Invalid resource dependency marker");
            if (!(Boolean)dependency) own.put(new JSONObject(layer.toString()));
        }
        inputs.put("layers", own);
        return fromInputs(project.getCanonicalFile(), null, owner, model, inputs, cache);
    }
    static IdeLayoutSourceSets dependencyValues(File project, IdeModuleContexts.Module owner, File root, JSONObject model, File cache, String agp) throws Exception {
        JSONObject inputs = new JSONObject().put("status", "ok").put("agp", agp).put("variant", owner.variant)
            .put("layers", new JSONArray().put(new JSONObject().put("dependency", true).put("roots", new JSONArray().put(root.getPath()))));
        return fromInputs(project.getCanonicalFile(), null, owner, model, inputs, cache);
    }
    static final class MissingDependencyResourcesException extends IOException{
        MissingDependencyResourcesException(){super("Dependency resource output missing. Build the selected variant before previewing.");}
    }
    List<File> watchRoots(){List<File> roots=new ArrayList<>();for(List<File> group:groups)for(File root:group)if(!roots.contains(root))roots.add(root);return Collections.unmodifiableList(roots);}
    void assertCurrent(Context context)throws Exception{
        JSONObject current=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());
        if(current.getLong("syncedAt")!=syncedAt||!identity.equals(current.getString("configurationFingerprint")))throw new IdeProjectModelStore.StaleModelException();
    }
    /** One JSON object per physical root; roots of the same source set must never become overlays. */
    JSONArray snapshot()throws Exception{
        return snapshotImages(null);
    }
    JSONArray snapshot(IdeDiagnosticsSnapshot receipt)throws Exception{return snapshotImages(receipt);}
    JSONArray snapshotValues(IdeDiagnosticsSnapshot receipt)throws Exception{return snapshotImages(receipt, true);}
    static JSONObject singleRootSnapshot(File project,File layout)throws Exception{return singleRootSnapshot(project,layout,null);}
    static JSONObject singleRootSnapshot(File project,File layout,IdeDiagnosticsSnapshot receipt)throws Exception{
        File canonical=project.getCanonicalFile(),absolute=layout.getAbsoluteFile().getParentFile().getParentFile(),root=absolute.getCanonicalFile(),anchor=absolute;
        while(anchor!=null&&!anchor.getCanonicalFile().equals(canonical))anchor=anchor.getParentFile();
        if(anchor==null||!root.getPath().startsWith(canonical.getPath()+File.separator)||!new File(canonical,anchor.toPath().relativize(absolute.toPath()).toString()).getAbsoluteFile().equals(root))throw new IOException("Resource root outside project or symlinked");
        return new IdeLayoutSourceSets(canonical,"",0,"",Collections.singletonList(Collections.singletonList(root)),false).snapshotImages(receipt).getJSONObject(0).getJSONArray("roots").getJSONObject(0);
    }
    static boolean imagePath(String path){return path.length()<=256&&path.matches("(?:drawable|mipmap)(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*(?:\\.9\\.png|\\.(?:png|jpg|jpeg|webp))");}
    static boolean fontPath(String path){return path.length()<=256&&path.matches("font(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*\\.(?:ttf|otf)");}
    private JSONArray snapshotImages(IdeDiagnosticsSnapshot receipt)throws Exception{
        return snapshotImages(receipt, false);
    }
    private JSONArray snapshotImages(IdeDiagnosticsSnapshot receipt, boolean valuesOnly)throws Exception{
        JSONArray output=new JSONArray();int[] budget={0,0,0};int index=0;
        for(List<File> group:groups){
            JSONArray roots=new JSONArray();for(File root:group){check();JSONObject files=new JSONObject();File[] directories=root.listFiles();if(root.isDirectory()&&directories==null)throw new IOException("Unreadable resource root");
                if(!root.getAbsoluteFile().equals(root.getCanonicalFile()))throw new IOException("Resource input root changed to a symlink");
                if(dependencies.contains(index)&&!root.isDirectory())throw new MissingDependencyResourcesException();
                if(directories!=null){Arrays.sort(directories,Comparator.comparing(File::getName));for(File directory:directories){
                    if(valuesOnly&&!directory.getName().matches("values(?:-[A-Za-z0-9_+.-]+)?"))continue;
                    if(!directory.getName().matches("(?:values|layout|drawable|color|mipmap|font)(?:-[A-Za-z0-9_+.-]+)?"))continue;
                    if(!directory.isDirectory()||!directory.getAbsoluteFile().equals(directory.getCanonicalFile()))throw new IOException("Resource directory is not a regular directory");
                    File[] children=directory.listFiles();if(children==null)throw new IOException("Unreadable resource directory");Arrays.sort(children,Comparator.comparing(File::getName));
                    for(File file:children){check();String path=directory.getName()+"/"+file.getName();boolean xml=file.getName().endsWith(".xml"),image=imagePath(path),font=fontPath(path);if(!xml&&!image&&!font)continue;int limit=xml?65536:1048576;
                        if(!file.isFile()||!file.getAbsoluteFile().equals(file.getCanonicalFile()))throw new IOException("Resource file is not a regular file");
                        if(++budget[0]>128||file.length()>limit)throw new IOException("Resource snapshot file limit");
                        try(InputStream in=IdeResourceInputs.open(file,xml?receipt:null,limit);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                            byte[] buffer=new byte[4096];int count;while((count=in.read(buffer))!=-1){check();if(bytes.size()+count>limit)throw new IOException("Resource file limit");bytes.write(buffer,0,count);}
                            budget[1]+=bytes.size();if(xml)budget[2]+=bytes.size();if(budget[1]>4194304||budget[2]>1048576)throw new IOException("Resource snapshot byte limit");
                            byte[] data=bytes.toByteArray();if(xml){String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();files.put(path,text);}
                            else files.put(path,new JSONObject().put("base64",java.util.Base64.getEncoder().encodeToString(data)));
                        }
                    }
                }}roots.put(files);
            }
            output.put(new JSONObject().put("name","source"+index).put("dependency",dependencies.contains(index)).put("roots",roots));index++;
        }
        return output;
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Resource snapshot cancelled");}
}
