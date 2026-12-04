package com.termux.ui.ide;

import android.os.FileObserver;
import java.io.*;
import java.util.*;

/** Bounded metadata watches; actual reads/merges still use validated resource snapshots. */
final class IdeLayoutResourceWatch implements AutoCloseable {
    private static final int MASK=FileObserver.CLOSE_WRITE|FileObserver.CREATE|FileObserver.DELETE|FileObserver.MOVED_FROM|FileObserver.MOVED_TO|FileObserver.DELETE_SELF|FileObserver.MOVE_SELF;
    private final List<FileObserver> observers=new ArrayList<>();
    private volatile boolean closed;
    private IdeLayoutResourceWatch(){}
    static IdeLayoutResourceWatch start(File project,File layout,List<File> roots,Collection<File> manifests,Runnable changed)throws IOException {
        Map<File,Set<String>> rules=new LinkedHashMap<>();
        for(File root:roots){
            root=root.getAbsoluteFile();if(!root.equals(root.getCanonicalFile()))throw new IOException("Resource watch path is symlinked");
            nearest(rules,root);add(rules,root,"#folders");add(rules,root.getParentFile(),"AndroidManifest.xml");
            File[] children=root.listFiles();if(children!=null)for(File child:children)if(folder(child.getName())&&child.isDirectory()){
                if(!child.getAbsoluteFile().equals(child.getCanonicalFile()))throw new IOException("Resource watch folder is symlinked");
                add(rules,child,"#files");
            }
        }
        for(File manifest:manifests){
            nearest(rules,manifest);
            if(manifest.isDirectory())add(rules,manifest,"#files");
        }
        File canonical=project.getCanonicalFile();
        for(File at=layout.getAbsoluteFile().getParentFile();at!=null&&(at.equals(canonical)||at.getPath().startsWith(canonical.getPath()+File.separator));at=at.getParentFile()){
            for(String name:Arrays.asList("build.gradle","build.gradle.kts","settings.gradle","settings.gradle.kts","gradle.properties"))add(rules,at,name);
        }
        if(rules.size()>256)throw new IOException("Resource watch directory limit");
        IdeLayoutResourceWatch watch=new IdeLayoutResourceWatch();
        try{
            for(Map.Entry<File,Set<String>> entry:rules.entrySet()){
                File directory=entry.getKey();if(!directory.isDirectory())continue;
                if(!directory.getAbsoluteFile().equals(directory.getCanonicalFile()))throw new IOException("Resource watch directory changed to a symlink");
                Set<String> names=new HashSet<>(entry.getValue());
                FileObserver observer=new FileObserver(directory.getPath(),MASK){
                    @Override public void onEvent(int event,String path){
                        if(watch.closed)return;
                        if((event&(DELETE_SELF|MOVE_SELF))!=0||path!=null&&(names.contains(path)||names.contains("#folders")&&folder(path)||names.contains("#files")&&resource(path)))changed.run();
                    }
                };
                watch.observers.add(observer);observer.startWatching();
            }
            return watch;
        }catch(RuntimeException|IOException error){watch.close();throw error;}
    }
    private static boolean folder(String name){return name.matches("(?:values|layout|drawable|color|mipmap|font)(?:-[A-Za-z0-9_+.-]+)?");}
    private static boolean resource(String name){return name.length()<=256&&name.matches("[a-z_][a-z0-9_]*(?:\\.9\\.png|\\.(?:xml|png|jpg|jpeg|webp|ttf|otf))");}
    private static void add(Map<File,Set<String>> rules,File directory,String name){if(directory!=null)rules.computeIfAbsent(directory,k->new HashSet<>()).add(name);}
    private static void nearest(Map<File,Set<String>> rules,File target)throws IOException {
        File absolute=target.getAbsoluteFile();if(!absolute.equals(absolute.getCanonicalFile()))throw new IOException("Resource watch input is symlinked");
        File child=absolute,parent=child.getParentFile();while(parent!=null&&!parent.isDirectory()){child=parent;parent=parent.getParentFile();}add(rules,parent,child.getName());
    }
    @Override public void close(){if(closed)return;closed=true;for(FileObserver observer:observers)observer.stopWatching();observers.clear();}
}
