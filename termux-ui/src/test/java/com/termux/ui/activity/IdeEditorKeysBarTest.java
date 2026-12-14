package com.termux.ui.activity;

import com.termux.ui.keyboard.*;
import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import com.google.android.material.button.MaterialButton;
import com.termux.shared.termux.extrakeys.*;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeEditorKeysBarTest {
    @Test public void overlayKeepsEditorDimensionsAndFocusAndStopsInputWhenFocusOrBindingEnds() throws Exception {
        try(ActivityController<Activity> host=Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity activity=host.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);host.windowFocusChanged(true);
            IdeEditorSettings settings=new IdeEditorSettings();
            ExtraKeyboardPreferences.load(activity).save(activity,new ExtraKeyboardSchemes("[[['LEFT'],['x']],[['1','a','BKSP']]]",null),true);
            settings.softKeyboard=false;settings.save(activity);
            FrameLayout area=new FrameLayout(activity);IdeCodeEditor editor=new IdeCodeEditor(activity);area.addView(editor,new FrameLayout.LayoutParams(-1,-1));activity.setContentView(area);
            try(IdeEditorKeysBar bar=new IdeEditorKeysBar(activity,area,editor,()->true,()->{})) {
                layout(area);
                editor.setText(new IdeEditorBuffer("abc"));
                for(int i=0;i<300&&!editor.isEditable();i++){Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.sleep(10);}
                layout(area);
                int height=editor.getMeasuredHeight(),width=editor.getMeasuredWidth();
                editor.requestFocus();editor.setSelection(1);bar.onPreDraw();
                layout(area);
                ExtraKeyboardView pager = (ExtraKeyboardView) bar.getChildAt(0);
                assertEquals(View.VISIBLE,bar.getVisibility());
                int reserved = bar.reservedHeight(editor);
                float density = activity.getResources().getDisplayMetrics().density;
                assertEquals(2 * Math.round(36 * density),reserved);
                assertEquals(2,pager.keys().getRowCount());
                assertEquals(1,bar.getChildCount());
                assertEquals(android.graphics.Color.TRANSPARENT,pager.keys().getButtonBackgroundColor());
                assertEquals(bar.reservedHeight(editor),((FrameLayout.LayoutParams)editor.getLayoutParams()).bottomMargin);
                assertTrue(height>0);assertEquals(height,editor.getMeasuredHeight());assertEquals(width,editor.getMeasuredWidth());
                assertFalse(editor.isSoftKeyboardEnabled());
                pager.keys().getChildAt(1).performClick();assertEquals("axbc",editor.getText().toString());assertTrue(editor.hasFocus());
                swipe(pager, true);
                assertEquals(1,pager.getCurrentItem());
                assertEquals("axbc",editor.getText().toString());
                assertEquals(reserved,bar.reservedHeight(editor));assertTrue(editor.hasFocus());
                pager.keys().getChildAt(0).performClick();assertEquals("ax1bc",editor.getText().toString());
                bar.reload();layout(area);assertEquals("1",pager.keys().getChildAt(0).getContentDescription());
                swipe(pager, false);
                assertEquals(0,pager.getCurrentItem());
                host.windowFocusChanged(false);bar.onPreDraw();assertEquals(View.GONE,bar.getVisibility());
                host.windowFocusChanged(true);bar.onPreDraw();assertEquals(View.VISIBLE,bar.getVisibility());
                ExtraKeysInfo info=IdeEditorKeys.parse("[['LEFT'],['x']]");
                MaterialButton left=(MaterialButton)pager.keys().getChildAt(0);
                pager.keys().startScheduledExecutors(left,info.getMatrix()[0][0],left);bar.active(false);
                int position=editor.getCursor().getLeft();Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));assertEquals(position,editor.getCursor().getLeft());
                bar.active(true);EditText other=new EditText(activity);area.addView(other);other.requestFocus();bar.onPreDraw();
                assertEquals(View.GONE,bar.getVisibility());assertEquals(0,bar.reservedHeight(other));
                pager.keys().getChildAt(1).performClick();assertEquals("ax1bc",editor.getText().toString());assertEquals("",other.getText().toString());
                ExtraKeyboardPreferences.setVisible(activity,false);settings.save(activity);bar.reload();
                editor.requestFocus();bar.onPreDraw();
                assertEquals(View.GONE,bar.getVisibility());
                assertEquals(0,((FrameLayout.LayoutParams)editor.getLayoutParams()).bottomMargin);
            } finally { editor.release(); }
        }
    }

    @Test public void modifiersStaySelectedAcrossTypingAndPagesUntilTappedAgain() throws Exception {
        try (ActivityController<Activity> host = Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity activity = host.get();
            activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            host.windowFocusChanged(true);
            IdeEditorSettings settings = new IdeEditorSettings();
            ExtraKeyboardPreferences.load(activity).save(activity,new ExtraKeyboardSchemes("[[['SHIFT','CTRL','ALT']],[['a','SHIFT']]]",null),true);
            settings.softKeyboard = false;
            settings.save(activity);
            FrameLayout area = new FrameLayout(activity);
            IdeCodeEditor editor = new IdeCodeEditor(activity);
            area.addView(editor, new FrameLayout.LayoutParams(-1, -1));
            activity.setContentView(area);
            try (IdeEditorKeysBar bar = new IdeEditorKeysBar(activity, area, editor, () -> true, () -> {})) {
                editor.setText(new IdeEditorBuffer(""));
                for (int i = 0; i < 300 && !editor.isEditable(); i++) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    Thread.sleep(10);
                }
                editor.requestFocus();
                bar.onPreDraw();
                layout(area);
                ExtraKeyboardView pager = (ExtraKeyboardView) bar.getChildAt(0);
                pager.keys().getChildAt(0).performClick();
                assertTrue(pager.keys().getChildAt(0).isSelected());
                swipe(pager, true);
                pager.keys().getChildAt(0).performClick();
                pager.keys().getChildAt(0).performClick();
                assertEquals("AA", editor.getText().toString());
                assertTrue(pager.keys().getChildAt(1).isSelected());
                pager.keys().getChildAt(1).performClick();
                assertFalse(pager.keys().getChildAt(1).isSelected());
                pager.keys().getChildAt(0).performClick();
                assertEquals("AAa", editor.getText().toString());

                swipe(pager, false);
                pager.keys().getChildAt(1).performClick();
                pager.keys().getChildAt(2).performClick();
                assertEquals(KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON, pager.modifiers());
                pager.keys().getChildAt(2).performClick();
                swipe(pager, true);
                pager.keys().getChildAt(0).performClick();
                assertTrue(editor.getCursor().isSelected());
                assertEquals(KeyEvent.META_CTRL_ON, pager.modifiers());
                swipe(pager, false);
                pager.keys().getChildAt(1).performClick();
                assertEquals(0, pager.modifiers());
                pager.keys().getChildAt(0).performClick();
                host.windowFocusChanged(false);
                bar.onPreDraw();
                assertEquals(0, pager.modifiers());
            } finally {
                editor.release();
            }
        }
    }

    private static void layout(FrameLayout area) {
        area.measure(View.MeasureSpec.makeMeasureSpec(400,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));
        area.layout(0,0,400,800);
    }

    private static void swipe(ExtraKeyboardView pager, boolean left) {
        long down = SystemClock.uptimeMillis();
        float start = pager.getWidth() * (left ? .85f : .15f);
        float delta = pager.getWidth() * (left ? -.7f : .7f);
        float y = pager.getHeight() * .25f;
        touch(pager, down, down, MotionEvent.ACTION_DOWN, start, y);
        ViewConfiguration configuration = ViewConfiguration.get(pager.getContext());
        int rowSlop = configuration.getScaledTouchSlop();
        int pageSlop = configuration.getScaledPagingTouchSlop();
        if (rowSlop < pageSlop) {
            float earlyMove = Math.copySign((rowSlop + pageSlop) / 2f, delta);
            touch(pager, down, down + 12, MotionEvent.ACTION_MOVE, start + earlyMove, y);
        }
        for (int i = 1; i <= 6; i++)
            touch(pager, down, down + i * 24, MotionEvent.ACTION_MOVE, start + delta * i / 6, y);
        touch(pager, down, down + 160, MotionEvent.ACTION_UP, start + delta, y);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        pager.computeScroll();
        pager.computeScroll();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(32));
        assertFalse(pager.isPaging());
    }

    private static void touch(View view, long down, long time, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, time, action, x, y, 0);
        try { view.dispatchTouchEvent(event); }
        finally { event.recycle(); }
    }
}
