package com.termux.app;

import android.content.*;
import android.content.pm.ActivityInfo;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.*;
import com.termux.ui.ide.*;
import com.termux.ui.ide.agent.*;
import com.termux.ui.platform.IdePreference;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.Predicate;
import static org.junit.Assert.*;

/** Exercises real SDK processes and overlapping HTTP requests through the editor tab. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentWorkspaceDeviceTest {
    @Rule public final IdeAgentUiStateRule uiState=new IdeAgentUiStateRule();
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test(timeout=150000) public void parallelConversationsSurviveSwitchRotationAndIndependentStop()throws Exception {
        IdeWorkspace files=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));
        File project=files.project("AgentParallel-"+UUID.randomUUID());assertTrue(project.mkdir());files.markCreated(project);
        CountDownLatch arrivedA=new CountDownLatch(1),arrivedB=new CountDownLatch(1),releaseA=new CountDownLatch(1),releaseB=new CountDownLatch(1);
        List<IdeAgentClient> cleanup=new ArrayList<>();
        try(IdeAgentMemoryDeviceTest.Model modelA=new IdeAgentMemoryDeviceTest.Model();IdeAgentMemoryDeviceTest.Model modelB=new IdeAgentMemoryDeviceTest.Model()){
            modelA.reply=r->{arrivedA.countDown();assertTrue(releaseA.await(75,TimeUnit.SECONDS));return IdeAgentMemoryDeviceTest.answer("OUTPUT_ONLY_A");};
            modelB.reply=r->{arrivedB.countDown();assertTrue(releaseB.await(75,TimeUnit.SECONDS));return IdeAgentMemoryDeviceTest.answer("```java\nint answer = 42; // OUTPUT_ONLY_B\n```");};
            modelB.tokenDelayMillis=8;
            IdeAgentSettings settingsA=new IdeAgentSettings(modelA.url(),"fixture-model","fixture-test-key",0).withMode("plan");
            IdeAgentSettings settingsB=new IdeAgentSettings(modelB.url(),"fixture-model","fixture-test-key",0).withMode("plan");
            settingsA.save(app);
            IdeAgentClient a=new IdeAgentClient(app,project,true);cleanup.add(a);
            AtomicReference<IdeAgentClient> second=new AtomicReference<>();
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,activity->description(activity.getWindow().getDecorView(),"Agent")!=null,10000);
                scenario.onActivity(activity->{try{IdeAgentUiStateRule.attach(activity,a);description(activity.getWindow().getDecorView(),"Agent").performClick();}catch(Exception e){throw new RuntimeException(e);}});
                await(scenario,activity->activity.findViewById(R.id.ide_agent_editor_tab)!=null,5000);
                scenario.onActivity(activity->{assertSame(field(activity,"editorHost"),activity.findViewById(R.id.ide_agent_panel).getParent());((EditText)activity.findViewById(R.id.ide_agent_prompt)).setText("REQUEST_A");activity.findViewById(R.id.ide_agent_send).performClick();});
                assertTrue("A request did not arrive",arrivedA.await(35,TimeUnit.SECONDS));assertTrue(a.running);
                // Creating another conversation remains available while A is waiting on its model.
                settingsB.save(app);assertFalse("Changing another conversation configuration stopped A",a.closed());assertEquals(modelA.url(),a.settings().baseUrl);
                scenario.onActivity(activity->{activity.findViewById(R.id.ide_agent_new_conversation).performClick();try{second.set(session(activity).agents.current());assertNotEquals(a.conversationId,second.get().conversationId);}catch(Exception e){throw new RuntimeException(e);}});
                IdeAgentClient b=second.get();cleanup.add(b);
                scenario.onActivity(activity->{((EditText)activity.findViewById(R.id.ide_agent_prompt)).setText("REQUEST_B");activity.findViewById(R.id.ide_agent_send).performClick();});
                assertTrue("B did not reach its independent model while A was blocked",arrivedB.await(35,TimeUnit.SECONDS));assertTrue(a.running);assertTrue(b.running);
                File attachmentA=new File(project,"only-a.txt"),attachmentB=new File(project,"only-b.txt");files.write(attachmentA,"ATTACHMENT_A");files.write(attachmentB,"ATTACHMENT_B");
                IdeAgentAttachments.Draft draftA=IdeAgentAttachments.draft(a.transcriptDirectory()),draftB=IdeAgentAttachments.draft(b.transcriptDirectory());
                scenario.onActivity(activity->{draftA.add(app,Collections.singletonList(android.net.Uri.fromFile(attachmentA)));draftB.add(app,Collections.singletonList(android.net.Uri.fromFile(attachmentB)));});
                await(scenario,activity->!draftA.busy&&!draftB.busy&&draftA.entries().size()==1&&draftB.entries().size()==1,10000);
                assertEquals("only-a.txt",draftA.entries().get(0).name);assertEquals("only-b.txt",draftB.entries().get(0).name);
                scenario.onActivity(activity->{((EditText)activity.findViewById(R.id.ide_agent_prompt)).setText("DRAFT_B");select(activity,a.conversationId);((EditText)activity.findViewById(R.id.ide_agent_prompt)).setText("DRAFT_A");select(activity,b.conversationId);assertEquals("DRAFT_B",((EditText)activity.findViewById(R.id.ide_agent_prompt)).getText().toString());});
                scenario.recreate();
                await(scenario,activity->activity.findViewById(R.id.ide_agent_prompt)!=null,10000);
                scenario.onActivity(activity->{assertSame(a,session(activity).agents.peek(a.conversationId));assertSame(b,session(activity).agents.peek(b.conversationId));assertEquals(1,draftA.entries().size());assertEquals(1,draftB.entries().size());assertEquals("DRAFT_B",((EditText)activity.findViewById(R.id.ide_agent_prompt)).getText().toString());activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);});
                await(scenario,activity->activity.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE&&activity.findViewById(R.id.ide_agent_prompt)!=null,10000);
                scenario.onActivity(activity->{assertTrue(a.running);assertTrue(b.running);assertEquals(1,modelA.requests.get());assertEquals(1,modelB.requests.get());select(activity,a.conversationId);assertEquals("DRAFT_A",((EditText)activity.findViewById(R.id.ide_agent_prompt)).getText().toString());activity.findViewById(R.id.ide_agent_stop_button).performClick();assertTrue(b.running);select(activity,b.conversationId);activity.findViewById(R.id.ide_agent_close_tab).performClick();assertFalse(session(activity).agentTabOpen);assertTrue(b.running);description(activity.getWindow().getDecorView(),"Agent").performClick();assertEquals(b.conversationId,session(activity).agents.selected());});
                assertTrue(a.awaitClosed(12000));
                // Deleting A must leave B's model request and retained draft intact.
                scenario.onActivity(activity->session(activity).agents.delete(a.conversationId));
                await(scenario,activity->session(activity).agents.peek(a.conversationId)==null,10000);
                scenario.onActivity(activity->{assertTrue(b.running);assertEquals(b.conversationId,session(activity).agents.selected());assertEquals("DRAFT_B",((EditText)activity.findViewById(R.id.ide_agent_prompt)).getText().toString());});
                releaseB.countDown();await(scenario,activity->!b.running,20000);
                assertFalse(b.closed());assertTrue(b.transcript(),b.transcript().contains("OUTPUT_ONLY_B"));assertFalse(b.transcript().contains("OUTPUT_ONLY_A"));assertFalse(a.transcript().contains("OUTPUT_ONLY_B"));modelB.check();
                screenshot("ide-agent-workspace-landscape.png");
                scenario.onActivity(activity->activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT));
                await(scenario,activity->activity.getResources().getConfiguration().orientation==android.content.res.Configuration.ORIENTATION_PORTRAIT&&activity.findViewById(R.id.ide_agent_prompt)!=null,10000);
                screenshot("ide-agent-workspace-portrait.png");
            }
            assertTrue(second.get().awaitClosed(12000));
        }finally{releaseA.countDown();releaseB.countDown();for(IdeAgentClient client:cleanup){client.close();client.awaitClosed(12000);}files.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
    }
    @Test(timeout=120000) public void backgroundApprovalOnlyAppearsInItsConversation()throws Exception {
        IdeWorkspace files=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=files.project("AgentApprovalIsolation-"+UUID.randomUUID());assertTrue(project.mkdir());files.markCreated(project);
        CountDownLatch arrivedB=new CountDownLatch(1),releaseB=new CountDownLatch(1);List<IdeAgentClient> cleanup=new ArrayList<>();
        try(IdeAgentMemoryDeviceTest.Model modelA=new IdeAgentMemoryDeviceTest.Model();IdeAgentMemoryDeviceTest.Model modelB=new IdeAgentMemoryDeviceTest.Model()){
            modelA.reply=request->{int n=modelA.requests.get();if(n<=2){String name=n==1?"read":"write";org.json.JSONObject args=new org.json.JSONObject().put("path",n==1?"AGENTS.md":"approved.txt");if(n==2)args.put("content","APPROVED_FOR_A");return new org.json.JSONObject().put("tool_calls",new org.json.JSONArray().put(new org.json.JSONObject().put("id","isolation_"+n).put("type","function").put("function",new org.json.JSONObject().put("name",name).put("arguments",args.toString()))));}return IdeAgentMemoryDeviceTest.answer("APPROVAL_A_DONE");};
            modelB.reply=request->{arrivedB.countDown();assertTrue(releaseB.await(65,TimeUnit.SECONDS));return IdeAgentMemoryDeviceTest.answer("APPROVAL_B_DONE");};
            IdeAgentSettings cfgA=new IdeAgentSettings(modelA.url(),"fixture-model","fixture-test-key",0).withMode("manual");cfgA.save(app);
            IdeAgentClient a=new IdeAgentClient(app,project,true,cfgA,null),b=new IdeAgentClient(app,project,true,new IdeAgentSettings(modelB.url(),"fixture-model","fixture-test-key",0).withMode("plan"),null);cleanup.add(a);cleanup.add(b);
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,activity->description(activity.getWindow().getDecorView(),"Agent")!=null,10000);
                scenario.onActivity(activity->{try{IdeAgentUiStateRule.attach(activity,a);description(activity.getWindow().getDecorView(),"Agent").performClick();session(activity).agents.attach(b);select(activity,b.conversationId);}catch(Exception e){throw new RuntimeException(e);}});
                b.prompt("WAIT_B");assertTrue(arrivedB.await(35,TimeUnit.SECONDS));a.prompt("READ_INSTRUCTIONS_THEN_WRITE");
                await(scenario,activity->a.approval!=null,35000);String approvalId=a.approval.getString("id");assertFalse(new File(project,"approved.txt").exists());
                scenario.onActivity(activity->{assertEquals(b.conversationId,session(activity).agents.selected());assertNull(field(activity.findViewById(R.id.ide_agent_panel),"approval"));assertTrue(b.running);select(activity,a.conversationId);});
                await(scenario,activity->field(activity.findViewById(R.id.ide_agent_panel),"approval")!=null,5000);
                scenario.onActivity(activity->{select(activity,b.conversationId);assertEquals(approvalId,a.approval.optString("id"));assertNull(field(activity.findViewById(R.id.ide_agent_panel),"approval"));select(activity,a.conversationId);});
                await(scenario,activity->field(activity.findViewById(R.id.ide_agent_panel),"approval")!=null,5000);
                scenario.onActivity(activity->{androidx.appcompat.app.AlertDialog dialog=(androidx.appcompat.app.AlertDialog)field(activity.findViewById(R.id.ide_agent_panel),"approval");dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick();});
                await(scenario,activity->!a.running,15000);assertTrue(a.transcript(),a.transcript().contains("APPROVAL_A_DONE"));assertEquals("APPROVED_FOR_A",new String(java.nio.file.Files.readAllBytes(new File(project,"approved.txt").toPath()),java.nio.charset.StandardCharsets.UTF_8));assertTrue(b.running);assertNull(b.approval);modelA.check();
                releaseB.countDown();await(scenario,activity->!b.running,15000);modelB.check();
            }
        }finally{releaseB.countDown();for(IdeAgentClient client:cleanup){client.close();client.awaitClosed(12000);}files.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
    }
    static IdeEditorSession session(IdeActivity activity){return (IdeEditorSession)field(activity,"session");}
    static Object field(Object target,String name){try{Class<?> type=target.getClass();while(type!=null){try{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(target);}catch(NoSuchFieldException missing){type=type.getSuperclass();}}throw new NoSuchFieldException(name);}catch(Exception e){throw new RuntimeException(e);}}
    static void select(IdeActivity activity,String id){try{Method m=IdeActivity.class.getDeclaredMethod("selectAgentConversation",String.class,boolean.class);m.setAccessible(true);m.invoke(activity,id,false);}catch(Exception e){throw new RuntimeException(e);}}
    static void await(ActivityScenario<IdeWorkspaceActivity> scenario,Predicate<IdeWorkspaceActivity> check,long timeout){AtomicBoolean result=new AtomicBoolean();long until=SystemClock.uptimeMillis()+timeout;while(!result.get()&&SystemClock.uptimeMillis()<until){scenario.onActivity(activity->result.set(check.test(activity)));if(!result.get())SystemClock.sleep(50);}assertTrue("UI condition did not become true",result.get());}
    static View description(View view,String value){if(view==null)return null;if(view.getContentDescription()!=null&&value.contentEquals(view.getContentDescription()))return view;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View found=description(group.getChildAt(i),value);if(found!=null)return found;}}return null;}
    void screenshot(String name)throws Exception{InstrumentationRegistry.getInstrumentation().waitForIdleSync();SystemClock.sleep(200);android.graphics.Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();try(OutputStream output=new FileOutputStream(new File(app.getExternalFilesDir(null),name))){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output);}finally{bitmap.recycle();}}
}
