package com.termux.ui.activity;

import android.app.Activity;
import android.text.Selection;
import android.text.Spannable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeTaskLogFollowerTest {
    private static final class Fixture implements AutoCloseable {
        final ActivityController<Activity> host = Robolectric.buildActivity(Activity.class).setup().visible();
        final ScrollView scroll = new ScrollView(host.get());
        final TextView text = new TextView(host.get());
        final IdeTaskLogFollower follower;
        boolean current = true;
        Fixture() {
            LinearLayout content = new LinearLayout(host.get()); content.setPadding(8, 8, 8, 8);
            text.setTextIsSelectable(true); content.addView(text); scroll.addView(content);
            host.get().setContentView(scroll);
            follower = new IdeTaskLogFollower(scroll, text, () -> current);
            draw();
        }
        void layout() {
            scroll.measure(View.MeasureSpec.makeMeasureSpec(420, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY));
            scroll.layout(0, 0, 420, 240);
        }
        void draw() { layout(); scroll.getViewTreeObserver().dispatchOnPreDraw(); }
        void render(int lines) { follower.render(output(lines)); draw(); }
        @Override public void close() { follower.close(); host.close(); }
    }
    private static String output(int lines) {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < lines; i++) result.append("Installing package ").append(i).append('\n');
        return result.toString();
    }
    @Test public void initialAndNewOutputFollowThenHistoryReadingPausesUntilBottom() {
        try (Fixture f = new Fixture()) {
            f.render(60); assertTrue(f.scroll.getScrollY() > 0); assertFalse(f.scroll.canScrollVertically(1));
            int bottom = f.scroll.getScrollY(); f.render(80);
            assertTrue(f.scroll.getScrollY() > bottom); assertFalse(f.scroll.canScrollVertically(1));
            f.scroll.scrollTo(0, 100); f.render(100); assertEquals(100, f.scroll.getScrollY());
            f.scroll.scrollTo(0, f.scroll.getChildAt(0).getBottom()); f.render(120);
            assertFalse(f.scroll.canScrollVertically(1));
            f.scroll.scrollTo(0, 100); f.render(120); assertEquals(100, f.scroll.getScrollY());
        }
    }
    @Test public void selectingTextPreservesSelectionAndOutputUntilReleased() {
        try (Fixture f = new Fixture()) {
            f.render(60); int bottom = f.scroll.getScrollY();
            Selection.setSelection((Spannable) f.text.getText(), 0, 10);
            f.render(80); assertEquals(output(60), f.text.getText().toString());
            assertEquals(0, f.text.getSelectionStart()); assertEquals(10, f.text.getSelectionEnd());
            assertEquals(bottom, f.scroll.getScrollY());
            Selection.removeSelection((Spannable) f.text.getText()); f.render(80);
            assertEquals(output(80), f.text.getText().toString()); assertFalse(f.scroll.canScrollVertically(1));
        }
    }
    @Test public void queuedScrollDoesNotOverrideUserScrollOrNavigateToAnotherPage() {
        try (Fixture f = new Fixture()) {
            f.render(60); f.follower.render(output(80)); f.layout();
            f.scroll.scrollTo(0, 100); f.draw(); assertEquals(100, f.scroll.getScrollY());
            f.scroll.scrollTo(0, f.scroll.getChildAt(0).getBottom());
            f.follower.render(output(100)); f.current = false; f.layout();
            f.scroll.scrollTo(0, 50); f.draw(); assertEquals(50, f.scroll.getScrollY());
            f.current = true; f.follower.render(output(120)); f.follower.close();
            f.layout(); f.scroll.scrollTo(0, 20); f.draw(); assertEquals(20, f.scroll.getScrollY());
            f.follower.render("obsolete"); assertEquals(output(120), f.text.getText().toString());
        }
    }
}
