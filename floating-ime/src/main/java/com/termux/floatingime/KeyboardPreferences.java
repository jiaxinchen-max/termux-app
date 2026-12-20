package com.termux.floatingime;

import android.content.Context;
import android.content.SharedPreferences;

final class KeyboardPreferences {
    private final SharedPreferences store;
    private final String prefix;
    boolean floating,collapsed,chinese,nineKey;
    float x,y,width,height,opacity;
    KeyboardPreferences(Context context,boolean landscape) {
        store=context.getSharedPreferences("keyboard_layout",Context.MODE_PRIVATE);
        prefix=landscape?"landscape.":"portrait.";
        floating=bool("floating",true);collapsed=bool("collapsed",false);chinese=bool("chinese",true);
        nineKey=bool("nineKey",false);
        x=number(prefix+"x",.5f,0,1);y=number(prefix+"y",.96f,0,1);
        width=number(prefix+"width",landscape?.64f:.92f,.4f,1);
        height=number(prefix+"height",landscape?.76f:0,0,.95f);
        // Earlier versions wrote the default on every language/layout change. Treat that
        // default as automatic, while retaining distinguishable manually resized heights.
        if(!landscape && !bool(prefix+"customHeight",false) && Math.abs(height-.48f)<.0001f)height=0;
        opacity=number("opacity",.92f,.45f,1);
    }
    private boolean bool(String key,boolean fallback) {
        try{return store.getBoolean(key,fallback);}catch(ClassCastException e){return fallback;}
    }
    private float number(String key,float fallback,float min,float max) {
        try {
            float value=store.getFloat(key,fallback);
            return Float.isNaN(value)||Float.isInfinite(value)?fallback:FloatingGeometry.clamp(value,min,max);
        } catch(ClassCastException e){return fallback;}
    }
    void save() {
        store.edit().putBoolean("floating",floating).putBoolean("collapsed",collapsed).putBoolean("chinese",chinese)
            .putBoolean("nineKey",nineKey)
            .putFloat(prefix+"x",FloatingGeometry.clamp(x,0,1)).putFloat(prefix+"y",FloatingGeometry.clamp(y,0,1))
            .putFloat(prefix+"width",FloatingGeometry.clamp(width,.4f,1))
            .putFloat(prefix+"height",FloatingGeometry.clamp(height,0,.95f))
            .putBoolean(prefix+"customHeight",height>0)
            .putFloat("opacity",FloatingGeometry.clamp(opacity,.45f,1)).apply();
    }
}
