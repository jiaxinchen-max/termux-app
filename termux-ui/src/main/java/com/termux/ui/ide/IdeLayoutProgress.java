package com.termux.ui.ide;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.widget.*;
import java.util.*;
import java.util.function.*;
import org.w3c.dom.Element;

/** Small SDK widget/attribute bridge; optional drawable parsing stays in the external plugin. */
final class IdeLayoutProgress {
    private static final Map<String,Integer> STYLES=new LinkedHashMap<>();
    static {
        STYLES.put("@android:style/Widget.ProgressBar",android.R.style.Widget_ProgressBar);
        STYLES.put("@android:style/Widget.ProgressBar.Horizontal",android.R.style.Widget_ProgressBar_Horizontal);
        STYLES.put("@android:style/Widget.ProgressBar.Small",android.R.style.Widget_ProgressBar_Small);
        STYLES.put("@android:style/Widget.ProgressBar.Large",android.R.style.Widget_ProgressBar_Large);
        STYLES.put("@android:style/Widget.Material.ProgressBar",android.R.style.Widget_Material_ProgressBar);
        STYLES.put("@android:style/Widget.Material.ProgressBar.Horizontal",android.R.style.Widget_Material_ProgressBar_Horizontal);
        STYLES.put("@android:style/Widget.Material.ProgressBar.Small",android.R.style.Widget_Material_ProgressBar_Small);
        STYLES.put("@android:style/Widget.Material.ProgressBar.Large",android.R.style.Widget_Material_ProgressBar_Large);
        STYLES.put("@android:style/Widget.SeekBar",android.R.style.Widget_SeekBar);
        STYLES.put("@android:style/Widget.Material.SeekBar",android.R.style.Widget_Material_SeekBar);
        STYLES.put("@android:style/Widget.Material.SeekBar.Discrete",android.R.style.Widget_Material_SeekBar_Discrete);
    }
    static final Set<String> ATTRIBUTES=set("min max progress secondaryProgress indeterminate progressDrawable indeterminateDrawable progressTint progressBackgroundTint secondaryProgressTint indeterminateTint progressTintMode progressBackgroundTintMode secondaryProgressTintMode indeterminateTintMode minWidth minHeight maxWidth maxHeight enabled paddingStart paddingEnd paddingHorizontal paddingVertical");
    static final Set<String> SEEK_ATTRIBUTES=set("thumb tickMark thumbTint tickMarkTint thumbTintMode tickMarkTintMode thumbOffset splitTrack");
    static String canonical(String reference){return reference.startsWith("android:")?"@android:style/"+reference.substring(8):reference;}
    static int styleId(String reference){return STYLES.getOrDefault(canonical(reference),0);}
    static boolean tag(String tag){return tag.equals("ProgressBar")||tag.equals("SeekBar");}
    static boolean accepts(String tag,String reference){return styleId(reference)!=0&&(tag.equals("SeekBar")?reference.contains(".SeekBar"):tag.equals("ProgressBar")&&reference.contains(".ProgressBar"));}
    static List<String> styles(String tag){List<String> result=new ArrayList<>();for(String name:STYLES.keySet())if(accepts(tag,name))result.add(name);return result;}
    static View create(Context context,String tag,String style){int id=styleId(style);return tag.equals("SeekBar")?(id==0?new SeekBar(context):new SeekBar(context,null,0,id)):(id==0?new ProgressBar(context):new ProgressBar(context,null,0,id));}
    static void apply(ProgressBar bar,Element element,Function<String,Drawable> drawable,ToIntFunction<String> pixels,ToIntFunction<String> offsets,Consumer<String> warn){
        int min=Build.VERSION.SDK_INT>=26?bar.getMin():0,max=bar.getMax();
        min=integer(element,"min",min,warn);max=Math.max(min,integer(element,"max",max,warn));
        if(Build.VERSION.SDK_INT>=26)bar.setMin(Math.min(bar.getMin(),min));else if(min!=0)warn.accept("min requires Android 8+");
        bar.setMax(max);if(Build.VERSION.SDK_INT>=26)bar.setMin(min);
        // A new drawable must receive range/progress and final tints, including explicit @null.
        if(has(element,"progressDrawable"))bar.setProgressDrawable(drawable.apply(attr(element,"progressDrawable")));
        if(has(element,"indeterminateDrawable"))bar.setIndeterminateDrawable(drawable.apply(attr(element,"indeterminateDrawable")));
        if(has(element,"indeterminate")){String raw=attr(element,"indeterminate");if(bool(raw)){bar.setIndeterminate(Boolean.parseBoolean(raw));if(raw.equals("false")&&bar.isIndeterminate())warn.accept("Determinate ProgressBar requires a horizontal style");}else warn.accept("indeterminate="+raw);}
        bar.setSecondaryProgress(integer(element,"secondaryProgress",bar.getSecondaryProgress(),warn));bar.setProgress(integer(element,"progress",bar.getProgress(),warn));
        if(has(element,"enabled")){String raw=attr(element,"enabled");if(bool(raw))bar.setEnabled(Boolean.parseBoolean(raw));else warn.accept("enabled="+raw);}
        for(String name:Arrays.asList("minWidth","minHeight","maxWidth","maxHeight"))if(has(element,name)){
            int n=pixels.applyAsInt(attr(element,name));
            // The same XML minWidth/minHeight are also consumed by View's constructor.
            if(name.equals("minWidth"))bar.setMinimumWidth(n);else if(name.equals("minHeight"))bar.setMinimumHeight(n);
            if(Build.VERSION.SDK_INT<29){warn.accept(name+" requires Android 10+");continue;}
            switch(name){case "minWidth":bar.setMinWidth(n);break;case "minHeight":bar.setMinHeight(n);break;case "maxWidth":bar.setMaxWidth(n);break;case "maxHeight":bar.setMaxHeight(n);break;}
        }
        for(String name:Arrays.asList("progressTint","secondaryProgressTint","progressBackgroundTint","indeterminateTint"))if(has(element,name))try{
            String raw=attr(element,name);ColorStateList color=raw.equals("@null")?null:color(raw);
            switch(name){case "progressTint":bar.setProgressTintList(color);break;case "secondaryProgressTint":bar.setSecondaryProgressTintList(color);break;case "progressBackgroundTint":bar.setProgressBackgroundTintList(color);break;case "indeterminateTint":bar.setIndeterminateTintList(color);break;}
        }catch(IllegalArgumentException error){warn.accept(name+"="+attr(element,name)+" (literal color only)");}
        for(String name:Arrays.asList("progressTintMode","secondaryProgressTintMode","progressBackgroundTintMode","indeterminateTintMode"))if(has(element,name))try{
            PorterDuff.Mode mode=mode(attr(element,name));switch(name){case "progressTintMode":bar.setProgressTintMode(mode);break;case "secondaryProgressTintMode":bar.setSecondaryProgressTintMode(mode);break;case "progressBackgroundTintMode":bar.setProgressBackgroundTintMode(mode);break;case "indeterminateTintMode":bar.setIndeterminateTintMode(mode);break;}
        }catch(IllegalArgumentException error){warn.accept(name+"="+attr(element,name));}
        if(bar instanceof SeekBar){SeekBar seek=(SeekBar)bar;
            if(has(element,"thumb"))seek.setThumb(drawable.apply(attr(element,"thumb")));
            if(has(element,"tickMark"))seek.setTickMark(drawable.apply(attr(element,"tickMark")));
            if(has(element,"thumbOffset"))seek.setThumbOffset(offsets.applyAsInt(attr(element,"thumbOffset")));
            if(has(element,"splitTrack")){String raw=attr(element,"splitTrack");if(bool(raw))seek.setSplitTrack(Boolean.parseBoolean(raw));else warn.accept("splitTrack="+raw);}
            for(String name:Arrays.asList("thumbTint","tickMarkTint"))if(has(element,name))try{String raw=attr(element,name);ColorStateList color=raw.equals("@null")?null:color(raw);if(name.equals("thumbTint"))seek.setThumbTintList(color);else seek.setTickMarkTintList(color);}catch(IllegalArgumentException error){warn.accept(name+"="+attr(element,name));}
            for(String name:Arrays.asList("thumbTintMode","tickMarkTintMode"))if(has(element,name))try{if(name.equals("thumbTintMode"))seek.setThumbTintMode(mode(attr(element,name)));else seek.setTickMarkTintMode(mode(attr(element,name)));}catch(IllegalArgumentException error){warn.accept(name+"="+attr(element,name));}
        }
    }
    private static ColorStateList color(String raw){if(raw.matches("#[0-9a-fA-F]{3,4}")){StringBuilder full=new StringBuilder("#");for(int i=1;i<raw.length();i++)full.append(raw.charAt(i)).append(raw.charAt(i));raw=full.toString();}return ColorStateList.valueOf(Color.parseColor(raw));}
    private static PorterDuff.Mode mode(String value){if(!set("src_over src_in src_atop multiply screen add").contains(value))throw new IllegalArgumentException();return PorterDuff.Mode.valueOf(value.toUpperCase(Locale.ROOT));}
    private static int integer(Element e,String name,int fallback,Consumer<String> warn){if(!has(e,name))return fallback;try{int n=Integer.parseInt(attr(e,name));if(n< -1000000||n>1000000)throw new NumberFormatException();return n;}catch(NumberFormatException error){warn.accept(name+"="+attr(e,name));return fallback;}}
    private static boolean has(Element e,String name){return e.hasAttributeNS(IdeLayoutDocument.ANDROID,name);}
    private static String attr(Element e,String name){return e.getAttributeNS(IdeLayoutDocument.ANDROID,name);}
    private static boolean bool(String text){return text.equals("true")||text.equals("false");}
    private static Set<String> set(String names){return new LinkedHashSet<>(Arrays.asList(names.split(" ")));}
    private IdeLayoutProgress(){ }
}
