package com.termux.ui.ide;

import java.io.*;
import java.util.*;
import javax.xml.parsers.*;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

/** Bounded designer document/history; no Android Views, project code, file writes or external entities. */
public final class IdeLayoutDocument {
    public static final String ANDROID="http://schemas.android.com/apk/res/android";
    public static final int LIMIT=128*1024;
    public static final List<String> WIDGETS=Collections.unmodifiableList(Arrays.asList("WebView","AbsoluteLayout","LinearLayout","FrameLayout","RelativeLayout","GridLayout","RadioGroup","ScrollView","HorizontalScrollView","ViewAnimator","ViewSwitcher","TextSwitcher","ImageSwitcher","ViewFlipper",
        "AnalogClock","GestureOverlayView","SurfaceView","TextureView","VideoView","QuickContactBadge","Spinner","ListView","GridView","NumberPicker","CalendarView","Chronometer","TextClock","DigitalClock","TextView","Button","EditText","AutoCompleteTextView","MultiAutoCompleteTextView","CheckedTextView","ImageView","ImageButton","CheckBox","RadioButton","Switch","ProgressBar","SeekBar","RatingBar","ToggleButton","Space","View","include"));
    private static final List<String> RELATIVE_ANCHORS=Collections.unmodifiableList(Arrays.asList(
        "layout_above","layout_below","layout_toLeftOf","layout_toRightOf","layout_toStartOf","layout_toEndOf",
        "layout_alignBaseline","layout_alignLeft","layout_alignTop","layout_alignRight","layout_alignBottom","layout_alignStart","layout_alignEnd"));
    private static final List<String> RELATIVE_FLAGS=Collections.unmodifiableList(Arrays.asList(
        "layout_alignParentLeft","layout_alignParentTop","layout_alignParentRight","layout_alignParentBottom","layout_alignParentStart","layout_alignParentEnd",
        "layout_centerInParent","layout_centerHorizontal","layout_centerVertical","layout_alignWithParentIfMissing"));
    public static final class Item {
        public final String path,tag;public final int depth;
        Item(String path,String tag,int depth){this.path=path;this.tag=tag;this.depth=depth;}
    }
    private static final class State {final String xml,selected;State(String xml,String selected){this.xml=xml;this.selected=selected;}}
    private final ArrayList<State> history=new ArrayList<>();private int index;
    public final String original;
    private Document document;
    private String sourcePath="layout/preview.xml";
    public String sourcePath(){return sourcePath;}
    public IdeLayoutDocument(String text,String sourcePath)throws Exception {this(text);this.sourcePath=sourcePath;}
    public IdeLayoutDocument(String text)throws Exception {original=text;document=parse(text);history.add(new State(text,""));}
    public String xml(){return history.get(index).xml;}
    public boolean changed(){return !original.equals(xml());}
    public String selected(){return history.get(index).selected;}
    public void select(String path){element(path);State state=history.get(index);history.set(index,new State(state.xml,path));}
    public boolean canUndo(){return index>0;}
    public boolean canRedo(){return index+1<history.size();}
    public void undo()throws Exception{if(canUndo()){Document next=parse(history.get(index-1).xml);index--;document=next;}}
    public void redo()throws Exception{if(canRedo()){Document next=parse(history.get(index+1).xml);index++;document=next;}}
    public static String shortTag(String tag){return tag.startsWith("android.webkit.")?tag.substring(15):tag.startsWith("android.gesture.")?tag.substring(16):tag.startsWith("android.widget.")?tag.substring(15):tag.startsWith("android.view.")?tag.substring(13):tag;}
    public static boolean container(String tag){return tag.equals("merge")||Arrays.asList("LinearLayout","FrameLayout","RelativeLayout","GridLayout","RadioGroup","ScrollView","HorizontalScrollView","ViewAnimator","ViewSwitcher","TextSwitcher","ImageSwitcher","ViewFlipper","GestureOverlayView","AbsoluteLayout","WebView").contains(shortTag(tag));}
    public Element element(String path){return element(document,path);}
    private static Element element(Document document,String path){
        Element result=document.getDocumentElement();
        if(!path.isEmpty())for(String part:path.split("/")){
            int at=Integer.parseInt(part);List<Element> children=children(result);
            if(at<0||at>=children.size())throw new IllegalArgumentException("Designer selection changed");result=children.get(at);
        }
        return result;
    }
    public static List<Element> children(Element element){List<Element> result=new ArrayList<>();for(Node n=element.getFirstChild();n!=null;n=n.getNextSibling())if(n instanceof Element)result.add((Element)n);return result;}
    public List<Item> items(){List<Item> result=new ArrayList<>();items(document.getDocumentElement(),"",0,result);return result;}
    private static void items(Element element,String path,int depth,List<Item> out){out.add(new Item(path,element.getTagName(),depth));List<Element> children=children(element);for(int i=0;i<children.size();i++)items(children.get(i),path.isEmpty()?""+i:path+"/"+i,depth+1,out);}
    private static String androidPrefix(Element element) {
        String prefix = element.lookupPrefix(ANDROID);
        if (prefix != null && ANDROID.equals(element.lookupNamespaceURI(prefix))) return prefix;
        Element root = element.getOwnerDocument().getDocumentElement();
        String name = "android";
        for (int i = 2; root.lookupNamespaceURI(name) != null || element.lookupNamespaceURI(name) != null; i++)
            name = "android" + i;
        return name;
    }

    public boolean androidAttribute(String path, String qualifiedName) {
        int delimiter = qualifiedName.indexOf(':');
        if (delimiter < 1) return false;
        Element selected = element(path);
        String prefix = qualifiedName.substring(0, delimiter);
        String uri = selected.lookupNamespaceURI(prefix);
        return ANDROID.equals(uri) || uri == null && prefix.equals(androidPrefix(selected));
    }

    public List<String> suggestedAttributes(String path) {
        return suggestedAttributes(path, new String[0]);
    }
    public List<String> suggestedAttributes(String path, String[] widgetAttributes) {
        LinkedHashSet<String> names=new LinkedHashSet<>(attributes(path).keySet());
        Element selected = element(path);
        String prefix = androidPrefix(selected) + ":";
        if(IdeLayoutExpansion.plain(element(path),"include")){
            LinkedHashSet<String> include=new LinkedHashSet<>();include.add("layout");include.add("style");include.addAll(names);
            for(String local:Arrays.asList("id","layout_width","layout_height","visibility","theme"))include.add(prefix+local);
            return new ArrayList<>(include);
        }
        names.add("style");
        for(String local:Arrays.asList("theme","layout_width","layout_height","orientation","id","text","hint","textAppearance","textSize","textStyle","textColor","textColorHint","fontFamily","typeface","textAllCaps","letterSpacing","background","padding","layout_margin","layout_marginStart","layout_marginEnd","layout_weight","gravity","layout_gravity","layoutDirection","visibility","src"))names.add(prefix+local);
        for (String attribute : widgetAttributes) {
            if (attribute != null && attribute.matches("[A-Za-z_][A-Za-z0-9_]*"))
                names.add(prefix + attribute);
        }
        if(Arrays.asList("ImageView","ImageButton","QuickContactBadge").contains(shortTag(element(path).getTagName())))for(String local:Arrays.asList("scaleType","adjustViewBounds"))names.add(prefix+local);
        if(shortTag(element(path).getTagName()).equals("CheckedTextView"))names.add(prefix+"checkMark");
        String tag=shortTag(element(path).getTagName());
        for(String local:IdeLayoutWidgets.hints(tag))names.add(prefix+local);
        if(IdeLayoutProgress.tag(tag)){for(String local:IdeLayoutProgress.ATTRIBUTES)names.add(prefix+local);if(tag.equals("SeekBar"))for(String local:IdeLayoutProgress.SEEK_ATTRIBUTES)names.add(prefix+local);}
        Node parent=element(path).getParentNode();
        if(parent instanceof Element && Arrays.asList("AbsoluteLayout","WebView").contains(shortTag(((Element)parent).getTagName()))){names.add(prefix+"layout_x");names.add(prefix+"layout_y");}
        if(parent instanceof Element&&"GridLayout".equals(shortTag(((Element)parent).getTagName())))for(String local:Arrays.asList("layout_row","layout_rowSpan","layout_rowWeight","layout_column","layout_columnSpan","layout_columnWeight"))names.add(prefix+local);
        if(parent instanceof Element && "RelativeLayout".equals(shortTag(((Element)parent).getTagName()))) {
            for(String local:RELATIVE_ANCHORS)names.add(prefix+local);
            for(String local:RELATIVE_FLAGS)names.add(prefix+local);
        }
        return new ArrayList<>(names);
    }
    public List<String> availableAttributes(String path, List<String> suggested) {
        Element selected = element(path);
        List<String> result = new ArrayList<>();
        for (String name : suggested) {
            boolean present = androidAttribute(path, name)
                ? selected.hasAttributeNS(ANDROID, name.substring(name.indexOf(':') + 1))
                : selected.hasAttribute(name);
            if (!present) result.add(name);
        }
        return result;
    }
    /** Null uses the resource picker; an empty list means no valid contextual value exists. */
    public List<String> attributeChoices(String path,String name) {
        Element selected=element(path);int colon=name.indexOf(':');if(!androidAttribute(path,name))return null;
        String local=name.substring(colon+1);
        List<String> widgetChoices=IdeLayoutWidgets.choices(local);if(widgetChoices!=null)return widgetChoices;
        if(local.equals("layoutDirection"))return Arrays.asList("inherit","ltr","rtl","locale");
        if(local.equals("textAllCaps"))return Arrays.asList("true","false");
        if(local.equals("adjustViewBounds"))return Arrays.asList("true","false");
        if(Arrays.asList("indeterminate","enabled","splitTrack").contains(local))return Arrays.asList("true","false");
        if(local.endsWith("TintMode"))return Arrays.asList("src_over","src_in","src_atop","multiply","screen","add");
        if(local.equals("scaleType"))return Arrays.asList("matrix","fitXY","fitStart","fitCenter","fitEnd","center","centerCrop","centerInside");
        if(local.equals("typeface"))return Arrays.asList("normal","sans","serif","monospace");
        if(local.equals("textStyle"))return Arrays.asList("normal","bold","italic","bold|italic");
        Node parent=selected.getParentNode();
        if(!(parent instanceof Element)||!"RelativeLayout".equals(shortTag(((Element)parent).getTagName())))return null;
        if(RELATIVE_FLAGS.contains(local))return Arrays.asList("true","false");
        if(!RELATIVE_ANCHORS.contains(local))return null;
        List<Element> siblings=children((Element)parent);Map<String,Integer> counts=new LinkedHashMap<>();
        for(Element sibling:siblings){String id=sibling.getAttributeNS(ANDROID,"id");if(id.matches("@\\+?id/[A-Za-z_][A-Za-z0-9_]*")){String key=id.substring(id.indexOf('/')+1);counts.put(key,counts.getOrDefault(key,0)+1);}}
        List<String> result=new ArrayList<>();
        for(Element sibling:siblings){String id=sibling.getAttributeNS(ANDROID,"id");if(sibling==selected||!id.matches("@\\+?id/[A-Za-z_][A-Za-z0-9_]*"))continue;String key=id.substring(id.indexOf('/')+1);if(counts.get(key)==1)result.add("@id/"+key);}
        return result;
    }
    boolean relativeAnchor(String path,String name){
        if(!androidAttribute(path,name)||!RELATIVE_ANCHORS.contains(name.substring(name.indexOf(':')+1)))return false;
        Node parent=element(path).getParentNode();
        return parent instanceof Element&&"RelativeLayout".equals(shortTag(((Element)parent).getTagName()));
    }
    public Map<String,String> attributes(String path){TreeMap<String,String> result=new TreeMap<>();NamedNodeMap attrs=element(path).getAttributes();for(int i=0;i<attrs.getLength();i++){Node a=attrs.item(i);if(!"http://www.w3.org/2000/xmlns/".equals(a.getNamespaceURI()))result.put(a.getNodeName(),a.getNodeValue());}return result;}
    private interface Edit{String apply(Document next)throws Exception;}
    private void edit(Edit edit)throws Exception {
        Document next=parse(xml());String selected=edit.apply(next);String value=serialize(next,original.contains("\r\n")?"\r\n":original.indexOf('\r')>=0?"\r":"\n");
        Document checked=parse(value);element(checked,selected);
        commit(value, selected, checked);
    }
    void replaceXml(String value) throws Exception {
        if (value.equals(xml())) return;
        Document checked = parse(value);
        String selection = selected();
        try { element(checked, selection); }
        catch (IllegalArgumentException missing) { selection = ""; }
        commit(value, selection, checked);
    }
    private void commit(String value, String selected, Document checked) {
        if(value.equals(xml()))return;
        while(history.size()>index+1)history.remove(history.size()-1);
        history.add(new State(value,selected));index++;
        if(history.size()>31){history.remove(0);index--;}
        document=checked;
    }
    public void setAttribute(String path,String name,String value)throws Exception {
        requireAttributeName(name);
        Element current=element(path);if(value!=null&&value.equals(current.getAttribute(name))&&current.hasAttribute(name)||value==null&&!current.hasAttribute(name))return;
        edit(next -> { writeAttribute(element(next, path), name, value); return path; });
    }
    private static void requireAttributeName(String name) throws IOException {
        if (!name.matches("[A-Za-z_][A-Za-z0-9_.-]*(?::[A-Za-z_][A-Za-z0-9_.-]*)?")
                || name.equals("xmlns") || name.startsWith("xmlns:"))
            throw new IOException("Invalid designer attribute name");
    }
    private static void writeAttribute(Element target, String name, String value) throws IOException {
        int colon = name.indexOf(':');
        if (colon < 0) {
            if (value == null) target.removeAttribute(name); else target.setAttribute(name, value);
            return;
        }
        String prefix = name.substring(0, colon);
        String uri = target.lookupNamespaceURI(prefix);
        if (uri == null && prefix.equals(androidPrefix(target))) {
            uri = ANDROID;
            target.getOwnerDocument().getDocumentElement().setAttributeNS("http://www.w3.org/2000/xmlns/", "xmlns:" + prefix, uri);
        }
        if (uri == null) throw new IOException("Unknown XML namespace prefix");
        if (value == null) target.removeAttributeNS(uri, name.substring(colon + 1)); else target.setAttributeNS(uri, name, value);
    }
    static final class AttributeProbe {
        final String text;
        final int offset;
        AttributeProbe(String text, int offset) { this.text = text; this.offset = offset; }
    }
    AttributeProbe attributeProbe(String path) throws Exception {
        Document draft = parse(xml());
        Element target = element(draft, path);
        String prefix = androidPrefix(target);
        if (target.lookupNamespaceURI(prefix) == null)
            target.setAttributeNS(javax.xml.XMLConstants.XMLNS_ATTRIBUTE_NS_URI, "xmlns:" + prefix, ANDROID);
        String marker = "designerCompletion" + UUID.randomUUID().toString().replace("-", "");
        target.setAttribute(marker, "");
        String serialized = serialize(draft, "\n");
        String attribute = marker + "=\"\"";
        int start = serialized.indexOf(attribute);
        if (start < 0) throw new IOException("Cannot locate the designer start tag");
        return new AttributeProbe(serialized.substring(0, start) + " " + serialized.substring(start + attribute.length()), start);
    }
    List<String> attributeSuggestions(String path, AttributeProbe probe, List<IdeCompletionSnapshot.Edit> edits) {
        String auto = "http://schemas.android.com/apk/res-auto";
        Element target = element(path);
        LinkedHashSet<String> names = new LinkedHashSet<>();
        for (IdeCompletionSnapshot.Edit edit : edits) {
            if (edit.start != probe.offset || edit.end != probe.offset || edit.importOffset >= 0
                    || !edit.name.matches("[A-Za-z_][A-Za-z0-9_.-]*:[A-Za-z_][A-Za-z0-9_.-]*")
                    || edit.name.startsWith("xmlns:")) continue;
            int colon = edit.name.indexOf(':');
            String namespace = androidAttribute(path, edit.name) ? ANDROID : target.lookupNamespaceURI(edit.name.substring(0, colon));
            if (!ANDROID.equals(namespace) && !auto.equals(namespace)) continue;
            String local = edit.name.substring(colon + 1);
            if (!target.hasAttributeNS(namespace, local)) {
                String prefix = ANDROID.equals(namespace) ? androidPrefix(target) : target.lookupPrefix(auto);
                names.add(prefix + ":" + local);
            }
        }
        return new ArrayList<>(names);
    }
    static final class ValueProbe {
        final String text;
        final int start, offset;
        ValueProbe(String text, int start, int offset) { this.text = text; this.start = start; this.offset = offset; }
        List<String> values(List<IdeCompletionSnapshot.Edit> edits) throws Exception {
            LinkedHashSet<String> values = new LinkedHashSet<>();
            Map<Integer, String> prefixes = new HashMap<>();
            for (IdeCompletionSnapshot.Edit edit : edits) {
                if (edit.start < start || edit.start > offset || edit.end != offset || edit.importOffset >= 0) continue;
                String prefix = prefixes.get(edit.start);
                if (prefix == null) {
                    String encoded = text.substring(start, edit.start);
                    try {
                        prefix = parse("<p a=\"" + encoded + "\"/>").getDocumentElement().getAttribute("a");
                    } catch (org.xml.sax.SAXException | org.xmlpull.v1.XmlPullParserException partialEntity) {
                        continue;
                    }
                    prefixes.put(edit.start, prefix);
                }
                if (prefix.length() + edit.name.length() <= 4096) values.add(prefix + edit.name);
            }
            return new ArrayList<>(values);
        }
    }
    ValueProbe valueProbe(String path, String name, String value) throws Exception {
        requireAttributeName(name);
        if (value.length() > 4096) throw new IOException("Designer attribute value exceeds the limit");
        Document draft = parse(xml());
        String marker = UUID.randomUUID().toString();
        writeAttribute(element(draft, path), name, marker + value + marker);
        String serialized = serialize(draft, "\n");
        int start = serialized.indexOf(marker);
        int after = start < 0 ? -1 : serialized.indexOf(marker, start + marker.length());
        if (start < 0 || after < 0 || serialized.indexOf(marker, after + marker.length()) >= 0)
            throw new IOException("Cannot locate the designer attribute value");
        String source = serialized.substring(0, start) + serialized.substring(start + marker.length(), after)
            + serialized.substring(after + marker.length());
        return new ValueProbe(source, start, after - marker.length());
    }
    public void add(String parent,String tag)throws Exception {
        add(parent,tag,children(element(parent)).size());
    }
    public void add(String parent,String tag,int position)throws Exception {add(parent,tag,position,Collections.emptyMap());}
    public void add(String parent,String tag,int position,Map<String,String> defaults)throws Exception {
        if(defaults.size()>32)throw new IOException("Widget template attribute limit");
        for(Map.Entry<String,String> entry:defaults.entrySet())if(!entry.getKey().matches("[a-zA-Z_][a-zA-Z_0-9]*")||entry.getValue()==null||entry.getValue().length()>1024)throw new IOException("Invalid widget template attribute");
        if(!WIDGETS.contains(tag))throw new IOException("Unsupported palette widget");
        if(tag.equals("include"))throw new IOException("Choose the included layout first");
        edit(next->{Element target=element(next,parent);Element child=next.createElement(tag);requireParent(target,child);String prefix=androidPrefix(target);
            if(target.lookupNamespaceURI(prefix)==null)next.getDocumentElement().setAttributeNS("http://www.w3.org/2000/xmlns/","xmlns:"+prefix,ANDROID);
            child.setAttributeNS(ANDROID,prefix+":layout_width",container(tag)?"match_parent":"wrap_content");child.setAttributeNS(ANDROID,prefix+":layout_height","wrap_content");
            if(tag.equals("ListView")||tag.equals("GridView")){child.setAttributeNS(ANDROID,prefix+":layout_width","match_parent");child.setAttributeNS(ANDROID,prefix+":layout_height","160dp");}
            if(tag.equals("LinearLayout"))child.setAttributeNS(ANDROID,prefix+":orientation","vertical");
            if(tag.equals("ProgressBar")){child.setAttribute("style","@android:style/Widget.Material.ProgressBar.Horizontal");child.setAttributeNS(ANDROID,prefix+":indeterminate","false");child.setAttributeNS(ANDROID,prefix+":progress","50");child.setAttributeNS(ANDROID,prefix+":layout_width","match_parent");}
            if(Arrays.asList("SurfaceView","TextureView","VideoView").contains(tag)){child.setAttributeNS(ANDROID,prefix+":layout_width","160dp");child.setAttributeNS(ANDROID,prefix+":layout_height","120dp");}
            if(tag.equals("QuickContactBadge")){child.setAttributeNS(ANDROID,prefix+":layout_width","48dp");child.setAttributeNS(ANDROID,prefix+":layout_height","48dp");}
            if(tag.equals("AnalogClock")){child.setAttributeNS(ANDROID,prefix+":layout_width","120dp");child.setAttributeNS(ANDROID,prefix+":layout_height","120dp");}
            if(tag.equals("WebView")){child.setAttributeNS(ANDROID,prefix+":layout_width","160dp");child.setAttributeNS(ANDROID,prefix+":layout_height","120dp");}
            if(tag.equals("AbsoluteLayout"))child.setAttributeNS(ANDROID,prefix+":layout_height","160dp");
            if(tag.equals("GestureOverlayView"))child.setAttributeNS(ANDROID,prefix+":layout_height","160dp");
            if(tag.equals("CalendarView")){child.setAttributeNS(ANDROID,prefix+":layout_width","match_parent");child.setAttributeNS(ANDROID,prefix+":layout_height","320dp");}
            if(tag.equals("Chronometer"))child.setAttributeNS(ANDROID,prefix+":format","Elapsed %s");
            if(tag.equals("RatingBar")){child.setAttributeNS(ANDROID,prefix+":numStars","5");child.setAttributeNS(ANDROID,prefix+":rating","3.5");child.setAttributeNS(ANDROID,prefix+":stepSize","0.5");child.setAttributeNS(ANDROID,prefix+":isIndicator","true");}
            if(tag.equals("ToggleButton")){child.setAttributeNS(ANDROID,prefix+":textOn","ON");child.setAttributeNS(ANDROID,prefix+":textOff","OFF");}
            if(tag.equals("SeekBar")){child.setAttributeNS(ANDROID,prefix+":progress","50");child.setAttributeNS(ANDROID,prefix+":layout_width","match_parent");}
            if(Arrays.asList("TextView","Button","EditText","AutoCompleteTextView","MultiAutoCompleteTextView","CheckedTextView","CheckBox","RadioButton","Switch").contains(tag))child.setAttributeNS(ANDROID,prefix+":text",tag);
            for(Map.Entry<String,String> entry:defaults.entrySet()){
                // Retain the host's visible sizing for native surfaces/collections.
                if((entry.getKey().equals("layout_width")||entry.getKey().equals("layout_height"))&&Arrays.asList("ListView","GridView","SurfaceView","TextureView","VideoView","WebView","QuickContactBadge","AnalogClock","AbsoluteLayout","GestureOverlayView","CalendarView","ProgressBar","SeekBar").contains(tag))continue;
                child.setAttributeNS(ANDROID,prefix+":"+entry.getKey(),entry.getValue());
            }
            List<Element> children=children(target);if(position<0||position>children.size())throw new IOException("Invalid destination index");target.insertBefore(child,position==children.size()?null:children.get(position));return path(child);
        });
    }
    public void addInclude(String parent,String reference,int position)throws Exception {
        if(!reference.matches("@layout/[a-z_][a-z0-9_]*"))throw new IOException("Invalid layout reference");
        edit(next->{Element target=element(next,parent);Element child=next.createElement("include");requireParent(target,child);child.setAttribute("layout",reference);
            List<Element> siblings=children(target);if(position<0||position>siblings.size())throw new IOException("Invalid destination index");
            target.insertBefore(child,position==siblings.size()?null:siblings.get(position));return path(child);});
    }
    public void remove(String path)throws Exception {if(path.isEmpty())throw new IOException("The layout must retain one root");edit(next->{Element child=element(next,path);Element parent=(Element)child.getParentNode();parent.removeChild(child);return path(parent);});}
    public void move(String source,String parent,int position)throws Exception {
        if(source.isEmpty())throw new IOException("The root cannot be moved");
        Element current=element(source);if(path((Element)current.getParentNode()).equals(parent)&&children((Element)current.getParentNode()).indexOf(current)==position)return;
        edit(next->{Element child=element(next,source),target=element(next,parent);for(Node n=target;n!=null;n=n.getParentNode())if(n==child)throw new IOException("A view cannot contain itself");
            requireParent(target,child);Element old=(Element)child.getParentNode();old.removeChild(child);List<Element> siblings=children(target);
            if(position<0||position>siblings.size())throw new IOException("Invalid destination index");target.insertBefore(child,position==siblings.size()?null:siblings.get(position));return path(child);
        });
    }
    private static void requireParent(Element parent,Element moving)throws IOException {
        String tag=shortTag(parent.getTagName());if(!container(tag))throw new IOException("Select a supported container");
        if(tag.equals("merge")&&!(parent.getParentNode() instanceof Document))throw new IOException("merge must be the layout root");
        if((tag.equals("ScrollView")||tag.equals("HorizontalScrollView"))&&children(parent).stream().anyMatch(n->n!=moving))throw new IOException("A scroll container accepts one direct child");
        if(Arrays.asList("ViewSwitcher","TextSwitcher","ImageSwitcher").contains(tag)&&children(parent).stream().filter(n->n!=moving).count()>=2)throw new IOException("A switcher accepts at most two direct children");
        if(moving!=null){String child=shortTag(moving.getTagName());
            if(tag.equals("TextSwitcher")&&!Arrays.asList("TextView","Button","EditText","AutoCompleteTextView","MultiAutoCompleteTextView","CheckedTextView","CheckBox","RadioButton","Switch","ToggleButton","Chronometer","TextClock","DigitalClock","include").contains(child))throw new IOException("TextSwitcher requires text widgets");
            if(tag.equals("ImageSwitcher")&&!Arrays.asList("ImageView","ImageButton","include").contains(child))throw new IOException("ImageSwitcher requires image widgets");
        }
    }
    private static String path(Element element){ArrayDeque<Integer> parts=new ArrayDeque<>();for(Node n=element;n.getParentNode() instanceof Element;n=n.getParentNode())parts.addFirst(children((Element)n.getParentNode()).indexOf(n));StringBuilder out=new StringBuilder();for(int n:parts){if(out.length()>0)out.append('/');out.append(n);}return out.toString();}
    public static Document parse(String text)throws Exception {
        if(text.length()>LIMIT||text.contains("<!DOCTYPE")||text.contains("<!ENTITY"))throw new IOException("Layout exceeds limits or contains a DTD/entity declaration");
        org.xmlpull.v1.XmlPullParser pull=org.xmlpull.v1.XmlPullParserFactory.newInstance().newPullParser();pull.setFeature(org.xmlpull.v1.XmlPullParser.FEATURE_PROCESS_NAMESPACES,true);pull.setInput(new StringReader(text));int nodes=0;
        for(int event=pull.nextToken();event!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT;event=pull.nextToken())if(event==org.xmlpull.v1.XmlPullParser.START_TAG)
            if(pull.getDepth()>25||++nodes>256||pull.getAttributeCount()>64)throw new IOException("Layout hierarchy exceeds designer limits");
        DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();factory.setNamespaceAware(true);factory.setExpandEntityReferences(false);
        try{factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);}catch(ParserConfigurationException ignored){}
        DocumentBuilder builder=factory.newDocumentBuilder();builder.setEntityResolver((publicId,systemId)->{throw new org.xml.sax.SAXException("External entities are disabled");});
        builder.setErrorHandler(new org.xml.sax.helpers.DefaultHandler(){@Override public void error(org.xml.sax.SAXParseException e)throws org.xml.sax.SAXException{throw e;}@Override public void fatalError(org.xml.sax.SAXParseException e)throws org.xml.sax.SAXException{throw e;}});
        Document document=builder.parse(new InputSource(new StringReader(text)));if(document.getDocumentElement()==null)throw new IOException("Missing layout root");validate(document.getDocumentElement(),0,new int[]{0});return document;
    }
    private static void validate(Element element,int depth,int[] count)throws IOException {
        if(depth>24||++count[0]>256||element.getAttributes().getLength()>64||element.getTagName().length()>200)throw new IOException("Layout hierarchy exceeds designer limits");
        for(int i=0;i<element.getAttributes().getLength();i++)if(element.getAttributes().item(i).getNodeName().length()>160||element.getAttributes().item(i).getNodeValue().length()>4096)throw new IOException("Layout attribute exceeds designer limits");
        for(Element child:children(element))validate(child,depth+1,count);
    }
    static String serialize(Document document,String newline)throws Exception {
        Transformer transformer=TransformerFactory.newInstance().newTransformer();transformer.setOutputProperty(OutputKeys.ENCODING,"utf-8");transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION,"no");
        StringWriter writer=new StringWriter();transformer.transform(new DOMSource(document),new StreamResult(writer));String text=writer.toString().replace("\r\n","\n").replace('\r','\n');if(!newline.equals("\n"))text=text.replace("\n",newline);
        if(text.length()>LIMIT)throw new IOException("Edited layout exceeds editor capacity");return text;
    }
}
