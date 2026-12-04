package com.termux.ui.ide;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.ColorDrawable;
import com.termux.ide.plugin.api.DrawablePlugin;
import com.termux.ide.plugin.api.LayoutArchivePlugin;
import com.termux.ide.plugin.api.WidgetPlugin;
import com.termux.ui.R;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import org.w3c.dom.*;

/** Actual host Android widgets; never reflects project classes or inflates untrusted runtime layouts. */
public final class IdeLayoutPreview {
    static final long DRAG_HOLD_MS = 250;
    public final LinkedHashSet<String> warnings=new LinkedHashSet<>();
    public int canvasColor=Color.WHITE;public boolean requiresDrawablePlugin,usesImageArchive;private final String selectedTheme;
    private Drawable canvasDrawable;
    private final DrawablePlugin drawablePlugin;
    private final com.termux.ide.plugin.api.LayoutArchivePlugin.Images images;
    private IdeLayoutTheme rootEnvironment;
    private final WidgetPlugin widgets;
    private final List<View> acquired=new ArrayList<>();
    private String primarySourcePath="layout/preview.xml";
    private WidgetPlugin.Ids identityIds,identityEngine;private IdePreviewIdReferences idReferences;private int identityGeneration;
    private final IdentityHashMap<IdeLayoutExpansion.Item,Identity> identities=new IdentityHashMap<>();
    private final IdentityHashMap<Element,Integer> elementIds=new IdentityHashMap<>();
    private static final class Identity {
        final String scope,children,name,reference;final int id;final boolean named;
        Identity(String scope,String name,int id,boolean named){this.named=named;this.scope=scope;this.children=scope+"/children";this.name=name;this.reference="@id/"+name;this.id=id;}
    }
    private String localId(String raw){return idReferences.name(raw);}
    private void prepareIdentities(IdeLayoutExpansion.Item root){
        identityEngine=widgets==null?null:widgets.ids();identityIds=identityEngine;idReferences=new IdePreviewIdReferences(images,identityIds);identityIds=idReferences.adapt(identityIds);identities.clear();elementIds.clear();if(identityIds==null)return;
        String prefix="render"+(++identityGeneration)+"/";List<IdeLayoutExpansion.Item> nodes=new ArrayList<>();collectIdentityItems(root,nodes);
        for(int i=0;i<nodes.size();i++){
            IdeLayoutExpansion.Item item=nodes.get(i);String name=idReferences.widgetName(item);boolean named=name!=null;if(name==null)name="__view";String scope=prefix+i;
            Identity identity=new Identity(scope,name,identityIds.allocate(scope,name),named);identities.put(item,identity);elementIds.put(item.layout,identity.id);
        }
        for(IdeLayoutExpansion.Item item:nodes){
            Map<String,List<IdeLayoutExpansion.Item>> named=new LinkedHashMap<>();
            for(IdeLayoutExpansion.Item child:item.children){Identity childId=identities.get(child);String name=childId.named?childId.name:null;if(name!=null)named.computeIfAbsent(name,key->new ArrayList<>()).add(child);}
            for(Map.Entry<String,List<IdeLayoutExpansion.Item>> entry:named.entrySet()){if(entry.getValue().size()==1)identityIds.bind(identities.get(item).children,entry.getKey(),identities.get(entry.getValue().get(0)).id);else warn("id/"+entry.getKey()+" (duplicate)");}
        }
    }
    private static void collectIdentityItems(IdeLayoutExpansion.Item item,List<IdeLayoutExpansion.Item> out){out.add(item);for(IdeLayoutExpansion.Item child:item.children)collectIdentityItems(child,out);}
    private WidgetPlugin.Values layoutValues(){return new WidgetPlugin.Values(){public com.termux.ide.plugin.api.ResourcePlugin.Snapshot snapshot(){return snapshot.styles.originalValues;}public boolean nativeLiterals(){return true;}public float dimension(String raw){return dimensionFloat(raw,true);}public int gravity(String raw){return IdeLayoutPreview.this.gravity(raw,Gravity.TOP|Gravity.START);}};}

    private final Context context;private final Map<String,String> resources;private final IdeLayoutResources snapshot;
    private final Consumer<String> select;private final java.util.function.BiConsumer<String,View> drag;
    private final java.util.function.BiConsumer<String,Integer> drop;
    public IdeLayoutPreview(Context context,Map<String,String> resources,Consumer<String> select,
            java.util.function.BiConsumer<String,View> drag,java.util.function.BiConsumer<String,Integer> drop){this(context,new IdeLayoutResources(resources,Collections.emptyMap(),""),select,drag,drop);}
    public IdeLayoutPreview(Context context,IdeLayoutResources resources,Consumer<String> select,
            java.util.function.BiConsumer<String,View> drag,java.util.function.BiConsumer<String,Integer> drop){this(context,resources,resources.manifest.applicationTheme,select,drag,drop);}
    public IdeLayoutPreview(Context context,IdeLayoutResources resources,String selectedTheme,Consumer<String> select,
            java.util.function.BiConsumer<String,View> drag,java.util.function.BiConsumer<String,Integer> drop){this(context,resources,selectedTheme,null,select,drag,drop);}
    public IdeLayoutPreview(Context context,IdeLayoutResources resources,String selectedTheme,DrawablePlugin drawablePlugin,Consumer<String> select,
            java.util.function.BiConsumer<String,View> drag,java.util.function.BiConsumer<String,Integer> drop){this(context,resources,selectedTheme,drawablePlugin,null,select,drag,drop);}
    public IdeLayoutPreview(Context context,IdeLayoutResources resources,String selectedTheme,DrawablePlugin drawablePlugin,com.termux.ide.plugin.api.LayoutArchivePlugin.Images images,Consumer<String> select,
            java.util.function.BiConsumer<String,View> drag,java.util.function.BiConsumer<String,Integer> drop){this.drawablePlugin=drawablePlugin;this.images=images;this.widgets=drawablePlugin==null?null:drawablePlugin.widgets();this.selectedTheme=selectedTheme;this.context=previewContext(context);this.snapshot=resources;this.resources=resources.values;this.select=select;this.drag=drag;this.drop=drop;}
    static Context previewContext(Context base) {
        // The host deliberately disables RTL; only preview widgets opt into it.
        android.content.pm.ApplicationInfo info=new android.content.pm.ApplicationInfo(base.getApplicationInfo());
        info.flags|=android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL;
        return new android.content.ContextWrapper(base) {
            @Override public android.content.pm.ApplicationInfo getApplicationInfo(){return info;}
        };
    }
    public static Map<String,String> readResources(File project,File layout)throws Exception {
        return IdeLayoutStyles.read(project,layout).values;
    }
    public View render(IdeLayoutDocument model){
        primarySourcePath=model.sourcePath();acquired.clear();warnings.clear();requiresDrawablePlugin=snapshot.requiresResourcePlugin;usesImageArchive=false;canvasColor=Color.WHITE;if(snapshot.requiresResourcePlugin)warn(context.getString(R.string.ide_designer_qualifiers_needed));snapshot.warnings.forEach(this::warn);
        canvasDrawable=null;
        try{
            IdeLayoutExpansion expansion=new IdeLayoutExpansion(snapshot,selectedTheme,this::warn,nativeStyles(),drawablePlugin==null?null:drawablePlugin.xml(),widgets,images instanceof com.termux.ide.plugin.api.LayoutArchivePlugin.ThemedImages?(com.termux.ide.plugin.api.LayoutArchivePlugin.ThemedImages)images:null);
            rootEnvironment=expansion.theme;
            if(expansion.theme.nativeTheme!=null&&!selectedTheme.isEmpty()){
                try{
                    canvasDrawable=windowBackground(expansion.theme.nativeTheme.context());
                    if(canvasDrawable instanceof ColorDrawable)canvasColor=((ColorDrawable)canvasDrawable).getColor();
                }catch(IOException|RuntimeException error){warn("windowBackground ("+error.getMessage()+")");}
            }else if(expansion.theme.nativeTheme==null&&expansion.theme.has("android:windowBackground")){
                String background=expansion.theme.attribute("android:windowBackground");
                try{canvasColor=Color.parseColor(background);}catch(IllegalArgumentException error){warn(background+" (enable native window background preview)");}
            }
            Element source=drawablePlugin==null||drawablePlugin.xml()==null?model.element(""):drawablePlugin.xml().parse(model.sourcePath(),model.xml()).getDocumentElement();
            IdeLayoutExpansion.Item expanded=expansion.expand(source);prepareIdentities(expanded);
            com.termux.ide.plugin.api.LayoutInflaterPlugin inflater=drawablePlugin==null?null:drawablePlugin.inflater(widgets);
            View result=inflater==null?build(expanded,model.selected(),false,false,context.getResources().getConfiguration().getLayoutDirection()):inflate(inflater,expanded,model.selected());acquired.clear();return result;
        }catch(Exception|LinkageError error){
            for(View view:acquired)try{if(widgets!=null)widgets.release(view);}catch(RuntimeException cleanup){error.addSuppressed(cleanup);}
            acquired.clear();throw new IllegalArgumentException("Cannot expand layout preview",error);
        }
    }
    Drawable canvasBackground(){return canvasDrawable==null?new ColorDrawable(canvasColor):canvasDrawable;}

    static Drawable windowBackground(Context themed){
        android.content.res.TypedArray values=themed.getTheme().obtainStyledAttributes(new int[]{android.R.attr.windowBackground});
        try{return values.getDrawable(0);}finally{values.recycle();}
    }

    static void setCanvasBackground(View surface,Drawable background){
        surface.setBackground(background);
        surface.setPadding(0,0,0,0);
    }
    private boolean originalLoop;
    private static final class RenderState {
        final IdeLayoutExpansion.Item item;final View view;final String tag,selected;
        final boolean known,nativeLeaf,relativeParent,absoluteParent;
        boolean nativeConstructed;Set<String> widgetAttributes;IdeRelativeLayoutRules relative;
        Map<View,int[]> nativeRelativeRules;
        final IdentityHashMap<View,Integer> sourceIndices=new IdentityHashMap<>();
        RenderState(IdeLayoutExpansion.Item item,View view,String tag,String selected,boolean known,boolean relativeParent,boolean absoluteParent){
            this.item=item;this.view=view;this.tag=tag;this.selected=selected;this.known=known;this.relativeParent=relativeParent;this.absoluteParent=absoluteParent;
            nativeLeaf=tag.equals("NumberPicker")||tag.equals("CalendarView");
        }
        boolean children(){return view instanceof ViewGroup&&!(view instanceof AdapterView)&&!nativeLeaf;}
    }
    private RenderState createState(IdeLayoutExpansion.Item item,String selected,boolean relativeParent,boolean absoluteParent){
        Element element=item.element;String path=item.path;Context context=widgetContext(item);
        String tag=IdeLayoutDocument.shortTag(element.getTagName());View view;
        if(Boolean.TRUE.equals(element.getUserData("ide.textAppearance"))){usesImageArchive=true;if(images==null)requiresDrawablePlugin=true;}
        boolean known=(element.getNamespaceURI()==null||element.getNamespaceURI().isEmpty())&&IdeLayoutDocument.WIDGETS.contains(tag)&&!tag.equals("include");
        if(known&&item.environment!=null&&item.environment.nativeTheme!=null&&item.environment.nativeTheme.hasWidgetResources()){
            try{view=item.environment.nativeTheme.widget(item.nativeOwner,tag,item.nativeAttributes);RenderState state=new RenderState(item,view,tag,selected,true,relativeParent,absoluteParent);state.nativeConstructed=true;usesImageArchive=true;return state;}
            catch(IOException invalid){throw new IllegalArgumentException("Cannot construct selected widget",invalid);}
        }
        if(Arrays.asList("ImageView","ImageButton","QuickContactBadge").contains(tag)){
            String source=value(element,"src");
            if(source.startsWith("@android:drawable/")||source.startsWith("@android:mipmap/")||snapshot.nativeImages.contains(source)){
                usesImageArchive=true;if(images==null)requiresDrawablePlugin=true;
            }
        }
        if(!known){LinearLayout fallback=new LinearLayout(context);fallback.setOrientation(LinearLayout.VERTICAL);TextView label=new TextView(context);label.setText("["+element.getTagName()+"]");fallback.addView(label);view=fallback;warn("<"+element.getTagName()+">");}
        else switch(tag){
            case "LinearLayout":LinearLayout linear=new LinearLayout(context);linear.setOrientation("vertical".equals(value(element,"orientation"))?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);view=linear;break;
            case "NumberPicker":case "CalendarView":view=pluginWidget(context,tag,element.getAttribute("style"));break;
            case "WebView":case "AbsoluteLayout":case "AnalogClock":case "GestureOverlayView":case "SurfaceView":case "TextureView":case "VideoView":case "QuickContactBadge":case "Chronometer":case "TextClock":case "DigitalClock":case "Spinner":case "ListView":case "GridView":case "GridLayout":case "RadioGroup":case "ToggleButton":case "RatingBar":case "AutoCompleteTextView":case "MultiAutoCompleteTextView":case "CheckedTextView":case "ImageButton":case "ViewAnimator":case "ViewSwitcher":case "TextSwitcher":case "ImageSwitcher":case "ViewFlipper":view=pluginWidget(context,tag);break;
            case "FrameLayout":view=new FrameLayout(context);break;
            case "RelativeLayout":view=new RelativeLayout(context);break;
            case "ScrollView":view=new ScrollView(context);break;
            case "HorizontalScrollView":view=new HorizontalScrollView(context);break;
            case "TextView":view=new TextView(context);break;case "Button":view=new Button(context);break;
            case "EditText":view=new EditText(context);view.setFocusable(false);view.setFocusableInTouchMode(false);break;
            case "CheckBox":view=new CheckBox(context);break;case "RadioButton":view=new RadioButton(context);break;case "Switch":view=new Switch(context);break;
            case "ImageView":view=new ImageView(context);((ImageView)view).setImageResource(android.R.drawable.ic_menu_gallery);break;
            case "ProgressBar":case "SeekBar":view=IdeLayoutProgress.create(context,tag,element.getAttribute("style"));break;
            case "Space":view=new Space(context);break;default:view=new View(context);
        }
        return new RenderState(item,view,tag,selected,known,relativeParent,absoluteParent);
    }
    private void prepareState(RenderState state,int inheritedDirection){
        IdeLayoutExpansion.Item item=state.item;Element element=item.element;String path=item.path,tag=state.tag,selected=state.selected;View view=state.view;boolean known=state.known,nativeLeaf=state.nativeLeaf,relativeParent=state.relativeParent,absoluteParent=state.absoluteParent;
        if((known||originalLoop||identityIds!=null)&&widgets!=null){
            String resource=item.sourceResource.isEmpty()?snapshot.currentLayout:item.sourceResource;
            String sourcePath=resource.isEmpty()||resource.equals(snapshot.currentLayout)?primarySourcePath:"layout/"+resource.substring(resource.indexOf('/')+1)+".xml";
            boolean bound=state.nativeConstructed&&widgets instanceof com.termux.ide.plugin.api.WidgetPlugin.NativeDefaults?((com.termux.ide.plugin.api.WidgetPlugin.NativeDefaults)widgets).bindNativeModel(view,sourcePath,resource,element):widgets.bindModel(view,sourcePath,resource,element);
            if(bound){
                if(!acquired.contains(view))acquired.add(view);
                view.setTag(R.id.ide_designer_widget_models,widgets);
            }
        }
        if(view instanceof RadioButton&&!state.nativeConstructed&&!element.hasAttributeNS(IdeLayoutDocument.ANDROID,"checked"))((RadioButton)view).setChecked(false);
        if(identityIds!=null){
            Identity identity=identities.get(item);if(identity==null)throw new IllegalStateException("Missing preview identity");
            String raw=a(element,"id");if(!(state.nativeConstructed&&idReferences.hasLinkedResources())&&!raw.isEmpty()&&localId(raw)==null&&!raw.equals("@null"))warn("id="+raw);
            if(!identityEngine.apply(view,"id",identity.reference,identity.scope,layoutValues()))throw new IllegalStateException("Original ID handler unavailable");
        }
        if(tag.equals("WebView"))warn("<WebView> blank SDK viewport; project pages and navigation are unavailable in preview");
        if(view instanceof android.widget.QuickContactBadge)view.setOnClickListener(null);
        if(tag.equals("SurfaceView")||tag.equals("TextureView")||tag.equals("VideoView"))warn("<"+tag+"> SDK surface only; project rendering and video playback are unavailable in preview");
        if(view instanceof EditText){view.setFocusable(false);view.setFocusableInTouchMode(false);view.setSaveEnabled(false);}
        String direction=value(element,"layoutDirection");
        if(!state.nativeConstructed&&!direction.isEmpty())switch(direction){case "ltr":view.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);break;case "rtl":view.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);break;case "inherit":view.setLayoutDirection(View.LAYOUT_DIRECTION_INHERIT);break;case "locale":view.setLayoutDirection(View.LAYOUT_DIRECTION_LOCALE);break;default:warn("layoutDirection="+direction);}
        // The editable snapshot is rebuilt on configuration/XML changes. Resolve inherited
        // direction before optional SDK handlers, while children are still detached.
        if(!state.nativeConstructed&&(direction.isEmpty()||direction.equals("inherit")))view.setLayoutDirection(inheritedDirection);
        view.setTag(path);view.setContentDescription(element.getTagName()+" "+a(element,"id"));
        String background=state.nativeConstructed?"":value(element,"background");if(!background.isEmpty()&&!tag.equals("TextureView")){
            Drawable image=drawable(background,item);if(image!=null||background.equals("@null"))view.setBackground(image);
        }
        android.graphics.Rect paddingDefaults=new android.graphics.Rect();
        if(item.environment!=null&&item.environment.nativeTheme!=null||view instanceof ProgressBar||view instanceof EditText||view instanceof ImageButton||view instanceof CheckedTextView||view instanceof AdapterView||nativeLeaf)paddingDefaults.set(view.getPaddingLeft(),view.getPaddingTop(),view.getPaddingRight(),view.getPaddingBottom());
        if(!state.nativeConstructed&&!background.isEmpty()&&view.getBackground()!=null)view.getBackground().getPadding(paddingDefaults);
        int padding=dimension(a(element,"padding"),-1,false);
        if(!state.nativeConstructed){
        if(view instanceof ProgressBar)progressPadding(view,element,paddingDefaults,padding);
        else if(!(view instanceof AdapterView)&&!nativeLeaf||padding>=0||!a(element,"paddingLeft").isEmpty()||!a(element,"paddingTop").isEmpty()||!a(element,"paddingRight").isEmpty()||!a(element,"paddingBottom").isEmpty())view.setPadding(dimension(a(element,"paddingLeft"),padding>=0?padding:paddingDefaults.left,false),dimension(a(element,"paddingTop"),padding>=0?padding:paddingDefaults.top,false),dimension(a(element,"paddingRight"),padding>=0?padding:paddingDefaults.right,false),dimension(a(element,"paddingBottom"),padding>=0?padding:paddingDefaults.bottom,false));
        }
        if(!state.nativeConstructed&&view instanceof ImageView){
            ImageView image=(ImageView)view;String source=value(element,"src");
            if(!source.isEmpty()){Drawable content=drawable(source,item);if(content!=null||source.equals("@null"))image.setImageDrawable(content);}
            String adjust=value(element,"adjustViewBounds");if(!adjust.isEmpty()){if(adjust.equals("true")||adjust.equals("false"))image.setAdjustViewBounds(Boolean.parseBoolean(adjust));else warn("adjustViewBounds="+adjust);}
            String scale=value(element,"scaleType");
            List<String> scales=Arrays.asList("matrix","fitXY","fitStart","fitCenter","fitEnd","center","centerCrop","centerInside");
            if(!scale.isEmpty()){int at=scales.indexOf(scale);if(at<0&&scale.matches("[0-7]"))at=Integer.parseInt(scale);if(at>=0)image.setScaleType(ImageView.ScaleType.values()[at]);else warn("scaleType="+scale);}
        }
        if(!state.nativeConstructed&&view instanceof TextView)text((TextView)view,element,item);
        if(!state.nativeConstructed&&view instanceof CheckedTextView){CheckedTextView checked=(CheckedTextView)view;String mark=value(element,"checkMark");if(!mark.isEmpty()){Drawable image=drawable(mark,item);if(image!=null||mark.equals("@null"))checked.setCheckMarkDrawable(image);}checked.setChecked("true".equals(value(element,"checked")));}
        if(!state.nativeConstructed&&view instanceof CompoundButton&&(element.hasAttributeNS(IdeLayoutDocument.ANDROID,"checked")||view.getTag(R.id.ide_designer_widget_models)==null))((CompoundButton)view).setChecked("true".equals(value(element,"checked")));
        if(!state.nativeConstructed&&view instanceof ProgressBar)IdeLayoutProgress.apply((ProgressBar)view,element,raw->drawable(value(raw),item),raw->dimension(raw,0,false),raw->dimension(raw,0,false,true),this::warn);
        if(!state.nativeConstructed&&view instanceof LinearLayout&&(!nativeLeaf||!a(element,"gravity").isEmpty()))((LinearLayout)view).setGravity(gravity(a(element,"gravity"),Gravity.START|Gravity.TOP));
        if(!state.nativeConstructed&&view instanceof RelativeLayout)((RelativeLayout)view).setGravity(gravity(a(element,"gravity"),Gravity.START|Gravity.TOP));
        if(state.nativeConstructed&&item.includeEnvironment!=null&&images instanceof LayoutArchivePlugin.PackageWidgetResources){
            String owner=item.nativeLayoutOwner.isEmpty()?snapshot.styles.namespace:item.nativeLayoutOwner;
            try{
                int visibility=item.includeEnvironment.nativeTheme.includeVisibility(owner.isEmpty()?LayoutArchivePlugin.PACKAGE:owner,item.nativeLayoutAttributes);
                if(visibility>=0)view.setVisibility(visibility);
            }catch(IOException invalid){warn(invalid.getMessage());}
        }else if(!state.nativeConstructed&&("gone".equals(value(element,"visibility"))||"invisible".equals(value(element,"visibility")))){
            view.setAlpha(.35f);warn("visibility="+a(element,"visibility"));
        }
        Set<String> widgetAttributes=applyWidgets(state,false);
        if(view instanceof TextView&&widgetAttributes.contains("autoLink")){view.setFocusable(false);view.setFocusableInTouchMode(false);view.setSaveEnabled(false);}
        if(item.ownerRoot&&path.equals(selected)){
            GradientDrawable outline=new GradientDrawable();
            outline.setColor(Color.TRANSPARENT);outline.setStroke(dp(2),0xff1976d2);
            if(view.getForeground()==null)view.setForeground(outline);
            else{
                // Keep the authored foreground and its SDK padding/gravity intact.
                view.getOverlay().add(outline);
                view.addOnLayoutChangeListener((v,left,top,right,bottom,oldLeft,oldTop,oldRight,oldBottom)->
                    outline.setBounds(0,0,right-left,bottom-top));
            }
        }
        view.setOnTouchListener(new View.OnTouchListener(){float x,y;long time;boolean dragging;public boolean onTouch(View v,android.view.MotionEvent event){
            if(event.getActionMasked()==MotionEvent.ACTION_DOWN){x=event.getX();y=event.getY();time=event.getEventTime();dragging=false;return true;}
            if(event.getActionMasked()==MotionEvent.ACTION_MOVE&&!dragging&&item.ownerRoot&&(!path.isEmpty())&&(event.getEventTime()-time>DRAG_HOLD_MS||Math.abs(event.getX()-x)+Math.abs(event.getY()-y)>dp(18))){dragging=true;drag.accept(path,v);return true;}
            if(event.getActionMasked()==MotionEvent.ACTION_UP&&!dragging){select.accept(path);if(!nativeLeaf)v.performClick();}return true;
        }});
        if(nativeLeaf){freezeNativeLeaf(view);if(!item.children.isEmpty())warn("<"+tag+"> generated SDK children are not XML children");}
        if(view instanceof AdapterView){view.setFocusable(false);view.setFocusableInTouchMode(false);view.setSaveEnabled(false);((ViewGroup)view).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);if(!item.children.isEmpty())warn("<"+tag+"> children require an Adapter");}
        state.widgetAttributes=widgetAttributes;
        if(state.children()){
            ViewGroup group=(ViewGroup)view;
            if(group instanceof RelativeLayout){
                if(state.nativeConstructed&&idReferences.hasLinkedResources())state.nativeRelativeRules=new IdentityHashMap<>();
                else{
                    List<Element> elements=new ArrayList<>();for(IdeLayoutExpansion.Item child:item.children)elements.add(child.layout);
                    state.relative=identityIds==null?new IdeRelativeLayoutRules(elements,this::value,this::warn):new IdeRelativeLayoutRules(elements,this::value,this::warn,childElement->elementIds.get(childElement),identityIds,identities.get(item).children,idReferences::reference,childElement->{Integer id=elementIds.get(childElement);return id==null?null:idReferences.nameForId(id);});
                }
            }
            IdentityHashMap<View,Integer> sourceIndices=state.sourceIndices;
            if(item.editable&&known&&IdeLayoutDocument.container(tag))view.setOnDragListener((v,event)->{
                if(event.getAction()==DragEvent.ACTION_DRAG_STARTED)return event.getLocalState() instanceof String;
                if (event.getAction() == DragEvent.ACTION_DROP) {
                    boolean horizontal = group instanceof LinearLayout
                        && ((LinearLayout) group).getOrientation() == LinearLayout.HORIZONTAL;
                    boolean rtl = horizontal && group.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
                    float at = horizontal ? event.getX() : event.getY();
                    int index = 0;
                    for (int i = 0; i < group.getChildCount(); i++) {
                        View child = group.getChildAt(i);
                        Integer sourceIndex = sourceIndices.get(child);
                        if (sourceIndex == null) continue;
                        float middle = horizontal ? (child.getLeft()+child.getRight())/2f : (child.getTop()+child.getBottom())/2f;
                        if (rtl ? at < middle : at > middle) index = Math.max(index, sourceIndex + 1);
                    }
                    drop.accept(path, index);
                }
                return true;
            });
        }else if(!item.children.isEmpty())warn("<"+tag+"> children");
    }
    private ViewGroup.LayoutParams parameters(RenderState state,IdeLayoutExpansion.Item childItem,View widget){
        ViewGroup group=(ViewGroup)state.view;View view=group;String tag=state.tag;Element child=childItem.layout;IdeRelativeLayoutRules relative=state.relative;
        if((view instanceof ScrollView||view instanceof HorizontalScrollView)&&group.getChildCount()>0){warn("<"+tag+"> children > 1");return null;}
        if(group instanceof ViewSwitcher&&group.getChildCount()>=2){warn("<"+tag+"> children > 2");return null;}
        if(group instanceof TextSwitcher&&!(widget instanceof TextView)||group instanceof ImageSwitcher&&!(widget instanceof ImageView)){warn("<"+tag+"> incompatible child <"+child.getTagName()+">");return null;}
        if(state.nativeConstructed&&images instanceof com.termux.ide.plugin.api.LayoutArchivePlugin.LayoutParameters){
            com.termux.ide.plugin.api.LayoutArchivePlugin.LayoutParameters engine=(com.termux.ide.plugin.api.LayoutArchivePlugin.LayoutParameters)images;
            try{
                ViewGroup.LayoutParams params;
                try{params=nativeParameters(engine,childItem.nativeLayoutOwner,group,childItem.nativeLayoutAttributes);}
                catch(IOException invalid){if(childItem.nativeLayoutFallback==null)throw invalid;params=nativeParameters(engine,childItem.nativeOwner,group,childItem.nativeLayoutFallback);}
                if(relative!=null&&identityIds==null)widget.setId(relative.id(child));
                if(group instanceof RadioGroup&&widget instanceof RadioButton&&widget.getId()==View.NO_ID)widget.setId(View.generateViewId());
                if(relative!=null&&identityIds!=null){widget.setLayoutParams(params);relative.applyOriginal(widget,child,layoutValues());}
                if(state.nativeRelativeRules!=null)state.nativeRelativeRules.put(widget,((RelativeLayout.LayoutParams)params).getRules().clone());
                state.sourceIndices.put(widget,childItem.sourceIndex);return params;
            }catch(IOException invalid){throw new IllegalArgumentException("Cannot read native parent layout parameters",invalid);}
        }
        int width=dimension(a(child,"layout_width"),ViewGroup.LayoutParams.WRAP_CONTENT,true),height=dimension(a(child,"layout_height"),ViewGroup.LayoutParams.WRAP_CONTENT,true);
        ViewGroup.MarginLayoutParams params=group instanceof LinearLayout?new LinearLayout.LayoutParams(width,height):relative!=null?relative.params(child,width,height):new FrameLayout.LayoutParams(width,height);
        if(relative!=null&&identityIds==null)widget.setId(relative.id(child));
        // RadioGroup reads checked/ID before its hierarchy callback generates missing IDs.
        if(group instanceof RadioGroup&&widget instanceof RadioButton&&widget.getId()==View.NO_ID)widget.setId(View.generateViewId());
        int margin=dimension(a(child,"layout_margin"),0,false);params.setMargins(dimension(a(child,"layout_marginLeft"),margin,false),dimension(a(child,"layout_marginTop"),margin,false),dimension(a(child,"layout_marginRight"),margin,false),dimension(a(child,"layout_marginBottom"),margin,false));
        if(!a(child,"layout_marginStart").isEmpty())params.setMarginStart(dimension(a(child,"layout_marginStart"),margin,false));
        if(!a(child,"layout_marginEnd").isEmpty())params.setMarginEnd(dimension(a(child,"layout_marginEnd"),margin,false));
        if(params instanceof LinearLayout.LayoutParams){try{float weight=Float.parseFloat(value(child,"layout_weight"));if(Float.isFinite(weight)&&weight>=0&&weight<=100)((LinearLayout.LayoutParams)params).weight=weight;}catch(Exception ignored){}((LinearLayout.LayoutParams)params).gravity=gravity(a(child,"layout_gravity"),-1);}
        else if(params instanceof FrameLayout.LayoutParams)((FrameLayout.LayoutParams)params).gravity=gravity(a(child,"layout_gravity"),Gravity.TOP|Gravity.START);
        if(group instanceof GridLayout){GridLayout g=(GridLayout)group;if(g.getRowCount()>0&&g.getColumnCount()>0&&g.getChildCount()>=(long)g.getRowCount()*g.getColumnCount()){warn("<GridLayout> children exceed rowCount × columnCount");return null;}GridLayout.LayoutParams grid=new GridLayout.LayoutParams();grid.width=params.width;grid.height=params.height;if(params instanceof ViewGroup.MarginLayoutParams){ViewGroup.MarginLayoutParams margins=(ViewGroup.MarginLayoutParams)params;grid.setMargins(margins.leftMargin,margins.topMargin,margins.rightMargin,margins.bottomMargin);if(margins.isMarginRelative()){grid.setMarginStart(margins.getMarginStart());grid.setMarginEnd(margins.getMarginEnd());}}params=grid;}
        ViewGroup.LayoutParams finalParams=params;
        if(group instanceof AbsoluteLayout)finalParams=new AbsoluteLayout.LayoutParams(width,height,dimension(a(child,"layout_x"),0,false),dimension(a(child,"layout_y"),0,false));
        if(relative!=null&&identityIds!=null){widget.setLayoutParams(finalParams);relative.applyOriginal(widget,child,layoutValues());}
        state.sourceIndices.put(widget,childItem.sourceIndex);
        return finalParams;
    }
    private static ViewGroup.LayoutParams nativeParameters(com.termux.ide.plugin.api.LayoutArchivePlugin.LayoutParameters engine,
            String owner,ViewGroup parent,Map<String,String> attributes)throws IOException{
        if(engine instanceof com.termux.ide.plugin.api.LayoutArchivePlugin.PackageWidgetResources)
            return ((com.termux.ide.plugin.api.LayoutArchivePlugin.PackageWidgetResources)engine).parameters(owner,parent,attributes);
        return engine.parameters(parent,attributes);
    }
    private void finishState(RenderState state){
        IdeLayoutExpansion.Item item=state.item;Element element=item.element;String path=item.path,tag=state.tag,selected=state.selected;View view=state.view;boolean known=state.known,nativeLeaf=state.nativeLeaf,relativeParent=state.relativeParent,absoluteParent=state.absoluteParent;
        if(state.nativeRelativeRules!=null)IdeRelativeLayoutRules.protectNative((RelativeLayout)view,state.nativeRelativeRules,this::warn);
        Set<String> widgetAttributes=state.widgetAttributes;
        widgetAttributes.addAll(applyWidgets(state,true));
        Set<String> supported=new HashSet<>(Arrays.asList("id","layout_width","layout_height","orientation","text","hint","textSize","textStyle","textColor","textColorHint","fontFamily","typeface","textAllCaps","letterSpacing","background","padding","paddingLeft","paddingTop","paddingRight","paddingBottom","layout_margin","layout_marginLeft","layout_marginTop","layout_marginRight","layout_marginBottom","layout_weight","gravity","layout_gravity","checked","visibility","contentDescription","layoutDirection","layout_marginStart","layout_marginEnd"));
        supported.addAll(widgetAttributes);
        if(tag.equals("TextureView")){supported.remove("background");supported.remove("foreground");}
        if(absoluteParent){supported.addAll(Arrays.asList("layout_x","layout_y"));supported.removeAll(Arrays.asList("layout_margin","layout_marginLeft","layout_marginTop","layout_marginRight","layout_marginBottom","layout_marginStart","layout_marginEnd","layout_weight","layout_gravity"));}
        if(relativeParent)supported.addAll(IdeRelativeLayoutRules.attributes());
        if(state.nativeConstructed){
            supported.addAll(Arrays.asList("paddingStart","paddingEnd","paddingHorizontal","paddingVertical"));
            if(!(view instanceof TextureView))supported.addAll(Arrays.asList("foreground","foregroundGravity"));
            if(view instanceof LinearLayout)supported.addAll(Arrays.asList("divider","dividerPadding","showDividers"));
            if(view instanceof TextView)supported.addAll(IdeLayoutWidgets.SDK_TEXT_APPEARANCE);
            if(view instanceof ImageView)supported.addAll(IdeLayoutWidgets.SDK_IMAGE_TINT);
            if(view instanceof CheckedTextView)supported.addAll(IdeLayoutWidgets.SDK_CHECK_MARK_TINT);
            if(view.getParent() instanceof GridLayout&&images instanceof com.termux.ide.plugin.api.LayoutArchivePlugin.LayoutParameters)supported.addAll(Arrays.asList("layout_row","layout_rowSpan","layout_rowWeight","layout_column","layout_columnSpan","layout_columnWeight"));
        }
        if(view instanceof TextView)supported.add("textAppearance");
        if(view instanceof ImageView)supported.addAll(Arrays.asList("src","scaleType","adjustViewBounds"));
        if(view instanceof CheckedTextView)supported.add("checkMark");
        if(view instanceof ProgressBar){supported.addAll(IdeLayoutProgress.ATTRIBUTES);if(view instanceof SeekBar)supported.addAll(IdeLayoutProgress.SEEK_ATTRIBUTES);}
        for(Element attributes:Arrays.asList(element,item.layout)){
            NamedNodeMap attrs=attributes.getAttributes();for(int i=0;i<attrs.getLength();i++){Node attr=attrs.item(i);if("http://www.w3.org/2000/xmlns/".equals(attr.getNamespaceURI())||IdeLayoutActivity.TOOLS.equals(attr.getNamespaceURI())&&"context".equals(attr.getLocalName()))continue;if(attr.getNodeName().equals("style")&&(state.nativeConstructed||IdeLayoutProgress.accepts(tag,attr.getNodeValue())||widgets!=null&&Arrays.asList(widgets.styles(tag)).contains(attr.getNodeValue())))continue;if(!IdeLayoutDocument.ANDROID.equals(attr.getNamespaceURI())||!supported.contains(attr.getLocalName()))warn(attr.getNodeName());}
        }
    }
    /** Compatibility path when the optional original inflater is absent. */
    private View build(IdeLayoutExpansion.Item item,String selected,boolean relativeParent,boolean absoluteParent,int inheritedDirection){
        RenderState state=createState(item,selected,relativeParent,absoluteParent);prepareState(state,inheritedDirection);
        if(state.children())for(IdeLayoutExpansion.Item child:item.children){
            View view=build(child,selected,state.view instanceof RelativeLayout,state.view instanceof AbsoluteLayout,state.view.getLayoutDirection());
            ViewGroup.LayoutParams params=parameters(state,child,view);
            if(params==null){discard(view);continue;}
            ViewGroup group=(ViewGroup)state.view;
            if(widgets==null||!widgets.attachModel(group,view,params))group.addView(view,params);
        }
        finishState(state);return state.view;
    }
    private View inflate(com.termux.ide.plugin.api.LayoutInflaterPlugin engine,IdeLayoutExpansion.Item item,String selected)throws IOException {
        IdentityHashMap<com.termux.ide.plugin.api.LayoutInflaterPlugin.Node,IdeLayoutExpansion.Item> items=new IdentityHashMap<>();
        int protocol=engine.resourcesProtocol();if(protocol!=0&&protocol!=1)throw new IOException("Unsupported inflater resource protocol");
        com.termux.ide.plugin.api.LayoutInflaterPlugin.Node root=inflaterNode(item,items,protocol==1);
        IdentityHashMap<com.termux.ide.plugin.api.LayoutInflaterPlugin.Node,RenderState> states=new IdentityHashMap<>();
        IdentityHashMap<View,RenderState> views=new IdentityHashMap<>();originalLoop=true;
        try{return engine.inflate(widgetContext(item),root,new com.termux.ide.plugin.api.LayoutInflaterPlugin.NativeDefaults(){
            public boolean nativeDefaults(com.termux.ide.plugin.api.LayoutInflaterPlugin.Node node){return states.get(node).nativeConstructed;}

            public View create(com.termux.ide.plugin.api.LayoutInflaterPlugin.Node node,ViewGroup parent){
                RenderState state=createState(items.get(node),selected,parent instanceof RelativeLayout&&views.containsKey(parent),parent instanceof AbsoluteLayout&&views.containsKey(parent));states.put(node,state);views.put(state.view,state);return state.view;
            }
            public void prepare(com.termux.ide.plugin.api.LayoutInflaterPlugin.Node node,View view){
                int direction=view.getParent() instanceof View?((View)view.getParent()).getLayoutDirection():context.getResources().getConfiguration().getLayoutDirection();
                // The original loop attaches after prepare; use the explicit parent state.
                com.termux.ide.plugin.api.LayoutInflaterPlugin.Node parent=parents.get(node);
                if(parent!=null)direction=states.get(parent).view.getLayoutDirection();prepareState(states.get(node),direction);
            }
            public ViewGroup.LayoutParams parameters(com.termux.ide.plugin.api.LayoutInflaterPlugin.Node parent,ViewGroup group,com.termux.ide.plugin.api.LayoutInflaterPlugin.Node node,View view){
                if(parent==null)return new FrameLayout.LayoutParams(-1,-1);
                RenderState state=states.get(parent);return state.children()?IdeLayoutPreview.this.parameters(state,items.get(node),view):null;
            }
            public void finish(com.termux.ide.plugin.api.LayoutInflaterPlugin.Node node,View view){finishState(states.get(node));}
            public void discarded(com.termux.ide.plugin.api.LayoutInflaterPlugin.Node node,View view){acquired.remove(view);states.remove(node);views.remove(view);}
            private final IdentityHashMap<com.termux.ide.plugin.api.LayoutInflaterPlugin.Node,com.termux.ide.plugin.api.LayoutInflaterPlugin.Node> parents=parentNodes(root);
        });}finally{originalLoop=false;}
    }
    private com.termux.ide.plugin.api.LayoutInflaterPlugin.Node inflaterNode(IdeLayoutExpansion.Item item,IdentityHashMap<com.termux.ide.plugin.api.LayoutInflaterPlugin.Node,IdeLayoutExpansion.Item> items,boolean boundaries){
        Element element=item.element;String tag=IdeLayoutDocument.shortTag(element.getTagName());
        List<com.termux.ide.plugin.api.LayoutInflaterPlugin.Node> children=new ArrayList<>();
        if(!Arrays.asList("NumberPicker","CalendarView","Spinner","ListView","GridView").contains(tag)){
            if(!boundaries||item.parts.isEmpty())for(IdeLayoutExpansion.Item child:item.children)children.add(inflaterNode(child,items,boundaries));
            else for(IdeLayoutExpansion.Part part:item.parts)children.add(inflaterPart(part,items));
        }
        String resource=item.sourceResource.isEmpty()?snapshot.currentLayout:item.sourceResource;
        String path=resource.isEmpty()||resource.equals(snapshot.currentLayout)?primarySourcePath:"layout/"+resource.substring(resource.indexOf('/')+1)+".xml";
        boolean platform=(element.getNamespaceURI()==null||element.getNamespaceURI().isEmpty())&&IdeLayoutDocument.WIDGETS.contains(tag)&&!tag.equals("include");
        com.termux.ide.plugin.api.LayoutInflaterPlugin.Node node=new com.termux.ide.plugin.api.LayoutInflaterPlugin.Node(element,path,resource,platform,children);items.put(node,item);return node;
    }
    private com.termux.ide.plugin.api.LayoutInflaterPlugin.Node inflaterPart(IdeLayoutExpansion.Part part,IdentityHashMap<com.termux.ide.plugin.api.LayoutInflaterPlugin.Node,IdeLayoutExpansion.Item> items){
        if(part.kind==IdeLayoutExpansion.Part.VIEW)return inflaterNode(part.item,items,true);
        List<com.termux.ide.plugin.api.LayoutInflaterPlugin.Node> children=new ArrayList<>();for(IdeLayoutExpansion.Part child:part.children)children.add(inflaterPart(child,items));
        String source=part.resource.isEmpty()||part.resource.equals(snapshot.currentLayout)?primarySourcePath:"layout/"+part.resource.substring(part.resource.indexOf('/')+1)+".xml";
        return new com.termux.ide.plugin.api.LayoutInflaterPlugin.Node(part.element,source,part.resource,false,children,part.kind);
    }
    private static IdentityHashMap<com.termux.ide.plugin.api.LayoutInflaterPlugin.Node,com.termux.ide.plugin.api.LayoutInflaterPlugin.Node> parentNodes(com.termux.ide.plugin.api.LayoutInflaterPlugin.Node root){
        IdentityHashMap<com.termux.ide.plugin.api.LayoutInflaterPlugin.Node,com.termux.ide.plugin.api.LayoutInflaterPlugin.Node> result=new IdentityHashMap<>();collectParents(root,null,result);return result;
    }
    private static void collectParents(com.termux.ide.plugin.api.LayoutInflaterPlugin.Node node,com.termux.ide.plugin.api.LayoutInflaterPlugin.Node parent,IdentityHashMap<com.termux.ide.plugin.api.LayoutInflaterPlugin.Node,com.termux.ide.plugin.api.LayoutInflaterPlugin.Node> result){
        com.termux.ide.plugin.api.LayoutInflaterPlugin.Node next=parent;
        if(node.kind==com.termux.ide.plugin.api.LayoutInflaterPlugin.Node.VIEW){if(parent!=null)result.put(node,parent);next=node;}
        for(com.termux.ide.plugin.api.LayoutInflaterPlugin.Node child:node.children)collectParents(child,next,result);
    }
    private Map<String,Set<String>> nativeStyles(){
        Map<String,Set<String>> result=new LinkedHashMap<>();if(widgets==null)return result;int count=0;
        for(String tag:IdeLayoutDocument.WIDGETS){String[] names=widgets.styles(tag);if(names==null||names.length>16)continue;
            Set<String> accepted=new LinkedHashSet<>();for(String name:names)if(name!=null&&name.length()<=256&&name.matches("@android:style/[A-Za-z0-9_.]+")&&count++<32)accepted.add(name);
            if(!accepted.isEmpty())result.put(tag,accepted);
        }return result;
    }
    private static void freezeNativeLeaf(View view){
        view.setFocusable(false);view.setFocusableInTouchMode(false);view.setSaveEnabled(false);view.setSaveFromParentEnabled(false);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;group.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);for(int i=0;i<group.getChildCount();i++)freezeNativeLeaf(group.getChildAt(i));}
    }
    /** UI thread: detach roots before optional engines dispose their native resources. */
    static void clear(ViewGroup owner,DrawablePlugin plugin){
        List<View> roots=new ArrayList<>();for(int i=0;i<owner.getChildCount();i++)roots.add(owner.getChildAt(i));owner.removeAllViews();
        WidgetPlugin engine=plugin==null?null:plugin.widgets();
        RuntimeException failure=null;for(View root:roots)try{
            Set<WidgetPlugin> owners=Collections.newSetFromMap(new IdentityHashMap<>());collectModelOwners(root,owners);
            if(owners.isEmpty()&&engine!=null)owners.add(engine);
            for(WidgetPlugin ownerEngine:owners)ownerEngine.release(root);
        }catch(RuntimeException error){if(failure==null)failure=error;else failure.addSuppressed(error);}
        if(failure!=null)throw failure;
    }
    private static void collectModelOwners(View view,Set<WidgetPlugin> owners){
        Object engine=view.getTag(R.id.ide_designer_widget_models);view.setTag(R.id.ide_designer_widget_models,null);
        if(engine instanceof WidgetPlugin)owners.add((WidgetPlugin)engine);
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)collectModelOwners(group.getChildAt(i),owners);}
    }
    private void discard(View view){if(widgets!=null)widgets.release(view);acquired.remove(view);}
    private Context widgetContext(IdeLayoutExpansion.Item item){
        if(item.environment==null||item.environment.nativeTheme==null)return context;
        try{usesImageArchive=true;return previewContext(item.environment.nativeTheme.context());}
        catch(IOException invalid){throw new IllegalArgumentException("Cannot create native theme scope",invalid);}
    }
    private View pluginWidget(Context views,String tag,String style){
        if(widgets!=null)try{View view=widgets.create(views,tag,style);if(view!=null){acquired.add(view);return view;}}catch(IllegalArgumentException failure){warn(style+" ("+failure.getMessage()+")");}
        return pluginWidget(views,tag);
    }
    private View pluginWidget(Context views,String tag){
        View view=widgets==null?null:widgets.create(views,tag);if(view!=null){acquired.add(view);return view;}
        requiresDrawablePlugin=true;warn(context.getString(R.string.ide_designer_widgets_needed));return new LinearLayout(context);
    }
    private Set<String> applyWidgets(RenderState state,boolean afterChildren){
        View view=state.view;String tag=state.tag;
        IdeLayoutExpansion.Item item=state.item;Element element=item.element;
        Set<String> result=new LinkedHashSet<>();
        Set<String> names=widgets==null?IdeLayoutWidgets.hints(tag):new LinkedHashSet<>(Arrays.asList(widgets.attributes(tag)));
        WidgetPlugin.Values values=new WidgetPlugin.TypedValues(){
            public boolean literal(String name){return IdeLayoutLiterals.isLiteral(element,name);}
            public com.termux.ide.plugin.api.ResourcePlugin.Snapshot snapshot(){return snapshot.styles.originalValues;}
            public boolean nativeLiterals(){return true;}
            public float dimension(String raw){return dimensionFloat(raw,true);}
            public int gravity(String raw){return IdeLayoutPreview.this.gravity(raw,Gravity.START|Gravity.TOP);}
            public Drawable drawable(String raw){return IdeLayoutPreview.this.drawable(value(raw),item);}
            public String[] stringArray(String raw){
                if(snapshot.styles.originalValues!=null)try{return snapshot.styles.originalValues.stringArray(raw);}catch(java.io.IOException failure){throw new IllegalArgumentException(failure.getMessage(),failure);}
                usesImageArchive=true;
                if(images==null){requiresDrawablePlugin=true;throw new IllegalArgumentException(context.getString(R.string.ide_designer_images_needed));}
                if(item.environment!=rootEnvironment&&item.environment.nativeTheme==null)throw new IllegalArgumentException(context.getString(R.string.ide_designer_images_local_theme));
                try{return images.stringArray(raw);}catch(java.io.IOException failure){throw new IllegalArgumentException(failure.getMessage(),failure);}
            }
        };
        Map<String,String> compound=new LinkedHashMap<>();
        if(!afterChildren)for(String name:IdeLayoutWidgets.COMPOUND_DRAWABLES)if(names.contains(name)&&element.hasAttributeNS(IdeLayoutDocument.ANDROID,name)){
            if(state.nativeConstructed&&view instanceof TextView)result.add(name);
            else compound.put(name,value(element,name));
        }
        if(!compound.isEmpty()){
            usesImageArchive=true;
            if(widgets==null){requiresDrawablePlugin=true;warn(context.getString(R.string.ide_designer_widgets_needed));}
            else try{if(widgets.applyDrawables(view,Collections.unmodifiableMap(compound),values))result.addAll(compound.keySet());else{requiresDrawablePlugin=true;warn(context.getString(R.string.ide_designer_widgets_needed));}}catch(IllegalArgumentException|UnsupportedOperationException error){warn("compound drawables ("+error.getMessage()+")");}
        }
        for(String name:names){
            if((name.equals("baselineAlignedChildIndex")||name.equals("checkedButton"))!=afterChildren||!element.hasAttributeNS(IdeLayoutDocument.ANDROID,name))continue;
            if(IdeLayoutWidgets.COMPOUND_DRAWABLES.contains(name))continue;
            // Binary XML already applies constructor precedence and keeps typed resources such as ColorStateList.
            if(state.nativeConstructed && (view instanceof TextView && IdeLayoutWidgets.SDK_TEXT_APPEARANCE.contains(name)
                ||view instanceof ImageView && IdeLayoutWidgets.SDK_IMAGE_TINT.contains(name)
                ||view instanceof CheckedTextView && IdeLayoutWidgets.SDK_CHECK_MARK_TINT.contains(name))) continue;
            if(state.nativeConstructed&&view instanceof CompoundButton&&name.equals("checked"))continue;
            // Native adapters retain CharSequence spans and the SDK's row layout. The
            // original palette adapter only supplies rows on the compatibility path.
            if(state.nativeConstructed&&(name.equals("entries")&&(view instanceof Spinner||view instanceof ListView)
                    ||view instanceof ListView&&(name.equals("divider")||name.equals("dividerHeight"))
                    ||view instanceof Spinner&&name.equals("popupBackground"))){
                result.add(name);
                continue;
            }
            if(name.equals("entries")&&widgets!=null&&snapshot.styles.originalValues==null)usesImageArchive=true;
            if(view instanceof ProgressBar&&(name.equals("minWidth")||name.equals("minHeight")))continue;
            if(widgets==null){requiresDrawablePlugin=true;warn(context.getString(R.string.ide_designer_widgets_needed));continue;}
            try{String raw=name.equals("entries")||widgets!=null&&IdeLayoutWidgets.rawValues(widgets)&&snapshot.styles.originalValues!=null?a(element,name):value(element,name);boolean applied;
                if(name.equals("checkedButton")){
                    if(identityIds==null)throw new UnsupportedOperationException("Enable the current designer ID engine");
                    applied=identityIds.apply(view,name,raw,identities.get(item).children,values);
                }else applied=widgets.apply(view,name,raw,values);
                if(applied)result.add(name);}catch(IllegalArgumentException|UnsupportedOperationException error){warn(name+"="+a(element,name)+" ("+error.getMessage()+")");}
        }
        return result;
    }
    private void text(TextView text,Element element,IdeLayoutExpansion.Item item){
        IdeNativeTheme nativeTheme=item.environment==null?null:item.environment.nativeTheme;
        String appearance=a(element,"textAppearance");
        if(!appearance.isEmpty()&&!appearance.equals("@null")){
            usesImageArchive=true;
            if(nativeTheme==null||!nativeTheme.hasTextResources()){requiresDrawablePlugin=true;warn("textAppearance="+appearance+" (update designer text resources)");}
            else try{nativeTheme.textAppearance(text,appearance);}catch(IOException invalid){warn("textAppearance="+appearance+" ("+invalid.getMessage()+")");}
        }
        boolean clock=text instanceof Chronometer||text instanceof TextClock||text instanceof DigitalClock;
        if(!clock){if(element.hasAttributeNS(IdeLayoutDocument.ANDROID,"text")||text.getTag(R.id.ide_designer_widget_models)==null)text.setText(value(element,"text"));}else if(element.hasAttributeNS(IdeLayoutDocument.ANDROID,"text"))warn("android:text (SDK clock output)");
        text.setHint(value(element,"hint"));if(!a(element,"gravity").isEmpty())text.setGravity(gravity(a(element,"gravity"),text.getGravity()));
        String size=value(element,"textSize");
        if(!size.isEmpty())try{
            int unit;String number;
            if(size.endsWith("sp")){unit=android.util.TypedValue.COMPLEX_UNIT_SP;number=size.substring(0,size.length()-2);}
            else if(size.endsWith("dp")||size.endsWith("dip")){unit=android.util.TypedValue.COMPLEX_UNIT_DIP;number=size.substring(0,size.length()-(size.endsWith("dip")?3:2));}
            else if(size.endsWith("px")){unit=android.util.TypedValue.COMPLEX_UNIT_PX;number=size.substring(0,size.length()-2);}
            else throw new NumberFormatException();
            float n=Float.parseFloat(number);if(!Float.isFinite(n)||n<=0||n>(unit==android.util.TypedValue.COMPLEX_UNIT_PX?512:128))throw new NumberFormatException();
            // XML TextView uses getDimensionPixelSize, including rounding/minimum positive pixel.
            int pixels=Math.max(1,Math.round(android.util.TypedValue.applyDimension(unit,n,context.getResources().getDisplayMetrics())));
            text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,pixels);
        }catch(IllegalArgumentException error){warn("textSize="+size);}
        for(String name:Arrays.asList("textColor","textColorHint")){
            String color=value(element,name);
            if(color.matches("@(?:android:)?color/[A-Za-z_][A-Za-z0-9_.]*")){usesImageArchive=true;if(images==null)requiresDrawablePlugin=true;}
            if(!color.isEmpty())try{
                android.content.res.ColorStateList selected=item.environment==null||item.environment.nativeTheme==null?android.content.res.ColorStateList.valueOf(Color.parseColor(color)):item.environment.nativeTheme.color(color);
                if(name.equals("textColor"))text.setTextColor(selected);else text.setHintTextColor(selected);
            }catch(Exception error){warn(name+"="+color);}
        }
        String family=value(element,"fontFamily"),typeface=value(element,"typeface"),style=value(element,"textStyle");
        android.graphics.Typeface face=text.getTypeface();
        if(!typeface.isEmpty())switch(typeface){case "normal":case "0":face=android.graphics.Typeface.DEFAULT;break;case "sans":case "1":face=android.graphics.Typeface.SANS_SERIF;break;case "serif":case "2":face=android.graphics.Typeface.SERIF;break;case "monospace":case "3":face=android.graphics.Typeface.MONOSPACE;break;default:warn("typeface="+typeface);}
        if(!family.isEmpty()){
            if(family.matches("[A-Za-z][A-Za-z0-9_-]{0,63}"))face=android.graphics.Typeface.create(family,android.graphics.Typeface.NORMAL);
            else if(family.matches("@(?:android:)?font/[A-Za-z_][A-Za-z0-9_.]*")){
                usesImageArchive=true;
                if(nativeTheme==null||!nativeTheme.hasTextResources()){requiresDrawablePlugin=true;warn("fontFamily="+family+" (update designer text resources)");}
                else try{face=nativeTheme.font(family);}catch(IOException invalid){warn("fontFamily="+family+" ("+invalid.getMessage()+")");}
            }else if(family.equals("@null"))face=android.graphics.Typeface.DEFAULT;
            else warn("fontFamily="+family+" (unsupported family)");
        }
        int flags=face==null?android.graphics.Typeface.NORMAL:face.getStyle();
        if(!style.isEmpty()){
            flags=0;for(String token:style.split("\\|"))switch(token.trim()){case "normal":break;case "bold":flags|=android.graphics.Typeface.BOLD;break;case "italic":flags|=android.graphics.Typeface.ITALIC;break;default:warn("textStyle="+style);}
        }
        if(!family.isEmpty()||!typeface.isEmpty()||!style.isEmpty())text.setTypeface(face,flags);
        String caps=value(element,"textAllCaps");if(!caps.isEmpty()){
            if(caps.equals("true")||caps.equals("false"))text.setAllCaps(Boolean.parseBoolean(caps));else warn("textAllCaps="+caps);
        }
        String spacing=value(element,"letterSpacing");if(!spacing.isEmpty())try{float n=Float.parseFloat(spacing);if(!Float.isFinite(n)||n< -1||n>2)throw new NumberFormatException();text.setLetterSpacing(n);}catch(IllegalArgumentException error){warn("letterSpacing="+spacing);}
    }
    private String a(Element element,String local){return element.getAttributeNS(IdeLayoutDocument.ANDROID,local);}
    private Drawable drawable(String value,IdeLayoutExpansion.Item item){value=snapshot.styles.local(value);
        if(value.equals("@null"))return null;
        try{
            if(item.environment!=null&&item.environment.nativeTheme!=null&&(value.startsWith("@")||value.startsWith("?"))){usesImageArchive=true;return item.environment.nativeTheme.drawable(value);}
            if(value.startsWith("@android:drawable/")||value.startsWith("@android:mipmap/")){
                usesImageArchive=true;
                if(images==null){requiresDrawablePlugin=true;warn(context.getString(R.string.ide_designer_images_needed));return null;}
                if(item.environment!=rootEnvironment)throw new IOException(context.getString(R.string.ide_designer_images_local_theme));
                return images.drawable(value);
            }
            if(snapshot.nativeImages.contains(value)){
                if(images==null){requiresDrawablePlugin=true;warn(context.getString(R.string.ide_designer_images_needed));return null;}
                if(item.environment!=rootEnvironment)throw new IOException(context.getString(R.string.ide_designer_images_local_theme));
                return images.drawable(value);
            }
            if(images!=null&&item.environment==rootEnvironment&&snapshot.drawables.containsKey(value))return images.drawable(value);
            if(!value.startsWith("@")&&!value.startsWith("?"))return new ColorDrawable(Color.parseColor(value));
            java.util.Map<String,String> drawings=IdeLayoutDrawables.bundle(snapshot,value,item.environment);
            if(drawablePlugin==null){requiresDrawablePlugin=true;warn(context.getString(R.string.ide_designer_drawings_needed));return null;}
            return drawablePlugin.drawable(context,drawings.get(value),drawings);
        }catch(Exception error){warn(value+" ("+error.getMessage()+")");return null;}
    }
    private void warn(String value){if(warnings.size()<32)warnings.add(value);}
    private void progressPadding(View view,Element element,android.graphics.Rect defaults,int padding){
        // View XML resolves relative padding after physical/general padding. Preserve SDK style defaults.
        int start=view.isPaddingRelative()?view.getPaddingStart():-1,end=view.isPaddingRelative()?view.getPaddingEnd():-1;
        int horizontal=dimension(a(element,"paddingHorizontal"),-1,false),vertical=dimension(a(element,"paddingVertical"),-1,false);
        int left=padding>=0?padding:horizontal>=0?horizontal:dimension(a(element,"paddingLeft"),defaults.left,false);
        int right=padding>=0?padding:horizontal>=0?horizontal:dimension(a(element,"paddingRight"),defaults.right,false);
        int top=padding>=0?padding:vertical>=0?vertical:dimension(a(element,"paddingTop"),defaults.top,false);
        int bottom=padding>=0?padding:vertical>=0?vertical:dimension(a(element,"paddingBottom"),defaults.bottom,false);
        start=dimension(a(element,"paddingStart"),start,false);end=dimension(a(element,"paddingEnd"),end,false);
        if(start>=0||end>=0){boolean rtl=view.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL;view.setPaddingRelative(start>=0?start:rtl?right:left,top,end>=0?end:rtl?left:right,bottom);}
        else view.setPadding(left,top,right,bottom);
    }
    private String value(Element element,String name){return IdeLayoutLiterals.isLiteral(element,name)?a(element,name):value(a(element,name));}
    private String value(String text){
        if(snapshot.styles.originalValues!=null&&text.startsWith("@"))try{
            com.termux.ide.plugin.api.ResourcePlugin.Value typed=snapshot.styles.originalValues.resolve(text);if(typed!=null)return typed.text;
        }catch(java.io.IOException invalid){warn(invalid.getMessage());return text;}
        String current=snapshot.styles.local(text);Set<String> seen=new HashSet<>();for(int i=0;i<8&&current.startsWith("@");i++){if(!seen.add(current))break;String next=resources.get(current);if(next==null)break;current=next;}
        if(images instanceof com.termux.ide.plugin.api.LayoutArchivePlugin.ThemedImages&&current.matches("@(?:android:)?color/[A-Za-z_][A-Za-z0-9_.]*"))return current;
        if(current.matches("@(?:android:)?font/[A-Za-z_][A-Za-z0-9_.]*"))return current;
        if((current.startsWith("@")&&!current.startsWith("@drawable/")&&!current.startsWith("@mipmap/")&&!current.startsWith("@android:drawable/")&&!current.startsWith("@android:mipmap/")&&!current.equals("@null"))||current.startsWith("?")){warn(current);return current;}return current;}
    private int dimension(String raw,int fallback,boolean layout){
        return dimension(raw,fallback,layout,false);
    }
    private int dimension(String raw,int fallback,boolean layout,boolean offset){
        String text=value(raw);if(text.isEmpty())return fallback;
        if(layout&&(text.equals("match_parent")||text.equals("fill_parent")||text.equals("-1")))return -1;
        if(layout&&(text.equals("wrap_content")||text.equals("-2")))return -2;
        try{
            if(!layout&&!text.equals("0")&&text.matches("[+-]?[0-9]+"))throw new NumberFormatException();
            float n=dimensionFloat(layout&&text.matches("[+]?[0-9]+")?text+"px":text,false);return offset?(int)n:n>0?Math.max(1,Math.round(n)):0;
        }catch(IllegalArgumentException error){warn(raw);return fallback;}
    }
    private float dimensionFloat(String raw,boolean signed){
        String text=value(raw);int unit;String number;
        if(text.endsWith("sp")){unit=android.util.TypedValue.COMPLEX_UNIT_SP;number=text.substring(0,text.length()-2);}
        else if(text.endsWith("dp")||text.endsWith("dip")){unit=android.util.TypedValue.COMPLEX_UNIT_DIP;number=text.substring(0,text.length()-(text.endsWith("dip")?3:2));}
        else if(text.endsWith("px")){unit=android.util.TypedValue.COMPLEX_UNIT_PX;number=text.substring(0,text.length()-2);}
        else if(text.equals("0")){unit=android.util.TypedValue.COMPLEX_UNIT_PX;number=text;}
        else throw new IllegalArgumentException("Expected dimension");
        float n=android.util.TypedValue.applyDimension(unit,Float.parseFloat(number),context.getResources().getDisplayMetrics());
        if(!Float.isFinite(n)||!signed&&n<0||Math.abs(n)>dp(4096))throw new IllegalArgumentException("Dimension out of bounds");return n;
    }
    private int gravity(String raw,int fallback){raw=value(raw);if(raw.isEmpty())return fallback;int result=0;for(String part:raw.split("\\|"))switch(part.trim()){case "center":result|=Gravity.CENTER;break;case "center_horizontal":result|=Gravity.CENTER_HORIZONTAL;break;case "center_vertical":result|=Gravity.CENTER_VERTICAL;break;case "fill":result|=Gravity.FILL;break;case "fill_horizontal":result|=Gravity.FILL_HORIZONTAL;break;case "fill_vertical":result|=Gravity.FILL_VERTICAL;break;case "clip_horizontal":result|=Gravity.CLIP_HORIZONTAL;break;case "clip_vertical":result|=Gravity.CLIP_VERTICAL;break;case "start":result|=Gravity.START;break;case "end":result|=Gravity.END;break;case "top":result|=Gravity.TOP;break;case "bottom":result|=Gravity.BOTTOM;break;case "left":result|=Gravity.LEFT;break;case "right":result|=Gravity.RIGHT;break;default:warn(raw);}return result;}
    private int dp(int value){return Math.round(value*context.getResources().getDisplayMetrics().density);}
}
