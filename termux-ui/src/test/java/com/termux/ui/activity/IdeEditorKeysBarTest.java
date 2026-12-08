package com.termux.ui.activity;

import android.app.Activity;
import android.os.Looper;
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
            IdeEditorSettings settings=new IdeEditorSettings();settings.extraKeysLayout="[['LEFT','x']]";settings.save(activity);
            FrameLayout area=new FrameLayout(activity);IdeCodeEditor editor=new IdeCodeEditor(activity);area.addView(editor,new FrameLayout.LayoutParams(-1,-1));activity.setContentView(area);
            try(IdeEditorKeysBar bar=new IdeEditorKeysBar(activity,area,editor,()->true,()->{})) {
                area.measure(View.MeasureSpec.makeMeasureSpec(400,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));area.layout(0,0,400,800);
                editor.setText(new IdeEditorBuffer("abc"));
                for(int i=0;i<300&&!editor.isEditable();i++){Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.sleep(10);}
                int height=editor.getMeasuredHeight(),width=editor.getMeasuredWidth();
                editor.requestFocus();editor.setSelection(1);bar.showManually(true);bar.onPreDraw();
                assertEquals(View.VISIBLE,bar.getVisibility());assertTrue(bar.reservedHeight(editor)>0);
                assertTrue(height>0);assertEquals(height,editor.getMeasuredHeight());assertEquals(width,editor.getMeasuredWidth());
                bar.keys.getChildAt(1).performClick();assertEquals("axbc",editor.getText().toString());assertTrue(editor.hasFocus());
                // A popup can temporarily hide the overlay by taking window focus. Its original
                // "hide" choice must remain a hide even when the overlay is already invisible.
                host.windowFocusChanged(false);bar.onPreDraw();assertEquals(View.GONE,bar.getVisibility());
                bar.showManually(false);host.windowFocusChanged(true);bar.onPreDraw();assertEquals(View.GONE,bar.getVisibility());
                bar.showManually(true);bar.onPreDraw();assertEquals(View.VISIBLE,bar.getVisibility());
                ExtraKeysInfo info=IdeEditorKeys.parse(settings.extraKeysLayout);
                MaterialButton left=(MaterialButton)bar.keys.getChildAt(0);
                bar.keys.startScheduledExecutors(left,info.getMatrix()[0][0],left);bar.active(false);
                int position=editor.getCursor().getLeft();Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));assertEquals(position,editor.getCursor().getLeft());
                bar.active(true);EditText other=new EditText(activity);area.addView(other);other.requestFocus();bar.onPreDraw();
                assertEquals(View.GONE,bar.getVisibility());assertEquals(0,bar.reservedHeight(other));
                bar.keys.getChildAt(1).performClick();assertEquals("axbc",editor.getText().toString());assertEquals("",other.getText().toString());
            } finally { editor.release(); }
        }
    }
}
