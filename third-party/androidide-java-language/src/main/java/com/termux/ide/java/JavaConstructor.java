package com.termux.ide.java;

import com.squareup.javapoet.*;
import java.io.*;
import java.util.*;
import jdkx.lang.model.element.*;
import jdkx.lang.model.type.*;
import openjdk.source.tree.*;
import openjdk.source.util.*;

/** Native adaptation of AndroidIDE GenerateConstructorAction's selected-field constructor. */
final class JavaConstructor {
    static final class Field {
        final String name,type;
        final boolean required;
        Field(VariableElement field,boolean required) {name=field.getSimpleName().toString();type=field.asType().toString();this.required=required;}
    }
    static final class Result {
        final String formatted;
        final List<Field> fields;
        final List<String> generatedMethods;
        Result(String formatted,List<Field> fields,List<String> generated) {this.formatted=formatted;this.fields=fields;generatedMethods=generated;}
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
            throw new IOException("Constructor generation requires a named Java class");
        TypeElement owner=(TypeElement)resolved;ClassTree tree=(ClassTree)selected[0].getLeaf();
        JavaImplementMethods.requireType(owner.getSuperclass());
        if(!(owner.getSuperclass() instanceof DeclaredType))throw new IOException("Superclass is unavailable");
        DeclaredType parent=(DeclaredType)owner.getSuperclass();ExecutableElement parentConstructor=null;
        if(parent.asElement().getEnclosingElement() instanceof TypeElement&&!parent.asElement().getModifiers().contains(Modifier.STATIC))
            throw new IOException("Non-static member superclass constructors require manual generation");
        for(Element member:parent.asElement().getEnclosedElements())if(member.getKind()==ElementKind.CONSTRUCTOR) {
            ExecutableElement constructor=(ExecutableElement)member;
            if(constructor.getParameters().isEmpty()&&accessible(task,owner,constructor)) {parentConstructor=constructor;break;}
        }
        if(parentConstructor==null)throw new IOException("An accessible no-argument superclass constructor is required");
        if(!parentConstructor.getTypeParameters().isEmpty())throw new IOException("Generic superclass constructors require manual generation");
        LinkedHashMap<String,VariableElement> variables=new LinkedHashMap<>();List<Field> fields=new ArrayList<>();
        boolean initializerBlock=tree.getMembers().stream().anyMatch(member->member instanceof BlockTree&&!((BlockTree)member).isStatic());
        for(Tree member:tree.getMembers()) {
            check();if(!(member instanceof VariableTree))continue;
            Element value=trees.getElement(new TreePath(selected[0],member));
            if(!(value instanceof VariableElement)||value.getKind()!=ElementKind.FIELD||value.getModifiers().contains(Modifier.STATIC))continue;
            VariableElement field=(VariableElement)value;boolean required=field.getModifiers().contains(Modifier.FINAL);
            if(required&&((VariableTree)member).getInitializer()!=null)continue;
            if(required&&initializerBlock)throw new IOException("Handle blank final fields with instance initialization blocks manually");
            JavaImplementMethods.requireType(field.asType());variables.put(field.getSimpleName().toString(),field);fields.add(new Field(field,required));
            if(fields.size()>100)throw new IOException("Too many constructor fields");
        }
        if(selection==null)return new Result(text,fields,Collections.emptyList());
        if(selection.isEmpty()||!variables.keySet().containsAll(selection))throw new IOException("Select current constructor fields");
        for(Field field:fields)if(field.required&&!selection.contains(field.name))throw new IOException("Select every uninitialized final field: "+field.name);
        List<VariableElement> parameters=new ArrayList<>();for(Field field:fields)if(selection.contains(field.name))parameters.add(variables.get(field.name));
        for(Element member:owner.getEnclosedElements())if(member.getKind()==ElementKind.CONSTRUCTOR) {
            List<? extends VariableElement> existing=((ExecutableElement)member).getParameters();if(existing.size()!=parameters.size())continue;
            boolean same=true;
            for(int i=0;i<existing.size();i++)if(!task.getTypes().isSameType(task.getTypes().erasure(existing.get(i).asType()),task.getTypes().erasure(parameters.get(i).asType()))) {same=false;break;}
            if(same)throw new IOException("A constructor with the same erased parameter types already exists");
        }
        MethodSpec.Builder constructor=MethodSpec.constructorBuilder().addModifiers(Modifier.PUBLIC);
        ExecutableType superType=(ExecutableType)task.getTypes().asMemberOf(parent,parentConstructor);
        for(TypeMirror exception:superType.getThrownTypes()) {
            JavaImplementMethods.requireType(exception);constructor.addException(JavaImplementMethods.sourceType(exception));
        }
        constructor.addStatement("super()");List<String> names=new ArrayList<>();
        for(VariableElement field:parameters) {
            String name=field.getSimpleName().toString();names.add(name);
            constructor.addParameter(JavaImplementMethods.sourceType(field.asType()),name).addStatement("this.$N = $N",name,name);
        }
        StringBuilder code=new StringBuilder();ImportCollectingCodeWriter writer=new ImportCollectingCodeWriter(code,unit,Collections.emptySet(),Collections.emptySet());
        writer.setPrintQualifiedNames(true);writer.emitConstructor(constructor.build(),owner.getSimpleName().toString());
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
        if(after.length()>128*1024)throw new IOException("Generated constructor exceeds editor capacity");
        return new Result(after,fields,Collections.singletonList(owner.getSimpleName()+"("+String.join(",",names)+")"));
    }
    private static boolean accessible(JavacTask task,TypeElement owner,ExecutableElement constructor) {
        Set<Modifier> modifiers=constructor.getModifiers();
        if(modifiers.contains(Modifier.PUBLIC)||modifiers.contains(Modifier.PROTECTED))return true;
        if(modifiers.contains(Modifier.PRIVATE))return nest(owner).equals(nest(constructor.getEnclosingElement()));
        return task.getElements().getPackageOf(owner).equals(task.getElements().getPackageOf(constructor));
    }
    private static Element nest(Element element) {while(element.getEnclosingElement() instanceof TypeElement)element=element.getEnclosingElement();return element;}
    private static void check()throws InterruptedIOException {if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Constructor generation cancelled");}
}
