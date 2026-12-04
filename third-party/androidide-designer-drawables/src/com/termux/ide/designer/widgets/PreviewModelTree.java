package com.termux.ide.designer.widgets;

import android.view.View;
import android.view.ViewGroup;
import com.itsaky.androidide.inflater.*;
import com.itsaky.androidide.inflater.internal.*;
import com.termux.ide.plugin.api.WidgetPlugin;
import java.io.File;
import java.util.*;
import org.w3c.dom.*;

/** Per-preview ownership of the original models, never a global View/Context registry. */
public final class PreviewModelTree {
    public static final WidgetPlugin.Values NO_VALUES=new WidgetPlugin.Values(){
        // Host library defaults may be desugared; SDK implementations must be explicit.
        public com.termux.ide.plugin.api.ResourcePlugin.Snapshot snapshot(){return null;}
        public boolean nativeLiterals(){return false;}
        public int identifier(String value,int fallback){throw new IllegalStateException("No active preview ID scope");}
        public String[] stringArray(String value){throw new IllegalStateException("No active preview array scope");}
        public android.graphics.drawable.Drawable drawable(String value){throw new IllegalStateException("No active preview drawable scope");}
        public float dimension(String value){throw new IllegalStateException("No active preview value scope");}
        public int gravity(String value){throw new IllegalStateException("No active preview value scope");}
    };
    private final IdentityHashMap<View,ViewImpl> models=new IdentityHashMap<>();
    private final DefaultComponentFactory factory=new DefaultComponentFactory();
    ViewImpl get(View view){return models.get(view);}
    int size(){return models.size();}
    void bind(View view,String sourcePath,String resourceName,Element source){bind(view,sourcePath,resourceName,source,true);}
    void bind(View view,String sourcePath,String resourceName,Element source,boolean paletteDefaults){
        if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper())throw new IllegalStateException("Preview models require the UI thread");
        if(models.containsKey(view)){
            ViewImpl existing=models.get(view);
            if(!existing.getFile().getFile().getPath().equals(sourcePath))throw new IllegalStateException("View already bound to another source");
            return;
        }
        if(models.size()>=256||sourcePath.length()>4096||resourceName.length()>256)throw new IllegalArgumentException("Preview model source limit");
        String entry=resourceName.substring(resourceName.indexOf('/')+1);
        if(entry.isEmpty())entry=new File(sourcePath).getName().replaceFirst("\\.xml$","");
        ViewImpl model=(ViewImpl)factory.createView(new LayoutFile(new File(sourcePath),entry),source.getTagName(),view);
        if(model instanceof ViewGroupImpl)((ViewGroupImpl)model).setNativeChildOffset(((ViewGroup)view).getChildCount());
        IViewAdapter<?> adapter=UpstreamWidgets.adapterFor(view);adapter.setValues(NO_VALUES);model.setPreviewAdapter(adapter);
        if(view.getLayoutParams()==null)view.setLayoutParams(new ViewGroup.LayoutParams(-2,-2));
        NamedNodeMap attrs=source.getAttributes();
        for(int i=0;i<attrs.getLength();i++){
            Node attr=attrs.item(i);String uri=attr.getNamespaceURI();
            if("http://www.w3.org/2000/xmlns/".equals(uri)){
                ModelBindingsKt.declarePreviewNamespace(model,"xmlns".equals(attr.getNodeName())?"":attr.getLocalName(),attr.getNodeValue());continue;
            }
            INamespace namespace=null;
            if(uri!=null&&!uri.isEmpty()){
                String prefix=attr.getPrefix()==null?"":attr.getPrefix();namespace=new NamespaceImpl(prefix,uri);
                // Cloned render elements retain attribute namespace URIs even when their
                // xmlns declaration belongs to an ancestor outside the shallow clone.
                ModelBindingsKt.declarePreviewNamespace(model,prefix,uri);
            }
            model.addAttribute(new AttributeImpl(namespace,attr.getLocalName()==null?attr.getNodeName():attr.getLocalName(),attr.getNodeValue()),false,false);
        }
        try{if(paletteDefaults)adapter.applyBasic(model);}finally{adapter.setValues(NO_VALUES);}
        if(model instanceof ViewGroupImpl)((ViewGroupImpl)model).setNativeChildOffset(((ViewGroup)view).getChildCount());
        models.put(view,model);
    }
    boolean attach(ViewGroup parent,View child,ViewGroup.LayoutParams params){
        ViewImpl group=models.get(parent),model=models.get(child);
        if(!(group instanceof IViewGroup)||model==null)return false;
        // Unsupported host placeholders or generated native children have no source
        // model. Retain native append order once this parent's model is incomplete.
        if(((IViewGroup)group).getChildCount()+((ViewGroupImpl)group).getNativeChildOffset()!=parent.getChildCount())return false;
        child.setLayoutParams(params);
        ((IViewGroup)group).addChild(model);
        return true;
    }
    void release(View root){
        List<View> removed=new ArrayList<>();
        for(View view:models.keySet()){
            for(View at=view;at!=null;at=at.getParent() instanceof View?(View)at.getParent():null){if(at==root){removed.add(view);break;}}
        }
        for(View view:removed){ViewImpl model=models.remove(view);model.setParent(null);if(model.getPreviewAdapter()!=null)model.getPreviewAdapter().setValues(NO_VALUES);}
    }
}
