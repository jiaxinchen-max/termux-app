package com.termux.ui.ide;

import android.content.Context;
import com.termux.ui.R;
import java.io.IOException;
import java.util.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 26)
public class IdeSignatureHelpTest {
    private final Context context = RuntimeEnvironment.getApplication();
    private JSONObject signature(String label, int parameter, boolean active, String... types) throws Exception {
        return new JSONObject().put("label", label).put("activeParameter", parameter).put("active", active)
            .put("parameters", new JSONArray(Arrays.asList(types)));
    }
    @Test public void resolvedOverloadAndVarargParameterAreRenderedWithOneBasedPositions() throws Exception {
        List<String> labels = IdeSignatureHelp.labels(context, new JSONArray().put(signature("call(int,String...)void", 1, true, "int", "String...")));
        assertEquals(Collections.singletonList(context.getString(R.string.ide_java_resolved_signature, "call(int,String...)void")
            + "\n" + context.getString(R.string.ide_java_parameter, 2)), labels);
    }
    @Test public void zeroParameterOrOverflowSlotsNeverShowParameterZero() throws Exception {
        List<String> labels = IdeSignatureHelp.labels(context, new JSONArray().put(signature("Api()", -1, false))
            .put(signature("call(int)void", -1, false, "int")));
        assertEquals(Arrays.asList("Api()", "call(int)void"), labels);
    }
    @Test public void malformedNativeRangesAndExcessiveResultCountsAreRejected() throws Exception {
        for (JSONObject value : Arrays.asList(signature("call()", 0, false), signature("call(int)", -2, false, "int"), signature("", -1, false))) {
            try { IdeSignatureHelp.labels(context, new JSONArray().put(value)); fail("Invalid signature accepted"); }
            catch (IOException expected) { }
        }
        JSONArray many = new JSONArray(); for (int i = 0; i < 257; i++) many.put(signature("call()", -1, false));
        try { IdeSignatureHelp.labels(context, many); fail("Unbounded signature results accepted"); } catch (IOException expected) { }
    }
    @Test public void parameterHighlightUsesTypeBoundariesInsteadOfGenericCommas() throws Exception {
        String type = "java.util.Map<java.lang.String,java.lang.Integer>";
        CharSequence display = IdeSignatureHelp.display(context, new JSONArray().put(signature(
            "call(" + type + ",java.lang.String...)void", 1, true, type, "java.lang.String...")));
        android.text.Spanned styled = (android.text.Spanned)display;
        android.text.style.StyleSpan[] bold = styled.getSpans(0, styled.length(), android.text.style.StyleSpan.class);
        assertEquals(1, bold.length);
        assertEquals("java.lang.String...", display.subSequence(styled.getSpanStart(bold[0]), styled.getSpanEnd(bold[0])).toString());
        assertTrue(display.toString().contains(context.getString(R.string.ide_java_parameter, 2)));
        assertTrue(display.toString().contains(context.getString(R.string.ide_java_resolved_signature, "call(" + type + ",java.lang.String...)void")));
    }
    @Test public void zeroArgumentDisplayAndMalformedParameterTextHaveNoInvalidHighlight() throws Exception {
        android.text.Spanned display = (android.text.Spanned)IdeSignatureHelp.display(context, new JSONArray().put(signature("Api()", -1, true)));
        assertEquals(0, display.getSpans(0, display.length(), android.text.style.StyleSpan.class).length);
        try { IdeSignatureHelp.display(context, new JSONArray().put(signature("call(int)void", 0, false, "java.lang.String"))); fail("Mismatched parameter accepted"); }
        catch (IOException expected) { }
        JSONArray many = new JSONArray(); String name = String.join("", Collections.nCopies(1000, "x"));
        for (int i = 0; i < 100; i++) many.put(signature(name + "()", -1, false));
        try { IdeSignatureHelp.display(context, many); fail("Unbounded popup text accepted"); } catch (IOException expected) { }
    }
    @Test public void automaticSignaturePreferenceDefaultsOffAndIsIndependent() {
        context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().clear().commit();
        try {
            assertFalse(IdeEditorSettings.load(context).automaticJavaSignature);
            IdeEditorSettings settings = IdeEditorSettings.load(context); settings.automaticJavaSignature = true; settings.save(context);
            settings = IdeEditorSettings.load(context); assertTrue(settings.automaticJavaSignature);
            assertTrue(settings.automaticJavaCompletion); assertFalse(settings.automaticJavaDiagnostics); assertTrue(settings.automaticXmlCompletion);
            context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().putString("automaticJavaSignature", "true").commit();
            assertFalse(IdeEditorSettings.load(context).automaticJavaSignature);
        } finally { context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().clear().commit(); }
    }
}
