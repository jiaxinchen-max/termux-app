package com.termux.ui.ide;

import java.util.*;
import java.util.function.Consumer;
import org.w3c.dom.*;
import com.termux.ide.plugin.api.ResourcePlugin.Value;

/** Local theme attribute environment; no project Resources or code is loaded. */
final class IdeLayoutTheme {
    static final int REFERENCE_LIMIT=16;
    final IdeNativeTheme nativeTheme;
    private final Map<String,String> values,attributes;private final Set<String> literals;
    private final com.termux.ide.plugin.api.ResourcePlugin.Snapshot originalValues;
    private final IdeLayoutStyles.Resolver styles;private final Consumer<String> warn;
    private IdeLayoutTheme(Map<String,String> values,Map<String,String> attributes,IdeLayoutStyles.Resolver styles,Consumer<String> warn,com.termux.ide.plugin.api.ResourcePlugin.Snapshot originalValues,Set<String> literals){this(values,attributes,styles,warn,originalValues,literals,null);}
    private IdeLayoutTheme(Map<String,String> values,Map<String,String> attributes,IdeLayoutStyles.Resolver styles,Consumer<String> warn,com.termux.ide.plugin.api.ResourcePlugin.Snapshot originalValues,Set<String> literals,IdeNativeTheme nativeTheme){
        this.nativeTheme=nativeTheme;
        this.originalValues=originalValues;this.literals=Collections.unmodifiableSet(new HashSet<>(literals));
        this.values=values;this.attributes=Collections.unmodifiableMap(new LinkedHashMap<>(attributes));this.styles=styles;this.warn=warn;
    }
    static IdeLayoutTheme create(IdeLayoutResources resources,String theme,IdeLayoutStyles.Resolver styles,Consumer<String> warn){
        return new IdeLayoutTheme(resources.values,Collections.emptyMap(),styles,warn,resources.styles.originalValues,Collections.emptySet()).overlay(theme);
    }
    static IdeLayoutTheme create(IdeLayoutResources resources,String theme,IdeLayoutStyles.Resolver styles,Consumer<String> warn,com.termux.ide.plugin.api.LayoutArchivePlugin.ThemedImages images){
        if(images==null)return create(resources,theme,styles,warn);
        return new IdeLayoutTheme(resources.values,Collections.emptyMap(),styles,warn,resources.styles.originalValues,Collections.emptySet(),new IdeNativeTheme(images)).overlay(theme);
    }
    IdeLayoutTheme overlay(String expression){
        return overlayResolved(styles.local(resolve(expression)));
    }
    private IdeLayoutTheme overlayResolved(String reference){
        if(reference.isEmpty()||reference.equals("@null"))return this;
        if(!(nativeTheme==null?styles.selectedStyle(reference):reference.matches("@(?:android:)?style/[A-Za-z_][A-Za-z0-9_.]*")||nativeTheme.acceptsStyle(reference))){warn.accept(reference+" (unsupported preview theme)");return new IdeLayoutTheme(values,attributes,styles,warn,originalValues,literals,nativeTheme);}
        IdeNativeTheme nativeNext=nativeTheme;
        if(nativeTheme!=null)try{nativeNext=nativeTheme.overlay(reference);}catch(java.io.IOException invalid){warn.accept(invalid.getMessage());return this;}
        Map<String,String> items=nativeTheme==null?styles.items(reference):styles.themeItems(reference);if(items==null)return new IdeLayoutTheme(values,attributes,styles,warn,originalValues,literals,nativeTheme);
        Map<String,String> next=new LinkedHashMap<>(attributes);next.putAll(items);
        Set<String> typed=new HashSet<>(literals);typed.removeAll(items.keySet());typed.addAll(nativeTheme==null?styles.literals(reference):styles.themeLiterals(reference));
        return new IdeLayoutTheme(values,next,styles,warn,originalValues,typed,nativeNext);
    }
    static String qualify(String namespace,String expression){
        if(namespace.isEmpty()||expression.indexOf(':')>=0)return expression;
        if(expression.startsWith("@+")&&expression.substring(2).matches("[a-z_]+/[A-Za-z_][A-Za-z0-9_.]*"))return "@+"+namespace+":"+expression.substring(2);
        if(expression.startsWith("@")&&expression.substring(1).matches("[a-z_]+/[A-Za-z_][A-Za-z0-9_.]*"))return "@"+namespace+":"+expression.substring(1);
        if(expression.startsWith("?")&&expression.substring(1).matches("(?:attr/)?[A-Za-z_][A-Za-z0-9_.]*"))return "?"+namespace+":attr/"+expression.substring(expression.indexOf('/')>=0?expression.indexOf('/')+1:1);
        return expression;
    }
    IdeLayoutTheme forElement(Element source,String owner){
        // LayoutInflater reads View_theme before constructing a widget: no widget defStyleAttr.
        if (nativeTheme != null && nativeTheme.images instanceof com.termux.ide.plugin.api.LayoutArchivePlugin.ElementThemes) {
            try {
                return overlayResolved(styles.local(nativeTheme.elementTheme(source, owner)));
            } catch (java.io.IOException unavailable) {
                // The source may have changed since the resource snapshot was compiled.
            }
        }
        String expression=attributes.getOrDefault("android:theme","");
        if(source.hasAttributeNS(IdeLayoutDocument.ANDROID,"theme"))expression=qualify(owner,source.getAttributeNS(IdeLayoutDocument.ANDROID,"theme"));
        else{
            String reference=qualify(owner,source.getAttribute("style").trim());
            if(!reference.isEmpty()){
                Map<String,String> items=nativeTheme==null?styles.items(resolve(reference)):styles.themeItems(resolve(reference));
                if(items!=null&&items.containsKey("android:theme"))expression=items.get("android:theme");
            }
        }
        // The new environment may change style="?attr/...". Do not select another overlay here.
        return overlay(expression);
    }
    String local(String reference){return styles.local(reference);}
    boolean has(String name){return attributes.containsKey(name)||nativeTheme!=null&&name.equals("android:windowBackground")&&nativeValue(expression(name))!=null;}
    private Value nativeValue(String expression){try{return nativeTheme==null?null:nativeTheme.attribute(expression);}catch(java.io.IOException invalid){warn.accept(invalid.getMessage());return null;}}
    private String expression(String name){int colon=name.indexOf(':');return colon<0?"?attr/"+name:"?"+name.substring(0,colon)+":attr/"+name.substring(colon+1);}
    String attribute(String name){return resolve(expression(name));}
    void copyAttribute(Element copy,String from,String to){Value value=resolveTyped(expression(from),false);IdeLayoutLiterals.set(copy,to,value.text,value.literalString);}
    String resolve(String expression){return resolveTyped(expression,false).text;}
    private Value resolveTyped(String expression,boolean deferScalars){
        String value=expression;Set<String> seen=new HashSet<>();
        for(int depth=0;depth<REFERENCE_LIMIT;depth++){
            if(value.startsWith("?")){value=styles.local(value);
                String name=attributeName(value);
                if(name==null){warn.accept(value+" (unsupported theme attribute)");return new Value(expression,false);}
                if(!seen.add("attr:"+name)){warn.accept(expression+" (theme reference cycle)");return new Value(expression,false);}
                String next=attributes.get(name);
                if(next==null){
                    Value selected=nativeValue(expression(name));
                    if(selected==null){warn.accept(value+" (missing theme attribute)");return new Value(expression,false);}
                    if(selected.literalString)return selected;
                    value=selected.text;continue;
                }
                if(literals.contains(name))return new Value(next,true);
                value=next;
            }else{
                if(originalValues!=null&&value.startsWith("@"))try{
                    Value typed=originalValues.resolve(value);
                    if(typed!=null)return deferScalars?new Value(value,false):typed;
                }catch(java.io.IOException invalid){warn.accept(invalid.getMessage());return new Value(expression,false);}
                String next=values.get(value);if(next==null)return new Value(value,false);
                if(!seen.add("res:"+value)){warn.accept(expression+" (resource/theme cycle)");return new Value(expression,false);}
                value=next;
            }
        }
        if(!value.startsWith("?")&&!values.containsKey(value))return new Value(value,false);
        warn.accept(expression+" (theme reference depth limit)");return new Value(expression,false);
    }
    void layoutDefaults(Element copy){
        for(Map.Entry<String,String> entry:attributes.entrySet())if(entry.getKey().startsWith("android:layout_")){
            String local=entry.getKey().substring(8);
            if(!copy.hasAttributeNS(IdeLayoutDocument.ANDROID,local))IdeLayoutLiterals.set(copy,entry.getKey(),entry.getValue(),literals.contains(entry.getKey()));
        }
        NamedNodeMap entries=copy.getAttributes();for(int i=0;i<entries.getLength();i++){
            Node entry=entries.item(i);if(IdeLayoutDocument.ANDROID.equals(entry.getNamespaceURI()))resolveAttribute(copy,entry,false);
        }
    }
    void resolveAttributes(Element copy){resolveAttributes(copy,Collections.emptySet());}
    void resolveAttributes(Element copy,Set<String> deferred){
        NamedNodeMap attributes=copy.getAttributes();
        for(int index=0;index<attributes.getLength();index++){
            Node attribute=attributes.item(index);
            if(IdeLayoutDocument.ANDROID.equals(attribute.getNamespaceURI())&&!attribute.getLocalName().startsWith("layout_"))resolveAttribute(copy,attribute,deferred.contains(attribute.getLocalName()));
        }
        copy.removeAttributeNS(IdeLayoutDocument.ANDROID,"theme");
    }
    private void resolveAttribute(Element copy,Node attribute,boolean deferred){
        String name=attribute.getLocalName();if(IdeLayoutLiterals.isLiteral(copy,name))return;
        Value value=resolveTyped(attribute.getNodeValue(),deferred);attribute.setNodeValue(value.text);IdeLayoutLiterals.mark(copy,name,value.literalString);
    }
    private static String attributeName(String expression){
        String name=expression.substring(1);
        if(name.contains(":attr/"))name=name.replace(":attr/",":");
        else if(name.startsWith("attr/"))name=name.substring(5);
        if(!name.matches("(?:[A-Za-z_][A-Za-z0-9_.]*:)?[A-Za-z_][A-Za-z0-9_.]*"))return null;
        return name;
    }
}
