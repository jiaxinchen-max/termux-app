package com.termux.ide.java;

import com.squareup.javapoet.*;
import java.io.*;
import java.util.*;
import jdkx.lang.model.element.*;
import jdkx.lang.model.type.*;
import openjdk.source.tree.*;
import openjdk.source.util.*;

/** Adapts AndroidIDE FieldBasedAction/GenerateSettersAndGettersAction to native javac. */
final class JavaAccessors {
    static final class Field {
        final String name, type;
        final boolean getter, setter;
        Field(VariableElement field, boolean getter, boolean setter) {
            name=field.getSimpleName().toString();type=field.asType().toString();this.getter=getter;this.setter=setter;
        }
    }
    static final class Result {
        final List<Field> fields;
        final String formatted;
        final List<String> generatedMethods;
        Result(List<Field> fields,String formatted,List<String> methods) {this.fields=fields;this.formatted=formatted;generatedMethods=methods;}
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
        if(selected[0]==null)throw new IOException("Place the cursor inside a Java class");
        Element element=trees.getElement(selected[0]);
        if(!(element instanceof TypeElement)||element.getKind()!=ElementKind.CLASS)
            throw new IOException("Getter/setter generation requires a Java class");
        TypeElement owner=(TypeElement)element;
        JavaImplementMethods.requireType(owner.getSuperclass());
        for(TypeMirror parent:owner.getInterfaces())JavaImplementMethods.requireType(parent);
        List<? extends Element> members=task.getElements().getAllMembers(owner);
        LinkedHashMap<String,VariableElement> variables=new LinkedHashMap<>();
        List<Field> fields=new ArrayList<>();
        for(Element member:owner.getEnclosedElements()) {
            check();
            if(member.getKind()!=ElementKind.FIELD||member.getModifiers().contains(Modifier.STATIC))continue;
            VariableElement field=(VariableElement)member;
            JavaImplementMethods.requireType(field.asType());
            boolean getter=!exists(task,owner,members,name("get",field),null);
            boolean setter=!field.getModifiers().contains(Modifier.FINAL)&&!exists(task,owner,members,name("set",field),field.asType());
            if(!getter&&!setter)continue;
            variables.put(field.getSimpleName().toString(),field);fields.add(new Field(field,getter,setter));
            if(fields.size()>100)throw new IOException("Too many fields to generate accessors at once");
        }
        if(selection==null)return new Result(fields,text,Collections.emptyList());
        if(selection.isEmpty()||!variables.keySet().containsAll(selection))throw new IOException("Select current eligible fields before generating accessors");
        StringBuilder block=new StringBuilder();List<String> generated=new ArrayList<>();Set<String> signatures=new HashSet<>();
        ClassTree tree=(ClassTree)selected[0].getLeaf();
        int end=(int)trees.getSourcePositions().getEndPosition(root,tree);
        if(end<=0||end>text.length()||text.charAt(end-1)!='}')throw new IOException("Class closing brace is unavailable");
        int start=(int)trees.getSourcePositions().getStartPosition(root,tree),line=start;
        while(line>0&&text.charAt(line-1)!='\r'&&text.charAt(line-1)!='\n')line--;
        int indentEnd=line;while(indentEnd<start&&(text.charAt(indentEnd)==' '||text.charAt(indentEnd)=='\t'))indentEnd++;
        String base=text.substring(line,indentEnd),indent=base+unit,newline=text.contains("\r\n")?"\r\n":"\n";
        block.append(newline);
        for(Field choice:fields) {
            if(!selection.contains(choice.name))continue;
            VariableElement field=variables.get(choice.name);
            if(choice.getter) {
                String method=name("get",field);
                if(!signatures.add(method+"()"))throw new IOException("Selected field names generate conflicting accessors: "+method);
                append(block,MethodSpec.methodBuilder(method).addModifiers(Modifier.PUBLIC)
                    .returns(JavaImplementMethods.sourceType(field.asType())).addStatement("return this.$N",choice.name).build(),unit,indent,newline);
                generated.add(method+"()");
            }
            if(choice.setter) {
                String method=name("set",field),key=method+"("+task.getTypes().erasure(field.asType())+")";
                if(!signatures.add(key))throw new IOException("Selected field names generate conflicting accessors: "+method);
                append(block,MethodSpec.methodBuilder(method).addModifiers(Modifier.PUBLIC).returns(TypeName.VOID)
                    .addParameter(JavaImplementMethods.sourceType(field.asType()),choice.name)
                    .addStatement("this.$N = $N",choice.name,choice.name).build(),unit,indent,newline);
                generated.add(key);
            }
        }
        int insertion=end-1,closeLine=insertion;
        while(closeLine>0&&text.charAt(closeLine-1)!='\r'&&text.charAt(closeLine-1)!='\n')closeLine--;
        if(text.substring(closeLine,insertion).matches("[ \\t]*"))insertion=closeLine;else block.append(base);
        String after=text.substring(0,insertion)+block+text.substring(insertion);
        if(after.length()>128*1024)throw new IOException("Generated accessors exceed editor capacity");
        return new Result(fields,after,generated);
    }
    private static boolean exists(JavacTask task,TypeElement owner,List<? extends Element> members,String name,TypeMirror parameter) {
        for(Element member:members)if(member.getKind()==ElementKind.METHOD&&member.getSimpleName().contentEquals(name)) {
            ExecutableType type=(ExecutableType)task.getTypes().asMemberOf((DeclaredType)owner.asType(),member);
            if(parameter==null&&type.getParameterTypes().isEmpty())return true;
            if(parameter!=null&&type.getParameterTypes().size()==1&&task.getTypes().isSameType(
                    task.getTypes().erasure(parameter),task.getTypes().erasure(type.getParameterTypes().get(0))))return true;
        }
        return false;
    }
    private static String name(String prefix,VariableElement field) {
        String name=field.getSimpleName().toString();int first=name.codePointAt(0);
        return prefix+new String(Character.toChars(Character.toUpperCase(first)))+name.substring(Character.charCount(first));
    }
    private static void append(StringBuilder block,MethodSpec method,String unit,String indent,String newline)throws IOException {
        StringBuilder rendered=new StringBuilder();ImportCollectingCodeWriter writer=new ImportCollectingCodeWriter(rendered,unit,Collections.emptySet(),Collections.emptySet());
        writer.setPrintQualifiedNames(true);writer.emit(method);
        for(String line:rendered.toString().split("\n",-1))if(!line.isEmpty())block.append(indent).append(line).append(newline);
        block.append(newline);
    }
    private static void check()throws InterruptedIOException {if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Accessor generation cancelled");}
}
