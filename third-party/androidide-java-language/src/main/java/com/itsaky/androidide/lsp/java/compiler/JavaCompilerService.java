package com.itsaky.androidide.lsp.java.compiler;
/** Per-request completion transport only; no service, cache or additional compiler. */
public final class JavaCompilerService {
 private final com.termux.ide.java.JavaMemberReferences context;
 public JavaCompilerService(com.termux.ide.java.JavaMemberReferences context){this.context=context;}
 public com.termux.ide.java.JavaMemberReferences getContext(){return context;}
}
