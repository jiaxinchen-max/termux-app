package com.itsaky.androidide.lsp.java.compiler;
import java.util.*;import jdkx.tools.*;import openjdk.source.tree.*;import openjdk.tools.javac.api.JavacTaskImpl;
public final class CompileTask {
 public final JavacTaskImpl task;public final List<CompilationUnitTree> roots;public final List<Diagnostic<? extends JavaFileObject>> diagnostics;private final CompilationUnitTree selected;
 public CompileTask(JavacTaskImpl task,List<CompilationUnitTree> roots,List<Diagnostic<? extends JavaFileObject>> diagnostics,CompilationUnitTree selected){this.task=task;this.roots=Collections.unmodifiableList(new ArrayList<>(roots));this.diagnostics=Collections.unmodifiableList(new ArrayList<>(diagnostics));this.selected=selected;}
 public CompilationUnitTree root(){return selected;}
}
