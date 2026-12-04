package com.termux.ide.designer.drawables;

import com.termux.ide.plugin.api.LayoutArchivePlugin;
import static com.termux.ide.plugin.api.LayoutArchivePlugin.PackageImages.FIRST_PRIVATE_DEPENDENCY_ID;
import static com.termux.ide.plugin.api.LayoutArchivePlugin.PackageImages.LAST_PRIVATE_DEPENDENCY_ID;
import com.termux.ide.plugin.api.ResourcePlugin;
import com.termux.ide.designer.widgets.OriginalValues;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.ZipFile;
import org.json.*;

/** Native AAPT2 owns symbols and visibility; this adapter only orders and admits private archives. */
final class NativePackageArchives {
    private static final String RECEIPT="private-packages.json";
    static File compile(SystemLayoutArchive engine,File directory,JSONObject files,String namespace,List<ResourcePlugin.PackageValues> inputs,File aapt,File platform,Map<String,String> environment,String stableIds)throws IOException {
        if(namespace.isEmpty()||!ResourcePlugin.Namespace.valid(namespace)||inputs.size()>32)throw new IOException("Invalid native package scope");
        String[] existing=directory.list();if(!directory.isDirectory()||!directory.getAbsoluteFile().equals(directory.getCanonicalFile())||existing==null||existing.length!=0)throw new IOException("Expected empty native package task");
        Map<String,SystemLayoutArchive.ArchiveSource> scopes=new TreeMap<>();
        Map<String,Set<String>> dependencies=new LinkedHashMap<>();
        NativeLayoutGraph layouts=new NativeLayoutGraph();
        Set<String> ids=new HashSet<>();long bytes=0;
        for(ResourcePlugin.PackageValues input:inputs){
            check();if(input.namespace.isEmpty()||!ResourcePlugin.Namespace.valid(input.namespace)||!ids.add(input.id))throw new IOException("Invalid native package identity");
            // The current merged table already owns packages with the same declared namespace.
            if(input.namespace.equals(namespace))continue;
            if(scopes.containsKey(input.namespace))throw new IOException("Ambiguous native resource package namespace");
            try{
                JSONObject filesForPackage=input.archiveFiles();
                bytes+=filesForPackage.toString().getBytes(StandardCharsets.UTF_8).length;
                if(bytes>8*1024*1024)throw new IOException("Native package input byte limit");
                String root="layout/"+LayoutArchivePlugin.ROOT+".xml";
                for(Iterator<String> keys=filesForPackage.keys();keys.hasNext();){
                    String path=keys.next();
                    if(path.startsWith("layout")&&path.endsWith("/"+LayoutArchivePlugin.ROOT+".xml"))throw new IOException("Reserved native preview layout name");
                }
                filesForPackage.put(root,"<View/>");
                SystemLayoutArchive.ArchiveSource prepared=SystemLayoutArchive.preparePackage(filesForPackage,input.namespace,layouts);
                scopes.put(input.namespace,prepared);
                Set<String> references=new LinkedHashSet<>(prepared.referencedPackages);
                Map<String,String> values=new LinkedHashMap<>();int valueBytes=0;
                for(Iterator<String> keys=filesForPackage.keys();keys.hasNext();){
                    String path=keys.next();
                    if(!path.startsWith("values/")&&!path.startsWith("values-"))continue;
                    String text=filesForPackage.getString(path);int size=text.getBytes(StandardCharsets.UTF_8).length;
                    if(values.size()==32||valueBytes+size>512*1024){references.addAll(OriginalValues.referencedPackages(input.namespace,values));values.clear();valueBytes=0;}
                    values.put(path,text);valueBytes+=size;
                }
                if(!values.isEmpty())references.addAll(OriginalValues.referencedPackages(input.namespace,values));
                dependencies.put(input.namespace,references);
            }catch(JSONException invalid){throw new IOException("Invalid native package files",invalid);}
        }
        SystemLayoutArchive.ArchiveSource primary=SystemLayoutArchive.preparePackage(files,namespace,layouts);
        layouts.validate();
        for(Set<String> refs:dependencies.values())for(String ref:refs)if(!scopes.containsKey(ref))throw new IOException("Missing native dependency package: "+ref);
        Map<String,Integer> packageIds=new LinkedHashMap<>();for(String name:scopes.keySet())packageIds.put(name,LAST_PRIVATE_DEPENDENCY_ID-packageIds.size());
        List<File> archives=new ArrayList<>();JSONArray receipt=new JSONArray();Set<String> completed=new HashSet<>();long outputBytes=0;
        try{
            while(completed.size()<scopes.size()){
                boolean progress=false;
                for(SystemLayoutArchive.ArchiveSource scope:scopes.values()){
                    check();if(completed.contains(scope.namespace)||!completed.containsAll(dependencies.get(scope.namespace)))continue;
                    String child=String.format(Locale.ROOT,"p%02d",packageIds.get(scope.namespace)-FIRST_PRIVATE_DEPENDENCY_ID);File task=new File(directory,child);if(!task.mkdir())throw new IOException("Cannot create native dependency task");
                    File apk=engine.compilePackage(task,scope,aapt,platform,environment,archives,packageIds.get(scope.namespace),"");
                    if((outputBytes+=apk.length())>16*1024*1024)throw new IOException("Native dependency archive byte limit");
                    receipt.put(new JSONObject().put("namespace",scope.namespace).put("id",packageIds.get(scope.namespace)).put("directory",child).put("bytes",apk.length()).put("sha256",sha(apk)));
                    completed.add(scope.namespace);archives.add(apk);progress=true;
                }
                if(!progress)throw new IOException("Native resource package dependency cycle");
            }
            File main=new File(directory,"main");if(!main.mkdir())throw new IOException("Cannot create main native package task");
            File apk=engine.compilePackage(main,primary,aapt,platform,environment,archives,0x7f,stableIds);
            if((outputBytes+=apk.length())>16*1024*1024)throw new IOException("Native package archive byte limit");
            JSONObject descriptor=new JSONObject().put("schemaVersion",1).put("mainNamespace",namespace).put("mainSha256",sha(apk)).put("packages",receipt);
            Files.write(new File(main,RECEIPT).toPath(),descriptor.toString().getBytes(StandardCharsets.UTF_8));return apk;
        }catch(JSONException invalid){throw new IOException("Invalid native package receipt",invalid);}
    }
    static final class Splits {
        final String mainNamespace;final String[] paths;final Map<String,Integer> namespaces;
        final boolean localFonts;
        Splits(String mainNamespace,List<String> paths,Map<String,Integer> namespaces,boolean localFonts){this.mainNamespace=mainNamespace;this.paths=paths.toArray(new String[0]);this.namespaces=Collections.unmodifiableMap(new LinkedHashMap<>(namespaces));this.localFonts=localFonts;}
    }
    static Splits read(File apk)throws IOException {
        File receipt=new File(apk.getParentFile(),RECEIPT);List<String> paths=new ArrayList<>();Map<String,Integer> namespaces=new LinkedHashMap<>();if(!receipt.exists())return new Splits("",paths,namespaces,false);
        if(!receipt.isFile()||receipt.length()>65536||!receipt.getAbsoluteFile().equals(receipt.getCanonicalFile())||!apk.getAbsoluteFile().equals(apk.getCanonicalFile()))throw new IOException("Invalid native package receipt path");
        try{
            JSONObject descriptor=new JSONObject(new String(Files.readAllBytes(receipt.toPath()),StandardCharsets.UTF_8));
            String mainNamespace=descriptor.getString("mainNamespace");
            if(descriptor.length()!=4||mainNamespace.isEmpty()||!ResourcePlugin.Namespace.valid(mainNamespace)||descriptor.getInt("schemaVersion")!=1||!sha(apk).equals(descriptor.getString("mainSha256")))throw new IOException("Native main archive changed");
            JSONArray all=descriptor.getJSONArray("packages");if(all.length()>32)throw new IOException("Native split count limit");Set<String> directories=new HashSet<>();Set<Integer> ids=new HashSet<>();long total=apk.length();File parent=apk.getParentFile().getParentFile().getCanonicalFile();boolean localFonts=false;
            for(int i=0;i<all.length();i++){
                check();JSONObject item=all.getJSONObject(i);String namespace=item.getString("namespace"),name=item.getString("directory");int id=item.getInt("id");
                if(item.length()!=5||namespace.isEmpty()||namespace.equals(mainNamespace)||!ResourcePlugin.Namespace.valid(namespace)||!name.matches("p[0-9]{2}")||!directories.add(name)||id<FIRST_PRIVATE_DEPENDENCY_ID||id>LAST_PRIVATE_DEPENDENCY_ID||!ids.add(id)||namespaces.put(namespace,id)!=null)throw new IOException("Invalid native split identity");
                File split=new File(parent,name+"/resources.apk");
                if(!split.getAbsoluteFile().equals(split.getCanonicalFile())||!split.isFile()||split.length()!=item.getLong("bytes")||split.length()>4*1024*1024||(total+=split.length())>16*1024*1024||!sha(split).equals(item.getString("sha256")))throw new IOException("Native dependency archive changed");
                try(ZipFile zip=new ZipFile(split)){if(zip.getEntry("resources.arsc")==null||zip.getEntry("AndroidManifest.xml")==null||zip.stream().anyMatch(e->e.getName().endsWith(".dex")))throw new IOException("Expected resource-only dependency APK");localFonts|=zip.stream().anyMatch(e->e.getName().startsWith("res/font/")||e.getName().startsWith("res/font-"));}
                paths.add(split.getPath());
            }
            return new Splits(mainNamespace,paths,namespaces,localFonts);
        }catch(JSONException invalid){throw new IOException("Malformed native split receipt",invalid);}
    }
    private static String sha(File file)throws IOException {
        try{MessageDigest digest=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] buffer=new byte[32768];int n;while((n=in.read(buffer))!=-1){check();digest.update(buffer,0,n);}}StringBuilder out=new StringBuilder();for(byte b:digest.digest())out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}catch(java.security.NoSuchAlgorithmException missing){throw new IOException(missing);}
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Native resource packages cancelled");}
}
