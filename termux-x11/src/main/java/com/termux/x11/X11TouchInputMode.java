package com.termux.x11;

import androidx.annotation.Nullable;

/** Ordinary touchscreen input, independent of controller-profile pointer modes. */
public enum X11TouchInputMode {
    MOUSE("2"), TOUCH("3"), TOUCHPAD("1");

    public final String value;

    X11TouchInputMode(String value) { this.value = value; }

    public X11TouchInputMode next() {
        switch (this) {
            case MOUSE: return TOUCH;
            case TOUCH: return TOUCHPAD;
            default: return MOUSE;
        }
    }

    @Nullable public static X11TouchInputMode fromValue(@Nullable String value) {
        for (X11TouchInputMode mode : values()) if (mode.value.equals(value)) return mode;
        return null;
    }

    public static X11TouchInputMode resolve(String... candidates) {
        for (String candidate : candidates) {
            X11TouchInputMode mode = fromValue(candidate);
            if (mode != null) return mode;
        }
        return TOUCHPAD;
    }
}
