package com.termux.ide.java;

import java.io.*;
import java.util.*;
import openjdk.source.tree.*;
import openjdk.source.doctree.*;
import openjdk.source.util.*;
import com.termux.ide.java.docs.OriginalMarkdownHelper;

/** Bounded input adapter around the original AndroidIDE first-sentence converter. */
final class JavaSignatureDocs {
    static final int MAX_DOC=4096;
    static final class Info {
        final String documentation; final List<String> parameterNames;
        Info(String documentation,List<String> names){this.documentation=documentation;this.parameterNames=Collections.unmodifiableList(new ArrayList<>(names));}
    }
    static Info read(JavacTask task,TreePath path)throws IOException {
        check();if(path==null||!(path.getLeaf() instanceof MethodTree))return null;
        MethodTree method=(MethodTree)path.getLeaf();List<String> names=new ArrayList<>();
        if(method.getParameters().size()>256)return null;
        for(VariableTree parameter:method.getParameters()){check();String name=parameter.getName().toString();if(name.length()>256)return null;names.add(name);}
        DocCommentTree comment=DocTrees.instance(task).getDocCommentTree(path);
        if(comment==null)return new Info(null,names);
        StringBuilder plain=new StringBuilder();int nodes=0;
        for(DocTree node:comment.getFirstSentence()) {
            check();if(++nodes>256)return new Info(null,names);String value=node.toString();
            if((long)plain.length()+value.length()+1>MAX_DOC)return new Info(null,names);
            if(plain.length()>0)plain.append('\n');plain.append(value);
        }
        String raw=plain.toString(),doc=raw;int depth=0;boolean safe=true;
        for(int i=0;i<raw.length();i++){
            if((i&127)==0)check();char c=raw.charAt(i);
            if(c=='{'&&++depth>16)safe=false;if(c=='}'&&--depth<0)safe=false;
        }
        if(depth!=0||raw.contains("<!DOCTYPE")||raw.contains("<!ENTITY"))safe=false;
        if(safe)try{doc=OriginalMarkdownHelper.asMarkdown(comment);}catch(RuntimeException malformed){doc=raw;}
        check();if(doc.length()>MAX_DOC)doc=null;
        return new Info(doc==null||doc.trim().isEmpty()?null:doc,names);
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Signature documentation cancelled");}
}
