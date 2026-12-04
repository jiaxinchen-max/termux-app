package com.termux.ide.designer.drawables;

import android.content.Context;
import android.os.Build;
import android.util.Xml;
import java.io.*;
import java.util.*;
import org.xmlpull.v1.XmlPullParser;

/** Validate the supported literal surface before invoking upstream. Drawing stays in GradientDrawable. */
final class ShapeXml {
    private static final String ANDROID="http://schemas.android.com/apk/res/android";
    static XmlPullParser parser(Context context,String xml)throws Exception {
        if(xml==null||xml.length()>65536||xml.contains("<!DOCTYPE")||xml.contains("<!ENTITY"))throw new IOException("Unsupported shape XML declaration or size");
        XmlPullParser parser=Xml.newPullParser();parser.setInput(new StringReader(xml));Set<String> children=new HashSet<>();int roots=0,count=0;
        for(int event=parser.nextToken();event!=XmlPullParser.END_DOCUMENT;event=parser.nextToken()){
            if(event==XmlPullParser.START_TAG){
                int depth=parser.getDepth();String tag=parser.getName();
                if(++count>8||depth>2||!parser.getNamespace().isEmpty()||depth==1&&(!tag.equals("shape")||++roots!=1)||depth==2&&!children.add(tag))throw new IOException("Unsupported shape structure");
                String allowed;
                switch(tag){
                    case "shape":allowed="shape";if(depth!=1)throw new IOException("Nested shape");break;
                    case "solid":allowed="color";break;
                    case "stroke":allowed="width color dashWidth dashGap";break;
                    case "size":allowed="width height";break;
                    case "padding":allowed="left top right bottom";if(Build.VERSION.SDK_INT<29)throw new IOException("Shape padding requires Android 10+");break;
                    case "corners":allowed="radius topLeftRadius topRightRadius bottomLeftRadius bottomRightRadius";break;
                    case "gradient":allowed="angle startColor centerColor endColor centerX centerY type useLevel";break;
                    default:throw new IOException("Unsupported shape element: "+tag);
                }
                Set<String> names=new HashSet<>(Arrays.asList(allowed.split(" ")));
                for(int i=0;i<parser.getAttributeCount();i++){
                    String name=parser.getAttributeName(i),value=parser.getAttributeValue(i);
                    if(!ANDROID.equals(parser.getAttributeNamespace(i))||!names.contains(name))throw new IOException("Unsupported shape attribute: "+name);
                    if(name.equals("shape")){if(!Arrays.asList("rectangle","oval").contains(value))throw new IOException("Unsupported shape type");}
                    else if(name.endsWith("Color")||name.equals("color")){if(!value.matches("#[0-9a-fA-F]{3,4}|#[0-9a-fA-F]{6}|#[0-9a-fA-F]{8}"))throw new IOException("Unresolved or unsupported shape color");}
                    else if(name.equals("angle")){int angle=Integer.parseInt(value);if(angle<0||angle>315||angle%45!=0)throw new IOException("Unsupported gradient angle");}
                    else if(name.equals("type")){if(!value.equals("linear"))throw new IOException("Linear gradients only");}
                    else if(name.equals("useLevel")){if(!value.equals("false"))throw new IOException("Gradient useLevel is unsupported");}
                    else if(name.equals("centerX")||name.equals("centerY")){float n=Float.parseFloat(value);if(!Float.isFinite(n)||n<0||n>1)throw new IOException("Invalid shape fraction");if(Build.VERSION.SDK_INT<29&&n!=0.5f)throw new IOException("Custom gradient center requires Android 10+");}
                    else dimension(value);
                }
                if(tag.equals("gradient")&&(parser.getAttributeValue(ANDROID,"startColor")==null||parser.getAttributeValue(ANDROID,"endColor")==null))throw new IOException("Gradient endpoints required");
                if(tag.equals("stroke"))for(String name:new String[]{"dashWidth","dashGap"}){
                    String value=parser.getAttributeValue(ANDROID,name);
                    if(value!=null&&(parser.getAttributeValue(ANDROID,name.equals("dashWidth")?"dashGap":"dashWidth")==null||Float.parseFloat(value.replaceAll("[a-z]+$",""))<=0))throw new IOException("Positive dash width and gap required");
                }
            }else if(event==XmlPullParser.END_TAG||event==XmlPullParser.COMMENT){ }
            else if((event==XmlPullParser.TEXT||event==XmlPullParser.IGNORABLE_WHITESPACE)&&parser.isWhitespace()){ }
            else throw new IOException("Unsupported shape XML content");
        }
        if(roots!=1)throw new IOException("Missing shape root");
        XmlPullParser result=Xml.newPullParser();result.setInput(new StringReader(xml));while(result.next()!=XmlPullParser.START_TAG){ }
        return result;
    }
    private static void dimension(String value)throws IOException {
        if(!value.matches("(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:dp|dip|sp|px)"))throw new IOException("Unresolved or unsupported shape dimension");
        float n=Float.parseFloat(value.replaceAll("[a-z]+$",""));if(!Float.isFinite(n)||n<0||n>4096)throw new IOException("Shape dimension exceeds preview limits");
    }
    private ShapeXml(){ }
}
