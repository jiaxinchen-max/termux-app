package com.termux.ide.java;

import com.squareup.javapoet.*;
import java.io.*;
import java.util.*;
import jdkx.lang.model.element.*;
import openjdk.source.tree.*;
import openjdk.source.util.*;

/** Native adaptation of AndroidIDE GenerateToStringMethodAction's selected-field rendering. */
final class JavaToString {
    static final class Field {
        final String name,type;
        Field(VariableElement field){name=field.getSimpleName().toString();type=field.asType().toString();}
    }
    static final class Result {
        final String formatted;
        final List<Field> fields;
        final List<String> generatedMethods;
        Result(String text,List<Field> fields,List<String> generated){formatted=text;this.fields=fields;generatedMethods=generated;}
    }
    static Result generate(JavacTask task,Trees trees,CompilationUnitTree root,String text,int offset,String unit,Set<String> selection)throws Exception {
        final TreePath[] selected={null};
        new TreePathScanner<Void,Void>() {
            @Override public Void visitClass(ClassTree tree,Void unused) {
                long start=trees.getSourcePositions().getStartPosition(root,tree),end=trees.getSourcePositions().getEndPosition(root,tree);
                if(start<=offset&&offset<end)selected[0]=getCurrentPath();
                return super.visitClass(tree,unused);
            }
        }.scan(root,null);
        if(selected[0]==null)throw new IOException("Place the cursor inside a named Java class");
        Element resolved=trees.getElement(selected[0]);
        if(!(resolved instanceof TypeElement)||resolved.getKind()!=ElementKind.CLASS||resolved.getSimpleName().length()==0)
            throw new IOException("toString generation requires a named Java class");
        TypeElement owner=(TypeElement)resolved;ClassTree tree=(ClassTree)selected[0].getLeaf();
        JavaImplementMethods.requireType(owner.getSuperclass());
        for(var parent:owner.getInterfaces())JavaImplementMethods.requireType(parent);
        for(Element member:owner.getEnclosedElements())if(zeroArgToString(member))
            throw new IOException("toString() is already declared in this class");
        for(Element member:task.getElements().getAllMembers(owner))if(zeroArgToString(member)&&member.getModifiers().contains(Modifier.FINAL))
            throw new IOException("The inherited toString() method is final");
        List<Field> fields=new ArrayList<>();Set<String> names=new LinkedHashSet<>();
        for(Tree member:tree.getMembers()) {
            check();if(!(member instanceof VariableTree))continue;
            Element value=trees.getElement(new TreePath(selected[0],member));
            if(!(value instanceof VariableElement)||value.getKind()!=ElementKind.FIELD||value.getModifiers().contains(Modifier.STATIC))continue;
            VariableElement field=(VariableElement)value;JavaImplementMethods.requireType(field.asType());
            fields.add(new Field(field));names.add(field.getSimpleName().toString());
            if(fields.size()>100)throw new IOException("Too many fields for toString generation");
        }
        if(selection==null)return new Result(text,fields,Collections.emptyList());
        if(selection.isEmpty()||!names.containsAll(selection))throw new IOException("Select current instance fields for toString");
        CodeBlock.Builder expression=CodeBlock.builder().add("$S",owner.getSimpleName()+"[");boolean first=true;
        for(Field field:fields)if(selection.contains(field.name)) {
            check();expression.add(" + $S + this.$N",(first?"":", ")+field.name+"=",field.name);first=false;
        }
        expression.add(" + $S","]");
        MethodSpec method=MethodSpec.methodBuilder("toString").addModifiers(Modifier.PUBLIC).addAnnotation(Override.class)
            .returns(String.class).addStatement("return $L",expression.build()).build();
        StringBuilder code=new StringBuilder();ImportCollectingCodeWriter writer=new ImportCollectingCodeWriter(code,unit,Collections.emptySet(),Collections.emptySet());
        writer.setPrintQualifiedNames(true);writer.emit(method);
        int end=(int)trees.getSourcePositions().getEndPosition(root,tree);
        if(end<=0||end>text.length()||text.charAt(end-1)!='}')throw new IOException("Class closing brace is unavailable");
        int start=(int)trees.getSourcePositions().getStartPosition(root,tree),line=start;
        while(line>0&&text.charAt(line-1)!='\r'&&text.charAt(line-1)!='\n')line--;
        int indentEnd=line;while(indentEnd<start&&(text.charAt(indentEnd)==' '||text.charAt(indentEnd)=='\t'))indentEnd++;
        String base=text.substring(line,indentEnd),indent=base+unit,newline=text.contains("\r\n")?"\r\n":"\n";
        StringBuilder block=new StringBuilder(newline);for(String part:code.toString().split("\n",-1))if(!part.isEmpty())block.append(indent).append(part).append(newline);
        block.append(newline);int insertion=end-1,closeLine=insertion;
        while(closeLine>0&&text.charAt(closeLine-1)!='\r'&&text.charAt(closeLine-1)!='\n')closeLine--;
        if(text.substring(closeLine,insertion).matches("[ \\t]*"))insertion=closeLine;else block.append(base);
        String after=text.substring(0,insertion)+block+text.substring(insertion);
        if(after.length()>128*1024)throw new IOException("Generated toString exceeds editor capacity");
        return new Result(after,fields,Collections.singletonList("toString()"));
    }
    private static boolean zeroArgToString(Element element){return element.getKind()==ElementKind.METHOD&&element.getSimpleName().contentEquals("toString")&&((ExecutableElement)element).getParameters().isEmpty();}
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("toString generation cancelled");}
}
