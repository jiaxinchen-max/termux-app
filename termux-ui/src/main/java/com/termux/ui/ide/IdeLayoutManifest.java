package com.termux.ui.ide;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.*;
import org.w3c.dom.Element;

/** Bounded disk snapshot of a source Manifest or original AGP merged output. Never merges manifests. */
public final class IdeLayoutManifest {
    static final int BYTE_LIMIT=64*1024,ACTIVITY_LIMIT=64;
    public final String source,applicationTheme;
    final String packageName;
    public final Map<String,String> activityThemes;
    public final List<String> warnings;
    final List<File> inputFiles;
    private IdeLayoutManifest(String source,String theme,Map<String,String> activities,List<String> warnings){this(source,theme,activities,warnings,Collections.emptyList(),"");}
    private IdeLayoutManifest(String source,String theme,Map<String,String> activities,List<String> warnings,Collection<File> inputs,String packageName){
        inputFiles=Collections.unmodifiableList(new ArrayList<>(inputs));
        this.packageName=packageName;
        this.source=source;applicationTheme=theme;activityThemes=Collections.unmodifiableMap(new LinkedHashMap<>(activities));this.warnings=Collections.unmodifiableList(new ArrayList<>(warnings));
    }
    IdeLayoutManifest withInputs(Collection<File> inputs){return new IdeLayoutManifest(source,applicationTheme,activityThemes,warnings,inputs,packageName);}
    static IdeLayoutManifest empty(){return new IdeLayoutManifest("","",Collections.emptyMap(),Collections.emptyList());}
    static IdeLayoutManifest read(File project,File layout){return read(project,layout,null);}
    static IdeLayoutManifest read(File project,File layout,IdeDiagnosticsSnapshot receipt){
        List<String> warnings=new ArrayList<>();String source="";
        try{
            File root=project.getCanonicalFile(),res=layout.getParentFile().getParentFile().getCanonicalFile();
            if(!res.getPath().startsWith(root.getPath()+File.separator))throw new IOException("outside project");
            File manifest=new File(res.getParentFile(),"AndroidManifest.xml");
            if(!manifest.exists()&&!java.nio.file.Files.isSymbolicLink(manifest.toPath()))return empty();
            source=manifest.getPath().substring(root.getPath().length()+1).replace(File.separatorChar,'/');
            return readFile(root,manifest,source,receipt);
        }catch(Exception error){return unavailable(source,error.getMessage());}
    }
    static IdeLayoutManifest unavailable(String source,String message){return new IdeLayoutManifest(source,"",Collections.emptyMap(),Collections.singletonList("Manifest theme snapshot: "+(message==null?"unavailable":message)));}
    static IdeLayoutManifest readFile(File project,File manifest,String source){return readFile(project,manifest,source,null);}
    static IdeLayoutManifest readFile(File project,File manifest,String source,IdeDiagnosticsSnapshot receipt){
        List<String> warnings=new ArrayList<>();
        try{
            File root=project.getCanonicalFile(),real=manifest.getCanonicalFile(),absolute=manifest.getAbsoluteFile(),anchor=absolute;
            while(anchor!=null&&!anchor.getCanonicalFile().equals(root))anchor=anchor.getParentFile();
            if(anchor==null)throw new IOException("Manifest outside project");
            if(!new File(root,anchor.toPath().relativize(absolute.toPath()).toString()).getAbsoluteFile().equals(real))throw new IOException("symlinked Manifest path");
            if(!real.getPath().startsWith(root.getPath()+File.separator))throw new IOException("Manifest outside project");
            manifest=real;
            if(!manifest.getCanonicalFile().equals(manifest.getAbsoluteFile())||!manifest.isFile())throw new IOException("symlink or not a file");
            if(manifest.length()>BYTE_LIMIT)throw new IOException("file size limit");
            String text;
            try(InputStream in=IdeResourceInputs.open(manifest,receipt,BYTE_LIMIT);ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];int size;while((size=in.read(buffer))!=-1){if(out.size()+size>BYTE_LIMIT)throw new IOException("file size limit");out.write(buffer,0,size);}
                text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(out.toByteArray())).toString();
            }
            return parse(source,text);
        }catch(Exception error){warn(warnings,"Manifest theme snapshot: "+(error instanceof IOException?error.getMessage():"invalid XML"));return new IdeLayoutManifest(source,"",Collections.emptyMap(),warnings);}
    }
    /** Same bounded theme extractor for admitted source receipts and original merger output. */
    static IdeLayoutManifest parse(String source,String text){
        List<String> warnings=new ArrayList<>();
        try{
            if(text==null||text.length()>BYTE_LIMIT||StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).encode(java.nio.CharBuffer.wrap(text)).remaining()>BYTE_LIMIT)throw new IOException("file size or UTF8 limit");
            Element document=IdeLayoutDocument.parse(text).getDocumentElement();
            if(!IdeLayoutExpansion.plain(document,"manifest"))throw new IOException("invalid manifest root");
            List<Element> applications=new ArrayList<>();for(Element child:IdeLayoutDocument.children(document))if(IdeLayoutExpansion.plain(child,"application"))applications.add(child);
            if(applications.size()>1)throw new IOException("multiple applications");
            if(applications.isEmpty())return new IdeLayoutManifest(source,"",Collections.emptyMap(),warnings);
            Element application=applications.get(0);String theme=theme(application);Map<String,String> activities=new LinkedHashMap<>();Set<String> duplicates=new HashSet<>();
            String packageName=document.getAttribute("package");boolean knownPackage=packageName.matches("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*");int count=0;
            for(Element activity:IdeLayoutDocument.children(application)){
                if(!IdeLayoutExpansion.plain(activity,"activity"))continue;
                if(++count>ACTIVITY_LIMIT){warn(warnings,"Manifest activity limit");break;}
                String name=activity.getAttributeNS(IdeLayoutDocument.ANDROID,"name").trim();
                if(!name.matches("\\.?[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)*")){warn(warnings,"Manifest invalid activity name");continue;}
                if(knownPackage){if(name.startsWith("."))name=packageName+name;else if(!name.contains("."))name=packageName+"."+name;}
                if(activities.containsKey(name)||duplicates.contains(name)){activities.remove(name);duplicates.add(name);warn(warnings,"Manifest duplicate activity: "+name);continue;}
                String own=theme(activity);activities.put(name,own.isEmpty()?theme:own);
            }
            return new IdeLayoutManifest(source,theme,activities,warnings,Collections.emptyList(),knownPackage?packageName:"");
        }catch(Exception error){warn(warnings,"Manifest theme snapshot: "+(error instanceof IOException?error.getMessage():"invalid XML"));return new IdeLayoutManifest(source,"",Collections.emptyMap(),warnings);}
    }
    private static String theme(Element element){String value=element.getAttributeNS(IdeLayoutDocument.ANDROID,"theme").trim();return value.equals("@null")?"":value;}
    private static void warn(List<String> warnings,String value){if(warnings.size()<32)warnings.add(value);}
}
