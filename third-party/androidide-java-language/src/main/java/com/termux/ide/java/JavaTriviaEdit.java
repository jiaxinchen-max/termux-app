package com.termux.ide.java;

import java.io.*;
import java.util.*;
import java.net.URI;
import jdkx.tools.SimpleJavaFileObject;
import openjdk.tools.javac.parser.Scanner;
import openjdk.tools.javac.parser.ScannerFactory;
import openjdk.tools.javac.parser.Tokens.Token;
import openjdk.tools.javac.parser.Tokens.TokenKind;
import openjdk.tools.javac.util.Context;
import openjdk.tools.javac.util.DiagnosticSource;
import openjdk.tools.javac.util.Log;
import openjdk.tools.javac.util.Position;

/** Maps compiler locations across whitespace-only edits outside tokens and comments. */
final class JavaTriviaEdit {
    static final long AMBIGUOUS = Long.MIN_VALUE;
    private final List<Gap> gaps;
    private final Position.LineMap lines;
    private final DiagnosticSource diagnosticSource;
    private final int oldLength;

    private JavaTriviaEdit(List<Gap> gaps, String text, int oldLength, Log log) {
        this.gaps = gaps;
        this.oldLength = oldLength;
        lines = Position.makeLineMap(text.toCharArray(), text.length(), true);
        diagnosticSource = new DiagnosticSource(new SimpleJavaFileObject(URI.create("file:/__ide_whitespace__.java"), jdkx.tools.JavaFileObject.Kind.SOURCE) {
            @Override public CharSequence getCharContent(boolean ignoreEncodingErrors) { return text; }
        }, log);
    }

    static JavaTriviaEdit between(String old, String current) throws InterruptedIOException {
        if (old.length() > 128 * 1024 || current.length() > 128 * 1024) return null;
        Context context = new Context();
        context.put(Log.outKey, new PrintWriter(Writer.nullWriter()));
        ScannerFactory factory = ScannerFactory.instance(context);
        Scanner left = factory.newScanner(old, true), right = factory.newScanner(current, true);
        List<Gap> changes = new ArrayList<>();
        int a = 0, b = 0;
        for (;;) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Java analysis cancelled");
            left.nextToken(); right.nextToken();
            Token x = left.token(), y = right.token();
            if (Log.instance(context).nerrors != 0 || x.kind != y.kind || x.pos < a || y.pos < b
                    || x.pos > old.length() || y.pos > current.length()) return null;
            if (!same(old, a, x.pos, current, b, y.pos)) {
                if (changes.size() >= 512 || !whitespace(old, a, x.pos) || !whitespace(current, b, y.pos)) return null;
                changes.add(new Gap(a, x.pos, b, y.pos));
            }
            if (x.kind == TokenKind.EOF) break;
            if (x.endPos <= x.pos || y.endPos <= y.pos
                    || !same(old, x.pos, x.endPos, current, y.pos, y.endPos)) return null;
            a = x.endPos; b = y.endPos;
        }
        return changes.isEmpty() ? null : new JavaTriviaEdit(changes, current, old.length(), Log.instance(context));
    }

    static JavaTriviaEdit replacement(String old, String current, int start, int end) {
        Context context = new Context();
        context.put(Log.outKey, new PrintWriter(Writer.nullWriter()));
        int newEnd = end + current.length() - old.length();
        return new JavaTriviaEdit(Collections.singletonList(new Gap(start, end, start, newEnd)), current, old.length(), Log.instance(context));
    }

    private static boolean same(String first, int start, int end, String second, int other, int stop) {
        return end - start == stop - other && first.regionMatches(start, second, other, end - start);
    }

    private static boolean whitespace(String text, int from, int to) {
        for (int i = from; i < to; i++) {
            char c = text.charAt(i);
            if (c != ' ' && c != '\t' && c != '\r' && c != '\n' && c != '\f') return false;
        }
        return true;
    }

    long map(long offset) {
        if (offset < 0) return offset;
        if (offset > oldLength) return AMBIGUOUS;
        long shift = 0;
        for (Gap gap : gaps) {
            if (offset < gap.start) break;
            if (offset <= gap.end) {
                if (gap.start == gap.end) return AMBIGUOUS;
                if (offset == gap.start) return gap.newStart;
                if (offset == gap.end) return gap.newEnd;
                return AMBIGUOUS;
            }
            shift = gap.newEnd - gap.end;
        }
        return offset + shift;
    }

    long line(long offset, boolean compilerPosition) {
        return compilerPosition ? diagnosticSource.getLineNumber((int)offset) : lines.getLineNumber(offset);
    }
    long column(long offset, boolean compilerPosition) {
        return compilerPosition ? diagnosticSource.getColumnNumber((int)offset, true) : lines.getColumnNumber(offset);
    }

    private static final class Gap {
        final int start, end, newStart, newEnd;
        Gap(int start, int end, int newStart, int newEnd) {
            this.start = start; this.end = end; this.newStart = newStart; this.newEnd = newEnd;
        }
    }
}
