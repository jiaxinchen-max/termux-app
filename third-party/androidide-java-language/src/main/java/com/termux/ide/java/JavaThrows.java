package com.termux.ide.java;

import java.io.*;
import java.util.*;
import jdkx.lang.model.element.TypeElement;
import jdkx.lang.model.type.*;
import jdkx.tools.*;
import openjdk.source.tree.*;
import openjdk.source.util.*;
import openjdk.tools.javac.api.ClientCodeWrapper;
import openjdk.tools.javac.util.JCDiagnostic;

/** Native adaptation of AndroidIDE AddThrowsAction/AddException, using the actual diagnostic type. */
final class JavaThrows {
    static final String CODE = "compiler.err.unreported.exception.need.to.catch.or.throw";
    static String generate(JavacTask task, Trees trees, CompilationUnitTree root, String text,
            List<Diagnostic<? extends JavaFileObject>> diagnostics, long start, long end,
            String code, String message) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Exception fix cancelled");
        if (!CODE.equals(code) || start < 0 || end < start || end > text.length())
            throw new IOException("Unsupported exception diagnostic");
        Diagnostic<? extends JavaFileObject> matched = null;
        for (Diagnostic<? extends JavaFileObject> problem : diagnostics) {
            if (problem.getKind() == Diagnostic.Kind.ERROR && code.equals(problem.getCode())
                    && problem.getSource() != null && problem.getSource().toUri().equals(root.getSourceFile().toUri())
                    && start == problem.getStartPosition() && end == problem.getEndPosition()
                    && message.equals(problem.getMessage(Locale.ROOT))) { matched = problem; break; }
        }
        if (matched == null) throw new IOException("Exception diagnostic changed; check the current draft again");
        JCDiagnostic diagnostic = matched instanceof JCDiagnostic ? (JCDiagnostic) matched
            : matched instanceof ClientCodeWrapper.DiagnosticSourceUnwrapper
                ? ((ClientCodeWrapper.DiagnosticSourceUnwrapper) matched).d : null;
        Object[] args = diagnostic == null ? new Object[0] : diagnostic.getArgs();
        if (args.length == 0 || !(args[0] instanceof TypeMirror)) throw new IOException("Missing exception type");
        TypeMirror type = (TypeMirror) args[0];
        if (type.getKind() != TypeKind.DECLARED || !task.getTypes().isSubtype(type,
                task.getElements().getTypeElement("java.lang.Throwable").asType()))
            throw new IOException("Only resolved declared exception types are supported");
        String name = ((TypeElement) ((DeclaredType) type).asElement()).getQualifiedName().toString();
        if (name.isEmpty()) throw new IOException("Exception has no source name");
        SourcePositions positions = trees.getSourcePositions();
        TreePath[] found = { null };
        new TreePathScanner<Void, Void>() {
            @Override public Void scan(Tree tree, Void unused) {
                if (tree == null) return null;
                long left = positions.getStartPosition(root, tree), right = positions.getEndPosition(root, tree);
                if (left < 0 || start < left || start >= right || end > right) return null;
                found[0] = tree == root ? new TreePath(root) : new TreePath(getCurrentPath(), tree);
                return super.scan(tree, unused);
            }
        }.scan(root, null);
        MethodTree method = null;
        for (TreePath path = found[0]; path != null; path = path.getParentPath()) {
            Tree tree = path.getLeaf();
            if (tree instanceof MethodTree) { method = (MethodTree) tree; break; }
            if (tree instanceof ClassTree || tree instanceof LambdaExpressionTree)
                throw new IOException("Handle exceptions in this initializer or lambda explicitly");
        }
        if (method == null || method.getBody() == null) throw new IOException("No editable enclosing method or constructor");
        long body = positions.getStartPosition(root, method.getBody());
        if (body < 0 || start < body || body >= text.length()) throw new IOException("Exception is outside the method body");
        int insert; String addition;
        if (method.getThrows().isEmpty()) {
            insert = (int) body;
            addition = (insert > 0 && !Character.isWhitespace(text.charAt(insert - 1)) ? " " : "") + "throws " + name + " ";
        } else {
            Tree last = method.getThrows().get(method.getThrows().size() - 1);
            long position = positions.getEndPosition(root, last);
            if (position < 0 || position > body) throw new IOException("Invalid throws clause position");
            insert = (int) position; addition = ", " + name;
        }
        if (text.length() + addition.length() > 128 * 1024) throw new IOException("Exception fix exceeds editor capacity");
        return text.substring(0, insert) + addition + text.substring(insert);
    }
}
