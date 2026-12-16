package com.termux.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.x11.X11Automation;
import com.termux.x11.X11FrameGeometry;
import com.termux.x11.X11SessionView;
import com.termux.x11.X11TouchInputMode;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

/** The production control + native input handler against an external real GTK/Qt receiver. */
@RunWith(AndroidJUnit4.class)
public class IdeGuiInputModeDeviceTest {
    private ActivityScenario<IdeActivity> scenario;
    private IdeLinuxGraphicsView graphics;
    private IdeLinuxInputModeControl control;
    private Context context;

    @Test public void toolbarModesDeliverRealEventsAndSurviveReloadAndRebind() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        context.getSharedPreferences("ide_linux_gui", 0).edit().clear().commit();
        context.getSharedPreferences(X11SessionView.PREFERENCE_NAMESPACE, 0).edit()
            .putString("touchMode", "2").putBoolean("scaleTouchpad", true).commit();
        try (ActivityScenario<IdeActivity> activity = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            scenario = activity;
            attach(new Bundle()); awaitFrame();
            check(X11TouchInputMode.MOUSE);
            tap(250, 400);
            activity.onActivity(a -> {
                android.graphics.Point p = graphics.display.getPointerPosition();
                assertNotNull("Absolute mouse tap did not reach the input handler", p);
                assertEquals(250, p.x, 2); assertEquals(400, p.y, 2);
            });
            screenshot("mouse");
            AtomicReference<X11SessionView.AutomationFrame> old = new AtomicReference<>();
            activity.onActivity(a -> { old.set(graphics.display.automationFrame()); control.button.performClick();
                assertFalse("Mode switch kept an old frame", old.get().current()); });
            check(X11TouchInputMode.TOUCH);
            swipe(280, 400, 380, 430); screenshot("touch");
            activity.onActivity(a -> {
                Object runtime = field(graphics.display, "runtime");
                ((com.termux.x11.LorieViewRuntimeController) runtime).applyX11PreferenceChange("scaleTouchpad");
            });
            SystemClock.sleep(300); check(X11TouchInputMode.TOUCH);
            activity.onActivity(a -> {
                Object input = field(field(graphics.display, "runtime"), "mX11InputController");
                Object handler = field(input, "mTouchInputHandler");
                assertFalse((Boolean) field(field(handler, "mInjector"), "scaleTouchpad"));
                control.button.performClick();
            });
            check(X11TouchInputMode.TOUCHPAD);
            activity.onActivity(a -> {
                X11Automation lease = graphics.display.beginAutomation(graphics.display.automationFrame());
                lease.move(300, 400); lease.close();
            });
            SystemClock.sleep(200);
            swipe(100, 350, 180, 380);
            activity.onActivity(a -> assertNull("Relative pointer movement has no reliable absolute origin",
                graphics.display.getPointerPosition()));
            screenshot("touchpad");

            Bundle state = new Bundle();
            activity.onActivity(a -> {
                control.save(state); graphics.save(state);
                // Mode changes cancel a live Agent drag and reject the consumed frame.
                X11SessionView.AutomationFrame frame = graphics.display.automationFrame();
                X11Automation lease = graphics.display.beginAutomation(frame); lease.button(1, true);
                control.button.performClick();
                assertFalse(lease.valid()); assertFalse(frame.current());
                // Re-enter trackpad so restoration has a non-inherited value to prove.
                control.button.performClick(); control.button.performClick();
                graphics.display.onHostPause(); graphics.display.unbind();
            });
            activity.moveToState(Lifecycle.State.CREATED); activity.moveToState(Lifecycle.State.RESUMED);
            activity.recreate(); attach(state); awaitFrame(); check(X11TouchInputMode.TOUCHPAD);
            activity.onActivity(a -> {
                assertTrue(graphics.isFit());
                graphics.setFit(false); graphics.setLayoutParams(new LinearLayout.LayoutParams(480, 360));
            });
            awaitFrame();
            activity.onActivity(a -> graphics.agentViewport("pan", 0, 180));
            awaitFrame(); tap(250, 400);
            activity.onActivity(a -> { control.button.performClick(); }); check(X11TouchInputMode.MOUSE);
            tap(250, 400);
            activity.onActivity(a -> control.button.performClick()); check(X11TouchInputMode.TOUCH);
            swipe(280, 400, 350, 430);
            activity.onActivity(a -> {
                graphics.setPan(true); control.button.performClick();
                assertTrue("Mode button must preserve viewport pan", graphics.isPan());
                graphics.setPan(false);
                Bundle choice = new Bundle(); control.save(choice);
                graphics.display.unbind();
                graphics.display.bind(a, "800x600", new X11SessionView.Listener() {
                    @Override public void onConnectionChanged(boolean ready) { control.setAvailable(ready); }
                });
                graphics.display.onHostResume();
            });
            awaitFrame(); check(X11TouchInputMode.TOUCHPAD);
            activity.onActivity(a -> assertEquals("2", context.getSharedPreferences(
                X11SessionView.PREFERENCE_NAMESPACE, 0).getString("touchMode", null)));
        } finally {
            if (graphics != null) InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> graphics.display.unbind());
        }
    }

    private void attach(Bundle state) {
        scenario.onActivity(a -> {
            graphics = new IdeLinuxGraphicsView(a); graphics.geometry("800x600"); graphics.restore(state);
            control = new IdeLinuxInputModeControl(a, graphics.display, state);
            LinearLayout root = new LinearLayout(a); root.setOrientation(LinearLayout.VERTICAL);
            LinearLayout toolbar = new LinearLayout(a);
            TextView title = new TextView(a); title.setText("Program · input modes");
            toolbar.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
            int size = Math.round(40 * a.getResources().getDisplayMetrics().density);
            toolbar.addView(control.button, new LinearLayout.LayoutParams(size, size));
            root.addView(toolbar, new LinearLayout.LayoutParams(-1, size));
            root.addView(graphics, new LinearLayout.LayoutParams(-1, 0, 1)); a.setContentView(root);
            graphics.display.bind(a, "800x600", new X11SessionView.Listener() {
                @Override public void onConnectionChanged(boolean ready) { control.setAvailable(ready); }
            });
            graphics.display.onHostResume();
        });
    }

    private void check(X11TouchInputMode expected) {
        scenario.onActivity(a -> {
            assertTrue(control.button.isEnabled()); assertEquals(expected, graphics.display.getEffectiveTouchInputMode());
            assertFalse("Mode tap opened the IME", androidx.core.view.ViewCompat.getRootWindowInsets(
                a.getWindow().getDecorView()).isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()));
            assertEquals(0, control.button.getText().length());
        });
    }

    private void tap(int x, int y) throws Exception { swipe(x, y, x, y); }
    private void swipe(int x, int y, int toX, int toY) throws Exception {
        scenario.onActivity(a -> {
            X11FrameGeometry g = graphics.display.automationFrame().geometry;
            float fromX = g.left + x * g.drawWidth / (float) g.sourceWidth;
            float fromY = g.top + y * g.drawHeight / (float) g.sourceHeight;
            float endX = g.left + toX * g.drawWidth / (float) g.sourceWidth;
            float endY = g.top + toY * g.drawHeight / (float) g.sourceHeight;
            long down = SystemClock.uptimeMillis();
            for (int i = 0; i <= 6; i++) {
                int action = i == 0 ? MotionEvent.ACTION_DOWN : i == 6 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
                MotionEvent.PointerProperties finger = new MotionEvent.PointerProperties();
                finger.id = 0; finger.toolType = MotionEvent.TOOL_TYPE_FINGER;
                MotionEvent.PointerCoords coords = new MotionEvent.PointerCoords();
                coords.x = fromX + (endX-fromX)*i/6; coords.y = fromY + (endY-fromY)*i/6;
                coords.pressure = action == MotionEvent.ACTION_UP ? 0 : 1; coords.size = 1;
                MotionEvent e = MotionEvent.obtain(down, down + i * 30, action, 1,
                    new MotionEvent.PointerProperties[]{finger}, new MotionEvent.PointerCoords[]{coords},
                    0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
                boolean handled = graphics.dispatchTouchEvent(e); e.recycle();
                if (i == 0) assertTrue("Finger down was outside the running viewport", handled);
            }
        });
        SystemClock.sleep(400);
    }

    private void awaitFrame() throws Exception {
        long end = SystemClock.uptimeMillis() + 15000;
        while (SystemClock.uptimeMillis() < end) {
            AtomicReference<Boolean> ready = new AtomicReference<>(false);
            scenario.onActivity(a -> { try { graphics.display.automationFrame(); ready.set(control.button.isEnabled()); }
                catch (IllegalStateException waiting) {} });
            if (ready.get()) { SystemClock.sleep(300); return; }
            SystemClock.sleep(100);
        }
        throw new AssertionError("X11 receiver not ready");
    }

    private void screenshot(String mode) throws Exception {
        SystemClock.sleep(150);
        CompletableFuture<Bitmap> capture = new CompletableFuture<>();
        scenario.onActivity(a -> graphics.display.captureFrame(800).whenComplete((bitmap, error) -> {
            if (error != null) capture.completeExceptionally(error); else capture.complete(bitmap);
        }));
        Bitmap bitmap = capture.get(10, TimeUnit.SECONDS);
        File dir = new File(context.getExternalFilesDir(null), "gui-input-mode"); assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, mode + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally { bitmap.recycle(); }
        scenario.onActivity(a -> {
            View root = a.getWindow().getDecorView();
            Bitmap chrome = Bitmap.createBitmap(root.getWidth(), root.getHeight(), Bitmap.Config.ARGB_8888);
            root.draw(new android.graphics.Canvas(chrome));
            try (FileOutputStream out = new FileOutputStream(new File(dir, mode + "-toolbar.png"))) {
                assertTrue(chrome.compress(Bitmap.CompressFormat.PNG, 100, out));
            } catch (Exception error) { throw new AssertionError(error); }
            finally { chrome.recycle(); }
        });
    }

    private static Object field(Object owner, String name) {
        try { Field f = owner.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(owner); }
        catch (Exception failure) { throw new AssertionError(failure); }
    }
}
