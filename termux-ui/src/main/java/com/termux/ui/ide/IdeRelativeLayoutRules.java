package com.termux.ui.ide;

import android.view.View;
import android.widget.RelativeLayout;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import org.w3c.dom.Element;

/** One direct-child ID scope; broken or cyclic preview rules never modify the XML. */
final class IdeRelativeLayoutRules {
    private static final Map<String,Integer> ANCHORS;
    private static final Map<String,Integer> FLAGS;
    static {
        LinkedHashMap<String,Integer> anchors=new LinkedHashMap<>();
        anchors.put("layout_above",RelativeLayout.ABOVE);
        anchors.put("layout_below",RelativeLayout.BELOW);
        anchors.put("layout_toLeftOf",RelativeLayout.LEFT_OF);
        anchors.put("layout_toRightOf",RelativeLayout.RIGHT_OF);
        anchors.put("layout_toStartOf",RelativeLayout.START_OF);
        anchors.put("layout_toEndOf",RelativeLayout.END_OF);
        anchors.put("layout_alignBaseline",RelativeLayout.ALIGN_BASELINE);
        anchors.put("layout_alignLeft",RelativeLayout.ALIGN_LEFT);
        anchors.put("layout_alignTop",RelativeLayout.ALIGN_TOP);
        anchors.put("layout_alignRight",RelativeLayout.ALIGN_RIGHT);
        anchors.put("layout_alignBottom",RelativeLayout.ALIGN_BOTTOM);
        anchors.put("layout_alignStart",RelativeLayout.ALIGN_START);
        anchors.put("layout_alignEnd",RelativeLayout.ALIGN_END);
        ANCHORS=Collections.unmodifiableMap(anchors);
        LinkedHashMap<String,Integer> flags=new LinkedHashMap<>();
        flags.put("layout_alignParentLeft",RelativeLayout.ALIGN_PARENT_LEFT);
        flags.put("layout_alignParentTop",RelativeLayout.ALIGN_PARENT_TOP);
        flags.put("layout_alignParentRight",RelativeLayout.ALIGN_PARENT_RIGHT);
        flags.put("layout_alignParentBottom",RelativeLayout.ALIGN_PARENT_BOTTOM);
        flags.put("layout_alignParentStart",RelativeLayout.ALIGN_PARENT_START);
        flags.put("layout_alignParentEnd",RelativeLayout.ALIGN_PARENT_END);
        flags.put("layout_centerInParent",RelativeLayout.CENTER_IN_PARENT);
        flags.put("layout_centerHorizontal",RelativeLayout.CENTER_HORIZONTAL);
        flags.put("layout_centerVertical",RelativeLayout.CENTER_VERTICAL);
        FLAGS=Collections.unmodifiableMap(flags);
    }
    static Set<String> attributes() {
        LinkedHashSet<String> attributes=new LinkedHashSet<>(ANCHORS.keySet());
        attributes.addAll(FLAGS.keySet());attributes.add("layout_alignWithParentIfMissing");
        return attributes;
    }
    private static final class Edge<T> {
        final T source,target;final String attribute;final int verb;
        Edge(T source,T target,String attribute,int verb){this.source=source;this.target=target;this.attribute=attribute;this.verb=verb;}
        boolean horizontal(){return verb!=RelativeLayout.ABOVE && verb!=RelativeLayout.BELOW && verb!=RelativeLayout.ALIGN_BASELINE && verb!=RelativeLayout.ALIGN_TOP && verb!=RelativeLayout.ALIGN_BOTTOM;}
    }
    private final IdentityHashMap<Element,Integer> ids=new IdentityHashMap<>();
    private final IdentityHashMap<Element,Map<Integer,Integer>> rules=new IdentityHashMap<>();
    private final Consumer<String> warn;
    private final com.termux.ide.plugin.api.WidgetPlugin.Ids engine;private final String scope;
    private final IdentityHashMap<Element,Map<String,String>> accepted=new IdentityHashMap<>();
    private final Function<String,String> resolve;
    IdeRelativeLayoutRules(List<Element> children,Function<String,String> resolve,Consumer<String> warn) {
        this(children,resolve,warn,null,null,"");
    }
    IdeRelativeLayoutRules(List<Element> children,Function<String,String> resolve,Consumer<String> warn,java.util.function.ToIntFunction<Element> assigned,com.termux.ide.plugin.api.WidgetPlugin.Ids engine,String scope){
        this(children,resolve,warn,assigned,engine,scope,Function.identity());
    }
    IdeRelativeLayoutRules(List<Element> children,Function<String,String> resolve,Consumer<String> warn,java.util.function.ToIntFunction<Element> assigned,com.termux.ide.plugin.api.WidgetPlugin.Ids engine,String scope,Function<String,String> identity){
        this(children,resolve,warn,assigned,engine,scope,identity,e->null);
    }
    IdeRelativeLayoutRules(List<Element> children,Function<String,String> resolve,Consumer<String> warn,java.util.function.ToIntFunction<Element> assigned,com.termux.ide.plugin.api.WidgetPlugin.Ids engine,String scope,Function<String,String> identity,Function<Element,String> effectiveName){
        this.warn=warn;this.resolve=resolve;this.engine=engine;this.scope=scope;
        Map<String,List<Element>> named=new LinkedHashMap<>();
        for(Element child:children) {
            ids.put(child,assigned==null?View.generateViewId():assigned.applyAsInt(child));rules.put(child,new LinkedHashMap<>());accepted.put(child,new LinkedHashMap<>());
            String raw=attribute(child,"id"),name=effectiveName.apply(child);if(name==null)name=idName(identity.apply(raw));
            if(name!=null)named.computeIfAbsent(name,key->new ArrayList<>()).add(child);
            else if(!raw.isEmpty())warn.accept("id="+raw);
        }
        for(Map.Entry<String,List<Element>> entry:named.entrySet()){
            if(entry.getValue().size()>1)warn.accept("id/"+entry.getKey()+" (duplicate)");
            else if(engine!=null)engine.bind(scope,entry.getKey(),ids.get(entry.getValue().get(0)));
        }
        List<Edge<Element>> edges=new ArrayList<>();Map<String,Integer> missing=new HashMap<>();
        for(Element child:children)for(Map.Entry<String,Integer> entry:ANCHORS.entrySet()) {
            String raw=attribute(child,entry.getKey());if(raw.isEmpty())continue;
            String name=idName(identity.apply(raw));
            if(name==null){warn.accept(entry.getKey()+"="+raw);continue;}
            List<Element> candidates=named.get(name);
            if(candidates==null) {
                // A non-child ID preserves Android's alignWithParentIfMissing fallback.
                int id=missing.computeIfAbsent(name,key->engine==null?View.generateViewId():engine.allocate(scope,key));
                rules.get(child).put(entry.getValue(),id);accepted.get(child).put(entry.getKey(),raw);
                warn.accept(entry.getKey()+"="+raw+" (missing sibling)");
            } else if(candidates.size()>1)warn.accept(entry.getKey()+"="+raw+" (duplicate)");
            else if(candidates.get(0)==child)warn.accept(entry.getKey()+"="+raw+" (self)");
            else edges.add(new Edge<>(child,candidates.get(0),entry.getKey(),entry.getValue()));
        }
        IdentityHashMap<Element,List<Element>> horizontal=new IdentityHashMap<>(),vertical=new IdentityHashMap<>();
        for(Edge<Element> edge:edges)(edge.horizontal()?horizontal:vertical).computeIfAbsent(edge.source,key->new ArrayList<>()).add(edge.target);
        for(Edge<Element> edge:edges) {
            if(reaches(edge.target,edge.source,edge.horizontal()?horizontal:vertical))warn.accept(edge.attribute+"="+attribute(edge.source,edge.attribute)+" (cycle)");
            else {rules.get(edge.source).put(edge.verb,ids.get(edge.target));accepted.get(edge.source).put(edge.attribute,attribute(edge.source,edge.attribute));}
        }
    }
    int id(Element child){return ids.get(child);}
    RelativeLayout.LayoutParams params(Element child,int width,int height) {
        RelativeLayout.LayoutParams params=new RelativeLayout.LayoutParams(width,height);
        if(engine!=null)return params;
        for(Map.Entry<Integer,Integer> rule:rules.get(child).entrySet())params.addRule(rule.getKey(),rule.getValue());
        for(Map.Entry<String,Integer> flag:FLAGS.entrySet())if(booleanAttribute(child,flag.getKey()))params.addRule(flag.getValue());
        params.alignWithParent=booleanAttribute(child,"layout_alignWithParentIfMissing");
        return params;
    }
    void applyOriginal(View view,Element child,com.termux.ide.plugin.api.WidgetPlugin.Values values){
        RelativeLayout.LayoutParams params=(RelativeLayout.LayoutParams)view.getLayoutParams();
        for(int verb:ANCHORS.values())params.removeRule(verb);
        for(Map.Entry<String,String> rule:accepted.get(child).entrySet())if(!engine.apply(view,rule.getKey(),rule.getValue(),scope,values))throw new IllegalStateException("Original relative rule unavailable: "+rule.getKey());
        for(String name:FLAGS.keySet())applyFlag(view,child,name,values);
        applyFlag(view,child,"layout_alignWithParentIfMissing",values);
    }
    /** Checks the SDK's unresolved anchor IDs against the children actually attached. */
    static void protectNative(RelativeLayout parent,Map<View,int[]> originalRules,Consumer<String> warn){
        Map<Integer,View> siblings=new HashMap<>();Set<Integer> duplicates=new HashSet<>();
        for(int i=0;i<parent.getChildCount();i++){
            View child=parent.getChildAt(i);int id=child.getId();
            if(id!=View.NO_ID&&siblings.put(id,child)!=null)duplicates.add(id);
        }
        List<Edge<View>> edges=new ArrayList<>();
        IdentityHashMap<View,List<View>> horizontal=new IdentityHashMap<>(),vertical=new IdentityHashMap<>();
        for(int i=0;i<parent.getChildCount();i++){
            View child=parent.getChildAt(i);int[] rules=originalRules.get(child);
            if(rules==null)continue;
            for(Map.Entry<String,Integer> entry:ANCHORS.entrySet()){
                int verb=entry.getValue(),id=rules[verb];
                if(id==0)continue;
                View target=siblings.get(id);
                if(target==null){
                    // Keep the ID so Android can apply layout_alignWithParentIfMissing.
                    warn.accept(nativeReference(child,entry.getKey(),id)+" (missing sibling)");
                }else if(target==child||duplicates.contains(id)){
                    removeNativeRule(child,verb);
                    warn.accept(nativeReference(child,entry.getKey(),id)+(duplicates.contains(id)?" (duplicate)":" (self)"));
                }else{
                    Edge<View> edge=new Edge<>(child,target,entry.getKey(),verb);edges.add(edge);
                    (edge.horizontal()?horizontal:vertical).computeIfAbsent(child,key->new ArrayList<>()).add(target);
                }
            }
        }
        for(Edge<View> edge:edges)if(reaches(edge.target,edge.source,edge.horizontal()?horizontal:vertical)){
            removeNativeRule(edge.source,edge.verb);
            warn.accept(nativeReference(edge.source,edge.attribute,edge.target.getId())+" (cycle)");
        }
    }
    private static void removeNativeRule(View view,int verb){
        RelativeLayout.LayoutParams params=(RelativeLayout.LayoutParams)view.getLayoutParams();
        params.removeRule(verb);
        // addView may already have resolved start/end rules into absolute ones.
        params.resolveLayoutDirection(view.getLayoutDirection());
    }
    private static String nativeReference(View view,String attribute,int id){
        try{return attribute+"=@"+view.getResources().getResourceName(id);}
        catch(android.content.res.Resources.NotFoundException missing){return attribute+"=0x"+Integer.toHexString(id);}
    }
    private void applyFlag(View view,Element child,String name,com.termux.ide.plugin.api.WidgetPlugin.Values values){
        String raw=attribute(child,name);if(raw.isEmpty())return;String resolved=resolve.apply(raw);
        if(!resolved.equals("true")&&!resolved.equals("false")){warn.accept(name+"="+raw);return;}
        if(!engine.apply(view,name,resolved,scope,values))throw new IllegalStateException("Original relative flag unavailable");
    }
    private boolean booleanAttribute(Element child,String name) {
        String raw=attribute(child,name);if(raw.isEmpty())return false;
        String value=resolve.apply(raw);
        if("true".equals(value))return true;
        if(!"false".equals(value))warn.accept(name+"="+raw);
        return false;
    }
    private static <T> boolean reaches(T start,T target,Map<T,List<T>> graph) {
        Set<T> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        ArrayDeque<T> pending=new ArrayDeque<>();pending.add(start);
        while(!pending.isEmpty()) {
            T current=pending.removeLast();if(current==target)return true;
            if(seen.add(current))pending.addAll(graph.getOrDefault(current,Collections.emptyList()));
        }
        return false;
    }
    private static String idName(String raw){return raw.matches("@\\+?id/[A-Za-z_][A-Za-z0-9_]*")?raw.substring(raw.indexOf('/')+1):null;}
    private static String attribute(Element element,String name){return element.getAttributeNS(IdeLayoutDocument.ANDROID,name);}
}
