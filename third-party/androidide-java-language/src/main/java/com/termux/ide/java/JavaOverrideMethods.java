package com.termux.ide.java;

import com.squareup.javapoet.*;
import java.io.*;
import java.util.*;
import jdkx.lang.model.element.*;
import jdkx.lang.model.type.*;
import openjdk.source.tree.*;
import openjdk.source.util.*;

/** Native adaptation of AndroidIDE OverrideSuperclassMethodsAction/JavaParserUtils. */
final class JavaOverrideMethods {
    static final class Choice {
        final String id,label,declaringType;
        final boolean abstractMethod;
        Choice(String id,ExecutableElement method,ExecutableType type) {
            this.id=id;declaringType=((TypeElement)method.getEnclosingElement()).getQualifiedName().toString();
            abstractMethod=method.getModifiers().contains(Modifier.ABSTRACT);
            StringJoiner args=new StringJoiner(", ");
            for(int i=0;i<type.getParameterTypes().size();i++) {
                TypeMirror parameter=type.getParameterTypes().get(i);
                args.add(method.isVarArgs()&&i==type.getParameterTypes().size()-1?((ArrayType)parameter).getComponentType()+"...":parameter.toString());
            }
            label=method.getSimpleName()+"("+args+"): "+type.getReturnType();
        }
    }
    static final class Result {
        final String formatted;final List<Choice> methods;final List<String> generatedMethods;
        Result(String text,List<Choice> methods,List<String> generated){formatted=text;this.methods=methods;generatedMethods=generated;}
    }
    private static final class Method {
        final ExecutableElement element;final ExecutableType type;final Choice choice;
        Method(String id,ExecutableElement element,ExecutableType type){this.element=element;this.type=type;choice=new Choice(id,element,type);}
    }
    static Result generate(JavacTask task,Trees trees,CompilationUnitTree root,String text,int offset,String unit,Set<String> selection)throws Exception {
        final TreePath[] selected={null};
        new TreePathScanner<Void,Void>() {
            @Override public Void visitClass(ClassTree tree,Void unused){long start=trees.getSourcePositions().getStartPosition(root,tree),end=trees.getSourcePositions().getEndPosition(root,tree);if(start<=offset&&offset<end)selected[0]=getCurrentPath();return super.visitClass(tree,unused);}
        }.scan(root,null);
        if(selected[0]==null)throw new IOException("Place the cursor inside a named Java class");
        Element resolved=trees.getElement(selected[0]);
        if(!(resolved instanceof TypeElement)||resolved.getKind()!=ElementKind.CLASS||resolved.getSimpleName().length()==0)throw new IOException("Override generation requires a named Java class");
        TypeElement owner=(TypeElement)resolved;DeclaredType target=(DeclaredType)owner.asType();
        JavaImplementMethods.requireType(owner.getSuperclass());for(TypeMirror parent:owner.getInterfaces())JavaImplementMethods.requireType(parent);
        Set<String> own=new HashSet<>();
        for(Element member:owner.getEnclosedElements())if(member.getKind()==ElementKind.METHOD)own.add(key(task,(ExecutableElement)member,(ExecutableType)task.getTypes().asMemberOf(target,member)));
        List<? extends Element> members=task.getElements().getAllMembers(owner);
        for(Element member:members)if(member.getKind()==ElementKind.METHOD&&member.getModifiers().contains(Modifier.FINAL)&&!member.getModifiers().contains(Modifier.PRIVATE))
            own.add(key(task,(ExecutableElement)member,(ExecutableType)task.getTypes().asMemberOf(target,member)));
        TreeMap<String,Method> candidates=new TreeMap<>();
        for(Element member:members) {
            check();if(member.getKind()!=ElementKind.METHOD||member.getModifiers().contains(Modifier.FINAL)||member.getModifiers().contains(Modifier.STATIC)||member.getModifiers().contains(Modifier.PRIVATE)||member.getEnclosingElement().equals(owner))continue;
            TypeElement declaring=(TypeElement)member.getEnclosingElement();
            if(declaring.getQualifiedName().contentEquals("java.lang.Object"))continue;
            if(!member.getModifiers().contains(Modifier.PUBLIC)&&!member.getModifiers().contains(Modifier.PROTECTED)&&!task.getElements().getPackageOf(owner).equals(task.getElements().getPackageOf(declaring)))continue;
            ExecutableElement method=(ExecutableElement)member;ExecutableType type=(ExecutableType)task.getTypes().asMemberOf(target,method);String id=key(task,method,type);
            if(own.contains(id))continue;
            JavaImplementMethods.requireType(type.getReturnType());
            for(TypeMirror parameter:type.getParameterTypes())JavaImplementMethods.requireType(parameter);
            Method candidate=new Method(id,method,type),previous=candidates.get(id);
            if(previous!=null) {
                if(previous.element.equals(method)||task.getElements().overrides(previous.element,method,owner))continue;
                if(!task.getElements().overrides(method,previous.element,owner)) {
                    if(!candidate.choice.abstractMethod||!previous.choice.abstractMethod)throw new IOException("Resolve conflicting inherited methods before overriding: "+id);
                    if(!task.getTypes().isSubsignature(type,previous.type)&&!task.getTypes().isSubsignature(previous.type,type))throw new IOException("Conflicting inherited signatures: "+id);
                    TypeMirror a=type.getReturnType(),b=previous.type.getReturnType();
                    if(task.getTypes().isSameType(a,b)||task.getTypes().isSubtype(b,a))continue;
                    if(!task.getTypes().isSubtype(a,b)&&!(a.getKind()==TypeKind.TYPEVAR&&b.getKind()==TypeKind.TYPEVAR))throw new IOException("Conflicting inherited return types: "+id);
                }
            }
            candidates.put(id,candidate);if(candidates.size()>1000)throw new IOException("More than 1000 overridable methods; narrow the class hierarchy");
        }
        List<Choice> choices=new ArrayList<>();for(Method method:candidates.values())choices.add(method.choice);
        if(selection==null)return new Result(text,choices,Collections.emptyList());
        if(selection.isEmpty()||selection.size()>100||!candidates.keySet().containsAll(selection))throw new IOException("Select current overridable methods");
        ClassTree tree=(ClassTree)selected[0].getLeaf();int end=(int)trees.getSourcePositions().getEndPosition(root,tree);
        if(end<=0||end>text.length()||text.charAt(end-1)!='}')throw new IOException("Class closing brace is unavailable");
        int start=(int)trees.getSourcePositions().getStartPosition(root,tree),line=start;while(line>0&&text.charAt(line-1)!='\r'&&text.charAt(line-1)!='\n')line--;
        int indentEnd=line;while(indentEnd<start&&(text.charAt(indentEnd)==' '||text.charAt(indentEnd)=='\t'))indentEnd++;
        String base=text.substring(line,indentEnd),indent=base+unit,newline=text.contains("\r\n")?"\r\n":"\n";
        StringBuilder block=new StringBuilder(newline);List<String> generated=new ArrayList<>();
        for(Method method:candidates.values())if(selection.contains(method.choice.id)) {
            check();MethodSpec.Builder builder=MethodSpec.methodBuilder(method.element.getSimpleName().toString()).addAnnotation(Override.class).addModifiers(Modifier.PUBLIC)
                .returns(JavaImplementMethods.sourceType(method.type.getReturnType())).varargs(method.element.isVarArgs());
            List<String> arguments=new ArrayList<>();Set<String> used=new HashSet<>();
            for(int i=0;i<method.type.getParameterTypes().size();i++) {
                String name=method.element.getParameters().get(i).getSimpleName().toString();
                if(!jdkx.lang.model.SourceVersion.isName(name)||!used.add(name)){name="arg"+i;while(!used.add(name))name+="_";}
                arguments.add(name);builder.addParameter(JavaImplementMethods.sourceType(method.type.getParameterTypes().get(i)),name);
            }
            List<String> variables=new ArrayList<>();
            for(TypeVariable variable:method.type.getTypeVariables()) {
                String name=variable.asElement().getSimpleName().toString();variables.add(name);
                List<? extends TypeMirror> bounds=variable.getUpperBound() instanceof IntersectionType?((IntersectionType)variable.getUpperBound()).getBounds():Collections.singletonList(variable.getUpperBound());
                List<TypeName> names=new ArrayList<>();for(TypeMirror bound:bounds)names.add(JavaImplementMethods.sourceType(bound));
                builder.addTypeVariable(TypeVariableName.get(name,names.toArray(new TypeName[0])));
            }
            if(method.choice.abstractMethod) {
                builder.addComment("TODO: implement $L",method.element.getSimpleName());TypeKind kind=method.type.getReturnType().getKind();
                if(kind!=TypeKind.VOID)builder.addStatement(kind==TypeKind.BOOLEAN?"return false":kind.isPrimitive()?"return 0":"return null");
            } else {
                for(TypeMirror exception:method.type.getThrownTypes()){JavaImplementMethods.requireType(exception);builder.addException(JavaImplementMethods.sourceType(exception));}
                String dispatch=dispatch(task,owner,method);String generics=variables.isEmpty()?"":"<"+String.join(", ",variables)+">";
                CodeBlock call=CodeBlock.of("$L.$L$N($L)",dispatch,generics,method.element.getSimpleName(),String.join(", ",arguments));
                builder.addStatement(method.type.getReturnType().getKind()==TypeKind.VOID?"$L":"return $L",call);
            }
            StringBuilder code=new StringBuilder();ImportCollectingCodeWriter writer=new ImportCollectingCodeWriter(code,unit,Collections.emptySet(),Collections.emptySet());writer.setPrintQualifiedNames(true);writer.emit(builder.build());
            for(String part:code.toString().split("\n",-1))if(!part.isEmpty())block.append(indent).append(part).append(newline);
            block.append(newline);generated.add(method.choice.id);
        }
        int insertion=end-1,closeLine=insertion;while(closeLine>0&&text.charAt(closeLine-1)!='\r'&&text.charAt(closeLine-1)!='\n')closeLine--;
        if(text.substring(closeLine,insertion).matches("[ \\t]*"))insertion=closeLine;else block.append(base);
        String after=text.substring(0,insertion)+block+text.substring(insertion);if(after.length()>128*1024)throw new IOException("Generated overrides exceed editor capacity");
        return new Result(after,choices,generated);
    }
    private static String dispatch(JavacTask task,TypeElement owner,Method method)throws IOException {
        if(owner.getSuperclass() instanceof DeclaredType&&concreteMember(task,(DeclaredType)owner.getSuperclass(),method.choice.id))return "super";
        List<DeclaredType> direct=new ArrayList<>();
        for(TypeMirror parent:owner.getInterfaces())if(parent instanceof DeclaredType&&concreteMember(task,(DeclaredType)parent,method.choice.id))direct.add((DeclaredType)parent);
        direct.removeIf(a->direct.stream().anyMatch(b->a!=b&&task.getTypes().isSubtype(b,a)));
        direct.sort(Comparator.comparing(Object::toString));
        if(direct.isEmpty())throw new IOException("No legal superclass/default dispatch for "+method.choice.id);
        return ((TypeElement)direct.get(0).asElement()).getQualifiedName()+".super";
    }
    private static boolean concreteMember(JavacTask task,DeclaredType parent,String id)throws IOException {
        for(Element member:task.getElements().getAllMembers((TypeElement)parent.asElement()))if(member.getKind()==ElementKind.METHOD&&!member.getModifiers().contains(Modifier.ABSTRACT)&&!member.getModifiers().contains(Modifier.STATIC)&&!member.getModifiers().contains(Modifier.PRIVATE)) {
            ExecutableElement method=(ExecutableElement)member;if(key(task,method,(ExecutableType)task.getTypes().asMemberOf(parent,member)).equals(id))return true;
        }
        return false;
    }
    private static String key(JavacTask task,ExecutableElement method,ExecutableType type) {
        StringJoiner args=new StringJoiner(",");for(TypeMirror parameter:type.getParameterTypes())args.add(task.getTypes().erasure(parameter).toString());return method.getSimpleName()+"("+args+")";
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Override generation cancelled");}
}
