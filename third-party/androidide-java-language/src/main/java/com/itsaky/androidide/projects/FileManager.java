package com.itsaky.androidide.projects;
import java.nio.file.Path;import java.util.*;
public final class FileManager {
 private static final ThreadLocal<Map<String,String>> SNAPSHOT=new ThreadLocal<>();
 public static AutoCloseable withContents(Map<String,String> contents){Map<String,String> old=SNAPSHOT.get();SNAPSHOT.set(contents);return ()->{if(old==null)SNAPSHOT.remove();else SNAPSHOT.set(old);};}
 public static CharSequence getDocumentContents(Path path){Map<String,String> contents=SNAPSHOT.get();String value=contents==null?null:contents.get(path.toFile().toURI().toString());if(value==null)throw new IllegalStateException("No source snapshot");return value;}
}
