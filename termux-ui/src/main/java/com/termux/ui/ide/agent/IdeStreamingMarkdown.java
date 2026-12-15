package com.termux.ui.ide.agent;

import java.util.regex.*;

/** Streaming boundary adapter only; CommonMark/Markwon still parse and render the Markdown. */
public final class IdeStreamingMarkdown {
    private static final Pattern FENCE=Pattern.compile("^[ \\t]*(?:>[ \\t]*)*(`{3,}|~{3,})(.*)$");
    private IdeStreamingMarkdown(){}
    public static String visible(String text,boolean streaming){
        if(!streaming||text.isEmpty())return text;
        String[] lines=text.split("\n",-1);int at=0;String fenceRun=null;
        for(String line:lines){
            Matcher fence=FENCE.matcher(line);
            if(fence.matches()){
                String run=fence.group(1);
                if(fenceRun==null)fenceRun=run;
                else if(run.charAt(0)==fenceRun.charAt(0)&&run.length()>=fenceRun.length()&&fence.group(2).trim().isEmpty())fenceRun=null;
                at+=line.length()+1;continue;
            }
            // CommonMark already renders unfinished fences and tables. Only image URLs
            // need withholding until their syntax is complete; code remains literal.
            if(fenceRun==null)for(int p=at;p<at+line.length();p++){
                if(text.charAt(p)=='`'&&!escaped(text,p)){
                    int end=p+1;while(end<at+line.length()&&text.charAt(end)=='`')end++;
                    String run=text.substring(p,end);int close=text.indexOf(run,end);
                    if(close>=0&&close<at+line.length()){p=close+run.length()-1;continue;}
                    p=end-1;continue;
                }
                if(text.startsWith("![",p)&&!escaped(text,p)){
                    int end=balanced(text,p+1,'[',']');if(end<0)return text.substring(0,p);
                    if(end+1==text.length())return text.substring(0,p);
                    char c=text.charAt(end+1);if(c=='('&&balanced(text,end+1,'(',')')<0||c=='['&&balanced(text,end+1,'[',']')<0)return text.substring(0,p);
                }
            }
            at+=line.length()+1;
        }
        return text;
    }
    private static boolean escaped(String text,int offset){int count=0;while(offset>0&&text.charAt(--offset)=='\\')count++;return count%2==1;}
    private static int balanced(String text,int start,char open,char close){int depth=0;for(int i=start;i<text.length();i++){if(escaped(text,i))continue;char c=text.charAt(i);if(c==open)depth++;else if(c==close&&--depth==0)return i;}return -1;}
}
