package com.termux.ide.java;

import java.io.*;
import openjdk.source.tree.*;
import openjdk.source.util.*;

/** Offset adaptation of AndroidIDE FindBiggerRange; original references remain byte-locked. */
final class JavaSelection extends TreePathScanner<JavaSelection.Range, JavaSelection.Range> {
    static final class Range {
        public final int start,end;
        Range(int start,int end){this.start=start;this.end=end;}
        boolean same(Range other){return other!=null&&start==other.start&&end==other.end;}
    }
    private final SourcePositions positions;
    private final CompilationUnitTree root;
    private final LineMap lines;
    private final int length;
    private final Range rootRange;
    JavaSelection(Trees trees,CompilationUnitTree root,int length){this.positions=trees.getSourcePositions();this.root=root;lines=root.getLineMap();this.length=length;rootRange=range(root);}
    static Range expand(Trees trees,CompilationUnitTree root,String text,int start,int end)throws IOException {
        if(start<0||end<start||end>text.length()||splitsPair(text,start)||splitsPair(text,end))throw new IOException("Invalid Java selection");
        Range selected=new Range(start,end);
        try {Range result=new JavaSelection(trees,root,text.length()).scan(root,selected);return result==null?selected:result;}
        catch(Cancelled error){throw new InterruptedIOException("Selection expansion cancelled");}
    }
    private static boolean splitsPair(String text,int offset){return offset>0&&offset<text.length()&&Character.isHighSurrogate(text.charAt(offset-1))&&Character.isLowSurrogate(text.charAt(offset));}
    private static final class Cancelled extends RuntimeException {}
    @Override public Range scan(Tree tree,Range selected) {
        if(Thread.currentThread().isInterrupted())throw new Cancelled();
        if(tree==null||selected.same(rootRange))return null;
        Range child=super.scan(tree,selected);if(child!=null)return child;
        Range candidate=range(tree);return bigger(candidate,selected)?candidate:null;
    }
    @Override public Range reduce(Range first,Range second){return first==null?second:first;}
    @Override public Range visitClass(ClassTree tree,Range selected) {
        if(selected.same(range(tree))&&getCurrentPath().getParentPath()!=null&&getCurrentPath().getParentPath().getLeaf() instanceof CompilationUnitTree)return rootRange;
        return super.visitClass(tree,selected);
    }
    @Override public Range visitPackage(PackageTree tree,Range selected) {
        if(selected.same(range(tree))&&getCurrentPath().getParentPath()!=null&&getCurrentPath().getParentPath().getLeaf() instanceof CompilationUnitTree)return rootRange;
        return super.visitPackage(tree,selected);
    }
    @Override public Range visitMethod(MethodTree tree,Range selected) {
        Range whole=range(tree);if(whole!=null&&selected.same(range(tree.getBody())))return whole;
        return super.visitMethod(tree,selected);
    }
    @Override public Range visitTry(TryTree tree,Range selected) {
        Range whole=range(tree);if(whole!=null&&(selected.same(range(tree.getBlock()))||selected.same(range(tree.getFinallyBlock()))))return whole;
        return super.visitTry(tree,selected);
    }
    private Range range(Tree tree) {
        if(tree==null)return null;
        long start=positions.getStartPosition(root,tree),end=positions.getEndPosition(root,tree);
        return start<0||end<start||end>length?null:new Range((int)start,(int)end);
    }
    private boolean bigger(Range candidate,Range selected) {
        if(candidate==null||candidate.same(selected))return false;
        long startLine=lines.getLineNumber(candidate.start),endLine=lines.getLineNumber(candidate.end);
        long leftLine=lines.getLineNumber(selected.start),rightLine=lines.getLineNumber(selected.end);
        // Preserve upstream Range.isBiggerThan: strict containment across lines, or
        // inclusive columns when both endpoint lines match; mixed-boundary cases skip.
        return startLine<leftLine&&endLine>rightLine||startLine==leftLine&&endLine==rightLine&&candidate.start<=selected.start&&candidate.end>=selected.end;
    }
}
