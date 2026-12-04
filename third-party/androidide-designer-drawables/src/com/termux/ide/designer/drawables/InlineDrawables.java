package com.termux.ide.designer.drawables;

import android.util.Xml;
import java.io.*;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlSerializer;

/** Render-copy adapter: give inline children private snapshot names, then use upstream reference parsers. */
final class InlineDrawables {
    interface Register { String add(String xml)throws IOException; }
    private static final String ANDROID="http://schemas.android.com/apk/res/android";
    static String normalize(String xml,Register register)throws Exception {
        XmlPullParser p=Xml.newPullParser();p.setInput(new StringReader(xml));StringWriter text=new StringWriter();XmlSerializer out=serializer(text);
        String root=null;boolean reference=false;int inline=0,roots=0,count=0;
        for(int e=p.nextToken();e!=XmlPullParser.END_DOCUMENT;e=p.nextToken()){
            if(e==XmlPullParser.START_TAG){
                int depth=p.getDepth();String name=p.getName();if(++count>128)throw new IOException("Composite exceeds preview limits");
                if(depth==1){root=name;if(++roots!=1)throw new IOException("Multiple drawable roots");reference=p.getAttributeValue(ANDROID,"drawable")!=null;inline=0;}
                if(root==null)throw new IOException("Missing composite root");
                if((root.equals("selector")||root.equals("layer-list"))&&depth==2){reference=p.getAttributeValue(ANDROID,"drawable")!=null;inline=0;}
                int childDepth=root.equals("selector")||root.equals("layer-list")?3:2;
                if(depth==childDepth){
                    if(reference||++inline>1)throw new IOException("Use one drawable reference or one inline child");
                    String child=subtree(p);String key=register.add(child);out.attribute(ANDROID,"drawable",key);
                }else if(depth<childDepth)start(p,out);
                else throw new IOException("Unsupported composite nesting");
            }else if(e==XmlPullParser.END_TAG)out.endTag("",p.getName());
            else content(p,e);
        }
        if(roots!=1)throw new IOException("Missing composite root");out.flush();String result=text.toString();if(result.length()>65536)throw new IOException("Composite exceeds byte limit");return result;
    }
    private static String subtree(XmlPullParser p)throws Exception {
        int begin=p.getDepth(),count=0;StringWriter text=new StringWriter();XmlSerializer out=serializer(text);
        for(int e=p.getEventType();e!=XmlPullParser.END_DOCUMENT;e=p.nextToken()){
            if(e==XmlPullParser.START_TAG){if(++count>128||p.getDepth()-begin>11)throw new IOException("Inline drawable exceeds preview limits");start(p,out);}
            else if(e==XmlPullParser.END_TAG){out.endTag("",p.getName());if(p.getDepth()==begin){out.flush();return text.toString();}}
            else content(p,e);
        }
        throw new IOException("Unclosed inline drawable");
    }
    private static XmlSerializer serializer(StringWriter text)throws IOException {XmlSerializer out=Xml.newSerializer();out.setOutput(text);out.setPrefix("android",ANDROID);return out;}
    private static void start(XmlPullParser p,XmlSerializer out)throws Exception {
        if(!p.getNamespace().isEmpty()||p.getAttributeCount()>24)throw new IOException("Unsupported drawable element or attributes");
        out.startTag("",p.getName());for(int i=0;i<p.getAttributeCount();i++){
            if(!ANDROID.equals(p.getAttributeNamespace(i)))throw new IOException("Unsupported drawable namespace");
            String name=p.getAttributeName(i),value=p.getAttributeValue(i);
            if(name.equals("clipOrientation"))value=value.replaceAll("\\s+","");
            out.attribute(ANDROID,name,value);
        }
    }
    private static void content(XmlPullParser p,int event)throws Exception {
        if(event==XmlPullParser.COMMENT)return;
        if((event==XmlPullParser.TEXT||event==XmlPullParser.IGNORABLE_WHITESPACE)&&p.isWhitespace())return;
        throw new IOException("Unsupported inline drawable XML content");
    }
    private InlineDrawables(){ }
}
