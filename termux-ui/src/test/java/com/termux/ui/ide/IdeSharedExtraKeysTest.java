package com.termux.ui.ide;

import android.app.Activity;
import android.os.Looper;
import android.view.*;
import android.widget.FrameLayout;
import com.google.android.material.button.MaterialButton;
import com.termux.shared.termux.extrakeys.*;
import com.termux.shared.termux.settings.properties.TermuxPropertyConstants;
import com.termux.shared.termux.terminal.io.TerminalExtraKeys;
import com.termux.ui.R;
import java.time.Duration;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeSharedExtraKeysTest {
    private ActivityController<Activity> host;
    private ExtraKeysView keys;
    private final List<String> clicks=new ArrayList<>();
    @Before public void setup() {
        host=Robolectric.buildActivity(Activity.class).setup().visible();host.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        keys=new ExtraKeysView(host.get(),null);host.get().setContentView(keys);
        keys.setExtraKeysViewClient(new ExtraKeysView.IExtraKeysView() {
            @Override public void onExtraKeyButtonClick(View v,ExtraKeyButton k,MaterialButton b){assertSame(Looper.getMainLooper(),Looper.myLooper());clicks.add(k.getKey());}
            @Override public boolean performExtraKeyButtonHapticFeedback(View v,ExtraKeyButton k,MaterialButton b){return true;}
        });
    }
    @After public void close(){keys.cancelInteractions();host.close();}
    private ExtraKeysInfo info(String text) throws Exception { return new ExtraKeysInfo(text,"all",ExtraKeysConstants.CONTROL_CHARS_ALIASES); }
    private void advance(long millis){Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));}
    @Test public void terminalDefaultRetainsTwoRowsAndWeightedWidthsAndOptInHasScrollableNaturalWidth() throws Exception {
        ExtraKeysInfo terminal=info(TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS);keys.reload(terminal,88);
        assertEquals(2,keys.getRowCount());assertEquals(14,keys.getChildCount());
        assertEquals(0,keys.getChildAt(0).getLayoutParams().width);
        ExtraKeysView editor=new ExtraKeysView(host.get(),null);editor.setMinimumKeyWidth(48);editor.reload(terminal,88);
        assertEquals(48,editor.getChildAt(0).getLayoutParams().width);assertEquals(336,editor.getMinimumWidth());
        assertEquals(0,keys.getChildAt(0).getLayoutParams().width);editor.cancelInteractions();
    }
    @Test public void repeatsStopOnCancelReloadAndDetachAndModifierLocksClearOnRebind() throws Exception {
        ExtraKeysInfo info=info("[['LEFT','CTRL']]");keys.reload(info,44);
        MaterialButton left=(MaterialButton)keys.getChildAt(0),ctrl=(MaterialButton)keys.getChildAt(1);
        keys.startScheduledExecutors(left,info.getMatrix()[0][0],left);advance(800);assertFalse(clicks.isEmpty());
        keys.cancelInteractions();int count=clicks.size();advance(1000);assertEquals(count,clicks.size());
        keys.startScheduledExecutors(ctrl,info.getMatrix()[0][1],ctrl);advance(800);
        assertTrue(keys.readSpecialButton(SpecialButton.CTRL,true));assertTrue(keys.readSpecialButton(SpecialButton.CTRL,true));
        keys.reload(info,44);assertFalse(keys.readSpecialButton(SpecialButton.CTRL,true));
        left=(MaterialButton)keys.getChildAt(0);keys.startScheduledExecutors(left,info.getMatrix()[0][0],left);
        host.get().setContentView(new FrameLayout(host.get()));advance(1000);assertEquals(count,clicks.size());
        keys.dismissPopup();keys.dismissPopup();
    }
    @Test public void heldKeyIsHandledOnceAndCancelledGestureDoesNotCommit() throws Exception {
        keys.setExtraKeysViewClient(new ExtraKeysView.IExtraKeysView() {
            @Override public void onExtraKeyButtonClick(View view, ExtraKeyButton key, MaterialButton button) {
                clicks.add(key.getKey());
            }
            @Override public boolean onExtraKeyButtonLongPress(View view, ExtraKeyButton key, MaterialButton button) {
                clicks.add("()");
                return true;
            }
            @Override public boolean performExtraKeyButtonHapticFeedback(View view, ExtraKeyButton key, MaterialButton button) {
                return true;
            }
        });
        keys.reload(info("[[{key:'(',popup:')'}]]"), 44);
        View key = keys.getChildAt(0);
        long hold = keys.getLongPressTimeout() + 1;
        key.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 10, 10, 0));
        key.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 1, android.view.MotionEvent.ACTION_UP, 10, 10, 0));
        key.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 10, 10, 0));
        key.dispatchTouchEvent(android.view.MotionEvent.obtain(0, hold, android.view.MotionEvent.ACTION_UP, 10, 10, 0));
        key.dispatchTouchEvent(android.view.MotionEvent.obtain(0, 0, android.view.MotionEvent.ACTION_DOWN, 10, 10, 0));
        key.dispatchTouchEvent(android.view.MotionEvent.obtain(0, hold, android.view.MotionEvent.ACTION_CANCEL, 10, 10, 0));
        assertEquals(Arrays.asList("(", "()"), clicks);
    }

    @Test public void terminalClientStillExpandsCombinationMacrosAndPopupKeepsItsMeaning() throws Exception {
        List<String> events=new ArrayList<>();
        keys.setExtraKeysViewClient(new TerminalExtraKeys(null) {
            @Override protected void onTerminalExtraKeyButtonClick(View v,String key,boolean ctrl,boolean alt,boolean shift,boolean fn) {
                events.add(key+":"+ctrl+":"+shift);
            }
        });
        ExtraKeysInfo info=info("[[{macro:'CTRL c SHIFT LEFT',popup:{macro:'CTRL z'}}]]");keys.reload(info,44);
        MaterialButton button=(MaterialButton)keys.getChildAt(0);button.performClick();
        assertEquals(Arrays.asList("c:true:false","LEFT:false:true"),events);
        keys.onAnyExtraKeyButtonClick(button,info.getMatrix()[0][0].getPopup(),button);
        assertEquals("z:true:false",events.get(2));
    }
}
