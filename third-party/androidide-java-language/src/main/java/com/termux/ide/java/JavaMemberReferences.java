package com.termux.ide.java;
import java.util.*;import jdkx.lang.model.element.*;import jdkx.lang.model.type.*;import openjdk.source.util.JavacTask;
/** Item transport for the original selector; all type/member resolution stays in original javac. */
public final class JavaMemberReferences {
 private final JavacTask task;private final DeclaredType owner;
 public JavaMemberReferences(JavacTask task,DeclaredType owner){this.task=task;this.owner=owner;}
 public JavaAnalysis.Item keyword(String name){return new JavaAnalysis.Item(name,"constructor reference","KEYWORD");}
 public JavaAnalysis.Item item(Element element){return new JavaAnalysis.Item(element.getSimpleName().toString(),element.asType().toString(),element.getKind().name()).withSymbol(element);}
 public JavaAnalysis.Item methods(List<ExecutableElement> methods){
  if(methods.isEmpty())throw new IllegalArgumentException("Missing method group");List<String> details=new ArrayList<>();
  for(ExecutableElement method:methods){String detail=(owner==null?method.asType():task.getTypes().asMemberOf(owner,method)).toString();if(!details.contains(detail))details.add(detail);}
  JavaAnalysis.Item item=new JavaAnalysis.Item(methods.get(0).getSimpleName().toString(),String.join("\n",details),"METHOD");
  if(methods.size()==1)item.withSymbol(methods.get(0));return item;
 }
}
