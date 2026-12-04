package com.termux.ide.designer.drawables;

import android.graphics.drawable.Drawable;
import android.content.Context;
import com.itsaky.androidide.inflater.drawable.ShapePluginEntry;
import com.itsaky.androidide.inflater.drawable.CompositePluginEntry;
import android.graphics.drawable.ColorDrawable;
import android.util.Xml;
import com.itsaky.androidide.inflater.vectormaster.VectorMasterDrawable;
import com.termux.ide.plugin.api.DrawablePlugin;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import java.util.Collections;
import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlSerializer;

/** Bounded drawable adapter; drawing stays in fixed upstream and Android engines. */
public final class VectorDrawablePlugin implements DrawablePlugin {
    private static final String ANDROID = "http://schemas.android.com/apk/res/android";
    private static final Set<String> ROOT = names("width height viewportWidth viewportHeight alpha name");
    private static final Set<String> GROUP = names("name rotation pivotX pivotY scaleX scaleY translateX translateY");
    private static final Set<String> PATH = names("name pathData fillColor fillAlpha fillType strokeColor strokeAlpha strokeWidth strokeLineCap strokeLineJoin strokeMiterLimit trimPathStart trimPathEnd trimPathOffset");

    @Override public com.termux.ide.plugin.api.LayoutXmlPlugin xml() {
        return new com.termux.ide.designer.widgets.OriginalLayoutXml();
    }

    @Override public com.termux.ide.plugin.api.LayoutInflaterPlugin inflater(com.termux.ide.plugin.api.WidgetPlugin widgets) {
        if(!(widgets instanceof com.termux.ide.designer.widgets.UpstreamWidgets))throw new IllegalArgumentException("Inflater requires its owning widget engine");
        return new com.termux.ide.designer.widgets.OriginalLayoutInflater((com.termux.ide.designer.widgets.UpstreamWidgets)widgets);
    }

    @Override public int protocol() { return 1; }

    @Override public com.termux.ide.plugin.api.LayoutArchivePlugin layouts() {
        return new SystemLayoutArchive();
    }

    @Override public com.termux.ide.plugin.api.WidgetPlugin widgets() {
        return new com.termux.ide.designer.widgets.UpstreamWidgets();
    }

    @Override public com.termux.ide.plugin.api.ResourcePlugin resources() {
        return new com.android.aaptcompiler.android.OriginalResourceSelector();
    }

    @Override public Drawable drawable(Context context,String xml)throws IOException {
        return drawable(context,xml,Collections.emptyMap());
    }

    @Override public Drawable drawable(Context context,String xml,Map<String,String> resources)throws IOException {
        if(resources==null||resources.size()>32)throw new IOException("Drawable snapshot exceeds preview limits");
        return new Session(resources).parse(context,xml);
    }

    private final class Session extends LiteralDrawableValues implements LiteralDrawableValues.Lookup {
        private final Map<String,String> resources;
        private final Set<String> active=new HashSet<>();
        private final Map<String,String> inline=new java.util.HashMap<>();
        private int inlineNames;
        private int calls;
        Session(Map<String,String> resources){this.resources=resources;}
        public Drawable resolve(Context context,String value)throws IOException {
            if(value.startsWith("#"))return new ColorDrawable(parseColor(context,value));
            if(!value.matches("@drawable/[a-z_][a-z0-9_]*")||!resources.containsKey(value)&&!inline.containsKey(value))throw new IOException("Missing drawable snapshot: "+value);
            if(active.size()>=8||!active.add(value))throw new IOException("Cyclic or deep drawable reference");
            try{return parse(context,inline.containsKey(value)?inline.get(value):resources.get(value));}finally{active.remove(value);}
        }
        Drawable parse(Context context,String xml)throws IOException {try {
            if(++calls>64)throw new IOException("Drawable expansion exceeds preview limits");
            if(xml==null||xml.length()>65536||xml.contains("<!DOCTYPE")||xml.contains("<!ENTITY"))throw new IOException("Unsupported drawable XML");
            XmlPullParser parser=Xml.newPullParser();parser.setInput(new StringReader(xml));
            while(parser.next()!=XmlPullParser.START_TAG)if(parser.getEventType()==XmlPullParser.END_DOCUMENT)throw new IOException("Missing drawable root");
            if(parser.getName().equals("vector"))return vector(xml);
            if(parser.getName().equals("shape"))return ShapePluginEntry.parse(context,ShapeXml.parser(context,xml));
            if(Arrays.asList("selector","layer-list","inset","clip","scale").contains(parser.getName()))return CompositePluginEntry.parse(context,CompositeXml.parser(InlineDrawables.normalize(xml,child->{
                if(inline.size()>=64)throw new IOException("Too many inline drawables");
                String key;do{key="@drawable/__termux_inline_"+(++inlineNames);}while(resources.containsKey(key)||inline.containsKey(key));
                inline.put(key,child);return key;
            })),this);
            throw new IOException("Unsupported drawable root");
        }catch(IOException error){throw error;}catch(Exception error){throw new IOException("Cannot preview drawable",error);}}
    }

    @Override public Drawable vector(String xml) throws IOException {
        if (xml == null || xml.length() > 65536 || xml.contains("<!DOCTYPE") || xml.contains("<!ENTITY"))
            throw new IOException("Unsupported vector XML declaration or size");
        try {
            XmlPullParser parser = Xml.newPullParser(); parser.setInput(new StringReader(xml));
            StringWriter text = new StringWriter(); XmlSerializer out = Xml.newSerializer(); out.setOutput(text);
            int count = 0, roots = 0;
            // Upstream draws groups before paths. Reject mixed sibling order that it would reorder.
            boolean[] pathSeen = new boolean[14]; String[] tags = new String[14];
            for (int event = parser.nextToken(); event != XmlPullParser.END_DOCUMENT; event = parser.nextToken()) {
                int depth = parser.getDepth();
                if (event == XmlPullParser.START_TAG) {
                    if (++count > 128 || depth > 12 || parser.getAttributeCount() > 24)
                        throw new IOException("Vector exceeds preview limits");
                    String tag = parser.getName();
                    if (!parser.getNamespace().isEmpty() || (depth == 1 ? !tag.equals("vector") || ++roots != 1 :
                            !tag.equals("path") && !tag.equals("group")) ||
                            (depth > 1 && !tags[depth - 1].equals("vector") && !tags[depth - 1].equals("group")))
                        throw new IOException("Unsupported vector element: " + tag);
                    if (tag.equals("group") && pathSeen[depth - 1]) throw new IOException("Unsupported mixed vector order");
                    if (tag.equals("path")) pathSeen[depth - 1] = true;
                    tags[depth] = tag; pathSeen[depth] = false;
                    Set<String> allowed = tag.equals("vector") ? ROOT : tag.equals("group") ? GROUP : PATH;
                    out.startTag("", tag);
                    for (int i = 0; i < parser.getAttributeCount(); i++) {
                        String name = parser.getAttributeName(i), value = parser.getAttributeValue(i);
                        if (!ANDROID.equals(parser.getAttributeNamespace(i)) || !allowed.contains(name) ||
                                value.length() > 8192 || value.contains("@") || value.contains("?"))
                            throw new IOException("Unsupported or unresolved vector attribute: " + name);
                        value = normalized(name, value);
                        // VectorMaster reads attributes by local name, without requiring a namespace.
                        out.attribute("", name, value);
                    }
                    if (tag.equals("vector")) for (String required : new String[]{"width", "height", "viewportWidth", "viewportHeight"})
                        if (parser.getAttributeValue(ANDROID, required) == null) throw new IOException("Missing vector " + required);
                } else if (event == XmlPullParser.END_TAG) out.endTag("", parser.getName());
                else if ((event == XmlPullParser.TEXT || event == XmlPullParser.IGNORABLE_WHITESPACE) && parser.isWhitespace()) { }
                else if (event == XmlPullParser.COMMENT) { }
                else throw new IOException("Unsupported vector XML content");
            }
            if (roots != 1) throw new IOException("Missing vector root");
            out.flush();
            return VectorMasterDrawable.fromXML(text.toString());
        } catch (IOException e) { throw e; }
        catch (Exception e) { throw new IOException("Cannot preview vector", e); }
    }

    private static String normalized(String name, String value) throws IOException {
        if (name.equals("name")) return value;
        if (name.equals("pathData")) {
            if (value.isEmpty() || !value.matches("[MmZzLlHhVvCcSsQqTtAa0-9eE+.,\\s-]+")) throw new IOException("Invalid vector path");
            return value;
        }
        if (name.endsWith("Color")) {
            if (!value.matches("#[0-9a-fA-F]{3}|#[0-9a-fA-F]{6}|#[0-9a-fA-F]{8}")) throw new IOException("Unsupported vector color");
            return value;
        }
        if (name.equals("fillType")) return enumeration(value, "nonZero", "evenOdd");
        if (name.equals("strokeLineCap")) return enumeration(value, "butt", "round", "square");
        if (name.equals("strokeLineJoin")) return enumeration(value, "miter", "round", "bevel");
        if (name.equals("width") || name.equals("height")) {
            if (!value.matches("[1-9][0-9]{0,3}dp") || Integer.parseInt(value.substring(0, value.length() - 2)) > 4096)
                throw new IOException("Vector preview requires integer dp dimensions up to 4096");
            return value;
        }
        float number = Float.parseFloat(value);
        if (Float.isNaN(number) || Float.isInfinite(number) || Math.abs(number) > 100000 ||
                ((name.equals("viewportWidth") || name.equals("viewportHeight")) && number <= 0))
            throw new IOException("Invalid vector number: " + name);
        return value;
    }

    private static String enumeration(String value, String... choices) throws IOException {
        for (int i = 0; i < choices.length; i++) if (value.equals(choices[i]) || value.equals(Integer.toString(i))) return Integer.toString(i);
        throw new IOException("Unsupported vector enum");
    }
    private static Set<String> names(String value) { return new HashSet<>(Arrays.asList(value.split(" "))); }
}
