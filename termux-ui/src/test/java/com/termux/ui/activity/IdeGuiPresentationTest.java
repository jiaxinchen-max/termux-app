package com.termux.ui.activity;
import android.view.View;
import android.widget.LinearLayout;
import androidx.appcompat.view.ContextThemeWrapper;
import com.termux.ui.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=33)
public class IdeGuiPresentationTest {
    @Test public void programMaximizeDoesNotAffectLogsAndSurvivesPaneSwitch() {
        android.content.Context context=new ContextThemeWrapper(RuntimeEnvironment.getApplication(),R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        LinearLayout parent=new LinearLayout(context);View workspace=new android.widget.FrameLayout(context);parent.addView(workspace,new LinearLayout.LayoutParams(-1,0,1));
        IdeLogDock dock=new IdeLogDock(context,workspace,()->{},()->{});parent.addView(dock,new LinearLayout.LayoutParams(-1,0,1));parent.addView(dock.dividerView);
        dock.show(true,false,false,false,true);dock.programMaximized(true);
        assertTrue(dock.isMaximized());assertEquals(View.GONE,workspace.getVisibility());
        dock.show(true,false,true,false,false);assertFalse(dock.isMaximized());assertEquals(View.VISIBLE,workspace.getVisibility());
        dock.show(true,false,false,false,true);assertTrue(dock.isMaximized());
        dock.restoreHeight();assertFalse(dock.isMaximized());dock.show(false,false,false,false,false);dock.show(true,false,false,false,true);assertFalse(dock.isMaximized());
    }
}
