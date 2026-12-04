package com.termux.ide.java;

import java.io.*;
import java.util.*;
import jdkx.lang.model.element.*;
import jdkx.tools.*;
import openjdk.source.tree.*;
import openjdk.source.util.*;

/** AndroidIDE SuppressUncheckedWarningAction adapted to a revalidated diagnostic and safe annotation merge. */
final class JavaSuppressUnchecked {
    static boolean supports(String code) { return code != null && code.startsWith("compiler.warn.unchecked."); }
    static String generate(Trees trees, CompilationUnitTree root, String text,
            List<Diagnostic<? extends JavaFileObject>> diagnostics, long start, long end,
            String code, String message) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Warning fix cancelled");
        if (!supports(code) || start < 0 || end < start || end > text.length()) throw new IOException("Unsupported unchecked diagnostic");
        boolean matched = false;
        for (Diagnostic<? extends JavaFileObject> problem : diagnostics) {
            if ((problem.getKind() == Diagnostic.Kind.WARNING || problem.getKind() == Diagnostic.Kind.MANDATORY_WARNING)
                    && code.equals(problem.getCode()) && problem.getSource() != null
                    && problem.getSource().toUri().equals(root.getSourceFile().toUri())
                    && start == problem.getStartPosition() && end == problem.getEndPosition()
                    && message.equals(problem.getMessage(Locale.ROOT))) { matched = true; break; }
        }
        if (!matched) throw new IOException("Unchecked diagnostic changed; check the current draft again");
        SourcePositions positions = trees.getSourcePositions(); TreePath[] found = {null};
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
            if (path.getLeaf() instanceof MethodTree) { method = (MethodTree) path.getLeaf(); break; }
            if (path.getLeaf() instanceof ClassTree) throw new IOException("Select an unchecked warning inside a method or explicit constructor");
        }
        if (method == null) throw new IOException("No enclosing source method or constructor");
        AnnotationTree existing = null;
        for (AnnotationTree annotation : method.getModifiers().getAnnotations()) {
            Element element = trees.getElement(trees.getPath(root, annotation.getAnnotationType()));
            if (element instanceof TypeElement && ((TypeElement) element).getQualifiedName().contentEquals("java.lang.SuppressWarnings")) {
                if (existing != null) throw new IOException("Resolve duplicate SuppressWarnings annotations first");
                existing = annotation;
            }
        }
        int left, right; String replacement;
        if (existing == null) {
            left = right = position(positions.getStartPosition(root, method), text);
            int lineStart = left;
            while (lineStart > 0 && text.charAt(lineStart - 1) != '\r' && text.charAt(lineStart - 1) != '\n') lineStart--;
            String indent = text.substring(lineStart, left);
            boolean ownLine = indent.chars().allMatch(c -> c == ' ' || c == '\t');
            String newline = "\n";
            if (lineStart > 0) newline = text.charAt(lineStart - 1) == '\r' ? "\r"
                : lineStart > 1 && text.charAt(lineStart - 2) == '\r' ? "\r\n" : "\n";
            replacement = "@java.lang.SuppressWarnings(\"unchecked\")" + (ownLine ? newline + indent : " ");
        } else {
            if (existing.getArguments().size() != 1) throw new IOException("Unsupported SuppressWarnings annotation");
            ExpressionTree value = existing.getArguments().get(0);
            if (value instanceof AssignmentTree) {
                AssignmentTree assignment = (AssignmentTree) value;
                if (!assignment.getVariable().toString().equals("value")) throw new IOException("Unsupported annotation argument");
                value = assignment.getExpression();
            }
            left = position(positions.getStartPosition(root, value), text);
            right = position(positions.getEndPosition(root, value), text);
            if (right <= left) throw new IOException("Missing annotation source range");
            if (value instanceof NewArrayTree) {
                List<? extends ExpressionTree> values = ((NewArrayTree) value).getInitializers();
                if (values == null || text.charAt(left) != '{' || text.charAt(right - 1) != '}')
                    throw new IOException("Unsupported annotation array source");
                int tail = values.isEmpty() ? left + 1 : position(positions.getEndPosition(root, values.get(values.size() - 1)), text);
                if (tail < left + 1 || tail > right - 1) throw new IOException("Invalid annotation array tail");
                boolean comma = trailingComma(text, tail, right - 1);
                if (values.isEmpty() && comma) throw new IOException("Invalid empty annotation array");
                left = right = right - 1;
                replacement = (values.isEmpty() || comma ? " " : ", ") + "\"unchecked\"";
            } else replacement = "{" + text.substring(left, right) + ", \"unchecked\"}";
        }
        if (text.length() - (right - left) + replacement.length() > 128 * 1024) throw new IOException("Warning fix exceeds editor capacity");
        return text.substring(0, left) + replacement + text.substring(right);
    }
    private static int position(long offset, String text) throws IOException {
        if (offset < 0 || offset > text.length()) throw new IOException("Invalid annotation source position");
        return (int) offset;
    }
    private static boolean trailingComma(String text, int start, int end) throws IOException {
        boolean comma = false;
        for (int i = start; i < end; i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c)) continue;
            if (text.startsWith("/*", i)) {
                int close = text.indexOf("*/", i + 2);
                if (close < 0 || close + 2 > end) throw new IOException("Invalid annotation comment");
                i = close + 1;
            } else if (text.startsWith("//", i)) {
                while (i + 1 < end && text.charAt(i + 1) != '\r' && text.charAt(i + 1) != '\n') i++;
            } else if (c == ',' && !comma) comma = true;
            else throw new IOException("Unsupported annotation array separator");
        }
        return comma;
    }
}
