package com.termux.examples.vulkansnake;

import android.view.Surface;

/** Java owns UI/persistence; C owns game state and C++ owns the Vulkan surface. */
public final class GameNative {
    static { System.loadLibrary("snake"); }
    public static native void reset(int seed, boolean wrap, boolean grid);
    public static native void turn(int direction);
    public static native int step();
    public static native void options(boolean wrap, boolean grid);
    public static native int[] state();
    public static native boolean restore(int[] state);
    public static native boolean open(Surface surface);
    public static native boolean render();
    public static native void close();
    public static native String info();
    private GameNative() { }
}
