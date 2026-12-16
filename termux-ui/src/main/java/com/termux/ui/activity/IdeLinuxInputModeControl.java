package com.termux.ui.activity;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.Button;
import android.widget.Toast;
import androidx.appcompat.widget.TooltipCompat;
import com.termux.ui.R;
import com.termux.x11.X11SessionView;
import com.termux.x11.X11TouchInputMode;

/** IDE-owned choice: no writes to the desktop/Wine X11 preferences. */
final class IdeLinuxInputModeControl {
    private static final String STATE_KEY = "guiInputMode";
    private static final String PREFERENCES = "ide_linux_gui";
    private static final String MODE_KEY = "inputMode";
    final Button button;
    private final X11SessionView display;
    private final SharedPreferences preferences;
    private X11TouchInputMode mode;

    IdeLinuxInputModeControl(Context context, X11SessionView display, Bundle state) {
        this.display = display;
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        String saved = null;
        try { saved = preferences.getString(MODE_KEY, null); }
        catch (ClassCastException corruptPreference) { /* Ignore malformed local settings. */ }
        Object restored = state.get(STATE_KEY);
        mode = X11TouchInputMode.resolve(restored instanceof String ? (String) restored : null,
            saved, display.getEffectiveTouchInputMode().value);
        display.setTouchInputModeOverride(mode);
        button = IdeWorkspaceToolbar.iconButton(context, R.string.ide_linux_input_mouse,
            R.drawable.ide_ic_input_mouse);
        int inset = Math.round(8 * context.getResources().getDisplayMetrics().density);
        button.setPadding(inset, 0, inset, 0);
        button.setOnClickListener(v -> cycle());
        setAvailable(false);
        refresh();
    }

    void setAvailable(boolean available) {
        button.setEnabled(available);
        button.setAlpha(available ? 1f : 0.4f);
    }

    void save(Bundle state) { state.putString(STATE_KEY, mode.value); }

    private void cycle() {
        X11TouchInputMode next = mode.next();
        try {
            display.setTouchInputModeOverride(next);
        } catch (RuntimeException failure) {
            Toast.makeText(button.getContext(), R.string.ide_linux_input_mode_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        mode = next;
        preferences.edit().putString(MODE_KEY, mode.value).apply();
        refresh();
    }

    private void refresh() {
        int icon;
        switch (mode) {
            case MOUSE: icon = R.drawable.ide_ic_input_mouse; break;
            case TOUCH: icon = R.drawable.ide_ic_input_touch; break;
            default: icon = R.drawable.ide_ic_input_touchpad; break;
        }
        Context context = button.getContext();
        button.setCompoundDrawablesRelative(IdeWorkspaceToolbar.icon(context, icon, 24), null, null, null);
        String description = context.getString(R.string.ide_linux_input_mode_action,
            context.getString(label(mode)), context.getString(label(mode.next())));
        button.setContentDescription(description);
        TooltipCompat.setTooltipText(button, description);
    }

    private static int label(X11TouchInputMode mode) {
        switch (mode) {
            case MOUSE: return R.string.ide_linux_input_mouse;
            case TOUCH: return R.string.ide_linux_input_touch;
            default: return R.string.ide_linux_input_touchpad;
        }
    }
}
