package com.termux.ui.wine.runtime;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import com.termux.x11.LorieView;
import com.termux.x11.LorieViewRuntimeApi;
import com.termux.x11.Prefs;
import com.termux.x11.input.RenderData;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashSet;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import static org.junit.Assert.*;

/** Runs the real viewport and resource paths; replaces only calls into Android-native rendering. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = WineSessionDisplayTest.NativeDisplay.class)
public class WineSessionDisplayTest {
    @Implements(LorieView.class)
    public static class NativeDisplay extends org.robolectric.shadows.ShadowSurfaceView {
        static int zoom;
        static int[] viewport;
        @Implementation protected static void __staticInitializer__() { }
        @Implementation protected void nativeInit() { }
        @Implementation protected static void setRendererZoom(int value) { zoom = value; }
        @Implementation protected static void setViewport(int x, int y, int w, int h, int sw, int sh) {
            viewport = new int[]{x, y, w, h, sw, sh};
        }
    }

    @Test public void menuIncludesEveryActualX11ResourceAndPreservesExistingSelection() {
        String[] presets = RuntimeEnvironment.getApplication().getResources()
            .getStringArray(com.termux.x11.R.array.displayResolution);
        String[] choices = WineDisplayPolicy.resolutions("1440x900", presets);
        assertTrue(presets.length >= 24);
        assertTrue(Arrays.asList(choices).containsAll(Arrays.asList(presets)));
        assertTrue(Arrays.asList(choices).contains("1440x900"));
        assertEquals(choices.length, new HashSet<>(Arrays.asList(choices)).size());
    }

    private LorieView display(String resolution) {
        Context context = RuntimeEnvironment.getApplication();
        SharedPreferences preferences = context.getSharedPreferences("viewport-" + resolution, Context.MODE_PRIVATE);
        preferences.edit().clear().putString("displayResolutionMode", "custom")
            .putString("displayResolutionCustom", resolution).putBoolean("displayStretch", false)
            .putBoolean("adjustResolution", false).commit();
        Prefs prefs = new Prefs(context, preferences, preferences);
        LorieView view = new LorieView(context);
        view.setLorieHost((LorieViewRuntimeApi.LorieHost) Proxy.newProxyInstance(
            LorieViewRuntimeApi.LorieHost.class.getClassLoader(), new Class<?>[]{LorieViewRuntimeApi.LorieHost.class},
            (proxy, method, args) -> {
                if (method.getName().equals("getX11Prefs")) return prefs;
                if (method.getName().equals("isActiveX11Display")) return true;
                if (method.getReturnType() == boolean.class) return false;
                return null;
            }));
        view.setCallback((surfaceW, surfaceH, screenW, screenH) -> { });
        return view;
    }

    private void size(LorieView view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        view.layout(0, 0, width, height);
        view.refreshViewport();
    }

    @Test public void actualViewportFitsCentersAndMapsBothEdgesAfterPanelChanges() {
        LorieView view = display("1280x720");
        size(view, 2400, 1080);
        assertArrayEquals(new int[]{240, 0, 1920, 1080, 1280, 720}, NativeDisplay.viewport);
        RenderData input = new RenderData();
        input.screenWidth = view.screenInfo.screenWidth; input.screenHeight = view.screenInfo.screenHeight;
        input.viewportOffsetX = view.screenInfo.offsetX; input.viewportOffsetY = view.screenInfo.offsetY;
        input.viewportWidth = view.screenInfo.imageWidth; input.viewportHeight = view.screenInfo.imageHeight;
        assertEquals(0, input.mapScreenX(240), 0.01);
        assertEquals(1280, input.mapScreenX(2160), 0.01);
        assertEquals(720, input.mapScreenY(1080), 0.01);
        assertFalse(input.isInsideViewport(20, 100, 0));
        size(view, 1080, 2400);
        assertArrayEquals(new int[]{0, 896, 1080, 607, 1280, 720}, NativeDisplay.viewport);
        size(view, 2400, 1080);
        assertArrayEquals(new int[]{240, 0, 1920, 1080, 1280, 720}, NativeDisplay.viewport);
        view.setContentInsets(0, 0, 0, 300);
        assertArrayEquals(new int[]{507, 0, 1386, 780, 1280, 720}, NativeDisplay.viewport);
    }

    @Test public void fourByThreeFillsHeightWithSymmetricSides() {
        LorieView view = display("1024x768"); size(view, 2400, 1080);
        assertArrayEquals(new int[]{480, 0, 1440, 1080, 1024, 768}, NativeDisplay.viewport);
    }

    @Test public void newDisplayStartsFittedAndDoesNotResetAnotherViewsManualZoom() {
        LorieView first = display("1280x720"); first.adjustRendererZoom(75);
        assertEquals(175, NativeDisplay.zoom);
        LorieView second = display("1024x768"); size(second, 2400, 1080);
        assertEquals(100, NativeDisplay.zoom);
        second.adjustRendererZoom(25); assertEquals(125, NativeDisplay.zoom);
        first.adjustRendererZoom(-25); assertEquals(150, NativeDisplay.zoom);
        first.resetRendererZoom(); assertEquals(100, NativeDisplay.zoom);
    }
}
