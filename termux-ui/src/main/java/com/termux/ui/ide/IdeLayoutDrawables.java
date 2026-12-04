package com.termux.ui.ide;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.w3c.dom.*;

/** Resource/context adapter only: bounded XML snapshots, with drawing in the external plugin. */
final class IdeLayoutDrawables {
    static String xml(IdeLayoutResources resources,String reference,IdeLayoutTheme environment)throws Exception {
        return bundle(resources,reference,environment).get(resources.styles.local(reference));
    }
    static Map<String,String> bundle(IdeLayoutResources resources,String reference,IdeLayoutTheme environment)throws Exception {
        Map<String,String> result=new LinkedHashMap<>();
        collect(resources,resources.styles.local(reference),environment,result,new HashSet<>(),new int[1]);
        return Collections.unmodifiableMap(result);
    }
    private static void collect(IdeLayoutResources resources,String reference,IdeLayoutTheme environment,
                                Map<String,String> result,Set<String> path,int[] bytes)throws Exception {
        if(!reference.matches("@drawable/[a-z_][a-z0-9_]*"))throw new IOException("unsupported drawable reference");
        if(path.contains(reference))throw new IOException("cyclic drawable reference: "+reference);
        if(result.containsKey(reference))return;
        if(path.size()>=8||result.size()>=32)throw new IOException("drawable graph exceeds preview limits");
        String text=resources.drawables.get(reference);
        if(text==null)throw new IOException("missing default drawable XML: "+reference);
        Document copy=IdeLayoutDocument.parse(text);Element root=copy.getDocumentElement();
        boolean supported=false;for(String tag:Arrays.asList("vector","shape","selector","layer-list","inset","clip","scale"))supported|=IdeLayoutExpansion.plain(root,tag);
        if(!supported)throw new IOException("unsupported drawable XML root");
        Set<String> children=new LinkedHashSet<>();resolve(root,environment,children);
        String normalized=IdeLayoutDocument.serialize(copy,"\n");bytes[0]+=normalized.getBytes(StandardCharsets.UTF_8).length;
        if(bytes[0]>524288)throw new IOException("drawable graph exceeds byte limit");
        path.add(reference);
        for(String child:children)collect(resources,child,environment,result,path,bytes);
        path.remove(reference);result.put(reference,normalized);
    }
    private static void resolve(Element element,IdeLayoutTheme environment,Set<String> children){
        NamedNodeMap attributes=element.getAttributes();
        for(int i=0;i<attributes.getLength();i++){
            Node attribute=attributes.item(i);String value=attribute.getNodeValue();
            if(!IdeLayoutDocument.ANDROID.equals(attribute.getNamespaceURI()))continue;
            if(environment!=null&&(value.startsWith("@")||value.startsWith("?"))){value=environment.local(environment.resolve(value));attribute.setNodeValue(value);}
            if(value.startsWith("@drawable/"))children.add(value);
        }
        for(Element child:IdeLayoutDocument.children(element))resolve(child,environment,children);
    }
    private IdeLayoutDrawables(){ }
}
