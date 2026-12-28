package com.termux.ui.activity;

import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.termux.floatingime.KeyboardMode;
import com.termux.floatingime.KeyboardSettingsActivity;
import com.termux.ui.R;
import com.termux.ui.keyboard.ExtraKeyboardPreferences;
import com.termux.ui.platform.IdePreference;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowDialog;

import static org.junit.Assert.*;

/** Exercises the actual bottom-navigation Settings owner, rather than a standalone settings view. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "zh-rCN-w420dp-h800dp-port-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class KeyboardSettingsNavigationTest {
    private ActivityController<LocalGamesActivity> launch(Intent intent) {
        android.app.Application application = org.robolectric.RuntimeEnvironment.getApplication();
        // The library test APK has its own applicationId; grant its generated signature permission.
        Shadows.shadowOf(application).grantPermissions(
            application.getPackageName() + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
            android.Manifest.permission.READ_EXTERNAL_STORAGE, android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
        ActivityController<LocalGamesActivity> host = Robolectric.buildActivity(LocalGamesActivity.class, intent);
        host.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        IdePreference.setEnabled(host.get(), false);
        return host.setup().visible();
    }

    @Test public void mainSettingsGroupsBothKeyboardsAndPersistsModeWithoutIde() {
        Intent intent = new Intent().putExtra(UiNavigation.EXTRA_DESTINATION, R.id.local_games_navigation_settings);
        try (ActivityController<LocalGamesActivity> host = launch(intent)) {
            LocalGamesActivity activity = host.get();
            KeyboardMode.setBuiltIn(activity, true);
            assertEquals("键盘", activity.getString(com.termux.floatingime.R.string.fime_keyboard_short));
            assertFalse(IdePreference.isEnabled(activity));
            assertNull(find(menu(activity), activity.getString(R.string.extra_keyboard_title)));
            click(menu(activity), activity.getString(R.string.settings_input_output));
            click(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_keyboard_short));
            assertNotNull(find(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_builtin_settings)));
            click(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_mode));
            AlertDialog modes = (AlertDialog) ShadowDialog.getLatestDialog();
            modes.getListView().performItemClick(null, 1, 1);
            assertFalse(KeyboardMode.builtIn(activity));
            assertNotNull(find(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_mode_system)));
            render(activity, "keyboard-menu.png");

            click(menu(activity), activity.getString(R.string.extra_keyboard_title));
            AlertDialog extra = (AlertDialog) ShadowDialog.getLatestDialog();
            boolean original = ExtraKeyboardPreferences.load(activity).visible;
            ((CompoundButton) extra.findViewById(R.id.ide_editor_extra_keys)).setChecked(!original);
            extra.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            assertEquals(original, ExtraKeyboardPreferences.load(activity).visible);
            click(menu(activity), activity.getString(R.string.extra_keyboard_title));
            extra = (AlertDialog) ShadowDialog.getLatestDialog();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            String layout = "[[['TAB','a']],[['ENTER','b']]]";
            ((EditText) extra.findViewById(R.id.ide_keys_layout)).setText(layout);
            ((CompoundButton) extra.findViewById(R.id.ide_editor_extra_keys)).setChecked(!original);
            extra.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertEquals(layout, ExtraKeyboardPreferences.load(activity).keySchemes().layout(activity));
            assertEquals(!original, ExtraKeyboardPreferences.load(activity).visible);
            assertFalse(KeyboardMode.builtIn(activity));

            activity.getOnBackPressedDispatcher().onBackPressed();
            assertNull(find(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_mode)));
            click(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_keyboard_short));
            host.recreate();
            assertFalse(KeyboardMode.builtIn(host.get()));
            assertNotNull(find(menu(host.get()), host.get().getString(com.termux.floatingime.R.string.fime_mode_system)));
        }
    }

    @Test public void sharedEntryRestoresKeyboardPageAndReturnsToItsCaller() {
        android.content.Context context = org.robolectric.RuntimeEnvironment.getApplication();
        Intent target = LocalGamesActivity.keyboardSettingsIntent(context);
        assertEquals(LocalGamesActivity.class.getName(), target.getComponent().getClassName());
        try (ActivityController<LocalGamesActivity> host = launch(target)) {
            assertNotNull(find(menu(host.get()), host.get().getString(com.termux.floatingime.R.string.fime_mode)));
            host.recreate();
            assertNotNull(find(menu(host.get()), host.get().getString(com.termux.floatingime.R.string.fime_mode)));
            host.get().getOnBackPressedDispatcher().onBackPressed();
            assertTrue(host.get().isFinishing());
        }
    }

    @Test public void newIntentOpensKeyboardPageInAnExistingSettingsActivity() {
        Intent target = new Intent().putExtra(UiNavigation.EXTRA_DESTINATION, R.id.local_games_navigation_settings);
        try (ActivityController<LocalGamesActivity> host = launch(target)) {
            assertNull(find(menu(host.get()), host.get().getString(com.termux.floatingime.R.string.fime_mode)));
            host.newIntent(LocalGamesActivity.keyboardSettingsIntent(host.get()));
            assertNotNull(find(menu(host.get()), host.get().getString(com.termux.floatingime.R.string.fime_mode)));
        }
    }

    @Test public void builtInDetailsOpenWithoutAnotherModeSelector() {
        android.content.Context context = org.robolectric.RuntimeEnvironment.getApplication();
        try (ActivityController<LocalGamesActivity> host = launch(LocalGamesActivity.keyboardSettingsIntent(context))) {
            LocalGamesActivity activity = host.get();
            while (Shadows.shadowOf(activity).getNextStartedActivity() != null) { }
            click(menu(activity), activity.getString(com.termux.floatingime.R.string.fime_builtin_settings));
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
            assertNotNull(find(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_display_mode)));
            assertNull(find(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_mode)));
            render(activity,"builtin-keyboard-settings.png");
            click(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_display_mode));
            AlertDialog modes=(AlertDialog)ShadowDialog.getLatestDialog();modes.getListView().performItemClick(null,1,1);
            assertFalse(com.termux.floatingime.KeyboardSettings.floating(activity));
            host.recreate();activity=host.get();
            assertNotNull(find(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_dock)));
            activity.getOnBackPressedDispatcher().onBackPressed();assertFalse(activity.isFinishing());
            assertNotNull(find(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_mode)));
            activity.getOnBackPressedDispatcher().onBackPressed();assertTrue(activity.isFinishing());
        }
    }

    @Test public void legacyLibraryIntentResolvesToTheSameThemedMenuAndIsConsumed() throws Exception {
        android.content.Context context=org.robolectric.RuntimeEnvironment.getApplication();
        Intent legacy=new Intent(context,KeyboardSettingsActivity.class);
        try(ActivityController<LocalGamesActivity> host=launch(legacy)) {
            LocalGamesActivity activity=host.get();
            android.content.pm.ActivityInfo info=activity.getPackageManager().getActivityInfo(
                new android.content.ComponentName(activity,KeyboardSettingsActivity.class),0);
            assertEquals(LocalGamesActivity.class.getName(),info.targetActivity);assertFalse(info.exported);
            assertNotNull(find(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_display_mode)));
            assertEquals(LocalGamesActivity.class.getName(),activity.getIntent().getComponent().getClassName());
            activity.getOnBackPressedDispatcher().onBackPressed();
            host.recreate();assertNotNull(find(menu(host.get()),host.get().getString(com.termux.floatingime.R.string.fime_mode)));
            assertNull(find(menu(host.get()),host.get().getString(com.termux.floatingime.R.string.fime_display_mode)));
        }
    }

    @Test public void builtinPreviewAcceptsActualTextAndResetRetainsSystemMode() {
        android.content.Context context=org.robolectric.RuntimeEnvironment.getApplication();
        try(ActivityController<LocalGamesActivity> host=launch(new Intent(context,KeyboardSettingsActivity.class))) {
            LocalGamesActivity activity=host.get();KeyboardMode.setBuiltIn(activity,true);
            click(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_preview));
            AlertDialog dialog=(AlertDialog)ShadowDialog.getLatestDialog();Shadows.shadowOf(Looper.getMainLooper()).idle();
            EditText input=findEditor(dialog.getWindow().getDecorView());
            assertNotNull(input);assertTrue(com.termux.floatingime.AppKeyboard.show(input));
            TextView q=find(dialog.getWindow().getDecorView(),"q");assertNotNull(q);
            TextView language=find(dialog.getWindow().getDecorView(),"中/EN");if(language!=null)language.performClick();
            q.performClick();assertEquals("q",input.getText().toString());
            dialog.dismiss();
            KeyboardMode.setBuiltIn(activity,false);com.termux.floatingime.KeyboardSettings.floating(activity,false);
            click(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_reset_layout));
            assertFalse(KeyboardMode.builtIn(activity));assertTrue(com.termux.floatingime.KeyboardSettings.floating(activity));
            com.termux.floatingime.AppKeyboard.unregister(activity.getWindow());
        }
    }

    @Test public void builtinSettingsRefreshOrientationSpecificValuesOnRotation() {
        android.content.Context context=org.robolectric.RuntimeEnvironment.getApplication();
        try(ActivityController<LocalGamesActivity> host=launch(new Intent(context,KeyboardSettingsActivity.class))) {
            LocalGamesActivity activity=host.get();com.termux.floatingime.KeyboardSettings.reset(activity);
            android.content.res.Configuration rotated=new android.content.res.Configuration(activity.getResources().getConfiguration());
            rotated.orientation=android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            host.configurationChange(rotated);activity=host.get();
            assertNotNull(find(menu(activity),"76%"));
            assertNotNull(find(menu(activity),"64%"));
        }
    }

    private static View menu(LocalGamesActivity activity) {
        return activity.findViewById(R.id.local_games_settings_menu);
    }

    private static EditText findEditor(View root) {
        if(root instanceof EditText)return (EditText)root;
        if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++) {
            EditText editor=findEditor(((ViewGroup)root).getChildAt(i));if(editor!=null)return editor;
        }
        return null;
    }

    private static TextView find(View root, String text) {
        if (root instanceof TextView && text.contentEquals(((TextView) root).getText())) return (TextView) root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
            TextView found = find(((ViewGroup) root).getChildAt(i), text);
            if (found != null) return found;
        }
        return null;
    }

    private static void click(View root, String text) {
        View target = find(root, text);
        assertNotNull("Missing menu item: " + text, target);
        while (!target.isClickable() && target.getParent() instanceof View) target = (View) target.getParent();
        assertTrue("Menu item is not clickable: " + text, target.performClick());
    }

    private static void render(LocalGamesActivity activity, String name) {
        View root = activity.getWindow().getDecorView();
        root.measure(View.MeasureSpec.makeMeasureSpec(420, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 420, 800);
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(420, 800,
            android.graphics.Bitmap.Config.ARGB_8888);
        root.draw(new android.graphics.Canvas(bitmap));
        java.io.File output = new java.io.File(System.getProperty("keyboard.menu.evidence", "build/keyboard-menu"), name);
        output.getParentFile().mkdirs();
        try (java.io.OutputStream stream = new java.io.FileOutputStream(output)) {
            assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream));
        } catch (java.io.IOException error) { throw new AssertionError(error); }
        finally { bitmap.recycle(); }
    }
}
