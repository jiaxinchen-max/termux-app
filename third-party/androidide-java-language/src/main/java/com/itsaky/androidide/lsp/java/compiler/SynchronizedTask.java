package com.itsaky.androidide.lsp.java.compiler;
public final class SynchronizedTask {private final CompileTask task;public SynchronizedTask(CompileTask task){this.task=task;}public <T>T get(java.util.function.Function<CompileTask,T> action){return action.apply(task);}}
