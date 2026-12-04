package com.termux.ide.java;

import java.io.*;
import java.util.*;
import jdkx.lang.model.element.*;
import openjdk.source.util.JavacTask;
import openjdk.source.util.Trees;
import openjdk.tools.javac.api.BasicJavacTask;
import openjdk.tools.javac.code.Symbol;
import openjdk.tools.javac.code.Type;
import openjdk.tools.javac.code.Types;
import openjdk.tools.javac.util.Convert;
import openjdk.tools.javac.util.Name;
import com.itsaky.androidide.xml.versions.ApiVersion;
import com.itsaky.androidide.xml.versions.ApiVersions;
import com.itsaky.androidide.xml.internal.versions.DefaultApiVersionsRegistry;

/** Query the original API table only for the actual platform binary javac selected. */
final class JavaApiInformation implements AutoCloseable {
    static final class Api {
        public final int since,deprecated,removed;
        Api(int since,int deprecated,int removed){this.since=since;this.deprecated=deprecated;this.removed=removed;}
    }
    private final JavacTask task;
    private final Trees trees;
    private final Collection<File> boot;
    private final DefaultApiVersionsRegistry registry=new DefaultApiVersionsRegistry();
    private final Map<File,ApiVersions> loaded=new HashMap<>();
    private final Set<File> unavailable=new HashSet<>();
    JavaApiInformation(JavacTask task,Trees trees,Collection<File> boot){this.task=task;this.trees=trees;this.boot=boot;}
    Api info(Element element,String kind)throws IOException {
        check();
        if(element==null||!Arrays.asList("CLASS","INTERFACE","ENUM","RECORD","ANNOTATION_TYPE","METHOD","CONSTRUCTOR","FIELD","ENUM_CONSTANT").contains(kind))return null;
        Element owner=element;
        while(owner!=null&&!(owner instanceof TypeElement))owner=owner.getEnclosingElement();
        if(!(owner instanceof Symbol.ClassSymbol)||trees.getPath(owner)!=null)return null;
        Symbol.ClassSymbol binary=(Symbol.ClassSymbol)owner;
        if(binary.classfile==null)return null;
        File platform=null;
        for(File candidate:boot){
            if(candidate.getName().equals("android.jar")&&candidate.isFile()&&JavaSourceNavigation.contains(candidate,binary.classfile.toUri())){
                platform=candidate.getCanonicalFile().getParentFile();break;
            }
        }
        if(platform==null)return null;
        ApiVersions table=table(platform);if(table==null)return null;
        String className=task.getElements().getBinaryName((TypeElement)owner).toString();
        ApiVersion type=table.classInfo(className),member=null;
        if(element instanceof ExecutableElement){
            String identifier=methodIdentifier((ExecutableElement)element,task);if(identifier==null)return null;
            member=table.memberInfo(className,identifier);
        }else if(element instanceof VariableElement)member=table.memberInfo(className,element.getSimpleName().toString());
        return merge(type,member);
    }
    private ApiVersions table(File platform)throws IOException {
        if(loaded.containsKey(platform))return loaded.get(platform);
        if(unavailable.contains(platform))return null;
        File file=new File(platform,"data/api-versions.xml");long length=file.length(),modified=file.lastModified();
        try{
            check();ApiVersions value=registry.forPlatformDir(platform);check();
            if(value==null||file.length()!=length||file.lastModified()!=modified){unavailable.add(platform);return null;}
            loaded.put(platform,value);return value;
        }catch(Exception error){
            check();if(error instanceof InterruptedIOException)throw(InterruptedIOException)error;
            // API data is optional; a missing or damaged SDK table must not suppress completions.
            unavailable.add(platform);return null;
        }
    }
    static Api merge(ApiVersion type,ApiVersion member){
        if(type==null&&member==null)return null;
        int since=Math.max(type==null?1:type.getSince(),member==null?1:member.getSince());
        int deprecated=first(type==null?0:type.getDeprecatedIn(),member==null?0:member.getDeprecatedIn());
        int removed=first(type==null?0:type.getRemovedIn(),member==null?0:member.getRemovedIn());
        return since==1&&deprecated==0&&removed==0?null:new Api(since,deprecated,removed);
    }
    private static int first(int a,int b){return a==0?b:b==0?a:Math.min(a,b);}
    static String methodIdentifier(ExecutableElement method,JavacTask task){
        Types types=Types.instance(((BasicJavacTask)task).getContext());
        Type erased=method instanceof Symbol?((Symbol)method).externalType(types):(Type)task.getTypes().erasure(method.asType());if(erased.isErroneous())return null;
        StringBuilder text=new StringBuilder();
        Types.SignatureGenerator generator=new Types.SignatureGenerator(types){
            protected void append(char ch){text.append(ch);}
            protected void append(byte[] bytes){text.append(Convert.utf2string(bytes));}
            protected void append(Name name){text.append(name);}
        };
        try{generator.assembleSig(erased);}catch(Types.SignatureGenerator.InvalidSignatureException invalid){return null;}
        int end=text.indexOf(")");return end<0?null:method.getSimpleName()+text.substring(0,end+1);
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("API query cancelled");}
    @Override public void close(){loaded.clear();unavailable.clear();registry.clear();}
}
