package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.regex.*;

/** Immutable source identity. A stale disk file or draft is never presented as an executing source. */
@androidx.annotation.RequiresApi(26)
public final class IdeDebugSources {
    private final File root;
    private final Map<String,String> hashes=new TreeMap<>(),inputs=new TreeMap<>(),javaKeys=new HashMap<>();
    private final Set<String> ambiguous=new HashSet<>();
    private long bytes;
    private static final Pattern PACKAGE=Pattern.compile("(?m)^\\s*package\\s+([\\p{javaJavaIdentifierPart}.]+)\\s*;");
    private IdeDebugSources(File root)throws IOException{this.root=root.getCanonicalFile();}
    public static IdeDebugSources capture(File project)throws IOException {
        IdeDebugSources result=new IdeDebugSources(project);
        Files.walkFileTree(result.root.toPath(),EnumSet.noneOf(FileVisitOption.class),40,new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult preVisitDirectory(Path p,BasicFileAttributes attributes)throws IOException {
                if(!p.equals(result.root.toPath())&&Arrays.asList(".gradle",".git",".idea").contains(p.getFileName().toString()))return FileVisitResult.SKIP_SUBTREE;
                if(!p.equals(result.root.toPath())&&(Files.isRegularFile(p.resolve("CMakeCache.txt"))||p.getFileName().toString().equals("build")&&(new File(p.getParent().toFile(),"build.gradle").isFile()||new File(p.getParent().toFile(),"build.gradle.kts").isFile()||new File(p.getParent().toFile(),"CMakeLists.txt").isFile()||new File(p.getParent().toFile(),".termux-ide-linux.json").isFile())))return FileVisitResult.SKIP_SUBTREE;
                if(Files.isSymbolicLink(p))return FileVisitResult.SKIP_SUBTREE;return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path p,BasicFileAttributes a)throws IOException {
                if(!a.isRegularFile()||!(supported(p.getFileName().toString())||buildInput(p.getFileName().toString())))return FileVisitResult.CONTINUE;
                if(a.size()>4*1024*1024||result.bytes+a.size()>64*1024*1024||result.inputs.size()>=10000)throw new IOException("Debug source snapshot exceeds limit");
                byte[] bytes=Files.readAllBytes(p);result.bytes+=bytes.length;
                String path=result.root.toPath().relativize(p).toString().replace(File.separatorChar,'/');String digest=IdeBreakpointStore.hash(bytes);result.inputs.put(path,digest);if(supported(p.getFileName().toString()))result.hashes.put(path,digest);
                if(path.endsWith(".java")) {
                    Matcher matcher=PACKAGE.matcher(new String(bytes,StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/|(?m)//[^\\r\\n]*", " "));
                    String key=(matcher.find()?matcher.group(1).replace('.','/')+"/":"")+p.getFileName();
                    if(result.javaKeys.put(key,path)!=null)result.ambiguous.add(key);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return result;
    }
    public static boolean supported(String name){return name.matches(".+\\.(java|c|cc|cpp|cxx|h|hh|hpp|hxx)");}
    private static boolean buildInput(String name){return name.equals(IdeLinuxProject.MARKER)||name.equals(IdeLinuxProject.WINDOWS_MARKER)||name.equals("CMakeLists.txt")||name.equals("gradle.properties")||name.endsWith(".gradle")||name.endsWith(".gradle.kts")||name.endsWith(".cmake")||name.endsWith(".ui")||name.endsWith(".xml")||name.endsWith(".kt");}
    public String key(String relative,boolean java)throws IOException {
        if(!hashes.containsKey(relative))throw new IOException("Source is not in debug snapshot");
        if(!java)return new File(root,relative).getCanonicalPath();
        for(Map.Entry<String,String> entry:javaKeys.entrySet())if(entry.getValue().equals(relative)) {
            if(ambiguous.contains(entry.getKey()))throw new IOException("Ambiguous Java source across modules: "+entry.getKey());return entry.getKey();
        }
        throw new IOException("No Java source mapping");
    }
    public File resolve(String key)throws IOException {
        String path=javaKeys.get(key);
        if(ambiguous.contains(key))return null;
        if(path==null) {
            File source=new File(key);if(!source.isAbsolute())source=new File(root,key);
            String canonical=source.getCanonicalPath();if(!canonical.startsWith(root.getPath()+File.separator))return null;
            path=root.toPath().relativize(new File(canonical).toPath()).toString().replace(File.separatorChar,'/');
        }
        if(!hashes.containsKey(path))return null;
        File source=new File(root,path).getCanonicalFile();
        return matches(source,null)?source:null;
    }
    public boolean matches(File file,String draft)throws IOException {
        String canonical=file.getCanonicalPath();if(!canonical.startsWith(root.getPath()+File.separator))return false;
        String path=root.toPath().relativize(new File(canonical).toPath()).toString().replace(File.separatorChar,'/');String expected=hashes.get(path);
        if(expected==null||!file.isFile()||file.length()>4*1024*1024)return false;
        return expected.equals(IdeBreakpointStore.hash(draft==null?Files.readAllBytes(file.toPath()):draft.getBytes(StandardCharsets.UTF_8)));
    }
    public boolean matchesHash(String relative,String digest){return digest!=null&&digest.equals(hashes.get(relative));}
    public String fingerprint(){StringBuilder s=new StringBuilder();inputs.forEach((path,hash)->s.append(path).append('\0').append(hash).append('\n'));return IdeBreakpointStore.hash(s.toString());}
}
