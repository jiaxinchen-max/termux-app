package com.termux.ui.ide;

import android.os.Bundle;
import android.os.Looper;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.Spinner;
import androidx.appcompat.app.AppCompatActivity;
import com.termux.ui.R;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class IdeTemplateWizardInputTest {
    public static class Host extends AppCompatActivity implements IdeTemplateWizard.Listener {
        int creates;
        @Override public void onCreate(Bundle state) { setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar); super.onCreate(state); }
        @Override public void createFromTemplate(String id, JSONObject values) { creates++; }
    }
    @Test public void dynamicallyAddedTextEditorsRequestKeyboardAndPreserveDraft() throws Exception {
        try (ActivityController<Host> host = Robolectric.buildActivity(Host.class).setup()) {
            JSONObject empty = new JSONObject().put("id", "template_empty").put("label", "Choices").put("parameters", new JSONArray());
            JSONArray parameters = new JSONArray();
            for (String key : new String[]{"project_app_name", "package_name"}) parameters.put(new JSONObject()
                .put("id", key).put("type", "string").put("label", key).put("default", "Example"));
            JSONObject text = new JSONObject().put("id", "template_basic").put("label", "Text").put("parameters", parameters);
            IdeTemplateWizard wizard = IdeTemplateWizard.create(new JSONObject().put("items", new JSONArray().put(empty).put(text)));
            wizard.showNow(host.get().getSupportFragmentManager(), "wizard");
            assertEquals(android.view.View.GONE, wizard.requireDialog().findViewById(R.id.ide_template_error).getVisibility());
            Spinner selector = wizard.requireDialog().findViewById(R.id.ide_template_kind);
            selector.setSelection(1); Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(0, wizard.requireDialog().getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            for (int id : new int[]{R.id.ide_template_name, R.id.ide_template_package}) {
                EditText input = wizard.requireDialog().findViewById(id); assertNotNull(input);
                input.performClick(); assertTrue(input.hasFocus()); assertTrue(input.getShowSoftInputOnFocus());
                assertNotNull(input.onCreateInputConnection(new EditorInfo())); assertNotNull(input.getTag(R.id.ide_ime_request));
            }
            ((EditText) wizard.requireDialog().findViewById(R.id.ide_template_name)).setText("");
            ((androidx.appcompat.app.AlertDialog) wizard.requireDialog()).getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick();
            assertEquals(android.view.View.VISIBLE, wizard.requireDialog().findViewById(R.id.ide_template_error).getVisibility());
            assertEquals(0, host.get().creates);
            ((EditText) wizard.requireDialog().findViewById(R.id.ide_template_name)).setText("DraftName");
            host.configurationChange(); wizard = (IdeTemplateWizard) host.get().getSupportFragmentManager().findFragmentByTag("wizard");
            assertEquals("DraftName", ((EditText) wizard.requireDialog().findViewById(R.id.ide_template_name)).getText().toString());
            assertEquals(0, host.get().creates);
        }
    }
}
