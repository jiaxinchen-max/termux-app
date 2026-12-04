package com.termux.ide.designer.drawables;

import android.util.Xml;
import java.io.*;
import java.util.*;
import org.xmlpull.v1.XmlPullParser;

/** Validate the supported upstream surface before allocating native drawables. */
final class CompositeXml {
    private static final String ANDROID="http://schemas.android.com/apk/res/android";
    private static final Set<String> STATES=names("state_window_focused state_enabled state_focused state_selected state_pressed state_activated state_checkable state_checked state_hovered state_drag_can_accept state_drag_hovered");
    private static final Set<String> GRAVITY=names("no_gravity left right top bottom start end center center_horizontal center_vertical fill fill_horizontal fill_vertical clip_horizontal clip_vertical");
    static XmlPullParser parser(String xml)throws Exception {
        if(xml==null||xml.length()>65536||xml.contains("<!DOCTYPE")||xml.contains("<!ENTITY"))throw new IOException("Unsupported composite XML declaration or size");
        XmlPullParser p=Xml.newPullParser();p.setInput(new StringReader(xml));String root=null;int roots=0,items=0;
        for(int e=p.nextToken();e!=XmlPullParser.END_DOCUMENT;e=p.nextToken()){
            if(e==XmlPullParser.START_TAG){
                int depth=p.getDepth();String tag=p.getName();
                if(!p.getNamespace().isEmpty()||depth>2)throw new IOException("Composite normalization failed");
                if(depth==1){root=tag;if(++roots!=1||!names("selector layer-list inset clip scale").contains(tag))throw new IOException("Unsupported composite root");}
                boolean list=root.equals("selector")||root.equals("layer-list");
                if(depth==2&&(!list||!tag.equals("item")||++items>32))throw new IOException("Unsupported composite item");
                Set<String> attributes=new HashSet<>();
                if(depth==1)switch(root){
                    case "selector":attributes.add("dither");break;
                    case "layer-list":attributes.add("paddingMode");break;
                    case "inset":attributes.addAll(names("drawable insetLeft insetTop insetRight insetBottom"));break;
                    case "clip":attributes.addAll(names("drawable clipOrientation gravity"));break;
                    case "scale":attributes.addAll(names("drawable scaleWidth scaleHeight scaleGravity"));break;
                }else{attributes.add("drawable");if(root.equals("selector"))attributes.addAll(STATES);else attributes.addAll(names("id left top right bottom"));}
                for(int i=0;i<p.getAttributeCount();i++){
                    String name=p.getAttributeName(i),value=p.getAttributeValue(i);
                    if(!ANDROID.equals(p.getAttributeNamespace(i))||!attributes.contains(name))throw new IOException("Unsupported composite attribute: "+name);
                    if(name.equals("drawable")){if(!value.matches("@drawable/[a-z_][a-z0-9_]*|#[0-9a-fA-F]{3,4}|#[0-9a-fA-F]{6}|#[0-9a-fA-F]{8}"))throw new IOException("Unresolved composite drawable");}
                    else if(name.equals("id")){if(!names("@android:id/background @android:id/progress @android:id/secondaryProgress").contains(value))throw new IOException("Unsupported layer ID");}
                    else if(name.equals("paddingMode")){if(!value.equals("nest")&&!value.equals("stack"))throw new IOException("Unsupported layer padding mode");}
                    else if(name.equals("clipOrientation")){if(!names("horizontal vertical horizontal|vertical vertical|horizontal").contains(value))throw new IOException("Unsupported clip orientation");}
                    else if(name.equals("gravity")||name.equals("scaleGravity")){for(String flag:value.split("\\|",-1))if(!GRAVITY.contains(flag.trim()))throw new IOException("Unsupported gravity flag");}
                    else if(name.equals("scaleWidth")||name.equals("scaleHeight")){if(!value.matches("(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)%"))throw new IOException("Scale percentage required");float n=Float.parseFloat(value.substring(0,value.length()-1));if(!Float.isFinite(n)||n>100)throw new IOException("Scale percentage out of range");}
                    else if(name.equals("dither")||STATES.contains(name)){if(!value.equals("true")&&!value.equals("false"))throw new IOException("Invalid composite boolean");}
                    else{if(!value.matches("(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:dp|dip|sp|px)"))throw new IOException("Unsupported composite inset");float n=Float.parseFloat(value.replaceAll("[a-z]+$",""));if(!Float.isFinite(n)||n>4096)throw new IOException("Composite inset exceeds preview limits");}
                }
                if((depth==2||!list)&&p.getAttributeValue(ANDROID,"drawable")==null)throw new IOException("Composite child requires android:drawable");
            }else if(e==XmlPullParser.END_TAG||e==XmlPullParser.COMMENT){ }
            else if((e==XmlPullParser.TEXT||e==XmlPullParser.IGNORABLE_WHITESPACE)&&p.isWhitespace()){ }
            else throw new IOException("Unsupported composite XML content");
        }
        if(roots!=1||(root.equals("selector")||root.equals("layer-list"))&&items==0)throw new IOException("Empty composite drawable");
        XmlPullParser result=Xml.newPullParser();result.setInput(new StringReader(xml));while(result.next()!=XmlPullParser.START_TAG){ }return result;
    }
    private static Set<String> names(String text){return new HashSet<>(Arrays.asList(text.split(" ")));}
    private CompositeXml(){ }
}
