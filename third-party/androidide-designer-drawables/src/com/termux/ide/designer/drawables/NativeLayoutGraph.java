package com.termux.ide.designer.drawables;

import com.android.aaptcompiler.AaptResourceType;
import com.android.aaptcompiler.ReferenceInfo;
import com.android.aaptcompiler.ResourceName;
import com.termux.ide.designer.widgets.SdkReferences;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.*;

/** Bound platform inflater expansion across the admitted, package-owned layouts. */
final class NativeLayoutGraph {
    private final Map<String,List<Variant>> layouts=new LinkedHashMap<>();
    private final Set<String> files = new LinkedHashSet<>();

    static ResourceName parseReference(String value){
        if(value==null||value.length()>4096)return null;
        String trimmed=value.trim();
        if(!trimmed.startsWith("@")&&!trimmed.startsWith("?"))return null;
        ReferenceInfo parsed=SdkReferences.tryParseReference(trimmed);
        return parsed==null?null:parsed.getReference().getName();
    }

    static String includeKey(String owner,String expression)throws IOException{
        ResourceName target=parseReference(expression);
        if(target==null||!expression.trim().startsWith("@")||target.getType()!=AaptResourceType.LAYOUT||target.getEntry()==null||!target.getEntry().matches("[a-z_][a-z0-9_]*")){
            throw new IOException("Native preview includes require a direct layout resource");
        }
        String pkg=target.getPck();
        return (pkg==null||pkg.isEmpty()?owner:pkg)+":layout/"+target.getEntry();
    }

    static boolean isThemeAttribute(String value) {
        return value != null && value.length() <= 512 && value.trim().matches(
            "\\?(?:[A-Za-z_][A-Za-z0-9_.]*:)?(?:attr/)?[A-Za-z_][A-Za-z0-9_.]*");
    }

    void add(String owner,String name,int nodes,List<String> includes){
        String key = owner+":layout/"+name;
        files.add(key);
        layouts.computeIfAbsent(key,ignored->new ArrayList<>()).add(new Variant(nodes,includes));
    }

    void addAlias(String owner, String name, String target) {
        layouts.computeIfAbsent(owner+":layout/"+name, ignored -> new ArrayList<>())
            .add(new Variant(0, Collections.singletonList(target)));
    }

    void validate()throws IOException{
        Map<String,Bounds> validated=new HashMap<>();
        Set<String> active=new HashSet<>();
        for(String name:files)expanded(name,validated,active);
    }

    private Bounds expanded(String name,Map<String,Bounds> validated,Set<String> active)throws IOException{
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Native preview cancelled");
        if(active.size()>32||!active.add(name))throw new IOException("Native preview include cycle/depth limit: "+name);
        try{
            Bounds cached=validated.get(name);
            if(cached!=null){if(active.size()-1+cached.depth>32)throw new IOException("Native preview include depth limit");return cached;}
            List<Variant> variants=layouts.get(name);
            if(variants==null)throw new IOException("Missing native include: "+name);
            int maxNodes=0,maxDepth=0;
            for(Variant variant:variants){
                int nodes=variant.nodes,depth=0;
                for(String child:variant.includes){
                    if (child == null) throw new IOException("Native preview requires a static target for layout alias: "+name);
                    Bounds included=expanded(child,validated,active);
                    nodes+=included.nodes;
                    depth=Math.max(depth,included.depth+1);
                    if(nodes>512)throw new IOException("Expanded native preview node limit");
                }
                maxNodes=Math.max(maxNodes,nodes);maxDepth=Math.max(maxDepth,depth);
            }
            Bounds result=new Bounds(maxNodes,maxDepth);validated.put(name,result);return result;
        }finally{active.remove(name);}
    }

    private static final class Variant {
        final int nodes;final List<String> includes;
        Variant(int nodes,List<String> includes){this.nodes=nodes;this.includes=new ArrayList<>(includes);}
    }
    private static final class Bounds {
        final int nodes,depth;
        Bounds(int nodes,int depth){this.nodes=nodes;this.depth=depth;}
    }
}
