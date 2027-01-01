package com.termux.ui.keyboard;

import android.content.Context;
import com.termux.shared.termux.extrakeys.ExtraKeyButton;
import com.termux.shared.termux.settings.properties.TermuxPropertyConstants;
import com.termux.ui.R;
import java.util.ArrayList;
import java.util.Arrays;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class ExtraKeyboardSchemesTest {
    private final Context context = RuntimeEnvironment.getApplication();

    @Test public void terminalPresetHasOriginalRowsAndPipePopup() throws Exception {
        ExtraKeyboardSchemes schemes = new ExtraKeyboardSchemes(ExtraKeyboardLayouts.DEFAULT, null);
        assertEquals(ExtraKeyboardSchemes.CODING, schemes.activeId());
        assertEquals(Arrays.asList("coding", "standard", "terminal"), new ArrayList<>(schemes.names(context).keySet()));
        assertEquals(context.getString(R.string.extra_keyboard_terminal), schemes.names(context).get("terminal"));
        schemes.select(ExtraKeyboardSchemes.TERMINAL);
        assertEquals(TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS, schemes.layout(context));
        java.util.List<ExtraKeyboardLayouts.Page> pages = ExtraKeyboardLayouts.pages(schemes.layout(context));
        assertEquals(1, pages.size());
        ExtraKeyButton[][] keys = pages.get(0).keys.getMatrix();
        assertEquals(2, keys.length);
        String[][] expected = {{"ESC", "/", "-", "HOME", "UP", "END", "PGUP"},
            {"TAB", "CTRL", "ALT", "LEFT", "DOWN", "RIGHT", "PGDN"}};
        for (int row = 0; row < expected.length; row++) {
            assertEquals(7, keys[row].length);
            for (int col = 0; col < 7; col++) assertEquals(expected[row][col], keys[row][col].getKey());
        }
        assertEquals("|", keys[0][2].getPopup().getKey());
    }

    @Test public void terminalEditsPersistAndResetWithoutChangingOtherSchemes() throws Exception {
        ExtraKeyboardSchemes schemes = new ExtraKeyboardSchemes("[['a']]", null);
        schemes.select(ExtraKeyboardSchemes.CODING);
        schemes.updateLayout(context, "[['c']]");
        schemes.select(ExtraKeyboardSchemes.TERMINAL);
        schemes.updateLayout(context, "[['ESC','b']]");
        ExtraKeyboardPreferences.load(context).save(context, schemes, true);
        ExtraKeyboardSchemes loaded = ExtraKeyboardPreferences.load(context).keySchemes();
        assertEquals("terminal", loaded.activeId());
        assertEquals("[['ESC','b']]", loaded.layout(context));
        loaded.updateLayout(context, loaded.defaultLayout(context));
        loaded = new ExtraKeyboardSchemes(loaded.standardLayout(), loaded.encode());
        assertEquals(TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS, loaded.layout(context));
        loaded.select(ExtraKeyboardSchemes.CODING);
        assertEquals("[['c']]", loaded.layout(context));
        loaded.select(ExtraKeyboardSchemes.STANDARD);
        assertEquals("[['a']]", loaded.layout(context));
    }

    @Test public void savingUneditedPresetsKeepsThemLinkedToTheirDefaults() throws Exception {
        ExtraKeyboardSchemes schemes = new ExtraKeyboardSchemes(ExtraKeyboardLayouts.DEFAULT, null);
        for (String preset : Arrays.asList(ExtraKeyboardSchemes.CODING, ExtraKeyboardSchemes.TERMINAL)) {
            schemes.select(preset);
            String defaultLayout = schemes.defaultLayout(context);
            schemes.updateLayout(context, defaultLayout);
            assertFalse(new JSONObject(schemes.encode()).has(preset));
            schemes.updateLayout(context, "[['x']]");
            assertEquals("[['x']]", new JSONObject(schemes.encode()).getString(preset));
            schemes.updateLayout(context, defaultLayout);
            assertFalse(new JSONObject(schemes.encode()).has(preset));
        }
    }

    @Test public void invalidTerminalOverrideFallsBackToOriginalLayout() throws Exception {
        for (Object invalid : new Object[]{"[[", "[[]]", 123, JSONObject.NULL}) {
            String state = new JSONObject().put("active", "terminal").put("terminal", invalid).toString();
            ExtraKeyboardSchemes schemes = new ExtraKeyboardSchemes("[['a']]", state);
            assertEquals("terminal", schemes.activeId());
            assertEquals(TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS, schemes.layout(context));
        }
    }

    @Test public void existingSelectedSchemesStaySelectedWithoutTerminalOverride() throws Exception {
        for (String selected : new String[]{"coding", "standard", "custom:Saved"}) {
            String state = new JSONObject().put("active", selected).put("coding", "[['c']]")
                .put("custom", new JSONObject().put("Saved", "[['s']]" )).toString();
            ExtraKeyboardSchemes schemes = new ExtraKeyboardSchemes("[['a']]", state);
            assertEquals(selected, schemes.activeId());
            String layout = schemes.layout(context);
            ExtraKeyboardSchemes loaded = new ExtraKeyboardSchemes(schemes.standardLayout(), schemes.encode());
            assertEquals(selected, loaded.activeId());
            assertEquals(layout, loaded.layout(context));
            assertTrue(loaded.names(context).containsKey("terminal"));
        }
    }

    @Test public void terminalCannotBeDeletedAndDoesNotConsumeCustomSlots() throws Exception {
        ExtraKeyboardSchemes schemes = new ExtraKeyboardSchemes("[['a']]", null);
        schemes.select(ExtraKeyboardSchemes.TERMINAL);
        assertFalse(schemes.isCustom());
        schemes.deleteActive();
        assertEquals("terminal", schemes.activeId());
        assertTrue(schemes.saveAs("Terminal copy", schemes.layout(context)));
        assertTrue(schemes.isCustom());
        assertEquals(TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS, schemes.layout(context));
        for (int i = 1; i < 12; i++) assertTrue(schemes.saveAs("Copy " + i, "[['x']]"));
        assertFalse(schemes.canSaveAs());
        assertEquals(15, schemes.names(context).size());
        schemes.select(ExtraKeyboardSchemes.TERMINAL);
        assertEquals(TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS, schemes.layout(context));
    }
}
