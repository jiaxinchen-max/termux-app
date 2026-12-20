package com.termux.floatingime;

import android.content.Context;

/** Layout-only access for the application's themed settings UI. No input content is exposed. */
public final class KeyboardSettings {
    private KeyboardSettings() { }
    private static KeyboardPreferences load(Context context) {
        return new KeyboardPreferences(context,context.getResources().getConfiguration().orientation==2);
    }
    public static boolean floating(Context context){return load(context).floating;}
    public static void floating(Context context,boolean value){KeyboardPreferences p=load(context);p.floating=value;p.save();}
    public static float width(Context context){return load(context).width;}
    public static void width(Context context,float value){KeyboardPreferences p=load(context);p.width=FloatingGeometry.clamp(value,.4f,1);p.save();}
    public static float height(Context context){return load(context).height;}
    public static void height(Context context,float value){KeyboardPreferences p=load(context);p.height=value==0?0:FloatingGeometry.clamp(value,.1f,.95f);p.save();}
    public static float opacity(Context context){return load(context).opacity;}
    public static void opacity(Context context,float value){KeyboardPreferences p=load(context);p.opacity=FloatingGeometry.clamp(value,.45f,1);p.save();}
    public static void reset(Context context){AppKeyboard.hideAll();context.getSharedPreferences("keyboard_layout",Context.MODE_PRIVATE).edit().clear().apply();}
}
