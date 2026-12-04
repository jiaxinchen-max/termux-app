package com.termux.ide.designer.drawables;

import android.content.Context;
import android.graphics.Color;
import android.util.TypedValue;
import android.graphics.drawable.Drawable;
import java.io.IOException;

/** SDK scalar bridge for already-normalized literals; no resource table, project classes or parser. */
public abstract class LiteralDrawableValues {
    public interface Lookup { Drawable resolve(Context context,String value)throws IOException; }
    private Lookup lookup;
    public final void useLookup(Lookup value){lookup=value;}
    protected final boolean isStateName(String value){return value.startsWith("state_");}
    protected final boolean isPercent(String value){return value.endsWith("%");}
    protected final float percentNumber(String value){return Float.parseFloat(value.substring(0,value.length()-1));}
    protected final int parseLayerId(String value){
        switch(value){case "@android:id/progress":return android.R.id.progress;case "@android:id/secondaryProgress":return android.R.id.secondaryProgress;case "@android:id/background":return android.R.id.background;default:throw new IllegalArgumentException("Unsupported layer ID");}
    }
    protected final int parseGravity(String value){
        int result=0;for(String flag:value.split("\\|"))switch(flag.trim()){
            case "no_gravity":break;case "left":result|=android.view.Gravity.LEFT;break;case "right":result|=android.view.Gravity.RIGHT;break;
            case "start":result|=android.view.Gravity.START;break;case "end":result|=android.view.Gravity.END;break;
            case "top":result|=android.view.Gravity.TOP;break;case "bottom":result|=android.view.Gravity.BOTTOM;break;
            case "center":result|=android.view.Gravity.CENTER;break;case "center_horizontal":result|=android.view.Gravity.CENTER_HORIZONTAL;break;case "center_vertical":result|=android.view.Gravity.CENTER_VERTICAL;break;
            case "fill":result|=android.view.Gravity.FILL;break;case "fill_horizontal":result|=android.view.Gravity.FILL_HORIZONTAL;break;case "fill_vertical":result|=android.view.Gravity.FILL_VERTICAL;break;
            case "clip_horizontal":result|=android.view.Gravity.CLIP_HORIZONTAL;break;case "clip_vertical":result|=android.view.Gravity.CLIP_VERTICAL;break;
            default:throw new IllegalArgumentException("Unsupported gravity flag");
        }return result;
    }
    protected final Drawable parseDrawable(Context context,String value)throws IOException {
        if(lookup==null)throw new IOException("Drawable resolver is unavailable");
        return lookup.resolve(context,value);
    }
    protected final float parseFloatDimension(Context context,String value) {
        int suffix=value.endsWith("dip")?3:2;
        int unit=value.endsWith("sp")?TypedValue.COMPLEX_UNIT_SP:value.endsWith("px")?TypedValue.COMPLEX_UNIT_PX:TypedValue.COMPLEX_UNIT_DIP;
        return TypedValue.applyDimension(unit,Float.parseFloat(value.substring(0,value.length()-suffix)),context.getResources().getDisplayMetrics());
    }
    protected final int parseDimension(Context context,String value) {
        float pixels=parseFloatDimension(context,value);return pixels>0?Math.max(1,Math.round(pixels)):0;
    }
    protected final int parseDimensionOffset(Context context,String value) {return (int)parseFloatDimension(context,value);}
    protected final int parseColor(Context context,String value) {
        if(value.length()==4||value.length()==5){StringBuilder expanded=new StringBuilder("#");for(int i=1;i<value.length();i++)expanded.append(value.charAt(i)).append(value.charAt(i));value=expanded.toString();}
        return Color.parseColor(value);
    }
    protected final boolean parseBoolean(String value) {return Boolean.parseBoolean(value);}
    protected final int parseInteger(String value,int fallback) {return Integer.parseInt(value);}
}
