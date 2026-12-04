package com.termux.ide.designer.widgets;

import android.view.View;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.RelativeLayout;
import com.itsaky.androidide.inflater.internal.utils.IDTable;
import com.itsaky.androidide.inflater.internal.utils.ViewParseUtilsKt;
import com.termux.ide.plugin.api.WidgetPlugin;
import com.termux.ide.plugin.api.LayoutArchivePlugin;
import java.util.*;

/** Scoped original IDTable/parseId for generated native preview identities, not linked R.id values. */
final class OriginalPreviewIds implements WidgetPlugin.LinkedIds {
    private final UpstreamWidgets owner;
    private final IDTable table=new IDTable();
    private final Set<String> entries=new HashSet<>();
    private static final Set<String> RULES=new HashSet<>(Arrays.asList("layout_above","layout_below","layout_toLeftOf","layout_toRightOf","layout_toStartOf","layout_toEndOf","layout_alignBaseline","layout_alignLeft","layout_alignTop","layout_alignRight","layout_alignBottom","layout_alignStart","layout_alignEnd","layout_alignParentLeft","layout_alignParentTop","layout_alignParentRight","layout_alignParentBottom","layout_alignParentStart","layout_alignParentEnd","layout_centerInParent","layout_centerHorizontal","layout_centerVertical","layout_alignWithParentIfMissing"));
    OriginalPreviewIds(UpstreamWidgets owner){this.owner=owner;}
    private static void check(String scope,String name){if(scope==null||scope.length()>256||name==null||!name.matches("[A-Za-z_][A-Za-z0-9_]{0,65534}"))throw new IllegalArgumentException("Invalid generated ID scope/name");}
    public int allocate(String scope,String name){check(scope,name);Integer existing=table.get(scope,name);if(existing!=null)return existing;int id=View.generateViewId();bind(scope,name,id);return id;}
    public void bind(String scope,String name,int id){check(scope,name);if(id<=0||id>0x00ffffff)throw new IllegalArgumentException("Expected generated preview ID");String key=scope+'\0'+name;if(!entries.contains(key)&&entries.size()>=65536)throw new IllegalArgumentException("Preview ID entry limit");entries.add(key);table.set(scope,name,id);}
    public void bindResource(String scope,String name,int id){
        check(scope,name);int pack=id>>>24;
        boolean privateDependency=pack>=LayoutArchivePlugin.PackageImages.FIRST_PRIVATE_DEPENDENCY_ID
                &&pack<=LayoutArchivePlugin.PackageImages.LAST_PRIVATE_DEPENDENCY_ID;
        if(id<=0||(pack!=1&&pack!=0x7f&&!privateDependency)||(id&0x00ff0000)==0)throw new IllegalArgumentException("Expected snapshot or framework resource ID");
        String key=scope+'\0'+name;if(!entries.contains(key)&&entries.size()>=65536)throw new IllegalArgumentException("Preview ID entry limit");entries.add(key);table.set(scope,name,id);
    }
    public int resolve(String scope,String reference,int fallback){
        if("@null".equals(reference))return fallback;
        if(reference==null||!reference.matches("@\\+?id/[A-Za-z_][A-Za-z0-9_]{0,65534}"))throw new IllegalArgumentException("Expected local preview ID reference");
        check(scope,reference.substring(reference.indexOf('/')+1));
        return ViewParseUtilsKt.parseId(table,scope,reference,fallback);
    }
    public boolean apply(View view,String attribute,String reference,String scope,WidgetPlugin.Values values){
        boolean id=attribute.equals("id"),checked=attribute.equals("checkedButton"),rule=RULES.contains(attribute);
        if(!id&&!checked&&!rule||checked&&!(view instanceof RadioGroup)||rule&&!(view.getLayoutParams() instanceof RelativeLayout.LayoutParams))return false;
        if(id||checked||rule&&!attribute.contains("Parent")&&!attribute.startsWith("layout_center")&&!attribute.equals("layout_alignWithParentIfMissing")){
            int target=resolve(scope,reference,View.NO_ID);
            if(target==View.NO_ID&&!reference.equals("@null"))throw new IllegalArgumentException("Missing or ambiguous preview ID");
            if(checked&&target!=View.NO_ID){View child=((RadioGroup)view).findViewById(target);if(!(child instanceof RadioButton)||child.getParent()!=view)throw new IllegalArgumentException("checkedButton requires a direct RadioButton");}
        }else if(!reference.equals("true")&&!reference.equals("false"))throw new IllegalArgumentException("Expected boolean layout rule");
        WidgetPlugin.Values scoped=new WidgetPlugin.Values(){
            public com.termux.ide.plugin.api.ResourcePlugin.Snapshot snapshot(){return values.snapshot();}
            public boolean nativeLiterals(){return values.nativeLiterals();}
            public int identifier(String raw,int fallback){return id&&"@null".equals(raw)?View.NO_ID:resolve(scope,raw,fallback);}
            public float dimension(String raw){return values.dimension(raw);}
            public int gravity(String raw){return values.gravity(raw);}
        };
        return owner.applyIdentity(view,attribute,reference,scoped);
    }
    void clear(){table.newRound();entries.clear();}
}
