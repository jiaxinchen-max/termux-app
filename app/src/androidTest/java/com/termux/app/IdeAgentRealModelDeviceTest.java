package com.termux.app;

import android.content.*;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.*;
import android.widget.TextView;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.*;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.ide.agent.*;
import com.termux.ui.platform.IdePreference;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

/** Explicit opt-in real-service verification. Never logs or persists connection credentials. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentRealModelDeviceTest {
    @Rule public final IdeAgentUiStateRule state=new IdeAgentUiStateRule();
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test(timeout=360000) public void realConfiguredModelStreamsAndContinuesNaturalMessages()throws Exception {
        Assume.assumeTrue("Requires explicit real-model opt-in", "true".equals(InstrumentationRegistry.getArguments().getString("real-model")));
        IdeAgentSettings configured=IdeAgentSettings.load(app);assertTrue("No configured model connection",configured.configured());
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentRealVerify-"+UUID.randomUUID());assertTrue(project.mkdir());workspace.markCreated(project);
        IdeAgentClient client=null;JSONObject proof=new JSONObject().put("kind","actual-configured-model-actual-ide-window");JSONArray rounds=new JSONArray();proof.put("rounds",rounds);AtomicBoolean realCodeStreamObserved=new AtomicBoolean();
        File evidence=app.getExternalFilesDir(null);
        try{
            // Keep the configured connection/model/reasoning; suppress tools only in this test client.
            IdeAgentSettings effective=configured.withChoices(configured.models,Collections.emptyList()).withMode("plan");
            client=new IdeAgentClient(app,project,true,effective,null);IdeAgentClient owner=client;
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,15000);
                scenario.onActivity(a->{try{Object session=field(a,IdeActivity.class,"session");Field agent=session.getClass().getDeclaredField("agent");agent.setAccessible(true);IdeAgentClient old=(IdeAgentClient)agent.get(session);if(old!=null)old.close();agent.set(session,owner);description(a.getWindow().getDecorView(),"Agent").performClick();}catch(Exception error){throw new RuntimeException(error);}});
                await(scenario,a->a.findViewById(R.id.ide_agent_prompt)!=null,15000);
                String[] prompts={
                    "Do not use tools. Reply in exactly three short paragraphs separated by blank lines. The paragraphs must contain NATURAL_FIRST_ONE, NATURAL_FIRST_TWO, NATURAL_FIRST_THREE respectively. No lists.",
                    "Do not use tools. Reply only with NATURAL_SECOND_OK.",
                    "Do not use tools. Output only one fenced python code block containing 80 comment lines. Each line must be '# line NN: STREAMING_NATURAL_CODE' with NN from 01 to 80. Close the code fence. No other text."
                };
                for(int i=0;i<prompts.length;i++){
                    final int turn=i;String marker=i==0?"NATURAL_FIRST_THREE":i==1?"NATURAL_SECOND_OK":"STREAMING_NATURAL_CODE";
                    long started=SystemClock.uptimeMillis();AtomicBoolean visibleWhileRunning=new AtomicBoolean(),codeBeforeClose=new AtomicBoolean();AtomicLong firstVisible=new AtomicLong(),firstClientText=new AtomicLong();AtomicInteger clientStreamingSamples=new AtomicInteger(),maxClientStreamingCharacters=new AtomicInteger();
                    owner.prompt(prompts[i]);
                    await(scenario,a->{
                        for(IdeAgentChat.Message sample:owner.chatMessages())if(IdeAgentChat.ASSISTANT.equals(sample.role)&&sample.text.contains(marker)){
                            firstClientText.compareAndSet(0,SystemClock.uptimeMillis()-started);
                            if(owner.running&&sample.streaming){clientStreamingSamples.incrementAndGet();maxClientStreamingCharacters.accumulateAndGet(sample.text.length(),Math::max);}
                        }
                        CharSequence rendered=renderedAssistant(a.findViewById(R.id.ide_agent_transcript),marker,true);
                        if(turn==2&&rendered!=null&&owner.running)for(IdeAgentChat.Message sample:owner.chatMessages())if(IdeAgentChat.ASSISTANT.equals(sample.role)&&sample.streaming&&sample.text.contains(marker)&&!sample.text.trim().endsWith("```"))codeBeforeClose.set(true);
                        if(rendered!=null&&firstVisible.compareAndSet(0,SystemClock.uptimeMillis()-started)&&owner.running){visibleWhileRunning.set(true);if(turn==2){List<IdeAgentChat.Message> messages=owner.chatMessages();for(IdeAgentChat.Message message:messages)if(message.role.equals(IdeAgentChat.ASSISTANT)&&message.streaming&&message.text.contains(marker)&&!message.text.trim().endsWith("```"))codeBeforeClose.set(true);}saveScreenshot(evidence,"agent-real-stream-"+turn+".png");}
                        return !owner.running&&rendered!=null;
                    },150000);
                    assertFalse("Unexpected tool approval",owner.approval!=null);
                    List<IdeAgentChat.Message> messages=owner.chatMessages();IdeAgentChat.Message reply=null;for(IdeAgentChat.Message message:messages)if(message.role.equals(IdeAgentChat.ASSISTANT)&&message.text.contains(marker))reply=message;
                    assertNotNull("Expected real reply missing",reply);String id=reply.id;
                    scenario.onActivity(a->assertEquals("Continuous reply split into rows",1,rowsFor(a.findViewById(R.id.ide_agent_transcript),id)));
                    JSONObject round=new JSONObject().put("turn",i+1).put("elapsedMs",SystemClock.uptimeMillis()-started).put("firstVisibleMs",firstVisible.get()).put("firstClientTextMs",firstClientText.get()).put("clientStreamingSamples",clientStreamingSamples.get()).put("maxClientStreamingCharacters",maxClientStreamingCharacters.get()).put("visibleWhileRunning",visibleWhileRunning.get()).put("codeVisibleBeforeClosingFence",codeBeforeClose.get()).put("replyCharacters",reply.text.length()).put("oneRowForReply",true).put("status",owner.status);
                    rounds.put(round);Files.write(new File(evidence,"ide-agent-real-model-proof.json").toPath(),proof.toString(2).getBytes(StandardCharsets.UTF_8));saveScreenshot(evidence,"agent-real-final-"+turn+".png");
                    if(i==2)realCodeStreamObserved.set(codeBeforeClose.get());
                }
                IdeAgentChat.Source history=new IdeAgentChat.Source(owner.transcriptDirectory(),"",null,project);List<IdeAgentChat.Message> restored=history.read();assertEquals(3,restored.stream().filter(m->m.role.equals(IdeAgentChat.USER)).count());assertEquals(3,restored.stream().filter(m->m.role.equals(IdeAgentChat.ASSISTANT)).count());
                proof.put("restoredUserMessages",3).put("restoredAssistantMessages",3).put("toolsCalled",restored.stream().filter(m->m.role.equals(IdeAgentChat.TOOL)).count());
                scenario.onActivity(a->show(a.findViewById(R.id.ide_agent_transcript),history));await(scenario,a->renderedAssistant(a.findViewById(R.id.ide_agent_transcript),"NATURAL_FIRST_THREE",false)!=null,15000);
                proof.put("historyReopened",true).put("realCodeStreamObserved",realCodeStreamObserved.get());Files.write(new File(evidence,"ide-agent-real-model-proof.json").toPath(),proof.toString(2).getBytes(StandardCharsets.UTF_8));
                assertTrue("No code observed before fence closure; inspect client arrival versus UI timings in proof",realCodeStreamObserved.get());
            }
        }finally{if(client!=null){client.close();client.awaitClosed(12000);}workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
    }
    private interface Check{boolean get(IdeWorkspaceActivity activity);}
    private static void await(ActivityScenario<IdeWorkspaceActivity> scenario,Check check,long timeout){long end=SystemClock.uptimeMillis()+timeout;AtomicBoolean done=new AtomicBoolean();while(!done.get()&&SystemClock.uptimeMillis()<end){scenario.onActivity(a->done.set(check.get(a)));if(!done.get())SystemClock.sleep(100);}assertTrue("Real-model UI condition timed out",done.get());}
    private static Object field(Object value,Class<?> type,String name)throws Exception{Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(value);}
    private static View description(View view,String text){if(text.equals(view.getContentDescription()))return view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View found=description(((ViewGroup)view).getChildAt(i),text);if(found!=null)return found;}return null;}
    private static List<?> items(View view)throws Exception{if(!(view instanceof RecyclerView))return Collections.emptyList();Object adapter=((RecyclerView)view).getAdapter();Field field=adapter.getClass().getDeclaredField("items");field.setAccessible(true);return (List<?>)field.get(adapter);}
    private static CharSequence renderedAssistant(View view,String marker,boolean attachedOnly){try{
        List<?> rows=items(view);
        for(int position=0;position<rows.size();position++){
            Object item=rows.get(position);
            IdeAgentChat.Message message=(IdeAgentChat.Message)field(item,item.getClass(),"message");
            if(!IdeAgentChat.ASSISTANT.equals(message.role))continue;
            CharSequence text;
            if(attachedOnly){
                RecyclerView.ViewHolder holder=((RecyclerView)view).findViewHolderForAdapterPosition(position);
                if(holder==null)continue;
                TextView body=holder.itemView.findViewById(R.id.ide_agent_message_body);
                if(body==null||!body.isShown())continue;
                text=body.getText();
            }else text=(CharSequence)field(item,item.getClass(),"text");
            if(text.toString().contains(marker))return text;
        }
        return null;
    }catch(Exception error){throw new RuntimeException(error);}}
    private static int rowsFor(View view,String id){try{int count=0;for(Object item:items(view))if(((IdeAgentChat.Message)field(item,item.getClass(),"message")).id.equals(id))count++;return count;}catch(Exception error){throw new RuntimeException(error);}}
    private static void show(View view,IdeAgentChat.Source source){try{Method method=view.getClass().getDeclaredMethod("show",IdeAgentChat.Source.class,List.class);method.setAccessible(true);method.invoke(view,source,Collections.emptyList());}catch(Exception error){throw new RuntimeException(error);}}
    private static void saveScreenshot(File directory,String name){Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();if(bitmap==null)return;try(OutputStream output=new FileOutputStream(new File(directory,name))){bitmap.compress(Bitmap.CompressFormat.PNG,100,output);}catch(IOException error){throw new RuntimeException(error);}finally{bitmap.recycle();}}
}
