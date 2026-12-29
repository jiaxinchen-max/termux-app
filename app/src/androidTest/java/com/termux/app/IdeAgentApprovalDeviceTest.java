package com.termux.app;

import android.content.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.*;
import com.termux.ui.ide.*;
import com.termux.ui.ide.agent.*;
import com.termux.ui.platform.IdePreference;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeAgentApprovalDeviceTest {
    @Rule public final IdeAgentUiStateRule state=new IdeAgentUiStateRule();
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test(timeout=90000) public void largeWriteShowsOnlyItsFileAndStillRequiresApproval()throws Exception {
        IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=ws.project("AgentApproval-"+UUID.randomUUID());assertTrue(project.mkdir());ws.markCreated(project);
        File output=new File(project,"generated.txt");String source="SOURCE_BODY_MUST_STAY_HIDDEN\n".repeat(2000);IdeAgentClient client=null;
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.reply=request->{int n=model.requests.get();if(n==1||n==3)return new JSONObject().put("tool_calls",new JSONArray().put(new JSONObject().put("id","write_"+n).put("type","function").put("function",new JSONObject().put("name","write").put("arguments",new JSONObject().put("path","generated.txt").put("content",source).toString()))));if(n==5)return new JSONObject().put("tool_calls",new JSONArray().put(new JSONObject().put("id","command_5").put("type","function").put("function",new JSONObject().put("name","bash").put("arguments",new JSONObject().put("command","printf never > command.txt\nprintf never").toString()))));return IdeAgentMemoryDeviceTest.answer(n==2?"DENIED_OK":n==4?"ALLOWED_OK":"COMMAND_DENIED_OK");};
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            client=new IdeAgentClient(app,project,false,new IdeAgentSettings(model.url(),"fixture-model","fixture",0).withChoices(Collections.singletonList("fixture-model"),Arrays.asList("write","bash")),null);IdeAgentClient owner=client;
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                scenario.onActivity(a->{IdeEditorSession session=(IdeEditorSession)get(a,IdeActivity.class,"session");try{IdeAgentUiStateRule.attach(a,owner);}catch(Exception error){throw new RuntimeException(error);}UiAgent.setEnabled(a,true);});
                await(scenario,a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot)!=null);
                scenario.onActivity(a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot).performClick());
                for(int turn=0;turn<2;turn++){
                    client.prompt(turn==0?"DENY_WRITE":"ALLOW_WRITE");await(scenario,a->{AlertDialog d=approval(a);return owner.approval!=null&&d!=null&&d.isShowing();});
                    int button=turn==0?AlertDialog.BUTTON_NEGATIVE:AlertDialog.BUTTON_POSITIVE;
                    scenario.onActivity(a->{AlertDialog d=approval(a);String text=((TextView)d.findViewById(R.id.ide_agent_approval_summary)).getText().toString();assertTrue(text,text.contains("generated.txt"));assertFalse(text.contains("SOURCE_BODY"));assertTrue(text.length()<160);assertFalse(output.exists());
                        assertEquals(255,Color.alpha(((GradientDrawable)d.getWindow().getDecorView().getBackground()).getColor().getDefaultColor()));assertEquals(1f,d.getWindow().getAttributes().alpha,0f);d.getButton(button).performClick();});
                    String marker=turn==0?"DENIED_OK":"ALLOWED_OK";await(scenario,a->!owner.running&&owner.transcript().contains(marker));
                    if(turn==0)assertFalse(output.exists());else assertEquals(source,new String(Files.readAllBytes(output.toPath()),java.nio.charset.StandardCharsets.UTF_8));
                }
                client.prompt("COMMAND_DETAILS");await(scenario,a->owner.approval!=null&&approval(a)!=null&&approval(a).isShowing());
                scenario.onActivity(a->{AlertDialog primary=approval(a);primary.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();Object panel=get(a,IdeActivity.class,"agentPanel");AlertDialog detail=(AlertDialog)get(panel,panel.getClass(),"approvalDetail");assertTrue(detail.isShowing());assertNotNull(owner.approval);assertFalse(new File(project,"command.txt").exists());detail.getButton(AlertDialog.BUTTON_POSITIVE).performClick();assertTrue(primary.isShowing());assertNotNull(owner.approval);primary.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();});
                await(scenario,a->!owner.running&&owner.transcript().contains("COMMAND_DENIED_OK"));assertFalse(new File(project,"command.txt").exists());model.check();
            }
        }finally{if(client!=null){client.close();client.awaitClosed(10000);}ws.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
    }
    private interface Check{boolean get(IdeWorkspaceActivity activity);}
    private static void await(ActivityScenario<IdeWorkspaceActivity> scenario,Check check){AtomicBoolean done=new AtomicBoolean();long end=SystemClock.uptimeMillis()+25000;while(!done.get()&&SystemClock.uptimeMillis()<end){scenario.onActivity(a->done.set(check.get(a)));if(!done.get())SystemClock.sleep(80);}assertTrue("UI condition timed out",done.get());}
    private static AlertDialog approval(IdeWorkspaceActivity activity){Object panel=get(activity,IdeActivity.class,"agentPanel");return panel==null?null:(AlertDialog)get(panel,panel.getClass(),"approval");}
    private static Object get(Object object,Class<?> type,String name){try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(object);}catch(Exception e){throw new RuntimeException(e);}}
}
