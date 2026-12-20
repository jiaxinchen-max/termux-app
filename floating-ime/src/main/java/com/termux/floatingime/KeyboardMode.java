package com.termux.floatingime;

import android.content.Context;

/** The implementation choice is app-wide and deliberately separate from resettable layout. */
public final class KeyboardMode {
    private KeyboardMode() { }
    public static boolean builtIn(Context context) {
        try { return !"system".equals(context.getSharedPreferences("keyboard_mode",0).getString("mode","builtin")); }
        catch (ClassCastException corrupt) { return true; }
    }
    public static void setBuiltIn(Context context, boolean builtIn) {
        AppKeyboard.hideAll();
        context.getSharedPreferences("keyboard_mode",0).edit().putString("mode",builtIn?"builtin":"system").apply();
    }
}
