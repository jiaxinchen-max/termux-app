package com.termux.ui.ide;

import android.view.View;
import android.view.ViewGroup;
import android.widget.RadioButton;
import com.termux.ide.plugin.api.LayoutArchivePlugin;
import com.termux.ide.plugin.api.ResourcePlugin;
import com.termux.ide.plugin.api.WidgetPlugin;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Only maps archive resource identity into the original scoped IDTable/attribute handlers. */
final class IdePreviewIdReferences {
    private final LayoutArchivePlugin.ResourceIdentifiers resources;
    private final Map<String,Integer> linked=new HashMap<>();
    private final Map<String,String> names=new HashMap<>();
    IdePreviewIdReferences(LayoutArchivePlugin.Images images,WidgetPlugin.Ids engine){
        resources=images instanceof LayoutArchivePlugin.ResourceIdentifiers&&engine instanceof WidgetPlugin.LinkedIds?(LayoutArchivePlugin.ResourceIdentifiers)images:null;
    }
    boolean hasLinkedResources(){return resources!=null;}
    String name(String raw){
        if(raw==null)return null;
        if(names.containsKey(raw))return names.get(raw);
        String name=null;
        if(resources!=null&&raw.startsWith("@")&&!raw.equals("@null")){
            try{int id=resources.identifier(raw);if(id>0){name=linkedName(id);}}
            catch(IOException invalid){} // The caller retains the original reference in its warning.
        }else if(raw.matches("@\\+?id/[A-Za-z_][A-Za-z0-9_]{0,65534}"))name=raw.substring(raw.indexOf('/')+1);
        names.put(raw,name);return name;
    }
    private String linkedName(int id){String name="__native_"+Integer.toHexString(id);linked.put(name,id);return name;}
    String widgetName(IdeLayoutExpansion.Item item){
        String explicit=item.element.getAttributeNS(IdeLayoutDocument.ANDROID,"id");
        if(resources==null||item.environment==null||item.environment.nativeTheme==null)return name(explicit);
        try{
            if(item.includeEnvironment!=null){
                int override=widgetIdentifier(item.nativeLayoutOwner,item.includeEnvironment,item.nativeLayoutAttributes);
                if(override>0)return linkedName(override);
            }
            String tag=IdeLayoutDocument.shortTag(item.element.getTagName()),namespace=item.element.getNamespaceURI();
            if(!IdeLayoutDocument.WIDGETS.contains(tag)||tag.equals("include")
                    ||namespace!=null&&!namespace.isEmpty())return name(explicit);
            int id=widgetIdentifier(item.nativeOwner,item.environment,item.nativeAttributes);
            return id>0?linkedName(id):null;
        }
        catch(IOException invalid){throw new IllegalArgumentException("Cannot resolve native widget identity",invalid);}
    }
    private int widgetIdentifier(String owner,IdeLayoutTheme environment,Map<String,String> attributes)throws IOException{
        String[] overlays=environment.nativeTheme.overlays;
        return resources instanceof LayoutArchivePlugin.PackageWidgetResources
                ?((LayoutArchivePlugin.PackageWidgetResources)resources).widgetIdentifier(owner,overlays,attributes)
                :resources.widgetIdentifier(overlays,attributes);
    }
    String nameForId(int id){return id>0x00ffffff?linkedName(id):null;}
    String reference(String raw){String name=name(raw);return name==null?raw:"@id/"+name;}
    static List<String> siblingReferences(ViewGroup parent, String excludedPath, boolean radioButtons, String namespace){
        Map<Integer,Integer> counts=new HashMap<>();
        for(int i=0;i<parent.getChildCount();i++){
            int id=parent.getChildAt(i).getId();
            counts.merge(id,1,Integer::sum);
        }
        List<String> choices=new ArrayList<>();
        String localPackage=namespace.isEmpty()?LayoutArchivePlugin.PACKAGE:namespace;
        for(int i=0;i<parent.getChildCount();i++){
            View child=parent.getChildAt(i);
            int id=child.getId();
            if(id<=0x00ffffff||counts.get(id)!=1||radioButtons&&!(child instanceof RadioButton)
                    ||excludedPath!=null&&excludedPath.equals(child.getTag()))continue;
            try{
                if(child.getResources().getResourceTypeName(id).equals("id"))
                    choices.add(ResourcePlugin.Namespace.local(localPackage,"@"+child.getResources().getResourceName(id)));
            }catch(android.content.res.Resources.NotFoundException missing){
                // Only IDs present in this view's resource table are selectable.
            }
        }
        return choices;
    }
    WidgetPlugin.Ids adapt(WidgetPlugin.Ids engine){
        if(resources==null)return engine;
        return new WidgetPlugin.Ids(){
            public int allocate(String scope,String name){Integer id=linked.get(name);if(id==null)return engine.allocate(scope,name);bind(scope,name,id);return id;}
            public void bind(String scope,String name,int id){if(id>0x00ffffff)((WidgetPlugin.LinkedIds)engine).bindResource(scope,name,id);else engine.bind(scope,name,id);}
            public int resolve(String scope,String raw,int fallback){return engine.resolve(scope,reference(raw),fallback);}
            public boolean apply(View view,String attribute,String raw,String scope,WidgetPlugin.Values values){return engine.apply(view,attribute,reference(raw),scope,values);}
        };
    }
}
