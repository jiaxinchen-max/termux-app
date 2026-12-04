package com.termux.ui.ide;

import android.content.Context;
import org.robolectric.RuntimeEnvironment;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeXmlFormattingSettingsTest {
 @Test public void strictProfileRoundTripKeepsAutoIndentAndUnrelatedSettings()throws Exception {
  Context app=RuntimeEnvironment.getApplication();app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().clear().putBoolean("automaticJavaCompletion",true).commit();
  JSONObject defaults=IdeXmlFormattingSettings.load(app).json();assertFalse(defaults.getBoolean("joinCommentLines"));assertFalse(defaults.getBoolean("preserveAttributeLineBreaks"));assertFalse(defaults.has("splitAttributesIndentSize"));
  IdeXmlFormattingSettings settings=IdeXmlFormattingSettings.parse(new JSONObject().put("joinCommentLines",true).put("emptyElementsBehavior","Expand").put("maxLineWidth",120));settings.save(app);assertEquals(settings.identity(),IdeXmlFormattingSettings.load(app).identity());assertTrue(IdeEditorSettings.load(app).automaticJavaCompletion);
  for(JSONObject bad:new JSONObject[]{new JSONObject().put("joinContentLines",1),new JSONObject().put("maxLineWidth",20.5),new JSONObject().put("preservedNewLines",11),new JSONObject().put("splitAttributesIndentSize",-1),new JSONObject().put("unknown",true),new JSONObject().put("emptyElementsBehavior","Bad")})assertThrows(java.io.IOException.class,()->IdeXmlFormattingSettings.parse(bad));
  JSONObject detached=settings.json();detached.put("joinCommentLines",false);assertTrue(settings.json().getBoolean("joinCommentLines"));
 }
}
