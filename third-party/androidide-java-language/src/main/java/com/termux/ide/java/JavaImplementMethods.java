package com.termux.ide.java;

import com.squareup.javapoet.*;
import java.io.*;
import java.util.*;
import jdkx.lang.model.element.*;
import jdkx.lang.model.type.*;
import jdkx.lang.model.util.*;
import openjdk.source.tree.*;
import openjdk.source.util.*;

/** Adapts AndroidIDE ImplementAbstractMethods/JavaPoetUtils to an isolated javac request. */
final class JavaImplementMethods {
    static final class Result {
        final String formatted;
        final List<String> generatedMethods;
        Result(String formatted, List<String> methods) { this.formatted=formatted; generatedMethods=methods; }
    }
    private static final class Method {
        final ExecutableElement element; final ExecutableType type;
        Method(ExecutableElement element, ExecutableType type) { this.element=element;this.type=type; }
    }
    static Result generate(JavacTask task, Trees trees, CompilationUnitTree root, String text, int offset, String unit) throws Exception {
        final TreePath[] selected={null};
        new TreePathScanner<Void,Void>() {
            @Override public Void visitNewClass(NewClassTree node,Void unused) {
                long start=trees.getSourcePositions().getStartPosition(root,node),end=trees.getSourcePositions().getEndPosition(root,node);
                if(node.getClassBody()!=null && start<=offset && offset<end)selected[0]=new TreePath(getCurrentPath(),node.getClassBody());
                return super.visitNewClass(node,unused);
            }
            @Override public Void visitClass(ClassTree node,Void unused) {
                long start=trees.getSourcePositions().getStartPosition(root,node),end=trees.getSourcePositions().getEndPosition(root,node);
                if(start<=offset && offset<end)selected[0]=getCurrentPath();
                return super.visitClass(node,unused);
            }
        }.scan(root,null);
        if(selected[0]==null)throw new IOException("Place the cursor inside the class to implement");
        Element resolved=trees.getElement(selected[0]);
        if(!(resolved instanceof TypeElement)||resolved.getKind()!=ElementKind.CLASS)
            throw new IOException("Select a Java class or anonymous class");
        TypeElement owner=(TypeElement)resolved;DeclaredType target=(DeclaredType)owner.asType();
        Elements elements=task.getElements();Types types=task.getTypes();
        requireType(owner.getSuperclass());for(TypeMirror parent:owner.getInterfaces())requireType(parent);
        List<? extends Element> members=elements.getAllMembers(owner);TreeMap<String,Method> missing=new TreeMap<>();
        for(Element member:members) {
            check();
            if(member.getKind()!=ElementKind.METHOD||!member.getModifiers().contains(Modifier.ABSTRACT)
                    ||member.getModifiers().contains(Modifier.STATIC)||member.getModifiers().contains(Modifier.PRIVATE)
                    ||member.getEnclosingElement().equals(owner))continue;
            ExecutableElement method=(ExecutableElement)member;
            boolean implemented=false;
            for(Element other:members)if(other.getKind()==ElementKind.METHOD&&!other.getModifiers().contains(Modifier.ABSTRACT)
                    &&elements.overrides((ExecutableElement)other,method,owner)){implemented=true;break;}
            if(implemented)continue;
            ExecutableType signature=(ExecutableType)types.asMemberOf(target,method);
            StringBuilder key=new StringBuilder(method.getSimpleName()).append('(');
            for(TypeMirror parameter:signature.getParameterTypes()) {
                requireType(parameter);key.append(types.erasure(parameter)).append(';');
            }
            requireType(signature.getReturnType());
            Method candidate=new Method(method,signature),previous=missing.get(key.toString());
            if(previous!=null) {
                if(!types.isSubsignature(signature,previous.type)&&!types.isSubsignature(previous.type,signature))
                    throw new IOException("Conflicting inherited method signatures: "+method.getSimpleName());
                TypeMirror a=signature.getReturnType(),b=previous.type.getReturnType();
                if(types.isSameType(a,b)) {
                    // Public is required when the same signature is inherited from an interface.
                    if(!method.getModifiers().contains(Modifier.PUBLIC))continue;
                } else if(!types.isSubtype(a,b)) {
                    if(types.isSubtype(b,a))continue;
                    throw new IOException("Incompatible inherited return types: "+method.getSimpleName());
                }
            }
            missing.put(key.toString(),candidate);
            if(missing.size()>100)throw new IOException("Too many abstract methods to implement at once");
        }
        if(missing.isEmpty())return new Result(text,Collections.emptyList());
        ClassTree tree=(ClassTree)selected[0].getLeaf();int end=(int)trees.getSourcePositions().getEndPosition(root,tree);
        if(end<=0||end>text.length()||text.charAt(end-1)!='}')throw new IOException("Class closing brace is unavailable");
        int start=(int)trees.getSourcePositions().getStartPosition(root,tree),line=start;
        while(line>0&&text.charAt(line-1)!='\n'&&text.charAt(line-1)!='\r')line--;
        int indentEnd=line;while(indentEnd<start&&(text.charAt(indentEnd)==' '||text.charAt(indentEnd)=='\t'))indentEnd++;
        String base=text.substring(line,indentEnd),indent=base+unit;
        String newline=text.contains("\r\n")?"\r\n":"\n";
        int insertion=end-1,closeLine=insertion;while(closeLine>0&&text.charAt(closeLine-1)!='\n'&&text.charAt(closeLine-1)!='\r')closeLine--;
        boolean ownLine=text.substring(closeLine,insertion).matches("[ \\t]*");if(ownLine)insertion=closeLine;
        StringBuilder block=new StringBuilder(newline);List<String> names=new ArrayList<>();
        for(Method method:missing.values()) {
            check();
            // Resolve class substitutions before building; upstream overriding() re-reads declaration bounds.
            MethodSpec.Builder builder=MethodSpec.methodBuilder(method.element.getSimpleName().toString())
                .addAnnotation(Override.class).addModifiers(Modifier.PUBLIC).returns(sourceType(method.type.getReturnType()))
                .varargs(method.element.isVarArgs());
            Set<String> parameterNames=new HashSet<>();
            for(int i=0;i<method.type.getParameterTypes().size();i++) {
                String name=method.element.getParameters().get(i).getSimpleName().toString();
                if(!jdkx.lang.model.SourceVersion.isName(name)||!parameterNames.add(name)) {
                    name="arg"+i;while(!parameterNames.add(name))name+="_";
                }
                builder.addParameter(sourceType(method.type.getParameterTypes().get(i)),name);
            }
            for(TypeVariable variable:method.type.getTypeVariables()) {
                List<? extends TypeMirror> bounds=variable.getUpperBound() instanceof IntersectionType
                    ?((IntersectionType)variable.getUpperBound()).getBounds():Collections.singletonList(variable.getUpperBound());
                List<TypeName> namesOfBounds=new ArrayList<>();for(TypeMirror bound:bounds)namesOfBounds.add(sourceType(bound));
                builder.addTypeVariable(TypeVariableName.get(variable.asElement().getSimpleName().toString(),namesOfBounds.toArray(new TypeName[0])));
            }
            builder.addStatement("throw new $T($S)",UnsupportedOperationException.class,"TODO: implement "+method.element.getSimpleName());
            StringBuilder rendered=new StringBuilder();ImportCollectingCodeWriter writer=new ImportCollectingCodeWriter(rendered,unit,Collections.emptySet(),Collections.emptySet());
            writer.setPrintQualifiedNames(true);writer.emit(builder.build());
            String code=rendered.toString();for(String part:code.split("\n",-1))if(!part.isEmpty())block.append(indent).append(part).append(newline);
            block.append(newline);names.add(method.element.getSimpleName()+method.type.toString());
        }
        if(!ownLine)block.append(base);
        String after=text.substring(0,insertion)+block+text.substring(insertion);
        if(after.length()>128*1024)throw new IOException("Generated methods exceed editor capacity");
        return new Result(after,names);
    }
    static TypeName sourceType(TypeMirror type) throws IOException {
        if(type instanceof TypeVariable) {
            String name=((TypeVariable)type).asElement().getSimpleName().toString();
            if(!jdkx.lang.model.SourceVersion.isName(name))throw new IOException("Cannot generate a captured type");
            return TypeVariableName.get(name); // A reference must not recursively expand F-bounds.
        }
        if(type instanceof ArrayType)return ArrayTypeName.of(sourceType(((ArrayType)type).getComponentType()));
        if(type instanceof DeclaredType && type.getKind()!=TypeKind.ERROR) {
            DeclaredType declared=(DeclaredType)type;TypeElement element=(TypeElement)declared.asElement();
            List<TypeName> arguments=new ArrayList<>();for(TypeMirror item:declared.getTypeArguments())arguments.add(sourceType(item));
            if(declared.getEnclosingType() instanceof DeclaredType&&!element.getModifiers().contains(Modifier.STATIC)) {
                TypeName enclosing=sourceType(declared.getEnclosingType());
                if(enclosing instanceof ParameterizedTypeName)return ((ParameterizedTypeName)enclosing).nestedClass(element.getSimpleName().toString(),arguments);
            }
            ClassName raw=ClassName.get(element);
            return arguments.isEmpty()?raw:ParameterizedTypeName.get(raw,arguments.toArray(new TypeName[0]));
        }
        if(type instanceof WildcardType) {
            WildcardType wildcard=(WildcardType)type;
            return wildcard.getSuperBound()!=null?WildcardTypeName.supertypeOf(sourceType(wildcard.getSuperBound()))
                :WildcardTypeName.subtypeOf(wildcard.getExtendsBound()==null?TypeName.OBJECT:sourceType(wildcard.getExtendsBound()));
        }
        if(type.getKind().isPrimitive()||type.getKind()==TypeKind.VOID)return TypeName.get(type);
        throw new IOException("Resolve missing method types before generating implementations: "+type);
    }
    static void requireType(TypeMirror type) throws IOException {
        if(type.getKind()==TypeKind.ERROR)throw new IOException("Resolve missing method types before generating implementations");
        if(type instanceof ArrayType)requireType(((ArrayType)type).getComponentType());
        if(type instanceof DeclaredType)for(TypeMirror argument:((DeclaredType)type).getTypeArguments())requireType(argument);
        if(type instanceof WildcardType) {
            WildcardType wildcard=(WildcardType)type;
            if(wildcard.getExtendsBound()!=null)requireType(wildcard.getExtendsBound());
            if(wildcard.getSuperBound()!=null)requireType(wildcard.getSuperBound());
        }
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Method generation cancelled");}
}
