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
    /** Explicit, bounded reproduction of the user's TI-84 attachment task on the installed APK. */
    @Test(timeout=360000) public void ti84AttachmentTaskRecordsRealLayoutAndScroll()throws Exception {
        Assume.assumeTrue("Requires explicit real-model opt-in", "true".equals(InstrumentationRegistry.getArguments().getString("real-model")));
        File evidence=app.getExternalFilesDir(null),picture=new File(evidence,"ti84-product.png");assertTrue("Push the user's product image first",picture.isFile());
        IdeAgentSettings configured=IdeAgentSettings.load(app);assertTrue(configured.configured());
        // Leave connection, reasoning, approval mode and ordinary project tools intact. Do not
        // write account memory or start other agents as a side effect of a rendering diagnostic.
        List<String> tools=new ArrayList<>(configured.tools);tools.remove("memory");tools.remove("subagent");
        IdeAgentSettings effective=configured.withChoices(configured.models,tools);
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentTI84Repro-"+UUID.randomUUID());assertTrue(project.mkdir());workspace.markCreated(project);
        Files.write(new File(project,"CMakeLists.txt").toPath(),("cmake_minimum_required(VERSION 3.16)\nproject(Calculator LANGUAGES CXX)\nset(CMAKE_CXX_STANDARD 17)\nfind_package(Qt6 REQUIRED COMPONENTS Widgets)\nadd_executable(calculator main.cpp)\ntarget_link_libraries(calculator PRIVATE Qt6::Widgets)\n").getBytes(StandardCharsets.UTF_8));
        Files.write(new File(project,"main.cpp").toPath(),("#include <QApplication>\n#include <QWidget>\n#include <QVBoxLayout>\n#include <QLineEdit>\n#include <QPushButton>\nint main(int argc,char**argv){QApplication app(argc,argv);QWidget window;QVBoxLayout layout(&window);QLineEdit display;QPushButton button(\"1\");layout.addWidget(&display);layout.addWidget(&button);QObject::connect(&button,&QPushButton::clicked,[&]{display.setText(display.text()+\"1\");});window.setWindowTitle(\"Calculator\");window.resize(400,700);window.show();return app.exec();}\n").getBytes(StandardCharsets.UTF_8));
        AtomicReference<RecyclerView> chat=new AtomicReference<>();JSONArray frames=new JSONArray(),scrolls=new JSONArray(),snapshots=new JSONArray();AtomicReference<String> lastFrame=new AtomicReference<>("");long started=SystemClock.uptimeMillis();
        boolean layoutPrototype="true".equals(InstrumentationRegistry.getArguments().getString("disable-auto-measure"));
        JSONObject proof=new JSONObject().put("kind","actual-ti84-product-image-and-exact-user-prompt").put("prompt","按照提供的ti-84的图片，实现完整的外观和功能").put("model",configured.model).put("reasoning",configured.reasoningLevel).put("mode",configured.mode).put("runtimeLayoutPrototype",layoutPrototype).put("disabledDiagnosticTools",new JSONArray(Arrays.asList("memory","subagent"))).put("frames",frames).put("scrolls",scrolls).put("snapshots",snapshots);
        IdeAgentClient client=null;AtomicReference<ViewTreeObserver.OnPreDrawListener> observer=new AtomicReference<>();
        try{
            client=new IdeAgentClient(app,project,true,effective,null);IdeAgentClient owner=client;IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,15000);
                scenario.onActivity(a->{try{Object session=field(a,IdeActivity.class,"session");Field agent=session.getClass().getDeclaredField("agent");agent.setAccessible(true);IdeAgentClient old=(IdeAgentClient)agent.get(session);if(old!=null)old.close();agent.set(session,owner);description(a.getWindow().getDecorView(),"Agent").performClick();}catch(Exception error){throw new RuntimeException(error);}});
                await(scenario,a->a.findViewById(R.id.ide_agent_prompt)!=null,15000);
                scenario.onActivity(a->{try{
                    RecyclerView view=a.findViewById(R.id.ide_agent_transcript);chat.set(view);
                    if(layoutPrototype){androidx.recyclerview.widget.LinearLayoutManager probe=new androidx.recyclerview.widget.LinearLayoutManager(a){
                        @Override public boolean isAutoMeasureEnabled(){return false;}
                        @Override protected void calculateExtraLayoutSpace(RecyclerView.State state,int[] space){space[0]=space[1]=Math.max(0,getHeight()-getPaddingTop()-getPaddingBottom())*2;}
                    };probe.setStackFromEnd(true);view.setLayoutManager(probe);}
                    ViewTreeObserver.OnPreDrawListener watch=()->{try{JSONObject frame=ti84Frame(view);String signature=frame.toString();if(!signature.equals(lastFrame.getAndSet(signature))){frame.put("ms",SystemClock.uptimeMillis()-started);frames.put(frame);}}catch(Exception error){throw new RuntimeException(error);}return true;};observer.set(watch);view.getViewTreeObserver().addOnPreDrawListener(watch);
                    view.addOnScrollListener(new RecyclerView.OnScrollListener(){@Override public void onScrolled(RecyclerView v,int dx,int dy){if(dy!=0)try{scrolls.put(new JSONObject().put("ms",SystemClock.uptimeMillis()-started).put("dy",dy).put("state",v.getScrollState()));}catch(JSONException error){throw new RuntimeException(error);}}});
                    IdeAgentAttachments.draft(owner.transcriptDirectory()).add(app,Collections.singletonList(android.net.Uri.fromFile(picture)));
                }catch(Exception error){throw new RuntimeException(error);}});
                await(scenario,a->{try{IdeAgentAttachments.Draft draft=IdeAgentAttachments.draft(owner.transcriptDirectory());return !draft.busy&&draft.entries().size()==1;}catch(Exception error){throw new RuntimeException(error);}},15000);
                saveScreenshot(evidence,"ti84-before-send.png");
                scenario.onActivity(a->{((android.widget.EditText)a.findViewById(R.id.ide_agent_prompt)).setText("按照提供的ti-84的图片，实现完整的外观和功能");a.findViewById(R.id.ide_agent_send).performClick();});
                long deadline=SystemClock.uptimeMillis()+210000;String previous="";long nextSave=0;
                do{
                    SystemClock.sleep(120);
                    List<IdeAgentChat.Message> messages=owner.chatMessages();JSONArray snapshot=new JSONArray();for(IdeAgentChat.Message message:messages)snapshot.put(new JSONObject().put("id",message.id).put("role",message.role).put("title",message.title).put("text",owner.redact(message.text)).put("streaming",message.streaming).put("images",new JSONArray(message.images)));
                    String current=snapshot.toString();if(!current.equals(previous)){snapshots.put(new JSONObject().put("ms",SystemClock.uptimeMillis()-started).put("messages",snapshot));previous=current;}
                    // Ordinary read/project write approvals may proceed inside the isolated fixture.
                    JSONObject approval=owner.approval;if(approval!=null){String tool=approval.optString("tool");JSONObject args=approval.optJSONObject("input");String path=args==null?"":args.optString("path");boolean safe=(tool.equals("write")||tool.equals("edit"))&&!new File(path).isAbsolute()&&!Arrays.asList(path.split("/")).contains("..");owner.approve(approval.optString("id"),safe);}
                    if(SystemClock.uptimeMillis()>nextSave){scenario.onActivity(a->{try{proof.put("running",owner.running).put("status",owner.status);Files.write(new File(evidence,"ti84-layout-proof.json").toPath(),proof.toString().getBytes(StandardCharsets.UTF_8));}catch(Exception error){throw new RuntimeException(error);}});nextSave=SystemClock.uptimeMillis()+10000;}
                }while(owner.running&&SystemClock.uptimeMillis()<deadline);
                proof.put("taskCompleted",!owner.running).put("boundedDiagnosticStop",owner.running).put("status",owner.status).put("durationMs",SystemClock.uptimeMillis()-started);
                JSONArray finalMessages=new JSONArray();for(IdeAgentChat.Message message:owner.chatMessages())finalMessages.put(new JSONObject().put("id",message.id).put("role",message.role).put("title",message.title).put("text",owner.redact(message.text)).put("streaming",message.streaming).put("images",new JSONArray(message.images)));snapshots.put(new JSONObject().put("ms",SystemClock.uptimeMillis()-started).put("messages",finalMessages));
                owner.close();owner.awaitClosed(12000);SystemClock.sleep(1000);saveScreenshot(evidence,"ti84-final.png");
                scenario.onActivity(a->{chat.get().getViewTreeObserver().removeOnPreDrawListener(observer.get());try{Files.write(new File(evidence,"ti84-layout-proof.json").toPath(),proof.toString().getBytes(StandardCharsets.UTF_8));}catch(Exception error){throw new RuntimeException(error);}});
                assertTrue("No streamed snapshots collected",snapshots.length()>1);assertTrue("No draw frames collected",frames.length()>1);
            }
        }finally{if(client!=null){client.close();client.awaitClosed(12000);}workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
    }
    static JSONObject ti84Frame(RecyclerView view)throws Exception {
        androidx.recyclerview.widget.LinearLayoutManager layout=(androidx.recyclerview.widget.LinearLayoutManager)view.getLayoutManager();JSONArray rows=new JSONArray();
        for(int i=0;i<view.getChildCount();i++){
            View child=view.getChildAt(i);RecyclerView.ViewHolder holder=view.getChildViewHolder(child);Object item=field(holder,holder.getClass(),"item");if(item==null)continue;IdeAgentChat.Message message=(IdeAgentChat.Message)field(item,item.getClass(),"message");
            TextView body=child.findViewById(R.id.ide_agent_message_body),pictures=child.findViewById(R.id.ide_agent_message_images);JSONArray images=new JSONArray();
            if(pictures.getText() instanceof android.text.Spanned)for(io.noties.markwon.image.AsyncDrawableSpan span:((android.text.Spanned)pictures.getText()).getSpans(0,pictures.length(),io.noties.markwon.image.AsyncDrawableSpan.class))images.put(new JSONObject().put("id",System.identityHashCode(span.getDrawable())).put("loaded",span.getDrawable().hasResult()).put("bounds",span.getDrawable().getBounds().toShortString()));
            rows.put(new JSONObject().put("id",message.id).put("role",message.role).put("streaming",message.streaming).put("position",holder.getAdapterPosition()).put("top",child.getTop()).put("bottom",child.getBottom()).put("rowHeight",child.getHeight()).put("bodyWidth",body.getWidth()).put("bodyHeight",body.getHeight()).put("bodyScrollY",body.getScrollY()).put("bodyFocused",body.hasFocus()).put("selectionStart",body.getSelectionStart()).put("selectionEnd",body.getSelectionEnd()).put("bodyLength",body.length()).put("bodyHash",body.getText().toString().hashCode()).put("layoutWidth",body.getLayout()==null?0:body.getLayout().getWidth()).put("layoutHeight",body.getLayout()==null?0:body.getLayout().getHeight()).put("lines",body.getLineCount()).put("imageWidth",pictures.getWidth()).put("imageHeight",pictures.getHeight()).put("images",images));
        }
        return new JSONObject().put("width",view.getWidth()).put("height",view.getHeight()).put("managerHeight",layout.getHeight()).put("measuredHeight",view.getMeasuredHeight()).put("follow",field(view,view.getClass(),"follow")).put("first",layout.findFirstVisibleItemPosition()).put("last",layout.findLastVisibleItemPosition()).put("down",view.canScrollVertically(1)).put("rows",rows);
    }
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
    @Test(timeout=210000) public void realConfiguredModelShowsWriteCodeInAcceptEdits()throws Exception {
        Assume.assumeTrue("Requires explicit real-model opt-in", "true".equals(InstrumentationRegistry.getArguments().getString("real-model")));
        IdeAgentSettings configured=IdeAgentSettings.load(app);assertTrue(configured.configured());
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentRealCode-"+UUID.randomUUID());assertTrue(project.mkdir());workspace.markCreated(project);
        String source="BEGIN_REAL_TOOL_CODE\n"+"A code preview must be visible while the tool arguments arrive.\n".repeat(80)+"END_REAL_TOOL_CODE\n";
        File output=new File(project,"preview.txt"),evidence=app.getExternalFilesDir(null);IdeAgentClient client=null;
        AtomicBoolean streaming=new AtomicBoolean(),visible=new AtomicBoolean(),beforeWrite=new AtomicBoolean();AtomicInteger samples=new AtomicInteger();
        JSONObject proof=new JSONObject().put("kind","configured-model-write-actual-installed-ui").put("mode","accept_edits");
        try{
            IdeAgentSettings effective=configured.withChoices(configured.models,Collections.singletonList("write")).withMode("accept_edits");
            client=new IdeAgentClient(app,project,true,effective,null);IdeAgentClient owner=client;
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,15000);
                scenario.onActivity(a->{try{Object session=field(a,IdeActivity.class,"session");Field agent=session.getClass().getDeclaredField("agent");agent.setAccessible(true);IdeAgentClient old=(IdeAgentClient)agent.get(session);if(old!=null)old.close();agent.set(session,owner);description(a.getWindow().getDecorView(),"Agent").performClick();}catch(Exception error){throw new RuntimeException(error);}});
                long started=SystemClock.uptimeMillis();owner.prompt("Use write immediately to create preview.txt with the exact text below. No project inspection or other work is needed. After writing reply REAL_WRITE_OK. File content:\n"+source);
                await(scenario,a->{
                    for(IdeAgentChat.Message message:owner.chatMessages())if(message.role.equals(IdeAgentChat.TOOL_CODE)&&message.streaming&&message.text.contains("BEGIN_REAL_TOOL_CODE")){streaming.set(true);samples.incrementAndGet();if(!output.exists())beforeWrite.set(true);}
                    RecyclerView view=a.findViewById(R.id.ide_agent_transcript);
                    if(view!=null)for(int i=0;i<view.getChildCount();i++){TextView body=view.getChildAt(i).findViewById(R.id.ide_agent_message_body);if(body!=null&&body.isShown()&&body.getText().toString().contains("BEGIN_REAL_TOOL_CODE")&&owner.running)visible.set(true);}
                    return !owner.running;
                },165000);
                assertNull("Unexpected approval in accept edits",owner.approval);
                List<IdeAgentChat.Message> live=owner.chatMessages();assertEquals(1,live.stream().filter(m->m.role.equals(IdeAgentChat.TOOL_CODE)).count());
                assertTrue("File missing",output.isFile());String written=new String(Files.readAllBytes(output.toPath()),StandardCharsets.UTF_8);assertTrue(written.contains("BEGIN_REAL_TOOL_CODE")&&written.contains("END_REAL_TOOL_CODE"));assertTrue(live.stream().anyMatch(m->m.role.equals(IdeAgentChat.TOOL_CODE)&&m.text.contains(written)));
                List<IdeAgentChat.Message> history=new IdeAgentChat.Source(owner.transcriptDirectory(),"",null,project).indexed();assertEquals(1,history.stream().filter(m->m.role.equals(IdeAgentChat.TOOL_CODE)&&m.text.contains(written)).count());
                await(scenario,a->{RecyclerView view=a.findViewById(R.id.ide_agent_transcript);for(int i=0;i<view.getChildCount();i++){View row=view.getChildAt(i);try{Object item=field(view.getChildViewHolder(row),view.getChildViewHolder(row).getClass(),"item");IdeAgentChat.Message message=(IdeAgentChat.Message)field(item,item.getClass(),"message");TextView body=row.findViewById(R.id.ide_agent_message_body);if(message.role.equals(IdeAgentChat.TOOL_CODE)&&!message.streaming&&body.getVisibility()==View.GONE)return true;}catch(Exception error){throw new RuntimeException(error);}}return false;},10000);
                AtomicBoolean clicked=new AtomicBoolean();scenario.onActivity(a->{RecyclerView view=a.findViewById(R.id.ide_agent_transcript);for(int i=0;i<view.getChildCount();i++){View row=view.getChildAt(i);try{Object item=field(view.getChildViewHolder(row),view.getChildViewHolder(row).getClass(),"item");IdeAgentChat.Message message=(IdeAgentChat.Message)field(item,item.getClass(),"message");if(message.role.equals(IdeAgentChat.TOOL_CODE)){TextView body=row.findViewById(R.id.ide_agent_message_body);assertEquals(View.GONE,body.getVisibility());((View)body.getParent()).performClick();clicked.set(true);break;}}catch(Exception error){throw new RuntimeException(error);}}});assertTrue("Completed code preview not attached",clicked.get());
                await(scenario,a->{RecyclerView view=a.findViewById(R.id.ide_agent_transcript);for(int i=0;i<view.getChildCount();i++){TextView body=view.getChildAt(i).findViewById(R.id.ide_agent_message_body);if(body!=null&&body.isShown()&&body.getText().toString().contains("END_REAL_TOOL_CODE"))return true;}return false;},10000);
                saveScreenshot(evidence,"agent-real-tool-code-expanded.png");
                proof.put("elapsedMs",SystemClock.uptimeMillis()-started).put("streamingSamples",samples.get()).put("streamingCodeObserved",streaming.get()).put("visibleWhileRunning",visible.get()).put("codeBeforeFileWrite",beforeWrite.get()).put("fileMatches",true).put("historyRestored",true).put("completedPreviewExpanded",true);
                Files.write(new File(evidence,"agent-real-tool-code-proof.json").toPath(),proof.toString(2).getBytes(StandardCharsets.UTF_8));
                assertTrue("Configured provider did not expose streamed tool arguments",streaming.get());assertTrue("Streaming tool code not rendered",visible.get());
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
