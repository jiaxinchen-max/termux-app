package com.termux.ide.designer.widgets;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.gesture.GestureOverlayView;
import android.view.SurfaceView;
import android.view.TextureView;
import com.itsaky.androidide.inflater.internal.ui.DesignerTextureView;
import android.widget.*;
import com.itsaky.androidide.inflater.IViewAdapter;
import com.itsaky.androidide.inflater.internal.adapters.*;
import com.itsaky.androidide.inflater.internal.adapters.SpinnerAdapter;
import com.termux.ide.plugin.api.WidgetPlugin;
import java.util.*;

/** Fixed SDK registry instead of KSP's project-wide registry; no project class loading. */
public final class UpstreamWidgets implements WidgetPlugin.NativeDefaults {
    private final PreviewModelTree models=new PreviewModelTree();
    private final OriginalPreviewIds previewIds=new OriginalPreviewIds(this);
    @Override public boolean rawValues(){return true;}
    @Override public Ids ids(){return previewIds;}
    @Override public boolean bindNativeModel(View view,String sourcePath,String resourceName,org.w3c.dom.Element source){models.bind(view,sourcePath,resourceName,source,false);return true;}
    @Override public boolean bindModel(View view,String sourcePath,String resourceName,org.w3c.dom.Element source){models.bind(view,sourcePath,resourceName,source);return true;}
    @Override public boolean attachModel(ViewGroup parent,View child,ViewGroup.LayoutParams params){return models.attach(parent,child,params);}
    public com.itsaky.androidide.inflater.internal.ViewImpl boundModel(View view){return models.get(view);}
    public int boundModelCount(){return models.size();}
    private static final Set<String> BOOL = set("clipToOutline contextClickable defaultFocusHighlightEnabled duplicateParentState fadeScrollbars filterTouchesWhenObscured animateLayoutChanges clipChildren clipToPadding baselineAligned measureWithLargestChild measureAllChildren fillViewport columnOrderPreserved rowOrderPreserved useDefaultMargins singleLine showText splitTrack checked isIndicator baselineAlignBottom cropToPadding adjustViewBounds animateFirstView autoStart linksClickable drawSelectorOnTop fastScrollEnabled smoothScrollbar stackFromBottom textFilterEnabled footerDividersEnabled headerDividersEnabled countDown showWeekNumber eventsInterceptionEnabled fadeEnabled");
    private static final Set<String> FLOAT = set("alpha rotation rotationX rotationY scaleX scaleY weightSum rating stepSize gestureStrokeAngleThreshold gestureStrokeLengthThreshold gestureStrokeSquarenessThreshold gestureStrokeWidth");
    private static final Set<String> DIMENSION = set("elevation translationX translationY translationZ transformPivotX transformPivotY minWidth minHeight fadingEdgeLength lineHeight drawablePadding switchMinWidth switchPadding thumbTextPadding baseline maxWidth maxHeight dropDownHorizontalOffset dropDownVerticalOffset columnWidth horizontalSpacing verticalSpacing dividerHeight");
    private static final Set<String> INTEGER = set("scrollX scrollY baselineAlignedChildIndex columnCount rowCount maxLines minLines lines numStars completionThreshold flipInterval marqueeRepeatLimit numColumns firstDayOfWeek shownWeekCount fadeOffset");
    private static final Set<String> STRING = set("textOn textOff completionHint format format12Hour format24Hour timeZone");
    private static final Set<String> COLOR = set("tint checkMarkTint cacheColorHint focusedMonthDateColor selectedWeekBackgroundColor unfocusedMonthDateColor weekNumberColor weekSeparatorLineColor dialTint hand_hourTint hand_minuteTint hand_secondTint gestureColor uncertainGestureColor");
    private static final Set<String> POPUP = set("dropDownWidth dropDownHeight");
    private static final Set<String> DRAWABLE = set("drawableLeft drawableTop drawableRight drawableBottom drawableStart drawableEnd");
    private static final Set<String> LEGACY_CALENDAR=set("focusedMonthDateColor selectedWeekBackgroundColor unfocusedMonthDateColor weekNumberColor weekSeparatorLineColor showWeekNumber shownWeekCount");
    private static final Set<String> DATES = set("minDate maxDate");
    private static final Set<String> IMAGE = set("popupBackground listSelector divider");
    private static final Set<String> LINK_FLAGS = set("none all web email phone map");
    private static final Map<String,Set<String>> ENUM = new HashMap<>();
    static {
        ENUM.put("gestureStrokeType",set("single multiple"));
        for(String name:Arrays.asList("dialTintMode","hand_hourTintMode","hand_minuteTintMode","hand_secondTintMode"))ENUM.put(name,set("add multiply screen src_atop src_in src_over"));
        ENUM.put("choiceMode",set("none singleChoice multipleChoice multipleChoiceModal"));
        ENUM.put("transcriptMode",set("disabled normal alwaysScroll"));
        ENUM.put("stretchMode",set("none spacingWidth columnWidth spacingWidthUniform"));
        ENUM.put("ellipsize",set("start middle end none marquee"));
        ENUM.put("drawingCacheQuality",set("high low auto"));
        ENUM.put("textAlignment",set("center gravity textEnd textStart viewEnd viewStart inherit"));
        ENUM.put("textDirection",set("anyRtl firstStrong firstStrongLtr firstStrongRtl locale ltr rtl inherit"));
        ENUM.put("descendantFocusability",set("beforeDescendants blocksDescendants afterDescendants"));
        ENUM.put("layoutMode",set("opticalBounds clipBounds"));
        ENUM.put("alignmentMode",set("alignBounds alignMargins"));
        ENUM.put("tintMode",set("add multiply screen src_atop src_in src_over"));
        ENUM.put("checkMarkTintMode",set("add multiply screen src_atop src_in src_over"));
    }
    private static int integer(String value){com.android.aaptcompiler.BinaryPrimitive parsed=SdkReferences.tryParseInt(value);if(parsed==null)throw new IllegalArgumentException("Expected integer");return parsed.getResValue().getData();}
    private static Set<String> set(String words) { return new LinkedHashSet<>(Arrays.asList(words.split(" "))); }
    public static IViewAdapter<?> adapterForTag(String tag){return adapter(tag);}
    @Override public PaletteItem[] palette(Context context){return OriginalPalette.palette(context);}
    @Override public Map<String,String> template(Context context,String key){return OriginalPalette.template(context,key);}
    public static android.graphics.drawable.Drawable androidIcon(){try{return new com.termux.ide.designer.drawables.VectorDrawablePlugin().vector(WidgetIcons.ANDROID);}catch(java.io.IOException error){throw new IllegalStateException(error);}}
    private static IViewAdapter<?> adapter(String tag) {
        switch(tag) {
            case "WebView":return new WebViewAdapter<WebView>();
            case "AbsoluteLayout":return new AbsoluteLayoutAdapter<AbsoluteLayout>();
            case "AnalogClock":return android.os.Build.VERSION.SDK_INT>=31?new AnalogClockAdapter<AnalogClock>():new ViewAdapter<View>();
            case "GestureOverlayView":return new GestureOverlayViewAdapter<GestureOverlayView>();
            case "SurfaceView":return new SurfaceViewAdapter<SurfaceView>();
            case "TextureView":return new TextureViewAdapter<TextureView>();
            case "VideoView":return new VideoViewAdapter<VideoView>();
            case "QuickContactBadge":return new QuickContactBadgeAdapter<QuickContactBadge>();
            case "NumberPicker":return new NumberPickerAdapter<NumberPicker>();
            case "CalendarView":return new CalendarViewAdapter<CalendarView>();
            case "Spinner":return new SpinnerAdapter<Spinner>();
            case "ListView":return new ListViewAdapter<ListView>();
            case "GridView":return new GridViewAdapter<GridView>();
            case "Chronometer":return new ChronometerAdapter<Chronometer>();
            case "TextClock":return new TextClockAdapter<TextClock>();
            case "DigitalClock":return new DigitalClockAdapter<DigitalClock>();
            case "TextView":return new TextViewAdapter<TextView>();
            case "EditText":return new EditTextAdapter<EditText>();
            case "AutoCompleteTextView":return new AutoCompleteTextViewAdapter<AutoCompleteTextView>();
            case "MultiAutoCompleteTextView":return new MultiAutoCompleteTextViewAdapter<MultiAutoCompleteTextView>();
            case "CheckedTextView":return new CheckedTextViewAdapter<CheckedTextView>();
            case "ImageView":return new ImageViewAdapter<ImageView>();
            case "ImageButton":return new ImageButtonAdapter<ImageButton>();
            case "Space":return new SpaceAdapter<Space>();
            case "ViewAnimator":return new ViewAnimatorAdapter<ViewAnimator>();
            case "ViewSwitcher":return new ViewSwitcherAdapter<ViewSwitcher>();
            case "TextSwitcher":return new TextSwitcherAdapter<TextSwitcher>();
            case "ImageSwitcher":return new ImageSwitcherAdapter<ImageSwitcher>();
            case "ViewFlipper":return new ViewFlipperAdapter<ViewFlipper>();
            case "Button":return new ButtonAdapter<Button>();
            case "CheckBox":return new CheckBoxAdapter<CheckBox>();
            case "RadioButton":return new RadioButtonAdapter<RadioButton>();
            case "Switch":return new SwitchAdapter<Switch>();
            case "ToggleButton":return new ToggleButtonAdapter<ToggleButton>();
            case "RadioGroup":return new RadioGroupAdapter<RadioGroup>();
            case "ProgressBar":return new ProgressBarAdapter<ProgressBar>();
            case "SeekBar":return new SeekBarAdapter<SeekBar>();
            case "RatingBar":return new RatingBarAdapter<RatingBar>();
            case "GridLayout":return new GridLayoutAdapter<GridLayout>();
            case "LinearLayout":return new LinearLayoutAdapter<LinearLayout>();
            case "RelativeLayout":return new RelativeLayoutAdapter<RelativeLayout>();
            case "ScrollView":return new ScrollViewAdapter<ScrollView>();
            case "HorizontalScrollView":return new HorizontalScrollViewAdapter<HorizontalScrollView>();
            case "FrameLayout":return new FrameLayoutAdapter<FrameLayout>();
            default:return new ViewAdapter<View>();
        }
    }
    private static String tag(View view){return view instanceof WebView?"WebView":view instanceof GestureOverlayView?"GestureOverlayView":view instanceof TextureView?"TextureView":view instanceof CalendarView?"CalendarView":view instanceof NumberPicker?"NumberPicker":view.getClass().getSimpleName();}
    public static IViewAdapter<?> adapterFor(View view){IViewAdapter<?> result=adapter(tag(view));result.setModuleNamespace("android");return result;}
    public com.itsaky.androidide.inflater.internal.ViewImpl model(View view,Values values){
        if(view.getLayoutParams()==null)view.setLayoutParams(new android.view.ViewGroup.LayoutParams(-2,-2));
        IViewAdapter<?> adapter=adapterFor(view);adapter.setValues(values);
        com.itsaky.androidide.inflater.internal.LayoutFile file=new com.itsaky.androidide.inflater.internal.LayoutFile(new java.io.File("preview"),"preview");
        com.itsaky.androidide.inflater.internal.ViewImpl model=(com.itsaky.androidide.inflater.internal.ViewImpl)new com.itsaky.androidide.inflater.DefaultComponentFactory().createView(file,view.getClass().getName(),view);model.setPreviewAdapter(adapter);return model;
    }
    public static android.graphics.drawable.Drawable highlight(Context context){
        android.util.TypedValue value=new android.util.TypedValue();int id=context.getResources().getIdentifier("colorPrimary","attr",context.getPackageName());
        if(id==0||!context.getTheme().resolveAttribute(id,value,true))id=android.R.attr.colorPrimary;
        if(!context.getTheme().resolveAttribute(id,value,true))throw new IllegalArgumentException("Unresolved preview highlight colorPrimary");
        int color=value.type>=android.util.TypedValue.TYPE_FIRST_COLOR_INT&&value.type<=android.util.TypedValue.TYPE_LAST_COLOR_INT?value.data:context.getResources().getColor(value.resourceId,context.getTheme());
        String xml=WidgetIcons.HIGHLIGHT.replace("@android:color/transparent","#00000000").replace("?attr/colorPrimary",String.format(java.util.Locale.ROOT,"#%08x",color));
        try{return new com.termux.ide.designer.drawables.VectorDrawablePlugin().drawable(context,xml);}catch(java.io.IOException error){throw new IllegalArgumentException("Invalid pinned original highlight",error);}
    }
    @Override public String[] attributes(String tag) {
        Set<String> allowed=new LinkedHashSet<>();
        for(String name:adapter(tag).supportedNames())
            if(BOOL.contains(name)||FLOAT.contains(name)||DIMENSION.contains(name)||INTEGER.contains(name)||ENUM.containsKey(name)||STRING.contains(name)||COLOR.contains(name)||POPUP.contains(name)||DRAWABLE.contains(name)||IMAGE.contains(name)||DATES.contains(name)||name.equals("entries")||name.equals("gravity")||name.equals("autoLink")||name.equals("checkedButton"))allowed.add(name);
        if(tag.equals("GridLayout")||tag.equals("RadioGroup")||tag.equals("GestureOverlayView"))allowed.add("orientation");
        // Constructor parity: configure star step before quantizing rating, labels before checked.
        if(allowed.remove("rating"))allowed.add("rating");
        if(allowed.remove("checked"))allowed.add("checked");
        if(allowed.remove("autoLink"))allowed.add("autoLink");
        if(allowed.remove("dividerHeight"))allowed.add("dividerHeight");
        return allowed.toArray(new String[0]);
    }
    @Override public boolean applyDrawables(View view,Map<String,String> attributes,Values values) {
        if(!(view instanceof TextView)||attributes.isEmpty()||attributes.size()>6||!DRAWABLE.containsAll(attributes.keySet()))return false;
        // Original handlers remain the dispatch path. SDK RTL-aware XML switches both
        // horizontal slots to the relative pair if either relative drawable is non-null.
        for(String name:Arrays.asList("drawableLeft","drawableTop","drawableRight","drawableBottom"))
            if(attributes.containsKey(name))apply(view,name,attributes.get(name),values);
        String start=attributes.get("drawableStart"),end=attributes.get("drawableEnd");
        if(start!=null&&!start.equals("@null")||end!=null&&!end.equals("@null")) {
            if(start==null)start="@null";
            if(end==null)end="@null";
            apply(view,"drawableStart",start,values);apply(view,"drawableEnd",end,values);
        }
        return true;
    }
    /** SDK row XML must not inherit the host Activity's AppCompat/project inflater factories. */
    private static Context rowContext(Context base){
        return new android.content.ContextWrapper(base){
            private android.view.LayoutInflater inflater;
            @Override public Object getSystemService(String name){
                if(Context.LAYOUT_INFLATER_SERVICE.equals(name)){if(inflater==null)inflater=new RowInflater(this,false);return inflater;}
                return super.getSystemService(name);
            }
        };
    }
    private static final class RowInflater extends android.view.LayoutInflater {
        private final boolean internal;
        RowInflater(Context context,boolean internal){super(context);this.internal=internal;if(internal)setFilter(type->type.getClassLoader()==View.class.getClassLoader()&&View.class.isAssignableFrom(type));}
        @Override public android.view.LayoutInflater cloneInContext(Context context){return new RowInflater(context,internal);}
        @Override protected View onCreateView(String name,android.util.AttributeSet attributes){
            if(name.equals("TextView")||name.equals("android.widget.TextView"))return new TextView(getContext(),attributes);
            if(name.equals("CheckedTextView")||name.equals("android.widget.CheckedTextView"))return new CheckedTextView(getContext(),attributes);
            if(internal)try{return createView(name,"android.widget.",attributes);}catch(ClassNotFoundException widget){
                try{return createView(name,"android.view.",attributes);}catch(ClassNotFoundException view){throw new android.view.InflateException("Unsupported SDK internal view: "+name,view);}
            }
            throw new android.view.InflateException("Unsupported SDK adapter row: "+name);
        }
    }
    private static Context nativeContext(Context base){return new android.content.ContextWrapper(base){
        private android.view.LayoutInflater inflater;
        @Override public Object getSystemService(String name){if(Context.LAYOUT_INFLATER_SERVICE.equals(name)){if(inflater==null)inflater=new RowInflater(this,true);return inflater;}return super.getSystemService(name);}
    };}
    private static final Map<String,Integer> CALENDAR_STYLES=new LinkedHashMap<>(),NUMBER_STYLES=new LinkedHashMap<>();
    static {
        CALENDAR_STYLES.put("@android:style/Widget.CalendarView",android.R.style.Widget_CalendarView);
        CALENDAR_STYLES.put("@android:style/Widget.Holo.CalendarView",android.R.style.Widget_Holo_CalendarView);
        CALENDAR_STYLES.put("@android:style/Widget.Holo.Light.CalendarView",android.R.style.Widget_Holo_Light_CalendarView);
        CALENDAR_STYLES.put("@android:style/Widget.Material.CalendarView",android.R.style.Widget_Material_CalendarView);
        CALENDAR_STYLES.put("@android:style/Widget.Material.Light.CalendarView",android.R.style.Widget_Material_Light_CalendarView);
        CALENDAR_STYLES.put("@android:style/Widget.DeviceDefault.CalendarView",android.R.style.Widget_DeviceDefault_CalendarView);
        CALENDAR_STYLES.put("@android:style/Widget.DeviceDefault.Light.CalendarView",android.R.style.Widget_DeviceDefault_Light_CalendarView);
        NUMBER_STYLES.put("@android:style/Widget.Material.NumberPicker",android.R.style.Widget_Material_NumberPicker);
        NUMBER_STYLES.put("@android:style/Widget.Material.Light.NumberPicker",android.R.style.Widget_Material_Light_NumberPicker);
    }
    @Override public String[] styles(String tag){return (tag.equals("CalendarView")?CALENDAR_STYLES:tag.equals("NumberPicker")?NUMBER_STYLES:Collections.<String,Integer>emptyMap()).keySet().toArray(new String[0]);}
    @Override public View create(Context context,String tag,String style){
        if(!tag.equals("CalendarView")&&!tag.equals("NumberPicker"))return create(context,tag);
        Map<String,Integer> styles=tag.equals("CalendarView")?CALENDAR_STYLES:NUMBER_STYLES;
        if(style==null||!style.isEmpty()&&!styles.containsKey(style))throw new IllegalArgumentException("Unsupported named SDK widget style");
        int resource=style.isEmpty()?0:styles.get(style);context=nativeContext(context);
        return tag.equals("CalendarView")?new PreviewCalendar(context,resource,style.equals("@android:style/Widget.CalendarView")||style.contains(".Holo.")):new PreviewNumber(context,resource);
    }
    private static final class PreviewNumber extends NumberPicker {
        PreviewNumber(Context context,int style){super(context,null,style==0?android.R.attr.numberPickerStyle:0,style);}
        PreviewNumber(Context context,android.util.AttributeSet attrs){super(context,attrs);}
        @Override public boolean onInterceptTouchEvent(android.view.MotionEvent event){return true;}
        @Override public boolean onTouchEvent(android.view.MotionEvent event){return true;}
        @Override public boolean dispatchTrackballEvent(android.view.MotionEvent event){return true;}
        @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent event){return true;}
        @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){return true;}
        @Override public boolean performClick(){return true;}
        @Override public boolean performLongClick(){return true;}
    }
    private static final class PreviewCalendar extends CalendarView {
        final boolean legacy;
        PreviewCalendar(Context context,int style,boolean legacy){super(context,null,style==0?android.R.attr.calendarViewStyle:0,style);this.legacy=legacy;}
        PreviewCalendar(Context context,android.util.AttributeSet attrs){super(context,attrs);this.legacy=false;}
        @Override public boolean onInterceptTouchEvent(android.view.MotionEvent event){return true;}
        @Override public boolean onTouchEvent(android.view.MotionEvent event){return true;}
        @Override public boolean dispatchTrackballEvent(android.view.MotionEvent event){return true;}
        @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent event){return true;}
        @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){return true;}
        @Override public boolean performClick(){return true;}
        @Override public boolean performLongClick(){return true;}
    }
    /** Use GestureOverlayView's public enabled gate to reach the SDK FrameLayout event path.
     * View's actual enabled flag stays intact, so designer listeners and child dispatch work.
     * No gestures, application callbacks or fade tasks are started by preview touches. */
    private static final class PreviewGesture extends GestureOverlayView {
        private boolean routingDesignerTouch;
        PreviewGesture(Context context){super(context);}
        PreviewGesture(Context context,android.util.AttributeSet attrs){super(context,attrs);}
        @Override public boolean isEnabled(){return !routingDesignerTouch&&super.isEnabled();}
        @Override public boolean dispatchTouchEvent(android.view.MotionEvent event){boolean previous=routingDesignerTouch;routingDesignerTouch=true;try{return super.dispatchTouchEvent(event);}finally{routingDesignerTouch=previous;}}
    }
    private static int liveWebViews;
    /** UI-thread diagnostic count of successfully constructed, not-yet-destroyed plugin viewports. */
    public static int liveWebViewCount(){return liveWebViews;}
    /** Blank platform viewport; project HTML, scripts and navigation are never loaded. */
    public static final class PreviewWebView extends WebView {
        private boolean released,counted;
        public PreviewWebView(Context context,android.util.AttributeSet attrs){
            super(context,attrs);
            try{
                android.webkit.WebSettings settings=getSettings();
                settings.setJavaScriptEnabled(false);settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);
                settings.setBlockNetworkLoads(true);settings.setBlockNetworkImage(true);
                settings.setAllowFileAccessFromFileURLs(false);settings.setAllowUniversalAccessFromFileURLs(false);
                settings.setDomStorageEnabled(false);settings.setDatabaseEnabled(false);settings.setGeolocationEnabled(false);
                settings.setSupportMultipleWindows(false);settings.setBuiltInZoomControls(false);settings.setDisplayZoomControls(false);
                settings.setMediaPlaybackRequiresUserGesture(true);
                setWebViewClient(new android.webkit.WebViewClient(){
                    @Override public boolean shouldOverrideUrlLoading(WebView view,String url){return true;}
                    @Override public boolean shouldOverrideUrlLoading(WebView view,android.webkit.WebResourceRequest request){return true;}
                });
                setFocusable(false);setFocusableInTouchMode(false);setSaveEnabled(false);setSaveFromParentEnabled(false);
                setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                liveWebViews++;counted=true;
            }catch(RuntimeException|Error failure){super.destroy();throw failure;}
        }
        @Override public boolean onInterceptTouchEvent(android.view.MotionEvent event){return false;}
        @Override public boolean onTouchEvent(android.view.MotionEvent event){return true;}
        @Override public boolean dispatchGenericMotionEvent(android.view.MotionEvent event){return true;}
        @Override public boolean dispatchKeyEvent(android.view.KeyEvent event){return true;}
        @Override public boolean performClick(){return false;}
        @Override public boolean performLongClick(){return false;}
        @Override public void destroy(){if(released)return;super.destroy();released=true;if(counted){counted=false;liveWebViews--;}}
        public boolean isPreviewReleased(){return released;}
    }
    /** Called only for disposed, host-owned preview trees; no global WebView state is changed. */
    @Override public void release(View tree){models.release(tree);try{releaseTree(tree);}finally{if(models.size()==0)previewIds.clear();}}
    public static void releaseTree(View tree){
        if(tree instanceof PreviewWebView&&((PreviewWebView)tree).isPreviewReleased())return;
        RuntimeException failure=null;
        if(tree instanceof ViewGroup){
            ViewGroup group=(ViewGroup)tree;List<View> children=new ArrayList<>();
            for(int i=0;i<group.getChildCount();i++)children.add(group.getChildAt(i));
            for(View child:children)try{releaseTree(child);}catch(RuntimeException error){if(failure==null)failure=error;else failure.addSuppressed(error);}
        }
        if(tree instanceof WebView)try{
            if(tree.getParent() instanceof ViewGroup)((ViewGroup)tree.getParent()).removeView(tree);
            ((WebView)tree).removeAllViews();((WebView)tree).destroy();
        }catch(RuntimeException error){if(failure==null)failure=error;else failure.addSuppressed(error);}
        if(failure!=null)throw failure;
    }
    /** SDK resource-only inflater entry; attrs originate from the validated compiled archive. */
    public static View inflateNativeLeaf(Context context,String tag,android.util.AttributeSet attrs){
        if(tag.equals("WebView"))return new PreviewWebView(context,attrs);
        if(tag.equals("GestureOverlayView"))return new PreviewGesture(context,attrs);
        if(tag.equals("SurfaceView"))return new SurfaceView(context,attrs);
        if(tag.equals("TextureView"))return new DesignerTextureView(context,attrs,0,0);
        if(tag.equals("VideoView"))return new VideoView(context,attrs);
        if(tag.equals("QuickContactBadge")){QuickContactBadge badge=new QuickContactBadge(context,attrs);badge.setOnClickListener(null);return badge;}
        if(tag.equals("NumberPicker"))return new PreviewNumber(nativeContext(context),attrs);
        if(tag.equals("CalendarView"))return new PreviewCalendar(nativeContext(context),attrs);
        return null;
    }
    private static QuickContactBadge contact(Context context){
        QuickContactBadge badge=new QuickContactBadge(context);badge.setOnClickListener(null);
        try{badge.setImageDrawable(new com.termux.ide.designer.drawables.VectorDrawablePlugin().vector(WidgetIcons.ANDROID));}
        catch(java.io.IOException error){throw new IllegalStateException("Invalid pinned upstream placeholder",error);}
        return badge;
    }
    @Override public View create(Context context,String tag) { if(tag.equals("Spinner")||tag.equals("ListView")||tag.equals("GridView"))context=rowContext(context);switch(tag){case "WebView":return new PreviewWebView(context,null);case "AbsoluteLayout":return new AbsoluteLayout(context);case "AnalogClock":return new AnalogClock(context);case "GestureOverlayView":return new PreviewGesture(context);case "SurfaceView":return new SurfaceView(context);case "TextureView":return new DesignerTextureView(context,null,0,0);case "VideoView":return new VideoView(context);case "QuickContactBadge":return contact(context);case "NumberPicker":case "CalendarView":return create(context,tag,"");case "Chronometer":return new Chronometer(context);case "TextClock":return new TextClock(context);case "DigitalClock":return new DigitalClock(context);case "Spinner":{Spinner v=new Spinner(context);v.setAdapter(new SpinnerAdapter<Spinner>().previewAdapter(context));return v;}case "ListView":{ListView v=new ListView(context);v.setAdapter(new ListViewAdapter<ListView>().previewAdapter(context));return v;}case "GridView":{GridView v=new GridView(context);v.setAdapter(new GridViewAdapter<GridView>().previewAdapter(context));return v;}case "ViewAnimator":return new ViewAnimator(context);case "ViewSwitcher":return new ViewSwitcher(context);case "TextSwitcher":return new TextSwitcher(context);case "ImageSwitcher":return new ImageSwitcher(context);case "ViewFlipper":return new ViewFlipper(context);case "AutoCompleteTextView":return new AutoCompleteTextView(context);case "MultiAutoCompleteTextView":return new MultiAutoCompleteTextView(context);case "CheckedTextView":return new CheckedTextView(context);case "ImageButton":return new ImageButton(context);case "GridLayout":return new GridLayout(context);case "RadioGroup":return new RadioGroup(context);case "ToggleButton":return new ToggleButton(context);case "RatingBar":return new RatingBar(context);default:return null;} }
    @Override @SuppressWarnings({"rawtypes","unchecked"})
    public boolean apply(View view,String name,String value,Values values) {
        String tag=tag(view);
        if(!Arrays.asList(attributes(tag)).contains(name))return false;
        String authoredValue=value;boolean typedReference=false,typedLiteral=values instanceof WidgetPlugin.TypedValues&&((WidgetPlugin.TypedValues)values).literal(name);
        if(!typedLiteral&&value!=null&&value.startsWith("@")&&!DRAWABLE.contains(name)&&!IMAGE.contains(name)&&!name.equals("entries")&&!name.equals("checkedButton")&&values.snapshot()!=null)try{
            com.termux.ide.plugin.api.ResourcePlugin.Value typed=values.snapshot().resolve(value);
            if(typed!=null){value=typed.text;typedReference=true;typedLiteral=typed.literalString;}
        }catch(java.io.IOException invalid){throw new IllegalArgumentException(invalid.getMessage(),invalid);}
        if(value==null||value.length()>256||!typedLiteral&&value.startsWith("@")&&!DRAWABLE.contains(name)&&!IMAGE.contains(name)&&!name.equals("entries")&&!name.equals("checkedButton")&&!(COLOR.contains(name)&&value.equals("@null"))||!typedLiteral&&value.startsWith("?"))throw new IllegalArgumentException("Unresolved widget attribute");
        if(view instanceof PreviewCalendar&&LEGACY_CALENDAR.contains(name)&&!((PreviewCalendar)view).legacy)throw new UnsupportedOperationException("Use a legacy named CalendarView style for "+name);
        if(DATES.contains(name)){
            if(!value.matches("[0-9]{1,13}|[0-9]{1,2}/[0-9]{1,2}/[0-9]{4}"))throw new IllegalArgumentException("Expected MM/dd/yyyy or epoch milliseconds");
            long date=com.itsaky.androidide.inflater.internal.utils.BasicParseUtilsKt.parseDate(value);
            if(date< -2209075200000L||date>4134067200000L)throw new IllegalArgumentException("Calendar dates must be within1900..2100");
            CalendarView calendar=(CalendarView)view;
            if(name.equals("minDate")&&date>calendar.getMaxDate()||name.equals("maxDate")&&date<calendar.getMinDate())throw new IllegalArgumentException("Calendar minDate exceeds maxDate");
        }
        if(name.equals("format")){
            int slots=0;
            for(int i=0;i<value.length();i++)if(value.charAt(i)=='%'){
                if(++i>=value.length())throw new IllegalArgumentException("Incomplete clock format");
                char token=value.charAt(i);if(token=='s'){if(++slots>1)throw new IllegalArgumentException("One clock placeholder maximum");}
                else if(token!='%')throw new IllegalArgumentException("Clock format supports %s and %% only");
            }
        }
        if(name.equals("timeZone")){
            boolean known=Arrays.asList(java.util.TimeZone.getAvailableIDs()).contains(value);
            if(!known&&!value.matches("GMT[+-](?:0[0-9]|1[0-4]):[0-5][0-9]"))throw new IllegalArgumentException("Unknown time zone");
        }
        if(name.equals("entries")&&!local(values,value).matches(values.snapshot() instanceof com.termux.ide.plugin.api.ResourcePlugin.ModuleSnapshot
                ? "@(?:[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*:)?array/[a-z_][a-z0-9_]*"
                : "@array/[a-z_][a-z0-9_]*"))throw new IllegalArgumentException("Expected selected string array");
        if(DRAWABLE.contains(name)||IMAGE.contains(name)){
            if(!value.equals("@null")&&!local(values,value).matches("@(?:android:)?(?:drawable|mipmap)/[a-z_][a-z0-9_]*")&&!value.startsWith("#"))throw new IllegalArgumentException("Expected drawable snapshot reference");
            if(value.startsWith("#"))android.graphics.Color.parseColor(value);
        }
        if(name.equals("gravity")){
            Set<String> flags=set("top bottom left right start end center center_horizontal center_vertical fill fill_horizontal fill_vertical clip_horizontal clip_vertical");
            for(String flag:value.split("\\|",-1))if(!flags.contains(flag.trim()))throw new IllegalArgumentException("Unknown gravity flag");
        }
        if(name.equals("autoLink")){
            String[] flags=value.split("\\|",-1);for(int i=0;i<flags.length;i++){flags[i]=flags[i].trim();if(!LINK_FLAGS.contains(flags[i]))throw new IllegalArgumentException("Unknown autoLink flag");}value=String.join("|",flags);
        }
        if(COLOR.contains(name)&&!value.equals("@null"))android.graphics.Color.parseColor(value);
        if(BOOL.contains(name)&&!value.equals("true")&&!value.equals("false"))throw new IllegalArgumentException("Expected boolean");
        if(ENUM.containsKey(name)&&!ENUM.get(name).contains(value))throw new IllegalArgumentException("Unknown enum");
        if(name.equals("orientation")&&!value.equals("horizontal")&&!value.equals("vertical"))throw new IllegalArgumentException("Unknown orientation");
        if(name.equals("fadeOffset")){long number=Long.parseLong(value);if(number<0||number>60000)throw new IllegalArgumentException("Gesture fade offset must be0..60000ms");}
        if(FLOAT.contains(name)) {
            float number=Float.parseFloat(value);
            if(name.startsWith("gestureStroke")&&(number<0||name.equals("gestureStrokeSquarenessThreshold")&&number>1||name.equals("gestureStrokeAngleThreshold")&&number>90||name.equals("gestureStrokeWidth")&&number>256||name.equals("gestureStrokeLengthThreshold")&&number>65536))throw new IllegalArgumentException("Gesture number out of bounds");
            if(!Float.isFinite(number)||Math.abs(number)>36000||name.equals("stepSize")&&(number<=0||number>20)||name.equals("rating")&&(number<0||number>100)||name.equals("alpha")&&(number<0||number>1)||name.startsWith("scale")&&Math.abs(number)>100||name.equals("weightSum")&&(number<0||number>10000))throw new IllegalArgumentException("Widget number out of bounds");
        }
        if(INTEGER.contains(name)) {
            int number=name.equals("numColumns")&&value.equals("auto_fit")?-1:name.equals("marqueeRepeatLimit")&&value.equals("marquee_forever")?-1:integer(value);
            if(name.equals("firstDayOfWeek")&&(number<1||number>7)||name.equals("shownWeekCount")&&(number<1||number>6))throw new IllegalArgumentException("Calendar week value out of bounds");
            if(name.equals("numColumns")&&(number< -1||number==0||number>128))throw new IllegalArgumentException("Grid columns must be auto_fit or 1..128");
            if(name.equals("marqueeRepeatLimit")&&(number< -1||number>10000))throw new IllegalArgumentException("Marquee repeat limit must be -1..10000");
            if(name.equals("flipInterval")&&(number<100||number>60000))throw new IllegalArgumentException("Preview flipInterval must be 100..60000 ms");
            if(Math.abs((long)number)>65536||name.equals("completionThreshold")&&(number<1||number>1000)||name.equals("numStars")&&(number<1||number>20)||Arrays.asList("lines","minLines","maxLines").contains(name)&&(number<0||number>1000)||(name.endsWith("Count")&&(number<1||number>128))||name.equals("baselineAlignedChildIndex")&&(!(view instanceof LinearLayout)||number<0||number>=((LinearLayout)view).getChildCount()))throw new IllegalArgumentException("Widget integer out of bounds");
        }
        if(DIMENSION.contains(name)) {
            float number=values.dimension(value);
            if(!Float.isFinite(number)||Math.abs(number)>65536||(name.equals("elevation")||name.startsWith("min")||name.startsWith("max")||name.equals("fadingEdgeLength")||name.equals("lineHeight")||name.equals("drawablePadding")||name.startsWith("switch")||name.equals("columnWidth")||name.equals("horizontalSpacing")||name.equals("verticalSpacing")||name.equals("dividerHeight")||name.equals("thumbTextPadding"))&&number<0)throw new IllegalArgumentException("Widget dimension out of bounds");
        }
        if(POPUP.contains(name)&&!Arrays.asList("match_parent","fill_parent","wrap_content").contains(value)){
            float number=values.dimension(value);if(!Float.isFinite(number)||number<0||number>65536)throw new IllegalArgumentException("Popup dimension out of bounds");
        }
        boolean originalReference=typedReference&&(BOOL.contains(name)||FLOAT.contains(name)||DIMENSION.contains(name)||INTEGER.contains(name)||STRING.contains(name)||COLOR.contains(name)||POPUP.contains(name)||DATES.contains(name)||name.equals("gravity"));
        if(originalReference){
            com.android.aaptcompiler.AaptResourceType type=SdkReferences.tryParseReference(authoredValue).getReference().getName().getType();
            if(BOOL.contains(name)&&type!=com.android.aaptcompiler.AaptResourceType.BOOL||INTEGER.contains(name)&&type!=com.android.aaptcompiler.AaptResourceType.INTEGER||DIMENSION.contains(name)&&type!=com.android.aaptcompiler.AaptResourceType.DIMEN||COLOR.contains(name)&&type!=com.android.aaptcompiler.AaptResourceType.COLOR)originalReference=false;
        }
        return dispatch(view,name,originalReference?authoredValue:value,values,true);
    }
    private static String local(Values values,String reference){com.termux.ide.plugin.api.ResourcePlugin.Snapshot snapshot=values.snapshot();return com.termux.ide.plugin.api.ResourcePlugin.Namespace.local(snapshot instanceof com.termux.ide.plugin.api.ResourcePlugin.ModuleSnapshot?((com.termux.ide.plugin.api.ResourcePlugin.ModuleSnapshot)snapshot).namespace():"",reference);}
    private static final class LiteralValues implements WidgetPlugin.LiteralInput {
        private final Values source;
        LiteralValues(Values source){this.source=source;}
        public boolean literalInput(){return true;}
        public com.termux.ide.plugin.api.ResourcePlugin.Snapshot snapshot(){return source.snapshot();}
        public boolean nativeLiterals(){return source.nativeLiterals();}
        public int identifier(String value,int fallback){return source.identifier(value,fallback);}
        public float dimension(String value){return source.dimension(value);}
        public int gravity(String value){return source.gravity(value);}
        public String[] stringArray(String value){return source.stringArray(value);}
        public android.graphics.drawable.Drawable drawable(String value){return source.drawable(value);}
    }
    boolean applyIdentity(View view,String name,String value,Values values){return dispatch(view,name,value,values,false);}
    @SuppressWarnings({"rawtypes","unchecked"})
    private boolean dispatch(View view,String name,String value,Values values,boolean record){
        // A bound preview owns one original adapter/model for its lifetime. Resolver
        // callbacks are borrowed only for this invocation and cannot retain the host.
        com.itsaky.androidide.inflater.internal.ViewImpl model=models.get(view);
        IViewAdapter adapter=model==null?adapter(tag(view)):model.getPreviewAdapter();
        boolean literal=values instanceof WidgetPlugin.TypedValues&&((WidgetPlugin.TypedValues)values).literal(name);
        adapter.setValues(literal?new LiteralValues(values):values);
        try {
            if(model==null)return adapter.applyDirect(view,name,value);
            com.itsaky.androidide.inflater.IAttribute existing=model.findAttribute(name,"http://schemas.android.com/apk/res/android");
            com.itsaky.androidide.inflater.INamespace namespace=existing==null?com.itsaky.androidide.inflater.INamespace.ANDROID:existing.getNamespace();
            com.itsaky.androidide.inflater.internal.AttributeImpl attribute=new com.itsaky.androidide.inflater.internal.AttributeImpl(namespace,name,value);
            if(record)model.addAttribute(attribute,true,true);else model.applyAttribute(attribute);
            return model.getLastAttributeApplied();
        } finally {adapter.setValues(PreviewModelTree.NO_VALUES);}
    }
}
