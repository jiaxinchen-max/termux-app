package com.termux.floatingime;
import android.app.*;
import android.graphics.*;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.io.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Own JVM/sandbox: JNI cannot be loaded across Robolectric graphics sandboxes. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=30,qualifiers="w800dp-h600dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) @LooperMode(LooperMode.Mode.PAUSED)
public class DialogKeyboardRenderTest {
    @Test public void dialogKeyboardRendersAboveItsContentAndRestoresWindowSize() throws Exception {
        try(org.robolectric.android.controller.ActivityController<Activity> lifecycle=Robolectric.buildActivity(Activity.class).setup().visible()){
            Activity activity=lifecycle.get();activity.setTheme(R.style.fime_KeyboardSettingsTheme);KeyboardMode.setBuiltIn(activity,true);
            activity.getSharedPreferences("keyboard_layout",0).edit().clear().putBoolean("chinese",false).commit();
            EditText editor=new EditText(activity);AlertDialog dialog=new AlertDialog.Builder(activity).setView(editor).create();AppKeyboard.bindDialog(dialog);dialog.show();
            int width=dialog.getWindow().getAttributes().width,height=dialog.getWindow().getAttributes().height;
            try {
                editor.requestFocus();Shadows.shadowOf(Looper.getMainLooper()).idle();assertTrue(AppKeyboard.show(editor));Shadows.shadowOf(Looper.getMainLooper()).idle();
                View decor=dialog.getWindow().getDecorView();View q=decor.findViewWithTag("q");assertNotNull(q);assertTrue(q.getWidth()>=24);assertTrue(q.getHeight()>=24);
                q.performClick();assertEquals("q",editor.getText().toString());
                Bitmap screenshot=Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),Bitmap.Config.ARGB_8888);decor.draw(new Canvas(screenshot));
                File picture=new File(System.getProperty("floatingime.test.evidence"),"keyboard-dialog.png");picture.getParentFile().mkdirs();
                try(FileOutputStream output=new FileOutputStream(picture)){assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG,100,output));}screenshot.recycle();
                AppKeyboard.hide(activity);assertEquals(width,dialog.getWindow().getAttributes().width);assertEquals(height,dialog.getWindow().getAttributes().height);
            } finally {AppKeyboard.unregister(dialog.getWindow());dialog.dismiss();}
        }
    }
}
