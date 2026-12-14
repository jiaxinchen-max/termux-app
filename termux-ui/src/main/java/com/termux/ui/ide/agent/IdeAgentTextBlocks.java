package com.termux.ui.ide.agent;

import java.util.*;
import java.util.regex.*;

/** Display-only source boundaries. Complex Markdown is rendered intact before visual slicing. */
public final class IdeAgentTextBlocks {
    public static final int TARGET = 4096;
    private static final Pattern FENCE = Pattern.compile("^ {0,3}(`{3,}|~{3,})(.*)$");
    private static final Pattern ITEM = Pattern.compile("^(?:[-+*] |[0-9]{1,9}[.)] ).*");
    private static final Pattern REFERENCE = Pattern.compile("^ {0,3}\\[[^\\]\n]+\\]:",Pattern.MULTILINE);
    private IdeAgentTextBlocks() {}

    public static final class Part {
        public final int start, end;
        public final String text;
        public final boolean paragraph;
        Part(String source, int start, int end, boolean paragraph) {
            this.start=start; this.end=end; this.text=source.substring(start,end); this.paragraph=paragraph;
        }
    }

    public static List<Part> split(String source) {
        List<Part> result=new ArrayList<>();
        // Definitions can resolve references in earlier paragraphs. Keep their shared parser context.
        if (REFERENCE.matcher(source).find()) {
            result.add(new Part(source,0,source.length(),false)); return result;
        }
        int start=0, lineStart=0; String fence=null; boolean html=false;
        while(lineStart<source.length()) {
            int newline=source.indexOf('\n',lineStart), end=newline<0?source.length():newline;
            String line=source.substring(lineStart,end);
            Matcher match=FENCE.matcher(line);
            if(match.matches()) {
                String run=match.group(1);
                if(fence==null)fence=run;
                else if(run.charAt(0)==fence.charAt(0)&&run.length()>=fence.length()&&match.group(2).trim().isEmpty())fence=null;
            }
            if(fence==null&&line.startsWith("<"))html=true;
            if(fence==null&&!html&&line.isEmpty()&&newline>=0) {
                int next=newline+1, after=source.indexOf('\n',next);
                String following=source.substring(next,after<0?source.length():after);
                // Do not break loose/nested lists or indented continuation blocks.
                if(!following.isEmpty()&&!Character.isWhitespace(following.charAt(0))&&!following.startsWith(">")&&!ITEM.matcher(following).matches()) {
                    add(result,source,start,next,true); start=next;
                }
            }
            if(newline<0)break; lineStart=newline+1;
        }
        if(start<source.length()||result.isEmpty())add(result,source,start,source.length(),false);
        return result;
    }

    /** Re-scan only the unfinished semantic tail; late reference definitions invalidate the prefix. */
    public static final class Cursor {
        private final Object cacheIdentity=new Object();
        private String previous="";
        private List<Part> parts=Collections.emptyList();
        public Object cacheIdentity(){return cacheIdentity;}
        public List<Part> split(String source){
            int stable=0,count=0;
            if(source.startsWith(previous))for(int i=0;i<parts.size();i++)if(parts.get(i).paragraph){stable=parts.get(i).end;count=i+1;}
            String tail=source.substring(stable);
            List<Part> next;
            if(stable==0||REFERENCE.matcher(tail).find())next=IdeAgentTextBlocks.split(source);
            else {
                next=new ArrayList<>(parts.subList(0,count));
                for(Part part:IdeAgentTextBlocks.split(tail))next.add(new Part(source,stable+part.start,stable+part.end,part.paragraph));
            }
            previous=source;parts=next;return next;
        }
    }

    private static void add(List<Part> out,String source,int start,int end,boolean paragraph) {
        // Plain prose has no cross-slice Markdown state. Formatted blocks retain the complete AST.
        boolean plain=true;
        for(int i=start;i<end;i++){char c=source.charAt(i);if(!Character.isLetterOrDigit(c)&&" .,;:!?，。；：！？()（）".indexOf(c)<0){plain=false;break;}}
        if(plain&&ITEM.matcher(source.substring(start,end)).matches())plain=false;
        while(plain&&end-start>TARGET) {
            int cut=unicodeBoundary(source,start+TARGET);
            int space=source.lastIndexOf(' ',cut);
            if(space>start+TARGET/2)cut=space+1;
            out.add(new Part(source,start,cut,false));start=cut;
        }
        out.add(new Part(source,start,end,paragraph));
    }

    public static int unicodeBoundary(CharSequence text,int offset) {
        if(offset>0&&offset<text.length()&&Character.isHighSurrogate(text.charAt(offset-1))&&Character.isLowSurrogate(text.charAt(offset)))return offset-1;
        return offset;
    }
}
