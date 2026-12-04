package com.termux.ui.ide;

import java.util.*;
import java.util.function.Consumer;
import com.termux.ide.plugin.api.LayoutArchivePlugin;
import org.w3c.dom.*;

/** Render-only expansion; original model paths remain the sole editable identities. */
final class IdeLayoutExpansion {
    static final int NODE_LIMIT=256, DEPTH_LIMIT=24, INCLUDE_LIMIT=8;
    static final class Item {
        final Element element;Map<String,String> nativeAttributes,nativeLayoutAttributes,nativeLayoutFallback;Element layout;IdeLayoutTheme environment;final String path;final boolean editable;
        IdeLayoutTheme includeEnvironment;
        final List<Item> children=new ArrayList<>();final List<Part> parts=new ArrayList<>();
        boolean ownerRoot;int sourceIndex;String sourceResource="",nativeOwner="",nativeLayoutOwner="";
        Item(Element element,String path,boolean editable){this.element=element;this.layout=element;this.path=path;this.editable=editable;this.ownerRoot=editable;}
    }
    /** Render structure retained alongside visible/editable children for the original inflater. */
    static final class Part {
        static final int VIEW=0,INCLUDE=1,MERGE=2;
        final int kind;final Item item;final Element element;final String resource;final List<Part> children;
        Part(Item item){kind=VIEW;this.item=item;element=item.element;resource=item.sourceResource;children=Collections.emptyList();}
        Part(int kind,Element element,String resource,List<Part> children){this.kind=kind;this.element=IdeLayoutLiterals.copy(element,false);this.resource=resource;this.children=new ArrayList<>(children);item=null;}
    }
    private static final class Expanded {
        final List<Item> views;final List<Part> parts;
        Expanded(List<Item> views,List<Part> parts){this.views=views;this.parts=parts;}
        static Expanded item(Item item){return new Expanded(Collections.singletonList(item),Collections.singletonList(new Part(item)));}
        static Expanded empty(){return new Expanded(Collections.emptyList(),Collections.emptyList());}
    }
    private final IdeLayoutResources resources;private final Consumer<String> warn;
    private final IdeLayoutStyles.Resolver styles;final IdeLayoutTheme theme;
    private final com.termux.ide.plugin.api.LayoutXmlPlugin xml;
    private final com.termux.ide.plugin.api.WidgetPlugin widgets;
    private final com.termux.ide.plugin.api.LayoutArchivePlugin.LayoutReferences layoutReferences;
    private final Map<String,Set<String>> deferredAttributes=new HashMap<>();
    private final Map<String,Element> parsed=new HashMap<>();private int count;
    IdeLayoutExpansion(IdeLayoutResources resources,Consumer<String> warn){this(resources,"",warn);}
    IdeLayoutExpansion(IdeLayoutResources resources,String selectedTheme,Consumer<String> warn){this(resources,selectedTheme,warn,Collections.emptyMap());}
    IdeLayoutExpansion(IdeLayoutResources resources,String selectedTheme,Consumer<String> warn,Map<String,Set<String>> nativeStyles){
        this(resources,selectedTheme,warn,nativeStyles,null);
    }
    IdeLayoutExpansion(IdeLayoutResources resources,String selectedTheme,Consumer<String> warn,Map<String,Set<String>> nativeStyles,com.termux.ide.plugin.api.LayoutXmlPlugin xml){
        this(resources,selectedTheme,warn,nativeStyles,xml,null);
    }
    IdeLayoutExpansion(IdeLayoutResources resources,String selectedTheme,Consumer<String> warn,Map<String,Set<String>> nativeStyles,com.termux.ide.plugin.api.LayoutXmlPlugin xml,com.termux.ide.plugin.api.WidgetPlugin widgets){
        this(resources,selectedTheme,warn,nativeStyles,xml,widgets,null);
    }
    IdeLayoutExpansion(IdeLayoutResources resources,String selectedTheme,Consumer<String> warn,Map<String,Set<String>> nativeStyles,com.termux.ide.plugin.api.LayoutXmlPlugin xml,com.termux.ide.plugin.api.WidgetPlugin widgets,com.termux.ide.plugin.api.LayoutArchivePlugin.ThemedImages images){
        this.widgets=widgets;this.xml=xml;this.resources=resources;this.warn=warn;this.styles=new IdeLayoutStyles.Resolver(resources.styles,warn,nativeStyles);
        layoutReferences=images instanceof com.termux.ide.plugin.api.LayoutArchivePlugin.LayoutReferences
            ? (com.termux.ide.plugin.api.LayoutArchivePlugin.LayoutReferences) images : null;
        theme=IdeLayoutTheme.create(resources,selectedTheme,styles,warn,images);
    }
    Item expand(Element source)throws Exception {
        Set<String> chain=new LinkedHashSet<>();if(!resources.currentLayout.isEmpty())chain.add(resources.currentLayout);
        if(plain(source,"merge")) {
            warn.accept("merge: FrameLayout preview parent");warnIgnored(source,"merge");
            Element frame=source.getOwnerDocument().createElement("FrameLayout");Item root=new Item(frame,"",true);root.sourceResource=resources.currentLayout;root.environment=theme;root.nativeAttributes=IdeNativeTheme.attributes(frame);root.nativeLayoutAttributes=root.nativeAttributes;count++;
            children(root,source,"",false,0,chain,theme);List<Part> merged=new ArrayList<>(root.parts);root.parts.clear();root.parts.add(new Part(Part.MERGE,source,resources.currentLayout,merged));return root;
        }
        if(plain(source,"include")){warn.accept("include requires a parent");return new Item(IdeLayoutLiterals.copy(source,false),"",true);}
        Expanded expanded=expand(source,"",false,0,chain,theme,theme,null);List<Item> result=expanded.views;
        if(result.isEmpty())throw new IllegalArgumentException("Layout preview exceeds expansion limits");
        return result.get(0);
    }
    private Expanded expand(Element source,String path,boolean external,int depth,Set<String> chain,IdeLayoutTheme inherited,IdeLayoutTheme parentContext,Element preparedLayout) {
        if(depth>DEPTH_LIMIT||++count>NODE_LIMIT){warn.accept("include/merge expansion limit");return Expanded.empty();}
        if(plain(source,"include"))return include(source,path,external,depth,chain,inherited,parentContext);
        Item item=new Item(IdeLayoutLiterals.copy(source,false),path,!external);for(String reference:chain)item.sourceResource=reference;
        item.nativeOwner=layoutOwner(item.sourceResource);item.nativeLayoutOwner=item.nativeOwner;
        IdeLayoutTheme environment=preparedLayout!=null?inherited:inherited.forElement(source,item.nativeOwner);
        item.environment=environment;
        @SuppressWarnings("unchecked") Map<String,String> nativeAttrs=(Map<String,String>)source.getUserData("ide.nativeAttributes");
        item.nativeAttributes=nativeAttrs==null?IdeNativeTheme.attributes(source):nativeAttrs;item.nativeLayoutAttributes=item.nativeAttributes;
        if(preparedLayout==null)prepare(item.element,environment,item.nativeOwner);
        item.layout=preparedLayout==null?styles.layout(source,parentContext):preparedLayout;
        if(preparedLayout==null)qualifyAttributes(item.layout,item.nativeOwner);
        // RelativeLayout sees widget IDs, while anchor rules come from the parent's Context.
        if(item.element.hasAttributeNS(IdeLayoutDocument.ANDROID,"id"))item.layout.setAttributeNS(IdeLayoutDocument.ANDROID,"android:id",item.element.getAttributeNS(IdeLayoutDocument.ANDROID,"id"));
        if(plain(source,"merge"))warn.accept("merge requires a layout root");
        children(item,source,path,external,depth,chain,environment);
        return Expanded.item(item);
    }
    private void prepare(Element copy,IdeLayoutTheme environment,String owner){
        qualifyAttributes(copy,owner);
        styles.apply(copy,environment);Set<String> deferred=Collections.emptySet();
        if(widgets!=null&&IdeLayoutWidgets.rawValues(widgets))deferred=deferredAttributes.computeIfAbsent(IdeLayoutDocument.shortTag(copy.getTagName()),tag->new HashSet<>(Arrays.asList(widgets.attributes(tag))));
        environment.resolveAttributes(copy,deferred);
    }
    private static void qualifyAttributes(Element copy,String owner){
        if(owner.isEmpty())return;
        NamedNodeMap attributes=copy.getAttributes();
        for(int index=0;index<attributes.getLength();index++){
            Node attr=attributes.item(index);
            if(!IdeLayoutLiterals.isLiteral(copy,attr.getLocalName())
                    &&(IdeLayoutDocument.ANDROID.equals(attr.getNamespaceURI())||attr.getNodeName().equals("style")))
                attr.setNodeValue(IdeLayoutTheme.qualify(owner,attr.getNodeValue()));
        }
    }
    private static String layoutOwner(String reference){
        int colon=reference.indexOf(':');return colon<0?"":reference.substring(1,colon);
    }
    private void children(Item parent,Element source,String path,boolean external,int depth,Set<String> chain,IdeLayoutTheme environment) {
        List<Element> children=IdeLayoutDocument.children(source);
        for(int index=0;index<children.size();index++) {
            String childPath=external?path:path.isEmpty()?""+index:path+"/"+index;
            Expanded expanded=expand(children.get(index),childPath,external,depth+1,chain,environment,environment,null);
            parent.parts.addAll(expanded.parts);
            for(Item child:expanded.views){child.sourceIndex=index;parent.children.add(child);}
            if(count>=NODE_LIMIT){if(index+1<children.size())warn.accept("include/merge expansion limit");break;}
        }
    }
    private Expanded include(Element source,String path,boolean external,int depth,Set<String> chain,IdeLayoutTheme inherited,IdeLayoutTheme parentContext) {
        String includingLayout="";for(String parent:chain)includingLayout=parent;
        String includingOwner=layoutOwner(includingLayout);
        IdeLayoutTheme environment=inherited.forElement(source,includingOwner);
        String expression=resources.styles.local(IdeLayoutTheme.qualify(includingOwner,source.getAttribute("layout").trim()));
        boolean themed=expression.startsWith("?")&&layoutReferences instanceof LayoutArchivePlugin.ThemedLayoutReferences;
        String reference;
        if(themed) {
            try {
                reference=resources.styles.local(environment.nativeTheme.layoutReference(expression));
            } catch (java.io.IOException unresolved) {
                return missing(source,path,external,expression+" ("+unresolved.getMessage()+")");
            }
        } else {
            reference=resources.styles.local(environment.resolve(expression));
        }
        if(!reference.matches("@(?:[A-Za-z_][A-Za-z0-9_.]*:)?layout/[a-z_][a-z0-9_]*"))return missing(source,path,external,reference+" (layout reference)");
        if (!themed && layoutReferences != null) try {
            reference = resources.styles.local(layoutReferences.layoutReference(reference));
        } catch (java.io.IOException unresolved) {
            // A partial native archive may lack an otherwise editable source layout.
            if (!resources.layouts.containsKey(reference))
                return missing(source, path, external, reference+" ("+unresolved.getMessage()+")");
        }
        if(chain.contains(reference))return missing(source,path,external,reference+" (include cycle)");
        if(chain.size()-(resources.currentLayout.isEmpty()?0:1)>=INCLUDE_LIMIT)return missing(source,path,external,reference+" (include depth limit)");
        String text=resources.layouts.get(reference);
        if(text==null)return missing(source,path,external,reference+" (missing layout)");
        Element root;
        try{root=parsed.get(reference);if(root==null){root=(xml==null?IdeLayoutDocument.parse(text):xml.parse("layout/"+reference.substring(reference.indexOf('/')+1)+".xml",text)).getDocumentElement();parsed.put(reference,root);}}
        catch(Exception error){return missing(source,path,external,reference+" (invalid XML)");}
        if(plain(root,"include"))return missing(source,path,external,reference+" (include cannot be a layout root)");
        Set<String> next=new LinkedHashSet<>(chain);next.add(reference);Expanded result;
        if(plain(root,"merge")) {
            warnIgnored(root,"merge");Element wrapper=IdeLayoutLiterals.copy(source,true);wrapper.removeAttributeNS(IdeLayoutDocument.ANDROID,"theme");warnInclude(wrapper,true,false);
            List<Item> views=new ArrayList<>();List<Part> parts=new ArrayList<>();List<Element> children=IdeLayoutDocument.children(root);for(int index=0;index<children.size();index++){
                Expanded child=expand(children.get(index),path,true,depth,next,environment,parentContext,null);views.addAll(child.views);parts.addAll(child.parts);if(count>=NODE_LIMIT){if(index+1<children.size())warn.accept("include/merge expansion limit");break;}
            }
            result=new Expanded(views,Collections.singletonList(new Part(Part.MERGE,root,reference,parts)));
        } else {
            String includedOwner=layoutOwner(reference);
            Element include=IdeLayoutLiterals.copy(source,true);prepare(include,environment,includingOwner);
            warnInclude(include,false,environment.nativeTheme!=null&&environment.nativeTheme.hasWidgetResources());
            // A theme selected by the include (XML/style) suppresses the root inflater overlay.
            IdeLayoutTheme rootTheme=environment!=inherited?environment:environment.forElement(root,includedOwner);
            Element effective=IdeLayoutLiterals.copy(root,true);effective.setUserData("ide.nativeAttributes",IdeNativeTheme.attributes(root),null);prepare(effective,rootTheme,includedOwner);
            Element parameters=styles.layout(source,parentContext);
            qualifyAttributes(parameters,includingOwner);
            if(!complete(parameters)){parameters=styles.layout(root,parentContext);qualifyAttributes(parameters,includedOwner);}
            for(String name:Arrays.asList("id","visibility"))if(include.hasAttributeNS(IdeLayoutDocument.ANDROID,name))IdeLayoutLiterals.set(effective,"android:"+name,include.getAttributeNS(IdeLayoutDocument.ANDROID,name),IdeLayoutLiterals.isLiteral(include,name));
            // Prepared once: applying defaults again would restore layout params removed above.
            result=expand(effective,path,true,depth,next,rootTheme,parentContext,parameters);
            for(Item item:result.views){item.includeEnvironment=environment;item.nativeLayoutAttributes=IdeNativeTheme.attributes(source);item.nativeLayoutOwner=includingOwner;item.nativeLayoutFallback=IdeNativeTheme.attributes(root);}
        }
        for(Item item:result.views)item.ownerRoot=!external;
        return new Expanded(result.views,Collections.singletonList(new Part(Part.INCLUDE,source,reference,result.parts)));
    }
    private static boolean complete(Element parameters){
        for(String name:Arrays.asList("layout_width","layout_height")){
            String value=parameters.getAttributeNS(IdeLayoutDocument.ANDROID,name);
            if(Arrays.asList("match_parent","fill_parent","wrap_content","-1","-2").contains(value))continue;
            if(!value.matches("[+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:dp|dip|sp|px)?"))return false;
            try{if(!Float.isFinite(Float.parseFloat(value.replace("dip","").replace("dp","").replace("sp","").replace("px",""))))return false;}catch(NumberFormatException error){return false;}
        }
        return true;
    }
    private Expanded missing(Element source,String path,boolean external,String reason) {
        warn.accept(reason);return Expanded.item(new Item(IdeLayoutLiterals.copy(source,false),path,!external));
    }
    private void warnInclude(Element source,boolean merge,boolean nativeStyle) {
        if(!IdeLayoutDocument.children(source).isEmpty())warn.accept("include children ignored");
        NamedNodeMap attrs=source.getAttributes();for(int i=0;i<attrs.getLength();i++) {
            Node attr=attrs.item(i);if("http://www.w3.org/2000/xmlns/".equals(attr.getNamespaceURI())||attr.getNodeName().equals("layout")||nativeStyle&&attr.getNodeName().equals("style"))continue;
            String local=attr.getLocalName();boolean supported=IdeLayoutDocument.ANDROID.equals(attr.getNamespaceURI())&&(local.startsWith("layout_")||local.equals("id")||local.equals("visibility"));
            if(!supported||merge)warn.accept("include/"+attr.getNodeName());
        }
    }
    private void warnIgnored(Element source,String label) {
        NamedNodeMap attrs=source.getAttributes();for(int i=0;i<attrs.getLength();i++){Node attr=attrs.item(i);if(!"http://www.w3.org/2000/xmlns/".equals(attr.getNamespaceURI()))warn.accept(label+"/"+attr.getNodeName());}
    }
    static boolean plain(Element element,String name){return name.equals(element.getTagName())&&(element.getNamespaceURI()==null||element.getNamespaceURI().isEmpty());}
}
