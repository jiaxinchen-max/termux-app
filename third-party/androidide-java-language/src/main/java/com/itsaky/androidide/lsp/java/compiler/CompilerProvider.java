package com.itsaky.androidide.lsp.java.compiler;
import java.nio.file.Path;import com.itsaky.androidide.lsp.java.parser.ParseTask;
public interface CompilerProvider {Path NOT_FOUND=Path.of("__unavailable_java_type__");ParseTask parse(Path file);SynchronizedTask compile(Path file);Path findTypeDeclaration(String name);}
