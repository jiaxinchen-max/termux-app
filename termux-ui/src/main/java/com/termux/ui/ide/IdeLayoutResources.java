package com.termux.ui.ide;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;

/** Immutable, bounded resource snapshot. Original AAPT ranks qualified directories; no project code executes. */
public final class IdeLayoutResources {
    static final int FILE_LIMIT=64*1024, TOTAL_LIMIT=512*1024, LAYOUT_LIMIT=32;
    public final Map<String,String> values,layouts,drawables;
    public final Set<String> nativeImages,nativeFonts;
    final Set<String> colors;
    public final IdeLayoutStyles styles;
    public final IdeLayoutManifest manifest;
    public final String currentLayout;
    public final List<String> warnings;
    public final boolean requiresResourcePlugin;
    private final android.content.res.Configuration configuration;
    android.content.res.Configuration configuration(){return configuration==null?null:new android.content.res.Configuration(configuration);}
    public IdeLayoutResources(Map<String,String> values,Map<String,String> layouts,String currentLayout) {
        this(values,layouts,Collections.emptyMap(),currentLayout,IdeLayoutStyles.empty(),IdeLayoutManifest.empty(),Collections.emptyList(),false,null,Collections.emptySet(),Collections.emptySet(),Collections.emptySet());
    }
    private IdeLayoutResources(Map<String,String> values,Map<String,String> layouts,Map<String,String> drawables,String currentLayout,IdeLayoutStyles styles,IdeLayoutManifest manifest,List<String> warnings,boolean requiresResourcePlugin,android.content.res.Configuration requested,Collection<String> nativeImages,Collection<String> nativeFonts,Collection<String> colorFiles) {
        this.configuration=requested==null?null:new android.content.res.Configuration(requested);
        this.requiresResourcePlugin=requiresResourcePlugin;
        this.values=Collections.unmodifiableMap(new LinkedHashMap<>(values));
        this.nativeImages=Collections.unmodifiableSet(new LinkedHashSet<>(nativeImages));
        this.nativeFonts=Collections.unmodifiableSet(new LinkedHashSet<>(nativeFonts));
        Set<String> colors=new TreeSet<>(colorFiles);
        for(String reference:values.keySet())if(reference.startsWith("@color/"))colors.add(reference);
        this.colors=Collections.unmodifiableSet(colors);
        this.layouts=Collections.unmodifiableMap(new LinkedHashMap<>(layouts));
        this.drawables=Collections.unmodifiableMap(new LinkedHashMap<>(drawables));
        this.currentLayout=currentLayout;this.styles=styles;this.manifest=manifest;this.warnings=Collections.unmodifiableList(new ArrayList<>(warnings));
    }
    public static IdeLayoutResources read(File project,File layout)throws Exception {
        return read(project,layout,null,null);
    }
    IdeLayoutResources withManifest(IdeLayoutManifest selected){
        List<String> next=new ArrayList<>(warnings);next.removeAll(manifest.warnings);next.addAll(selected.warnings);
        return new IdeLayoutResources(values,layouts,drawables,currentLayout,styles,selected,next,requiresResourcePlugin,configuration,nativeImages,nativeFonts,colors);
    }
    IdeLayoutResources withPackageLayouts(List<com.termux.ide.plugin.api.ResourcePlugin.PackageValues> packages,
            com.termux.ide.plugin.api.ResourcePlugin selector,android.content.res.Configuration requested)throws Exception{
        if(packages.isEmpty())return this;
        Map<String,String> combined=new LinkedHashMap<>(layouts);
        List<String> notices=new ArrayList<>(warnings);
        for(com.termux.ide.plugin.api.ResourcePlugin.PackageValues scope:packages){
            if(scope.namespace.equals(styles.namespace))continue;
            org.json.JSONObject archive=scope.archiveFiles();Map<String,String> files=new TreeMap<>();
            for(Iterator<String> keys=archive.keys();keys.hasNext();){
                String path=keys.next();
                if(path.matches("layout(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*\\.xml"))files.put(path,archive.getString(path));
            }
            Map<String,String> selected=new LinkedHashMap<>();
            mergedXml(files,IdeLayoutConfigurations.folders(files,"layout",selector,requested,notices),"layout","",selected);
            for(Map.Entry<String,String> layout:selected.entrySet())combined.put("@"+scope.namespace+":"+layout.getKey().substring(1),layout.getValue());
        }
        return new IdeLayoutResources(values,combined,drawables,currentLayout,styles,manifest,notices,requiresResourcePlugin,configuration,nativeImages,nativeFonts,colors);
    }
    public static IdeLayoutResources read(File project,File layout,com.termux.ide.plugin.api.ResourcePlugin selector,android.content.res.Configuration requested)throws Exception {return read(project,layout,selector,requested,null);}
    static IdeLayoutResources read(File project,File layout,com.termux.ide.plugin.api.ResourcePlugin selector,android.content.res.Configuration requested,IdeDiagnosticsSnapshot receipt)throws Exception {return read(project,layout,selector,requested,receipt,"");}
    static IdeLayoutResources read(File project,File layout,com.termux.ide.plugin.api.ResourcePlugin selector,android.content.res.Configuration requested,IdeDiagnosticsSnapshot receipt,String namespace)throws Exception {
        if(selector!=null&&requested==null)throw new IllegalArgumentException("Missing preview configuration");
        Map<String,String> layouts=new LinkedHashMap<>(),drawables=new LinkedHashMap<>();List<String> warnings=new ArrayList<>();
        String name=layout.getName(),current=name.matches("[a-z_][a-z0-9_]*\\.xml")?"@layout/"+name.substring(0,name.length()-4):"";
        File root=project.getCanonicalFile(),res=layout.getParentFile().getParentFile().getCanonicalFile();
        if(!res.getPath().startsWith(root.getPath()+File.separator))return new IdeLayoutResources(Collections.emptyMap(),layouts,drawables,current,IdeLayoutStyles.empty(),IdeLayoutManifest.empty(),Collections.singletonList("layout resources outside project"),false,null,Collections.emptySet(),Collections.emptySet(),Collections.emptySet());
        List<File> values=IdeLayoutConfigurations.directories(res,"values",selector,requested,warnings);Collections.reverse(values);
        IdeLayoutStyles styles=IdeLayoutStyles.read(project,layout,values,selector,requested,receipt,namespace);IdeLayoutManifest manifest=IdeLayoutManifest.read(project,layout,receipt);
        warnings.addAll(styles.warnings);warnings.addAll(manifest.warnings);
        if(!layout.getParentFile().getName().equals("layout"))warnings.add(selector==null?"layout qualifiers: default includes only":"explicit qualified root; references use the preview profile");
        readXmlDirectories(IdeLayoutConfigurations.directories(res,"layout",selector,requested,warnings),"layout",current,layouts,warnings,receipt);
        readXmlDirectories(IdeLayoutConfigurations.directories(res,"drawable",selector,requested,warnings),"drawable","",drawables,warnings,receipt);
        Set<String> colors=colorNames(IdeLayoutConfigurations.directories(res,"color",selector,requested,warnings));
        return new IdeLayoutResources(styles.values,layouts,drawables,current,styles,manifest,warnings,selector==null&&IdeLayoutConfigurations.qualified(res),selector==null?null:requested,imageNames(res),fontNames(res),colors);
    }
    private static Set<String> colorNames(List<File> directories)throws IOException{
        Set<String> names=new TreeSet<>();
        for(File directory:directories){
            File[] files=directory.listFiles();
            if(files==null)continue;
            Arrays.sort(files,Comparator.comparing(File::getName));
            for(File file:files){
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Resource inventory cancelled");
                if(file.getName().matches("[a-z_][a-z0-9_]*\\.xml")&&file.isFile()
                    &&file.getAbsoluteFile().equals(file.getCanonicalFile()))names.add(imageReference(directory.getName()+"/"+file.getName()));
                if(names.size()>=128)return names;
            }
        }
        return names;
    }

    List<String> colorChoices(boolean drawable){
        Set<String> references=new LinkedHashSet<>();
        if(drawable){references.addAll(drawables.keySet());references.addAll(nativeImages);}
        references.addAll(colors);
        references.add("@null");
        return new ArrayList<>(references);
    }
    private static Set<String> fontNames(File res)throws IOException{
        Set<String> names=new TreeSet<>();File[] directories=res.listFiles();if(directories==null)return names;
        scan:for(File directory:directories){if(!directory.getName().matches("font(?:-[A-Za-z0-9_+.-]+)?")||!directory.isDirectory()||!directory.getAbsoluteFile().equals(directory.getCanonicalFile()))continue;File[] entries=directory.listFiles();if(entries==null)continue;
            for(File file:entries){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Font inventory cancelled");String path=directory.getName()+"/"+file.getName();if((IdeLayoutSourceSets.fontPath(path)||path.matches("font(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*\\.xml"))&&file.isFile()&&file.getAbsoluteFile().equals(file.getCanonicalFile()))names.add(imageReference(path));if(names.size()>=128)break scan;}
        }return names;
    }
    private static Set<String> imageNames(File res)throws IOException{
        Set<String> names=new TreeSet<>();File[] directories=res.listFiles();if(directories==null)return names;
        scan:for(File directory:directories){if(!directory.getName().matches("(?:drawable|mipmap)(?:-[A-Za-z0-9_+.-]+)?")||!directory.isDirectory()||!directory.getAbsoluteFile().equals(directory.getCanonicalFile()))continue;File[] entries=directory.listFiles();if(entries==null)continue;
            for(File file:entries){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Resource inventory cancelled");String path=directory.getName()+"/"+file.getName();if((IdeLayoutSourceSets.imagePath(path)||path.matches("mipmap(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*\\.xml"))&&file.isFile()&&file.getAbsoluteFile().equals(file.getCanonicalFile()))names.add(imageReference(path));if(names.size()>=128)break scan;}
        }return names;
    }
    private static String imageReference(String path){String folder=path.substring(0,path.indexOf('/')).split("-",2)[0],name=path.substring(path.indexOf('/')+1);name=name.substring(0,name.endsWith(".9.png")?name.length()-6:name.lastIndexOf('.'));return "@"+folder+"/"+name;}
    private static void readXmlDirectories(List<File> directories,String type,String skip,Map<String,String> entries,List<String> warnings,IdeDiagnosticsSnapshot receipt)throws IOException {
        // Resolve per-name precedence before reading, so lower-ranked duplicates cannot consume the byte budget.
        Map<String,File> chosen=new LinkedHashMap<>();
        scan:for(File directory:directories){
            if(!directory.getCanonicalFile().equals(directory.getAbsoluteFile())){warnings.add(type+" directory symlink");continue;}
            File[] files=directory.listFiles();if(files==null)continue;Arrays.sort(files,Comparator.comparing(File::getName));
            for(File file:files) {
                if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Resource snapshot cancelled");
                if(!file.getName().matches("[a-z_][a-z0-9_]*\\.xml"))continue;
                String key="@"+type+"/"+file.getName().substring(0,file.getName().length()-4);
                if(key.equals(skip)||chosen.containsKey(key))continue;
                if(chosen.size()>=LAYOUT_LIMIT){warnings.add(type+" snapshot file limit");break scan;}
                if(!file.getCanonicalFile().equals(file.getAbsoluteFile())||!file.isFile()){warnings.add(key+" (symlink or not a file)");continue;}
                if(file.length()>FILE_LIMIT){warnings.add(key+" (file limit)");continue;}
                chosen.put(key,file);
            }
        }
        int total=0;
        for(Map.Entry<String,File> entry:chosen.entrySet()){
            String key=entry.getKey();File file=entry.getValue();
            try(InputStream in=IdeResourceInputs.open(file,receipt,FILE_LIMIT);ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                byte[] buffer=new byte[4096];int count;
                while((count=in.read(buffer))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Resource snapshot cancelled");if(out.size()+count>FILE_LIMIT)throw new IOException("file limit");out.write(buffer,0,count);}
                if(total+out.size()>TOTAL_LIMIT){warnings.add(key+" (snapshot byte limit)");continue;}
                String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(out.toByteArray())).toString();
                total+=out.size();entries.put(key,text);
            }catch(InterruptedIOException error){throw error;}catch(IOException error){warnings.add(key+" (unreadable XML)");}
        }
    }
    static IdeLayoutResources merged(IdeLayoutResources base,org.json.JSONObject input,com.termux.ide.plugin.api.ResourcePlugin selector,android.content.res.Configuration requested)throws Exception{return merged(base,input,selector,requested,"");}
    static IdeLayoutResources merged(IdeLayoutResources base,org.json.JSONObject input,com.termux.ide.plugin.api.ResourcePlugin selector,android.content.res.Configuration requested,String namespace)throws Exception{
        if(selector==null||requested==null)throw new IOException("Missing resource configuration engine");
        if(input.length()>256)throw new IOException("Merged resource file limit");Map<String,String> files=new TreeMap<>();Set<String> images=new TreeSet<>(),fonts=new TreeSet<>();int bytes=0,imageBytes=0;
        for(Iterator<String> keys=input.keys();keys.hasNext();){String path=keys.next();
            Object value=input.get(path);
            // Only the optional native resource preview consumes images. The editable XML
            // renderer keeps reporting unresolved references when such an image is used.
            if(value instanceof org.json.JSONObject){org.json.JSONObject image=(org.json.JSONObject)value;Object data=image.opt("base64");if((!IdeLayoutSourceSets.imagePath(path)&&!IdeLayoutSourceSets.fontPath(path))||image.length()!=1||!(data instanceof String)||((String)data).length()>1398104||(imageBytes+=((String)data).length())>6*1024*1024)throw new IOException("Invalid merged image snapshot");if(IdeLayoutSourceSets.fontPath(path))fonts.add(imageReference(path));else images.add(imageReference(path));continue;}
            if(path.length()>256||!path.matches("(?:values|layout|drawable|color|mipmap|font)(?:-[A-Za-z0-9_+.-]+)?/[A-Za-z0-9_.-]+\\.xml"))throw new IOException("Invalid merged resource path");
            if(!(value instanceof String))throw new IOException("Invalid merged resource content");String text=(String)value;int length=text.getBytes(StandardCharsets.UTF_8).length;
            if(path.startsWith("font/")||path.startsWith("font-"))fonts.add(imageReference(path));
            if(path.startsWith("mipmap/")||path.startsWith("mipmap-"))images.add(imageReference(path));
            if(length>FILE_LIMIT||(bytes+=length)>4*TOTAL_LIMIT)throw new IOException("Merged resource byte limit");files.put(path,text);
        }
        List<String> warnings=new ArrayList<>(base.manifest.warnings),values=IdeLayoutConfigurations.folders(files,"values",selector,requested,warnings);Collections.reverse(values);
        IdeLayoutStyles styles=IdeLayoutStyles.read(files,values,selector,requested,namespace);warnings.addAll(styles.warnings);Map<String,String> layouts=new LinkedHashMap<>(),drawables=new LinkedHashMap<>();
        mergedXml(files,IdeLayoutConfigurations.folders(files,"layout",selector,requested,warnings),"layout",base.currentLayout,layouts);
        mergedXml(files,IdeLayoutConfigurations.folders(files,"drawable",selector,requested,warnings),"drawable","",drawables);
        Set<String> colorFolders=new HashSet<>(IdeLayoutConfigurations.folders(files,"color",selector,requested,warnings));
        Set<String> colors=new TreeSet<>();
        for(String path:files.keySet())if(path.matches("color(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*\\.xml")
            &&colorFolders.contains(path.substring(0,path.indexOf('/'))))colors.add(imageReference(path));
        return new IdeLayoutResources(styles.values,layouts,drawables,base.currentLayout,styles,base.manifest,warnings,false,requested,images,fonts,colors);
    }
    private static void mergedXml(Map<String,String> files,List<String> folders,String type,String skip,Map<String,String> entries)throws IOException{
        int total=0;for(String folder:folders)for(Map.Entry<String,String> file:files.entrySet()){
            if(!file.getKey().startsWith(folder+"/"))continue;String name=file.getKey().substring(folder.length()+1);if(!name.matches("[a-z_][a-z0-9_]*\\.xml"))throw new IOException("Invalid merged XML name");
            String key="@"+type+"/"+name.substring(0,name.length()-4);if(key.equals(skip)||entries.containsKey(key))continue;
            total+=file.getValue().getBytes(StandardCharsets.UTF_8).length;if(entries.size()>=LAYOUT_LIMIT||total>TOTAL_LIMIT)throw new IOException("Merged XML snapshot limit");entries.put(key,file.getValue());
        }
    }
}
