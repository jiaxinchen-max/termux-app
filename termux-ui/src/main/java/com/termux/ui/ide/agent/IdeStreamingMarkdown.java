package com.termux.ui.ide.agent;

import java.util.regex.*;

/** Streaming boundary adapter only; CommonMark/Markwon still parse and render the Markdown. */
public final class IdeStreamingMarkdown {
    private static final Pattern FENCE=Pattern.compile("^[ \\t]*(?:>[ \\t]*)*(`{3,}|~{3,})(.*)$");
    private static final Pattern DIVIDER=Pattern.compile("[ \\t]*\\|?[ \\t]*:?-+:?[ \\t]*(?:\\|[ \\t]*:?-+:?[ \\t]*)*\\|?[ \\t]*");
    private IdeStreamingMarkdown(){}
    public static String visible(String text,boolean streaming){
        if(!streaming||text.isEmpty())return text;
        String[] lines=text.split("\n",-1);int[] at=new int[lines.length];for(int i=1;i<at.length;i++)at[i]=at[i-1]+lines[i-1].length()+1;
        for(int i=0;i<lines.length;i++){
            Matcher fence=FENCE.matcher(lines[i]);
            if(fence.matches()){
                String run=fence.group(1);int end=i+1;
                for(;end<lines.length;end++){Matcher close=FENCE.matcher(lines[end]);if(close.matches()&&close.group(1).charAt(0)==run.charAt(0)&&close.group(1).length()>=run.length()&&close.group(2).trim().isEmpty()&&end<lines.length-1)break;}
                if(end==lines.length)return text.substring(0,at[i]);i=end;continue;
            }
            String trim=lines[i].trim();if(i==lines.length-1&&(trim.matches("`{1,2}")||trim.matches("~{1,2}")))return text.substring(0,at[i]);
            if(pipe(lines[i])){
                if(i+1==lines.length)return text.substring(0,at[i]);
                if(i+1<lines.length){String next=lines[i+1].trim();
                    if(i+1==lines.length-1&&next.matches("[|:\\- \\t]*"))return text.substring(0,at[i]);
                    if(DIVIDER.matcher(lines[i+1]).matches()){
                        int end=i+2;while(end<lines.length&&pipe(lines[end]))end++;
                        if(end==lines.length||end==lines.length-1&&lines[end].trim().isEmpty())return text.substring(0,at[i]);
                        i=end-1;continue;
                    }
                }
            }
            for(int p=at[i];p<at[i]+lines[i].length();p++)if(text.startsWith("![",p)&&!escaped(text,p)){
                int end=balanced(text,p+1,'[',']');if(end<0)return text.substring(0,p);
                if(end+1==text.length())return text.substring(0,p);
                char c=text.charAt(end+1);if(c=='('&&balanced(text,end+1,'(',')')<0||c=='['&&balanced(text,end+1,'[',']')<0)return text.substring(0,p);
            }
        }
        return text;
    }
    private static boolean pipe(String line){boolean code=false;for(int i=0;i<line.length();i++){char c=line.charAt(i);if(escaped(line,i))continue;if(c=='`')code=!code;else if(c=='|'&&!code)return true;}return false;}
    private static boolean escaped(String text,int offset){int count=0;while(offset>0&&text.charAt(--offset)=='\\')count++;return count%2==1;}
    private static int balanced(String text,int start,char open,char close){int depth=0;for(int i=start;i<text.length();i++){if(escaped(text,i))continue;char c=text.charAt(i);if(c==open)depth++;else if(c==close&&--depth==0)return i;}return -1;}
}
