package com.termux.ide.java;

import java.io.*;
import java.util.*;
import java.util.concurrent.CancellationException;
import jdkx.lang.model.element.*;
import jdkx.lang.model.type.*;
import openjdk.source.tree.*;
import openjdk.source.util.*;
import openjdk.tools.javac.api.BasicJavacTask;
import openjdk.tools.javac.parser.ScannerFactory;
import openjdk.tools.javac.parser.Tokens;

/** AndroidIDE unused-throws hints and rewrite, with conservative typed observations. */
final class JavaUnusedThrows {
    static final String CODE="ide.java.unused.throws";
    static final class Candidate {
        final CompilationUnitTree root; final MethodTree method; final ExpressionTree exception;
        final String name; final long start,end;
        Candidate(CompilationUnitTree root,MethodTree method,ExpressionTree exception,String name,SourcePositions pos) {
            this.root=root;this.method=method;this.exception=exception;this.name=name;
            start=pos.getStartPosition(root,exception);end=pos.getEndPosition(root,exception);
        }
        String message(){return "'"+name+"' is not thrown in the body of the method";}
    }
    private static void check(){if(Thread.currentThread().isInterrupted())throw new CancellationException("Unused throws analysis cancelled");}
    static List<Candidate> find(JavacTask task,Trees trees,List<CompilationUnitTree> roots) {
        List<Candidate> result=new ArrayList<>(); SourcePositions pos=trees.getSourcePositions();
        TypeMirror runtime=task.getElements().getTypeElement("java.lang.RuntimeException").asType();
        TypeMirror error=task.getElements().getTypeElement("java.lang.Error").asType();
        TypeMirror throwable=task.getElements().getTypeElement("java.lang.Throwable").asType();
        for(CompilationUnitTree root:roots) {
            check();
            new TreePathScanner<Void,Void>() {
                @Override public Void scan(Tree tree,Void unused){check();return result.size()>=100?null:super.scan(tree,unused);}
                @Override public Void visitMethod(MethodTree method,Void unused) {
                    if(method.getBody()!=null&&!method.getThrows().isEmpty()&&pos.getStartPosition(root,method)>=0) {
                        Observation observation=new Observation(trees);
                        observation.scan(new TreePath(getCurrentPath(),method.getBody()),null);
                        if(!observation.uncertain)for(ExpressionTree exception:method.getThrows()) {
                            if(result.size()>=100)break;
                            TypeMirror declared=trees.getTypeMirror(new TreePath(getCurrentPath(),exception));
                            if(declared==null||declared.getKind()!=TypeKind.DECLARED
                                    ||!task.getTypes().isSubtype(declared,throwable)
                                    ||task.getTypes().isSubtype(declared,runtime)||task.getTypes().isSubtype(declared,error))continue;
                            boolean used=false;
                            for(TypeMirror observed:observation.types) {
                                if(task.getTypes().isSubtype(observed,declared)||task.getTypes().isSubtype(declared,observed)){used=true;break;}
                            }
                            if(!used) {
                                String name=((TypeElement)((DeclaredType)declared).asElement()).getQualifiedName().toString();
                                Candidate candidate=new Candidate(root,method,exception,name,pos);
                                if(candidate.start>=0&&candidate.end>candidate.start)result.add(candidate);
                            }
                        }
                    }
                    return super.visitMethod(method,unused);
                }
            }.scan(root,null);
        }
        return Collections.unmodifiableList(result);
    }
    private static final class Observation extends TreePathScanner<Void,Void> {
        final Trees trees; final List<TypeMirror> types=new ArrayList<>(); boolean uncertain;
        Observation(Trees trees){this.trees=trees;}
        void add(TypeMirror type) {
            if(type==null){uncertain=true;return;}
            if(type.getKind()==TypeKind.NULL)return;
            if(type.getKind()!=TypeKind.DECLARED){uncertain=true;return;}
            types.add(type);
        }
        @Override public Void scan(Tree tree,Void unused){check();return super.scan(tree,unused);}
        @Override public Void visitClass(ClassTree tree,Void unused){return null;}
        @Override public Void visitLambdaExpression(LambdaExpressionTree tree,Void unused){return null;}
        @Override public Void visitTry(TryTree tree,Void unused){if(!tree.getResources().isEmpty())uncertain=true;return super.visitTry(tree,unused);}
        @Override public Void visitThrow(ThrowTree tree,Void unused){add(trees.getTypeMirror(new TreePath(getCurrentPath(),tree.getExpression())));return super.visitThrow(tree,unused);}
        @Override public Void visitMethodInvocation(MethodInvocationTree tree,Void unused) {
            TypeMirror target=trees.getTypeMirror(new TreePath(getCurrentPath(),tree.getMethodSelect()));
            if(target instanceof ExecutableType)for(TypeMirror type:((ExecutableType)target).getThrownTypes())add(type);
            else uncertain=true;
            return super.visitMethodInvocation(tree,unused);
        }
        @Override public Void visitNewClass(NewClassTree tree,Void unused) {
            Element target=trees.getElement(getCurrentPath());
            if(tree.getClassBody()!=null)uncertain=true;
            if(target instanceof ExecutableElement) {
                Element owner=target.getEnclosingElement();
                if(owner instanceof TypeElement&&(((TypeElement)owner).getNestingKind()==NestingKind.LOCAL
                        ||((TypeElement)owner).getNestingKind()==NestingKind.ANONYMOUS))uncertain=true;
                for(TypeMirror type:((ExecutableElement)target).getThrownTypes())add(type);
            } else uncertain=true;
            return super.visitNewClass(tree,unused);
        }
    }
    static String remove(JavacTask task,Trees trees,Candidate candidate,String text)throws IOException {
        check();SourcePositions pos=trees.getSourcePositions();
        long headerStart=pos.getStartPosition(candidate.root,candidate.method),headerEnd=pos.getStartPosition(candidate.root,candidate.method.getBody());
        if(headerStart<0||headerEnd<headerStart||headerEnd>text.length())throw new IOException("Invalid throws header");
        List<? extends ExpressionTree> exceptions=candidate.method.getThrows();int selected=exceptions.indexOf(candidate.exception);
        if(selected<0)throw new IOException("Throws declaration changed");
        var scanner=ScannerFactory.instance(((BasicJavacTask)task).getContext()).newScanner(text,false);
        List<int[]> edits=new ArrayList<>();Tokens.Token keyword=null,comma=null;
        long first=pos.getStartPosition(candidate.root,exceptions.get(0));
        long previous=selected==0?candidate.end:pos.getEndPosition(candidate.root,exceptions.get(selected-1));
        long next=selected+1<exceptions.size()?pos.getStartPosition(candidate.root,exceptions.get(selected+1)):candidate.start;
        for(scanner.nextToken();scanner.token().kind!=Tokens.TokenKind.EOF;scanner.nextToken()) {
            check();Tokens.Token token=scanner.token();if(token.pos>=headerEnd)break;
            if(token.pos<headerStart)continue;
            if(token.kind==Tokens.TokenKind.THROWS&&token.pos<first)keyword=token;
            if(token.pos>=candidate.start&&token.endPos<=candidate.end)edits.add(new int[]{token.pos,token.endPos});
            if(token.kind==Tokens.TokenKind.COMMA) {
                if(selected==0&&token.pos>=candidate.end&&token.endPos<=next&&comma==null)comma=token;
                if(selected>0&&token.pos>=previous&&token.endPos<=candidate.start)comma=token;
            }
        }
        if(edits.isEmpty())throw new IOException("Missing exception source tokens");
        if(exceptions.size()==1) {
            if(keyword==null)throw new IOException("Missing throws keyword");
            edits.add(new int[]{keyword.pos,keyword.endPos});
        } else {
            if(comma==null)throw new IOException("Missing throws separator");
            edits.add(new int[]{comma.pos,comma.endPos});
        }
        edits.sort(Comparator.comparingInt(edit->-edit[0]));StringBuilder after=new StringBuilder(text);int boundary=text.length();
        for(int[] edit:edits){if(edit[0]<0||edit[1]>boundary||edit[1]<edit[0])throw new IOException("Invalid throws edit");after.delete(edit[0],edit[1]);boundary=edit[0];}
        return after.toString();
    }
}
