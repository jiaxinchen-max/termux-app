package com.termux.ui.ide;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.content.res.TypedArray;
import android.content.res.XmlResourceParser;
import android.view.View;
import com.termux.ide.plugin.api.LayoutArchivePlugin;
import com.termux.ide.plugin.api.ResourcePlugin;
import java.io.IOException;
import java.util.Arrays;

/** One immutable render scope over the optional resource-only SDK archive. */
final class IdeNativeTheme {
    final LayoutArchivePlugin.ThemedImages images;
    final String[] overlays;
    private Context context;
    IdeNativeTheme(LayoutArchivePlugin.ThemedImages images){this(images,new String[0]);}
    private IdeNativeTheme(LayoutArchivePlugin.ThemedImages images,String[] overlays){this.images=images;this.overlays=overlays;}
    IdeNativeTheme overlay(String style)throws IOException {
        if(overlays.length>=16)throw new IOException("Native theme overlay depth limit");
        String[] next=Arrays.copyOf(overlays,overlays.length+1);next[next.length-1]=style;
        IdeNativeTheme result=new IdeNativeTheme(images,next);result.context();return result;
    }
    Context context()throws IOException{if(context==null)context=images.themedContext(overlays.clone());return context;}
    ResourcePlugin.Value attribute(String reference)throws IOException{return images.attribute(overlays.clone(),reference);}
    String layoutReference(String attribute)throws IOException {
        return ((LayoutArchivePlugin.ThemedLayoutReferences) images).layoutReference(overlays.clone(), attribute);
    }
    String elementTheme(org.w3c.dom.Element element, String namespace)throws IOException {
        java.util.Map<String,String> probe;
        if (element.hasAttributeNS(IdeLayoutDocument.ANDROID, "theme")) {
            probe = new java.util.TreeMap<>();
            probe.put("android:theme", element.getAttributeNS(IdeLayoutDocument.ANDROID, "theme"));
            if (element.hasAttribute("style")) probe.put("style", element.getAttribute("style"));
        } else {
            probe = element.hasAttribute("style") ? attributes(element) : java.util.Collections.emptyMap();
        }
        return ((LayoutArchivePlugin.ElementThemes) images).elementTheme(namespace, overlays.clone(), probe);
    }
    boolean hasWidgetResources(){return images instanceof LayoutArchivePlugin.WidgetResources;}
    int includeVisibility(String owner,java.util.Map<String,String> attributes)throws IOException{
        Context scope=context();
        Resources resources=scope.getResources();
        int id=resources.getIdentifier(LayoutArchivePlugin.WidgetKey.name(attributes),"layout",owner);
        if(id==0)throw new IOException("Missing compiled include attributes");
        // Use the same binary AttributeSet as the plugin's include ID lookup.
        try(XmlResourceParser parser=resources.getXml(id)){
            int event;
            do{event=parser.next();}while(event!=XmlResourceParser.START_TAG&&event!=XmlResourceParser.END_DOCUMENT);
            if(event!=XmlResourceParser.START_TAG||!parser.getName().equals("View"))throw new IOException("Invalid compiled include attributes");
            TypedArray values=scope.obtainStyledAttributes(parser,new int[]{android.R.attr.visibility});
            try{
                switch(values.getInt(0,-1)){
                    case 0:return View.VISIBLE;
                    case 1:return View.INVISIBLE;
                    case 2:return View.GONE;
                    default:return -1;
                }
            }finally{values.recycle();}
        }catch(org.xmlpull.v1.XmlPullParserException|RuntimeException invalid){
            throw new IOException("Cannot resolve include visibility",invalid);
        }
    }
    boolean acceptsStyle(String reference){
        if(!(images instanceof LayoutArchivePlugin.PackageImages)||!reference.matches("@[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*:style/[A-Za-z_][A-Za-z0-9_.]*"))return false;
        return ((LayoutArchivePlugin.PackageImages)images).ownsNamespace(reference.substring(1,reference.indexOf(':')));
    }
    android.view.View widget(String namespace,String tag,java.util.Map<String,String> attrs)throws IOException{
        if(images instanceof LayoutArchivePlugin.PackageWidgetResources)
            return ((LayoutArchivePlugin.PackageWidgetResources)images).widget(namespace,overlays.clone(),tag,attrs);
        return ((LayoutArchivePlugin.WidgetResources)images).widget(overlays.clone(),tag,attrs);
    }
    static java.util.Map<String,String> attributes(org.w3c.dom.Element source){
        java.util.Map<String,String> result=new java.util.TreeMap<>();org.w3c.dom.NamedNodeMap attrs=source.getAttributes();
        for(int i=0;i<attrs.getLength();i++){org.w3c.dom.Node attr=attrs.item(i);String ns=attr.getNamespaceURI(),name=attr.getLocalName();
            if(IdeLayoutDocument.ANDROID.equals(ns)&&!name.equals("theme"))result.put("android:"+name,attr.getNodeValue());
            else if((ns==null||ns.isEmpty())&&attr.getNodeName().equals("style"))result.put("style",attr.getNodeValue());
        }return java.util.Collections.unmodifiableMap(result);
    }
    boolean hasTextResources(){return images instanceof LayoutArchivePlugin.TextResources;}
    void textAppearance(android.widget.TextView view,String reference)throws IOException{((LayoutArchivePlugin.TextResources)images).textAppearance(view,overlays.clone(),reference);}
    android.graphics.Typeface font(String reference)throws IOException{return ((LayoutArchivePlugin.TextResources)images).font(overlays.clone(),reference);}
    ColorStateList color(String reference)throws IOException{return images.color(overlays.clone(),reference);}
    android.graphics.drawable.Drawable drawable(String reference)throws IOException{return images.drawable(overlays.clone(),reference);}
}
