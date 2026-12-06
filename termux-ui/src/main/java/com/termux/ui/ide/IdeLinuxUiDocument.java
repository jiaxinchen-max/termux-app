package com.termux.ui.ide;

import java.io.*;
import java.util.*;
import javax.xml.parsers.*;
import javax.xml.transform.*;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.*;
import org.xml.sax.InputSource;

/** Bounded, transactional Qt Designer / GTK Builder document. Never executes project code. */
public final class IdeLinuxUiDocument {
    public enum Framework { QT, GTK }
    public static final int LIMIT = 256 * 1024;
    public static final List<String> PALETTE = Collections.unmodifiableList(Arrays.asList(
        "VBox", "HBox", "Container", "Label", "Button", "Entry", "CheckBox", "RadioButton", "ComboBox", "ProgressBar"));
    private static final String[] QT = {"QVBoxLayout", "QHBoxLayout", "QWidget", "QLabel", "QPushButton", "QLineEdit", "QCheckBox", "QRadioButton", "QComboBox", "QProgressBar"};
    private static final String[] GTK = {"GtkBox", "GtkBox", "GtkBox", "GtkLabel", "GtkButton", "GtkEntry", "GtkCheckButton", "GtkRadioButton", "GtkComboBoxText", "GtkProgressBar"};
    public static final class Item {
        public final String path, type, name; public final int depth; public final boolean supported;
        Item(String path, Element element, int depth, boolean supported, Framework framework) {
            this.path=path;type=element.getAttribute("class");name=element.getAttribute(framework==Framework.QT?"name":"id");
            this.depth=depth;this.supported=supported;
        }
    }
    private static final class State {
        final String xml, selected;
        State(String xml,String selected){this.xml=xml;this.selected=selected;}
    }
    private interface Edit { Element run() throws Exception; }
    public final Framework framework;
    public final String original;
    private Document document;
    private final List<State> history=new ArrayList<>();
    private int index;

    public IdeLinuxUiDocument(String xml)throws Exception {
        document=parse(xml);framework=detect(document);original=xml;validate(document,framework);
        history.add(new State(xml,""));
    }
    public String xml(){return history.get(index).xml;}
    public boolean changed(){return !original.equals(xml());}
    public String selected(){return history.get(index).selected;}
    public void select(String path){element(path);history.set(index,new State(xml(),path));}
    public boolean canUndo(){return index>0;}
    public boolean canRedo(){return index+1<history.size();}
    public void undo()throws Exception {if(canUndo()){document=parse(history.get(index-1).xml);index--;}}
    public void redo()throws Exception {if(canRedo()){document=parse(history.get(index+1).xml);index++;}}
    public void replace(String xml)throws Exception {
        Document next=parse(xml);if(detect(next)!=framework)throw new IOException("Keep the original UI framework.");
        validate(next,framework);if(xml.equals(xml()))return;document=next;remember(xml,"");
    }
    public List<Item> items(){List<Item> result=new ArrayList<>();collect(root(),"",0,result);return result;}
    private void collect(Element e,String path,int depth,List<Item> out){
        out.add(new Item(path,e,depth,supported(e),framework));List<Element> children=children(e);
        for(int i=0;i<children.size();i++)collect(children.get(i),path.isEmpty()?""+i:path+"/"+i,depth+1,out);
    }
    private Element root(){return root(document,framework);}
    public Element element(String path){
        Element at=root();if(!path.isEmpty())for(String part:path.split("/"))at=children(at).get(Integer.parseInt(part));return at;
    }
    public List<String> childPaths(String path){List<String> result=new ArrayList<>();for(int i=0;i<children(element(path)).size();i++)result.add(path.isEmpty()?""+i:path+"/"+i);return result;}
    private List<Element> children(Element e){
        List<Element> result=new ArrayList<>();
        for(Element child:direct(e)) {
            if(framework==Framework.QT && Arrays.asList("widget","layout","spacer").contains(child.getTagName()))result.add(child);
            else if(child.getTagName().equals(framework==Framework.QT?"item":"child"))
                for(Element nested:direct(child))if(nested.getTagName().equals(framework==Framework.QT?"widget":"object")
                    || framework==Framework.QT&&Arrays.asList("layout","spacer").contains(nested.getTagName()))result.add(nested);
        }
        return result;
    }
    public String type(String path){return element(path).getAttribute("class");}
    public String name(String path){return name(element(path));}
    private String name(Element e){return e.getAttribute(framework==Framework.QT?"name":"id");}
    public boolean supported(String path){return supported(element(path));}
    private boolean supported(Element e){
        String type=e.getAttribute("class");
        return Arrays.asList(framework==Framework.QT?QT:GTK).contains(type)
            || framework==Framework.QT&&type.equals("QDialog") || framework==Framework.GTK&&type.equals("GtkWindow");
    }
    public boolean container(String path){return container(element(path));}
    private boolean container(Element e){
        return Arrays.asList(framework==Framework.QT?new String[]{"QWidget","QDialog","QVBoxLayout","QHBoxLayout"}
            :new String[]{"GtkWindow","GtkBox"}).contains(e.getAttribute("class"));
    }
    public boolean horizontal(String path){return framework==Framework.QT?type(path).equals("QHBoxLayout"):raw(element(path),"orientation","vertical").equals("horizontal");}
    private void structure(Element parent)throws IOException {
        if(!container(parent))throw new IOException("Select a supported container or layout.");
        for(Element child:direct(parent)){
            if(child.getTagName().equals(framework==Framework.QT?"item":"child")){
                int objects=0;
                for(Element nested:direct(child)){
                    if(Arrays.asList(framework==Framework.QT?new String[]{"widget","layout","spacer"}:new String[]{"object"}).contains(nested.getTagName()))objects++;
                    else if(framework!=Framework.GTK||!nested.getTagName().equals("packing"))throw new IOException("Custom child data must be edited in source.");
                }
                if(objects!=1)throw new IOException("A child/item must contain exactly one control. Edit source first.");
            }
            if(framework==Framework.GTK&&child.getTagName().equals("child")&&child.hasAttributes())throw new IOException("Special GTK children must be edited in source.");
            if(framework==Framework.QT&&child.getTagName().equals("item")&&(child.hasAttribute("row")||child.hasAttribute("column")))throw new IOException("Grid placement must be edited in source.");
        }
    }
    private Element destination(Element parent,boolean addingLayout)throws IOException {
        structure(parent);
        if(framework==Framework.QT&&!parent.getTagName().equals("layout")){
            List<Element> children=children(parent);
            if(children.size()==1&&children.get(0).getTagName().equals("layout")){parent=children.get(0);structure(parent);}
            else if(!children.isEmpty())throw new IOException("Absolute-positioned children must be edited in source.");
            else if(!addingLayout){Element layout=create("VBox");parent.appendChild(layout);parent=layout;}
        }
        if(framework==Framework.GTK&&parent.getAttribute("class").equals("GtkWindow")&&!children(parent).isEmpty())throw new IOException("A GTK window has one child. Select its box.");
        return parent;
    }
    public void add(String parentPath,String kind,int at)throws Exception {
        if(!PALETTE.contains(kind))throw new IOException("Unsupported control.");
        edit(()->{
            Element parent=destination(element(parentPath),framework==Framework.QT&&(kind.equals("VBox")||kind.equals("HBox")));
            Element value=create(kind);insert(parent,value,at,null);return value;
        });
    }
    private Element create(String kind)throws IOException {
        String type=(framework==Framework.QT?QT:GTK)[PALETTE.indexOf(kind)];
        Element result=document.createElement(framework==Framework.QT?(type.endsWith("Layout")?"layout":"widget"):"object");
        result.setAttribute("class",type);result.setAttribute(framework==Framework.QT?"name":"id",unique(kind.toLowerCase(Locale.ROOT)));
        if(framework==Framework.GTK){writeRaw(result,"visible","bool","true");if(type.equals("GtkBox"))writeRaw(result,"orientation","enum",kind.equals("HBox")?"horizontal":"vertical");}
        if(Arrays.asList("Label","Button","CheckBox","RadioButton").contains(kind))writeRaw(result,framework==Framework.QT?"text":"label","string",kind);
        return result;
    }
    private String unique(String prefix){Set<String> names=names(document.getDocumentElement());String value=prefix;for(int i=2;names.contains(value);i++)value=prefix+i;return value;}
    private void insert(Element parent,Element value,int at,Element existingWrapper)throws IOException {
        Element wrapper=value;
        if(framework==Framework.GTK||parent.getTagName().equals("layout")){
            wrapper=existingWrapper==null?document.createElement(framework==Framework.QT?"item":"child"):existingWrapper;
            if(value.getParentNode()!=wrapper)wrapper.appendChild(value);
        }
        List<Element> siblings=children(parent);int position=Math.max(0,Math.min(at,siblings.size()));
        parent.insertBefore(wrapper,position==siblings.size()?null:wrapper(siblings.get(position)));normalizeBoxOrder(parent);
    }
    private Element wrapper(Element e){Node p=e.getParentNode();return p instanceof Element&&Arrays.asList("item","child").contains(((Element)p).getTagName())?(Element)p:e;}
    public void move(String path,String parentPath,int at)throws Exception {
        edit(()->{
            Element value=element(path),requested=element(parentPath);
            if(value==root()||!supported(value)||hasUnsupported(value))throw new IOException("This subtree must be edited in source.");
            if(value==requested||descendant(requested,value))throw new IOException("A control cannot contain itself.");
            Element previous=parent(value);structure(previous);
            Element target=destination(requested,framework==Framework.QT&&value.getTagName().equals("layout"));
            if(value==target||descendant(target,value))throw new IOException("A control cannot contain itself.");
            Element holder=wrapper(value);
            if(framework==Framework.QT&&holder!=value&&!target.getTagName().equals("layout")&&holder.hasAttributes())throw new IOException("Item attributes must be edited in source before moving to a bare widget.");
            if(framework==Framework.GTK&&previous!=target){
                for(Element child:direct(holder))if(child!=value&&(!child.getTagName().equals("packing")||!simplePacking(child)))throw new IOException("Custom child packing must be edited in source.");
                for(Element child:new ArrayList<>(direct(holder)))if(child!=value)holder.removeChild(child);
            }
            previous.removeChild(holder);normalizeBoxOrder(previous);insert(target,value,at,holder==value?null:holder);return value;
        });
    }
    private void normalizeBoxOrder(Element parent)throws IOException {
        if(framework!=Framework.GTK||!parent.getAttribute("class").equals("GtkBox"))return;
        List<Element> children=children(parent);boolean explicit=false;
        for(Element child:children){Element packing=first(wrapper(child),"packing");if(packing!=null&&property(packing,"position")!=null)explicit=true;}
        if(!explicit)return;
        for(int i=0;i<children.size();i++){
            Element holder=wrapper(children.get(i)),packing=first(holder,"packing");
            if(packing==null){packing=document.createElement("packing");holder.appendChild(packing);}
            scalar(ensureProperty(packing,"position"),Integer.toString(i));
        }
    }
    private boolean simplePacking(Element packing){for(Element e:direct(packing))if(!e.getTagName().equals("property")||!Arrays.asList("expand","fill","padding","pack-type","position").contains(e.getAttribute("name")))return false;return true;}
    public void reorder(String path,int delta)throws Exception {
        Element e=element(path);if(e==root())throw new IOException("The root cannot move.");
        Element p=parent(e);int old=children(p).indexOf(e),next=old+delta;if(next<0||next>=children(p).size())return;
        move(path,path(p),next);
    }
    public void remove(String path)throws Exception {
        edit(()->{
            Element e=element(path);if(e==root()||hasUnsupported(e))throw new IOException("This subtree cannot be removed visually.");
            Element p=parent(e);structure(p);
            if(referenced(names(e),e))throw new IOException("This control is referenced by signals, connections or other UI data. Edit source first.");
            p.removeChild(wrapper(e));normalizeBoxOrder(p);return p;
        });
    }
    private boolean hasUnsupported(Element e){if(!supported(e))return true;if(container(e)){try{structure(e);}catch(IOException error){return true;}}for(Element child:children(e))if(hasUnsupported(child))return true;return false;}
    private Element parent(Element e){Node p=e.getParentNode();if(p instanceof Element&&Arrays.asList("item","child").contains(((Element)p).getTagName()))p=p.getParentNode();return (Element)p;}
    private String path(Element value){for(Item item:items())if(element(item.path)==value)return item.path;throw new IllegalArgumentException("Control is not on this form.");}
    private static boolean descendant(Node child,Node ancestor){for(Node p=child.getParentNode();p!=null;p=p.getParentNode())if(p==ancestor)return true;return false;}

    public Map<String,String> properties(String path){
        Element e=element(path);Map<String,String> result=new LinkedHashMap<>();if(!supported(e))return result;
        result.put("name",name(e));String type=type(path);
        if(!e.getTagName().equals("layout")){
            result.put("enabled",raw(e,framework==Framework.QT?"enabled":"sensitive","true"));
            result.put("width",dimension(e,true));result.put("height",dimension(e,false));
        }
        if(textProperty(e)!=null)result.put("text",textRaw(e,textProperty(e),""));
        if(type.equals("QLineEdit")||type.equals("GtkEntry"))result.put("placeholder",textRaw(e,framework==Framework.QT?"placeholderText":"placeholder-text",""));
        if(type.equals("QCheckBox")||type.equals("QRadioButton")||type.equals("GtkCheckButton")||type.equals("GtkRadioButton"))result.put("checked",raw(e,framework==Framework.QT?"checked":"active","false"));
        if(type.equals("QComboBox")||type.equals("GtkComboBoxText"))result.put("items",comboItems(e));
        if(type.equals("QProgressBar")||type.equals("GtkProgressBar"))result.put("value",raw(e,framework==Framework.QT?"value":"fraction","0"));
        if(type.endsWith("BoxLayout")||type.equals("GtkBox")){
            result.put("orientation",horizontal(path)?"horizontal":"vertical");result.put("spacing",raw(e,"spacing","6"));
        }
        if(framework==Framework.GTK&&container(e)||e.getTagName().equals("layout"))result.put("margin",raw(e,framework==Framework.QT?"leftMargin":"margin","0"));
        if(type.equals("QLabel"))result.put("alignment",raw(e,"alignment","Qt::AlignLeft"));
        if(type.equals("GtkLabel"))result.put("alignment",raw(e,"xalign","0"));
        return result;
    }
    private String textProperty(Element e){
        String t=e.getAttribute("class");if(e==root()&&(t.equals("QWidget")||t.equals("QDialog")||t.equals("GtkWindow")))return framework==Framework.QT?"windowTitle":"title";
        if(Arrays.asList("QLabel","QPushButton","QLineEdit","QCheckBox","QRadioButton").contains(t))return "text";
        if(Arrays.asList("GtkLabel","GtkButton","GtkCheckButton","GtkRadioButton").contains(t))return "label";
        return t.equals("GtkEntry")?"text":null;
    }
    public void properties(String path,Map<String,String> values)throws Exception {
        Map<String,String> current=properties(path);boolean differs=false;
        for(Map.Entry<String,String> entry:values.entrySet()){
            if(!current.containsKey(entry.getKey()))throw new IOException("Unsupported property: "+entry.getKey());
            if(!entry.getValue().equals(current.get(entry.getKey())))differs=true;
        }
        if(!differs&&!current.isEmpty())return;
        edit(()->{
            Element e=element(path);Map<String,String> allowed=properties(path);if(allowed.isEmpty())throw new IOException("Unsupported control. Edit source.");
            for(Map.Entry<String,String> entry:values.entrySet()){
                String key=entry.getKey(),value=entry.getValue();if(!allowed.containsKey(key))throw new IOException("Unsupported property: "+key);
                if(value.equals(allowed.get(key)))continue;
                switch(key){
                    case "name":
                        if(!value.matches("[A-Za-z_][A-Za-z0-9_]{0,79}")||names(document.getDocumentElement()).contains(value))throw new IOException("Use a unique identifier (letters, digits, underscore).");
                        if(referenced(Collections.singleton(name(e)),null))throw new IOException("This name is referenced in the UI. Rename it in source.");
                        e.setAttribute(framework==Framework.QT?"name":"id",value);break;
                    case "items":comboItems(e,value);break;
                    case "text":writeRaw(e,textProperty(e),"string",value);break;
                    case "placeholder":writeRaw(e,framework==Framework.QT?"placeholderText":"placeholder-text","string",value);break;
                    case "enabled":case "checked":
                        if(!value.equals("true")&&!value.equals("false"))throw new IOException("Use true or false.");
                        writeRaw(e,key.equals("enabled")?(framework==Framework.QT?"enabled":"sensitive"):(framework==Framework.QT?"checked":"active"),"bool",value);break;
                    case "width":case "height":dimension(e,key.equals("width"),integer(value,0,4096));break;
                    case "spacing":writeRaw(e,"spacing","number",Integer.toString(integer(value,0,256)));break;
                    case "margin":
                        integer(value,0,256);
                        if(framework==Framework.QT){if(!e.getTagName().equals("layout"))throw new IOException("Select the layout to change margins.");for(String side:Arrays.asList("leftMargin","topMargin","rightMargin","bottomMargin"))writeRaw(e,side,"number",value);}
                        else writeRaw(e,"margin","number",value);break;
                    case "orientation":
                        if(!Arrays.asList("horizontal","vertical").contains(value))throw new IOException("Use horizontal or vertical.");
                        if(framework==Framework.QT)e.setAttribute("class",value.equals("horizontal")?"QHBoxLayout":"QVBoxLayout");else writeRaw(e,"orientation","enum",value);break;
                    case "alignment":
                        if(framework==Framework.QT){if(!Arrays.asList("Qt::AlignLeft","Qt::AlignHCenter","Qt::AlignRight","Qt::AlignCenter").contains(value))throw new IOException("Use Qt::AlignLeft, Qt::AlignHCenter, Qt::AlignRight or Qt::AlignCenter.");writeRaw(e,"alignment","set",value);}
                        else {decimal(value,0,1);writeRaw(e,"xalign","double",value);}break;
                    case "value":
                        if(framework==Framework.QT)integer(value,0,100);else decimal(value,0,1);
                        writeRaw(e,framework==Framework.QT?"value":"fraction",framework==Framework.QT?"number":"double",value);break;
                    default:throw new IOException("Unsupported property.");
                }
            }return e;
        });
    }
    private String comboItems(Element e){
        List<String> values=new ArrayList<>();Element parent=framework==Framework.GTK?first(e,"items"):e;
        if(parent!=null)for(Element child:direct(parent))if(child.getTagName().equals("item"))values.add(framework==Framework.GTK?child.getTextContent():textRaw(child,"text",""));
        StringBuilder result=new StringBuilder();for(int i=0;i<values.size();i++){if(i>0)result.append('\n');result.append(values.get(i));}return result.toString();
    }
    private void comboItems(Element e,String value)throws IOException {
        String[] entries=value.isEmpty()?new String[0]:value.split("\n",-1);if(entries.length>100)throw new IOException("At most 100 combo box items.");
        Element parent=framework==Framework.GTK?first(e,"items"):e;
        if(parent==null){parent=document.createElement("items");e.appendChild(parent);}
        List<Element> old=new ArrayList<>();boolean metadata=false;
        for(Element item:direct(parent))if(item.getTagName().equals("item")){
            old.add(item);if(item.hasAttributes())metadata=true;
            if(framework==Framework.QT)for(Element p:direct(item)){
                if(!p.getTagName().equals("property")||!p.getAttribute("name").equals("text")||p.getAttributes().getLength()!=1)metadata=true;
                for(Element v:direct(p))if(!v.getTagName().equals("string")||v.hasAttributes())metadata=true;
            }
        }
        if(old.size()!=entries.length&&metadata)throw new IOException("Change item counts in source to preserve their custom metadata.");
        for(int i=entries.length;i<old.size();i++)parent.removeChild(old.get(i));
        for(int i=0;i<entries.length;i++){
            Element item=i<old.size()?old.get(i):document.createElement("item");if(i>=old.size())parent.appendChild(item);
            if(framework==Framework.GTK)scalar(item,entries[i]);else writeRaw(item,"text","string",entries[i]);
        }
    }
    private static int integer(String value,int min,int max)throws IOException {try{int n=Integer.parseInt(value);if(n>=min&&n<=max)return n;}catch(NumberFormatException ignored){}throw new IOException("Expected integer "+min+"…"+max+".");}
    private static void decimal(String value,double min,double max)throws IOException {try{double n=Double.parseDouble(value);if(!Double.isNaN(n)&&!Double.isInfinite(n)&&n>=min&&n<=max)return;}catch(NumberFormatException ignored){}throw new IOException("Expected number "+min+"…"+max+".");}
    private String dimension(Element e,boolean width){
        if(framework==Framework.GTK)return raw(e,e==root()?(width?"default-width":"default-height"):(width?"width-request":"height-request"),"0");
        Element p=property(e,e==root()?"geometry":"minimumSize");if(p!=null)for(Element size:direct(p))for(Element n:direct(size))if(n.getTagName().equals(width?"width":"height"))return n.getTextContent();return "0";
    }
    private void dimension(Element e,boolean width,int value)throws IOException {
        if(framework==Framework.GTK){writeRaw(e,e==root()?(width?"default-width":"default-height"):(width?"width-request":"height-request"),"number",Integer.toString(value));return;}
        boolean top=e==root();Element p=ensureProperty(e,top?"geometry":"minimumSize");Element size=first(p,top?"rect":"size");
        if(size==null){if(!direct(p).isEmpty())throw new IOException("Custom dimensions must be edited in source.");size=document.createElement(top?"rect":"size");p.appendChild(size);if(top){append(size,"x","0");append(size,"y","0");}append(size,"width","0");append(size,"height","0");}
        Element n=first(size,width?"width":"height");if(n==null){n=document.createElement(width?"width":"height");size.appendChild(n);}scalar(n,Integer.toString(value));
    }
    private Element ensureProperty(Element e,String key){Element p=property(e,key);if(p==null){p=document.createElement("property");p.setAttribute("name",key);e.appendChild(p);}return p;}
    private static Element property(Element e,String key){for(Element p:direct(e))if(p.getTagName().equals("property")&&p.getAttribute("name").equals(key))return p;return null;}
    private String raw(Element e,String key,String fallback){return textRaw(e,key,fallback).trim();}
    private String textRaw(Element e,String key,String fallback){Element p=property(e,key);return p==null?fallback:p.getTextContent();}
    private void writeRaw(Element e,String key,String type,String value)throws IOException {
        Element p=ensureProperty(e,key);
        if(framework==Framework.GTK)scalar(p,value);
        else {Element child=first(p,type);if(child==null){if(!direct(p).isEmpty())throw new IOException("This property uses a custom value type. Edit source.");child=document.createElement(type);p.appendChild(child);}scalar(child,value);}
    }
    private static void scalar(Element e,String value)throws IOException {
        if(!direct(e).isEmpty())throw new IOException("Structured property values must be edited in source.");
        for(Node n=e.getFirstChild();n!=null;){Node next=n.getNextSibling();if(n.getNodeType()==Node.TEXT_NODE||n.getNodeType()==Node.CDATA_SECTION_NODE)e.removeChild(n);n=next;}
        e.insertBefore(e.getOwnerDocument().createTextNode(value),e.getFirstChild());
    }
    private void append(Element e,String tag,String value){Element child=document.createElement(tag);child.setTextContent(value);e.appendChild(child);}
    private Set<String> names(Element e){Set<String> result=new HashSet<>();for(Element n:all(e))if(isDefinition(n)){String name=name(n);if(!name.isEmpty())result.add(name);}return result;}
    private boolean isDefinition(Element e){return Arrays.asList(framework==Framework.QT?new String[]{"widget","layout","spacer","action","actiongroup"}:new String[]{"object"}).contains(e.getTagName());}
    private boolean referenced(Set<String> names,Element excluded){
        names=new HashSet<>(names);names.remove("");if(names.isEmpty())return false;
        for(Element e:all(document.getDocumentElement())){
            if(e==excluded||excluded!=null&&descendant(e,excluded))continue;
            if(direct(e).isEmpty()&&names.contains(e.getTextContent().trim()))return true;
            NamedNodeMap attrs=e.getAttributes();for(int i=0;i<attrs.getLength();i++){
                Node a=attrs.item(i);if(isDefinition(e)&&a.getNodeName().equals(framework==Framework.QT?"name":"id")||e.getTagName().equals("property")&&a.getNodeName().equals("name"))continue;
                if(names.contains(a.getNodeValue()))return true;
            }
        }return false;
    }
    private void edit(Edit edit)throws Exception {
        String before=xml();try {Element selected=edit.run();String selectedPath=path(selected);String after=serialize(document);Document next=parse(after);validate(next,framework);document=next;if(!after.equals(before))remember(after,selectedPath);}
        catch(Exception error){document=parse(before);throw error;}
    }
    private void remember(String xml,String selected){
        while(history.size()>index+1)history.remove(history.size()-1);history.add(new State(xml,selected));index++;
        int total=0;for(State state:history)total+=state.xml.length();
        while(history.size()>1&&(history.size()>40||total>2*1024*1024)){total-=history.remove(0).xml.length();index--;}
    }
    private static Document parse(String xml)throws Exception {
        if(xml==null||xml.length()>LIMIT)throw new IOException("UI exceeds 256K characters.");
        if(xml.toUpperCase(Locale.ROOT).contains("<!DOCTYPE")||xml.toUpperCase(Locale.ROOT).contains("<!ENTITY"))throw new IOException("DTD and entities are not allowed.");
        DocumentBuilderFactory factory=DocumentBuilderFactory.newInstance();factory.setNamespaceAware(true);factory.setExpandEntityReferences(false);
        DocumentBuilder parser=factory.newDocumentBuilder();parser.setEntityResolver((publicId,systemId)->{throw new org.xml.sax.SAXException("External XML resources are disabled.");});
        parser.setErrorHandler(new org.xml.sax.helpers.DefaultHandler(){@Override public void error(org.xml.sax.SAXParseException e)throws org.xml.sax.SAXException{throw e;}@Override public void fatalError(org.xml.sax.SAXParseException e)throws org.xml.sax.SAXException{throw e;}});
        Document result=parser.parse(new InputSource(new StringReader(xml)));bound(result.getDocumentElement(),0,new int[]{0});return result;
    }
    private static void bound(Element e,int depth,int[] count)throws IOException {if(depth>64||++count[0]>1800)throw new IOException("UI is too complex (64 levels / 1800 XML elements).");for(Element c:direct(e))bound(c,depth+1,count);}
    private static Framework detect(Document d)throws IOException {String tag=d.getDocumentElement().getTagName();if(tag.equals("ui"))return Framework.QT;if(tag.equals("interface"))return Framework.GTK;throw new IOException("Expected Qt Designer <ui> or GTK Builder <interface>.");}
    private static Element root(Document d,Framework framework){
        Element candidate=null;for(Element e:direct(d.getDocumentElement()))if(e.getTagName().equals(framework==Framework.QT?"widget":"object")){
            if(candidate==null)candidate=e;if(framework==Framework.QT||e.getAttribute("class").equals("GtkWindow"))return e;
        }return candidate;
    }
    private static void validate(Document d,Framework framework)throws IOException {
        if(root(d,framework)==null)throw new IOException("The UI has no root widget.");
        if(framework==Framework.GTK)for(Element e:direct(d.getDocumentElement()))if(e.getTagName().equals("requires")&&(e.getAttribute("lib").equals("gtk")||e.getAttribute("version").startsWith("4")))throw new IOException("This designer supports GTK 3, not GTK 4.");
        Set<String> names=new HashSet<>();for(Element e:all(d.getDocumentElement())){
            boolean definition=Arrays.asList(framework==Framework.QT?new String[]{"widget","layout","spacer","action","actiongroup"}:new String[]{"object"}).contains(e.getTagName());
            String name=e.getAttribute(framework==Framework.QT?"name":"id");if(definition&&!name.isEmpty()&&!names.add(name))throw new IOException("Duplicate object name: "+name);
        }
    }
    private static String serialize(Document d)throws Exception {
        // Preserve whitespace, comments and extension metadata without accumulating pretty-print whitespace.
        Transformer transformer=TransformerFactory.newInstance().newTransformer();transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION,"no");transformer.setOutputProperty(OutputKeys.ENCODING,"UTF-8");
        StringWriter writer=new StringWriter();transformer.transform(new DOMSource(d),new StreamResult(writer));String xml=writer.toString();if(xml.length()>LIMIT)throw new IOException("UI exceeds 256K characters.");return xml;
    }
    private static Element first(Element e,String tag){for(Element c:direct(e))if(c.getTagName().equals(tag))return c;return null;}
    private static List<Element> direct(Element e){List<Element> result=new ArrayList<>();for(Node n=e.getFirstChild();n!=null;n=n.getNextSibling())if(n instanceof Element)result.add((Element)n);return result;}
    private static List<Element> all(Element e){List<Element> result=new ArrayList<>();result.add(e);for(Element child:direct(e))result.addAll(all(child));return result;}
}
