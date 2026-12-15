package com.termux.ui.activity;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.widget.*;
import androidx.activity.ComponentActivity;
import com.termux.ui.ide.agent.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeAgentAttachmentComposerTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private ComponentActivity activity;private IdeAgentClient client;private IdeAgentAttachmentComposer composer;
    @Before public void create()throws Exception{
        org.robolectric.android.controller.ActivityController<ComponentActivity> controller=Robolectric.buildActivity(ComponentActivity.class);controller.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar);activity=controller.setup().get();
        client=new IdeAgentClient(activity,temporary.newFolder(),true,new IdeAgentSettings("http://localhost:1/v1","fixture","fixture",0).withMode("plan"),temporary.newFolder());
    }
    private EditText attach(){LinearLayout parent=new LinearLayout(activity);parent.setOrientation(LinearLayout.VERTICAL);EditText prompt=new EditText(activity);parent.addView(prompt);activity.setContentView(parent);composer=new IdeAgentAttachmentComposer(activity,prompt,parent);composer.bind(client);return prompt;}
    @After public void close(){if(composer!=null)composer.close();if(client!=null)client.close();if(activity!=null)activity.finish();}
    @Test public void pickerResultSurvivesDetachedPanelAndPreservesDraft()throws Exception{
        EditText prompt=attach();prompt.setText("keep draft");composer.choose(false);
        org.robolectric.shadows.ShadowActivity.IntentForResult request=Shadows.shadowOf(activity).getNextStartedActivityForResult();assertEquals(Intent.ACTION_OPEN_DOCUMENT,request.intent.getAction());
        composer.close();composer=null;
        File file=temporary.newFile("notes.txt");Files.write(file.toPath(),"VISIBLE_ATTACHMENT_TEXT".getBytes(StandardCharsets.UTF_8));
        activity.getActivityResultRegistry().dispatchResult(request.requestCode,Activity.RESULT_OK,new Intent().setData(Uri.fromFile(file)));
        EditText restored=attach();assertEquals("keep draft",restored.getText().toString());
        long end=System.currentTimeMillis()+5000;while(!composer.hasAttachments()&&System.currentTimeMillis()<end){Thread.sleep(20);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();}
        assertTrue(IdeAgentAttachments.draft(client.transcriptDirectory()).error,composer.hasAttachments());
        IdeAgentAttachments.Message message=composer.message(restored.getText().toString());assertTrue(message.text.contains("VISIBLE_ATTACHMENT_TEXT"));assertTrue(message.display.contains("notes.txt"));assertFalse(client.running);
        composer.sent();assertFalse(composer.hasAttachments());
    }
    @Test public void canceledPickerDoesNotClearDraft()throws Exception{
        EditText prompt=attach();prompt.setText("keep on cancel");composer.choose(true);org.robolectric.shadows.ShadowActivity.IntentForResult request=Shadows.shadowOf(activity).getNextStartedActivityForResult();assertEquals("image/*",request.intent.getType());
        composer.close();composer=null;activity.getActivityResultRegistry().dispatchResult(request.requestCode,Activity.RESULT_CANCELED,null);
        assertEquals("keep on cancel",attach().getText().toString());assertFalse(composer.hasAttachments());assertFalse(client.running);
    }
}
