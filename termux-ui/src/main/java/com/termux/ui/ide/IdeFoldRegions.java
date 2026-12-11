package com.termux.ui.ide;

import io.github.rosemoe.sora.lang.styling.CodeBlock;
import java.util.*;

/** Reuses the existing literal scanner and brace regions; never rewrites document text. */
final class IdeFoldRegions {
    static final class Region {
        final int start, column, end;
        final boolean comment;
        boolean collapsed;
        Region(int start, int column, int end, boolean comment) {
            this.start=start;this.column=column;this.end=end;this.comment=comment;
        }
        String key(){return start+":"+column+":"+comment;}
    }
    static boolean supported(String name) {
        return name!=null && name.toLowerCase(Locale.ROOT).matches(".*\\.(java|c|cc|cpp|cxx|h|hpp|hxx|kt|kts|gradle|json|js|ts|css|xml|ui)");
    }
    static List<Region> scan(String text,String filename) {
        if(!supported(filename)||text.length()>512*1024)return Collections.emptyList();
        boolean xml=filename.endsWith(".xml")||filename.endsWith(".ui");
        boolean kotlin=filename.endsWith(".kt")||filename.endsWith(".kts");
        List<Integer> starts=new ArrayList<>();starts.add(0);
        for(int i=0;i<text.length();i++)if(text.charAt(i)=='\n'||text.charAt(i)=='\r') {
            if(text.charAt(i)=='\r'&&i+1<text.length()&&text.charAt(i+1)=='\n')i++;
            starts.add(i+1);
        }
        List<Region> result=new ArrayList<>();
        for(int i=0;i<text.length();) {
            if(Thread.currentThread().isInterrupted())return Collections.emptyList();
            int end=IdeSyntaxTokens.literalEnd(text,i,xml,kotlin);
            boolean comment=xml?text.startsWith("<!--",i):text.startsWith("/*",i);
            String close=xml?"-->":"*/";
            if(comment&&end>i&&text.substring(i,end).endsWith(close)) {
                int first=line(starts,i),last=line(starts,end-1);
                if(last>first)result.add(new Region(first,i-starts.get(first),
                    hiddenEnd(text,starts,last,close),true));
                if(result.size()>=2000)return Collections.emptyList();
            }
            i=Math.max(i+1,end);
        }
        if(!xml) {
            List<CodeBlock> blocks=IdeJavaBlocks.scan(IdeSyntaxTokens.withoutLiterals(text,kotlin));
            if(blocks!=null)for(CodeBlock block:blocks) {
                int last=block.endLine;
                result.add(new Region(block.startLine,block.startColumn,hiddenEnd(text,starts,last,"}"),false));
                if(result.size()>=2000)return Collections.emptyList();
            }
        }
        result.removeIf(r->r.end<=r.start);
        result.sort(Comparator.comparingInt((Region r)->r.start).thenComparingInt(r->r.column));
        return result;
    }
    private static int line(List<Integer> starts,int offset) {
        int found=Collections.binarySearch(starts,offset);return found>=0?found:-found-2;
    }
    private static int hiddenEnd(String text,List<Integer> starts,int last,String close) {
        int next=last+1<starts.size()?starts.get(last+1):text.length();
        String closing=text.substring(starts.get(last),next).trim();
        // Keep a line containing trailing code (e.g. "} else {" or "*/ int x;") visible.
        return closing.equals(close)||close.equals("}")&&closing.equals("};")?last:last-1;
    }
    private IdeFoldRegions(){}
}
