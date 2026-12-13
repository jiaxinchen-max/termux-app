package com.termux.ui.platform;

import android.content.Context;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;

import com.termux.ui.R;
import android.content.res.Configuration;
import java.util.*;

/** UI-only appearance. An explicit local mode keeps it independent of the host terminal theme. */
public enum UiThemePreference {
    AUTO("auto", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, R.string.local_games_theme_auto),
    LIGHT("light", AppCompatDelegate.MODE_NIGHT_NO, R.string.local_games_theme_light),
    DARK("dark", AppCompatDelegate.MODE_NIGHT_YES, R.string.local_games_theme_dark),
    CREAM("cream", AppCompatDelegate.MODE_NIGHT_NO, R.string.local_games_theme_cream),
    GLOSSY_BLACK("glossy_black", AppCompatDelegate.MODE_NIGHT_YES, R.string.local_games_theme_glossy_black);

    private static final Map<AppCompatActivity,UiThemePreference> APPLIED=Collections.synchronizedMap(new WeakHashMap<>());
    private final String storageValue;
    private final int nightMode;
    private final int label;

    UiThemePreference(String storageValue, int nightMode, int label) {
        this.storageValue = storageValue;
        this.nightMode = nightMode;
        this.label = label;
    }

    public String getStorageValue() { return storageValue; }
    public int getNightMode() { return nightMode; }
    public int getLabelRes() { return label; }

    public static UiThemePreference fromStorageValue(String value) {
        for (UiThemePreference choice : values()) {
            if (choice.storageValue.equals(value)) return choice;
        }
        throw new IllegalArgumentException("unknown_ui_theme:" + value);
    }

    public static UiThemePreference load(Context context) {
        return fromStorageValue(context.getApplicationContext()
            .getSharedPreferences("local_games_settings", Context.MODE_PRIVATE)
            .getString("ui_theme", AUTO.storageValue));
    }

    public void save(Context context) {
        context.getApplicationContext().getSharedPreferences("local_games_settings", Context.MODE_PRIVATE)
            .edit().putString("ui_theme", storageValue).apply();
    }

    /** Applies palette attributes without changing a wrapped context's base widget theme. */
    public static void applyPalette(Context context) {
        UiThemePreference choice=load(context);
        context.getTheme().applyStyle(R.style.ThemeOverlay_TermuxLocalGames_Palette_Default,true);
        if(choice==CREAM)context.getTheme().applyStyle(R.style.ThemeOverlay_TermuxLocalGames_Palette_Cream,true);
        else if(choice==GLOSSY_BLACK)context.getTheme().applyStyle(R.style.ThemeOverlay_TermuxLocalGames_Palette_GlossyBlack,true);
    }

    /** Apply before views are inflated; same-night palette changes also require rebuilding views. */
    public static void applyTo(AppCompatActivity activity) {
        UiThemePreference choice=load(activity),previous=APPLIED.get(activity);int mode=choice.getNightMode();
        if(previous==choice&&activity.getDelegate().getLocalNightMode()==mode)return;
        int current=activity.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK;
        int target=mode==AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            ?activity.getApplicationContext().getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK
            :mode==AppCompatDelegate.MODE_NIGHT_YES?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO;
        APPLIED.put(activity,choice);
        if(activity.getDelegate().getLocalNightMode()!=mode)activity.getDelegate().setLocalNightMode(mode);
        applyPalette(activity);
        if(previous!=null&&previous!=choice&&current==target&&!activity.isFinishing())activity.recreate();
    }
}
