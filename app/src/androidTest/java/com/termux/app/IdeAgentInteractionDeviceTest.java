package com.termux.app;

import com.termux.ui.keyboard.*;
import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.activity.IdeWorkspaceActivity;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.ide.agent.*;
import com.termux.ui.platform.IdePreference;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.action.ViewActions.swipeDown;

/** Real installed pi SDK, streamed loopback HTTP and the actual IDE window. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentInteractionDeviceTest {
    @org.junit.Rule public final IdeAgentUiStateRule uiState=new IdeAgentUiStateRule();
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test(timeout=90000) public void modelWaitPhasesCountUntilThinkingReachesTheActualPanel()throws Exception {
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentProgress-"+UUID.randomUUID());assertTrue(project.mkdir());workspace.markCreated(project);
        CountDownLatch headersGate=new CountDownLatch(1),bodyGate=new CountDownLatch(1),thinkingGate=new CountDownLatch(1);IdeAgentClient client=null;
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.tokenDelayMillis=10;model.streamFields=new String[]{"reasoning_content","content"};
            model.reply=request->{assertTrue("Headers checkpoint not released",headersGate.await(25,TimeUnit.SECONDS));return new org.json.JSONObject().put("reasoning_content","THOUGHT_READY").put("content","PROGRESS_DONE");};
            model.onHeaders=()->{try{assertTrue("Body checkpoint not released",bodyGate.await(25,TimeUnit.SECONDS));}catch(InterruptedException e){throw new RuntimeException(e);}};
            model.onStream=(field,sent)->{if(field.equals("reasoning_content")&&sent.equals("THOUGHT_READY"))try{assertTrue("Thinking checkpoint not released",thinkingGate.await(25,TimeUnit.SECONDS));}catch(InterruptedException e){throw new RuntimeException(e);}};
            client=new IdeAgentClient(app,project,true,new IdeAgentSettings(model.url(),"fixture-model","fixture-test-key",0).withMode("plan"),null);IdeAgentClient owner=client;
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,10000);
                scenario.onActivity(a->{try{Object session=field(a,IdeActivity.class,"session");Field f=session.getClass().getDeclaredField("agent");f.setAccessible(true);IdeAgentClient old=(IdeAgentClient)f.get(session);if(old!=null)old.close();f.set(session,owner);description(a.getWindow().getDecorView(),"Agent").performClick();}catch(Exception e){throw new RuntimeException(e);}});
                client.prompt("Check response progress.");
                await(scenario,a->panelStatus(a).contains("连接模型服务 · ")&&messageText(a.findViewById(R.id.ide_agent_transcript),"连接模型服务")!=null,20000);
                String connecting=owner.status;SystemClock.sleep(1200);await(scenario,a->!owner.status.equals(connecting)&&panelStatus(a).contains(owner.status),3000);assertEquals(1,model.requests.get());headersGate.countDown();
                await(scenario,a->panelStatus(a).contains("已连接，等待内容 · ")&&messageText(a.findViewById(R.id.ide_agent_transcript),"已连接，等待内容")!=null,10000);
                String connected=owner.status;SystemClock.sleep(1200);await(scenario,a->!owner.status.equals(connected)&&panelStatus(a).contains(owner.status),3000);assertFalse(owner.transcript().contains("等待内容"));bodyGate.countDown();
                await(scenario,a->panelStatus(a).endsWith("正在思考")&&messageText(a.findViewById(R.id.ide_agent_transcript),"THOUGHT_READY")!=null,10000);
                SystemClock.sleep(1300);assertEquals("正在思考",owner.status);scenario.onActivity(a->assertTrue(panelStatus(a).endsWith("正在思考")));thinkingGate.countDown();
                await(scenario,a->!owner.running&&panelStatus(a).endsWith("就绪"),10000);model.check();assertTrue(owner.transcript().contains("PROGRESS_DONE"));assertFalse(owner.transcript().contains("等待内容"));
            }
        }finally{headersGate.countDown();bodyGate.countDown();thinkingGate.countDown();if(client!=null){client.close();client.awaitClosed(12000);}workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
    }
    private static String panelStatus(IdeWorkspaceActivity a){try{Object panel=a.findViewById(R.id.ide_agent_panel);return ((TextView)field(panel,panel.getClass(),"status")).getText().toString();}catch(Exception e){throw new RuntimeException(e);}}
    @Test(timeout=120000) public void acceptEditsShowsCodeBeforeWriteAndRestoresItFromHistory()throws Exception {
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentCodeStream-"+UUID.randomUUID());assertTrue(project.mkdir());workspace.markCreated(project);
        String source="// BEGIN_GENERATED_CODE\n"+"int value = 1; // 中文 \"quoted\"\n".repeat(1200)+"// END_GENERATED_CODE\n";
        File output=new File(project,"ti84.cpp");CountDownLatch writeGate=new CountDownLatch(1),editGate=new CountDownLatch(1),writeArrived=new CountDownLatch(1),editArrived=new CountDownLatch(1);AtomicBoolean writePaused=new AtomicBoolean(),editPaused=new AtomicBoolean();IdeAgentClient client=null;
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.toolArgumentChunkSize=220;model.tokenDelayMillis=15;
            model.reply=request->{int requestIndex=model.requests.get();if(requestIndex<=2){String tool=requestIndex==1?"write":"edit";org.json.JSONObject args=new org.json.JSONObject().put("path","ti84.cpp");if(requestIndex==1)args.put("content",source);else args.put("edits",new org.json.JSONArray().put(new org.json.JSONObject().put("oldText","// BEGIN_GENERATED_CODE").put("newText","// EDITED_GENERATED_CODE")).put(new org.json.JSONObject().put("oldText","// END_GENERATED_CODE").put("newText","// END_EDIT_PREVIEW")));return new org.json.JSONObject().put("tool_calls",new org.json.JSONArray().put(new org.json.JSONObject().put("id","fixture_"+requestIndex).put("type","function").put("function",new org.json.JSONObject().put("name",tool).put("arguments",args.toString()))));}return IdeAgentMemoryDeviceTest.answer("CODE_STREAM_OK");};
            model.onStream=(field,sent)->{if(!field.equals("tool_arguments"))return;boolean writing=model.requests.get()==1;AtomicBoolean paused=writing?writePaused:editPaused;if(sent.length()>(writing?1200:30)&&paused.compareAndSet(false,true)){(writing?writeArrived:editArrived).countDown();try{assertTrue("Code checkpoint not released",(writing?writeGate:editGate).await(25,TimeUnit.SECONDS));}catch(InterruptedException e){throw new RuntimeException(e);}}};
            client=new IdeAgentClient(app,project,true,new IdeAgentSettings(model.url(),"fixture-model","fixture-test-key",0).withMode("accept_edits"),null);IdeAgentClient owner=client;
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,10000);
                scenario.onActivity(a->{try{Object session=field(a,IdeActivity.class,"session");Field f=session.getClass().getDeclaredField("agent");f.setAccessible(true);IdeAgentClient old=(IdeAgentClient)f.get(session);if(old!=null)old.close();f.set(session,owner);description(a.getWindow().getDecorView(),"Agent").performClick();}catch(Exception e){throw new RuntimeException(e);}});
                client.prompt("Generate ti84.cpp, then edit its first comment.");assertTrue(writeArrived.await(20,TimeUnit.SECONDS));
                await(scenario,a->messageText(a.findViewById(R.id.ide_agent_transcript),"BEGIN_GENERATED_CODE")!=null,10000);assertFalse("Partial tool arguments executed early",output.exists());assertEquals("正在生成代码",owner.status);
                String call=owner.chatMessages().stream().filter(m->m.role.equals(IdeAgentChat.TOOL_CODE)).findFirst().get().id;
                scenario.onActivity(a->{RecyclerView view=a.findViewById(R.id.ide_agent_transcript);boolean clicked=false;for(int i=0;i<view.getChildCount();i++){TextView body=view.getChildAt(i).findViewById(R.id.ide_agent_message_body);if(body!=null&&body.getText().toString().contains("BEGIN_GENERATED_CODE")){((View)body.getParent()).performClick();clicked=true;break;}}assertTrue("Code body was not attached",clicked);});writeGate.countDown();
                assertTrue(editArrived.await(25,TimeUnit.SECONDS));assertTrue(output.isFile());assertEquals(source,new String(Files.readAllBytes(output.toPath()),java.nio.charset.StandardCharsets.UTF_8));
                await(scenario,a->messageText(a.findViewById(R.id.ide_agent_transcript),"END_EDIT_PREVIEW")!=null,10000);String editPreview=owner.chatMessages().stream().filter(m->m.role.equals(IdeAgentChat.TOOL_CODE)&&m.title.contains("edit")).findFirst().get().text;assertTrue(editPreview,editPreview.contains("BEGIN_GENERATED_CODE"));assertTrue(editPreview,editPreview.contains("EDITED_GENERATED_CODE"));assertTrue(editPreview,editPreview.contains("END_GENERATED_CODE"));assertEquals("正在生成代码",owner.status);
                editGate.countDown();await(scenario,a->!owner.running,25000);model.check();assertNull("Unexpected approval in accept edits",owner.approval);
                assertEquals(source.replace("// BEGIN_GENERATED_CODE","// EDITED_GENERATED_CODE").replace("// END_GENERATED_CODE","// END_EDIT_PREVIEW"),new String(Files.readAllBytes(output.toPath()),java.nio.charset.StandardCharsets.UTF_8));
                List<IdeAgentChat.Message> live=owner.chatMessages(),history=new IdeAgentChat.Source(owner.transcriptDirectory(),"",null,project).indexed();
                assertEquals(2,live.stream().filter(m->m.role.equals(IdeAgentChat.TOOL_CODE)).count());assertEquals(2,history.stream().filter(m->m.role.equals(IdeAgentChat.TOOL_CODE)).count());assertTrue(live.stream().anyMatch(m->m.id.equals(call)&&m.text.contains(source)&&!m.streaming));
                Files.write(new File(app.getExternalFilesDir(null),"agent-tool-code-proof.json").toPath(),new org.json.JSONObject().put("mode","accept_edits").put("codeVisibleBeforeFileWrite",true).put("liveCodeRows",2).put("historyCodeRows",2).put("writtenChars",source.length()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        }finally{writeGate.countDown();editGate.countDown();if(client!=null){client.close();client.awaitClosed(12000);}workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
    }
    @Test(timeout=90000) public void thinkingWithImageInRealPanelNeverJumpsBackDuringGrowth()throws Exception {
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentTI84Replay-"+UUID.randomUUID());assertTrue(project.mkdir());workspace.markCreated(project);
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(636,1334,android.graphics.Bitmap.Config.ARGB_8888);bitmap.eraseColor(android.graphics.Color.BLUE);File image=new File(project,"ti84.png");try(OutputStream output=new FileOutputStream(image)){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output);}finally{bitmap.recycle();}
        File recorded=new File(app.getExternalFilesDir(null),"ti84-recorded-thinking.txt");String thought=recorded.isFile()?new String(Files.readAllBytes(recorded.toPath()),java.nio.charset.StandardCharsets.UTF_8):"The TI-84 calculator needs a complete keyboard, display and graphing behavior. We should implement the physical layout, secondary functions, plotting, table and expression editing.\n\n".repeat(45);
        IdeAgentClient client=null;AtomicReference<RecyclerView> chat=new AtomicReference<>();org.json.JSONArray frames=new org.json.JSONArray(),layouts=new org.json.JSONArray();AtomicReference<android.view.ViewTreeObserver.OnPreDrawListener> watcher=new AtomicReference<>();long started=SystemClock.uptimeMillis();
        try{
            client=new IdeAgentClient(app,project,true,new IdeAgentSettings("http://127.0.0.1:1/v1","replay","unused",0),null);IdeAgentClient owner=client;
            IdeAgentChat.Buffer buffer=(IdeAgentChat.Buffer)field(owner,IdeAgentClient.class,"chat");buffer.append("你","按照提供的ti-84的图片，实现完整的外观和功能");buffer.attachImages(Collections.singletonList(image.toURI().toString()));
            buffer.thinking("Let's take a look at the project to understand what's there.");for(int i=0;i<5;i++)buffer.append("工具 · read","project file "+i);owner.running=true;
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,10000);
                scenario.onActivity(a->{try{Object session=field(a,IdeActivity.class,"session");Field f=session.getClass().getDeclaredField("agent");f.setAccessible(true);IdeAgentClient old=(IdeAgentClient)f.get(session);if(old!=null)old.close();f.set(session,owner);description(a.getWindow().getDecorView(),"Agent").performClick();chat.set(a.findViewById(R.id.ide_agent_transcript));}catch(Exception error){throw new RuntimeException(error);}});
                await(scenario,a->chat.get()!=null&&chat.get().getAdapter().getItemCount()>=7,10000);SystemClock.sleep(500);
                boolean trace="true".equals(InstrumentationRegistry.getArguments().getString("trace-layout")),disableAuto="true".equals(InstrumentationRegistry.getArguments().getString("disable-auto-measure"));
                if(trace||disableAuto){scenario.onActivity(a->{LinearLayoutManager probe=new LinearLayoutManager(a){
                    @Override public boolean isAutoMeasureEnabled(){return !disableAuto;}
                    @Override protected void calculateExtraLayoutSpace(RecyclerView.State state,int[] space){space[0]=space[1]=Math.max(0,getHeight()-getPaddingTop()-getPaddingBottom())*2;}
                    @Override public void onLayoutChildren(RecyclerView.Recycler recycler,RecyclerView.State state){try{layouts.put(new org.json.JSONObject().put("ms",SystemClock.uptimeMillis()-started).put("managerHeight",getHeight()).put("viewportHeight",chat.get().getHeight()).put("measuring",state.isMeasuring()));}catch(Exception error){throw new RuntimeException(error);}super.onLayoutChildren(recycler,state);}
                };probe.setStackFromEnd(true);chat.get().setLayoutManager(probe);});SystemClock.sleep(400);}
                scenario.onActivity(a->{android.view.ViewTreeObserver.OnPreDrawListener listener=()->{try{frames.put(IdeAgentRealModelDeviceTest.ti84Frame(chat.get()).put("ms",SystemClock.uptimeMillis()-started));}catch(Exception error){throw new RuntimeException(error);}return true;};watcher.set(listener);chat.get().getViewTreeObserver().addOnPreDrawListener(listener);});
                for(int start=0;start<thought.length();start+=70){String token=thought.substring(start,Math.min(thought.length(),start+70));scenario.onActivity(a->{buffer.thinking(token);((IdeAgentClient.Listener)a.findViewById(R.id.ide_agent_panel)).changed();});SystemClock.sleep(130);}
                SystemClock.sleep(500);scenario.onActivity(a->chat.get().getViewTreeObserver().removeOnPreDrawListener(watcher.get()));
                org.json.JSONArray jumps=new org.json.JSONArray();for(int i=1;i<frames.length();i++){
                    org.json.JSONObject before=frames.getJSONObject(i-1),after=frames.getJSONObject(i);org.json.JSONArray old=before.getJSONArray("rows"),rows=after.getJSONArray("rows");
                    for(int j=0;j<rows.length();j++){org.json.JSONObject row=rows.getJSONObject(j);if(!row.getBoolean("streaming")||row.getInt("bodyHeight")<after.getInt("height"))continue;
                        for(int k=0;k<old.length();k++){org.json.JSONObject previous=old.getJSONObject(k);if(row.getString("id").equals(previous.getString("id"))&&previous.getBoolean("streaming")&&row.getInt("bodyLength")>=previous.getInt("bodyLength")&&row.getInt("bodyHeight")>=previous.getInt("bodyHeight")&&row.getInt("top")>previous.getInt("top")+20)jumps.put(new org.json.JSONObject().put("before",before).put("after",after));}
                    }
                }
                Files.write(new File(app.getExternalFilesDir(null),"ti84-replay-proof.json").toPath(),new org.json.JSONObject().put("kind","actual-panel-thinking-image-replay").put("disableAutoMeasurePrototype",disableAuto).put("frames",frames).put("layouts",layouts).put("downwardJumps",jumps).put("count",jumps.length()).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                assertTrue("No frames captured",frames.length()>3);assertEquals("Growing thought jumped back before draw; see ti84-replay-proof.json",0,jumps.length());
            }
        }finally{if(client!=null){client.running=false;client.close();}workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
    }
    @Test(timeout=90000) public void historicalTableAndImageAttachmentStayStableWhileThinkingStreams()throws Exception {
        IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=ws.project("AgentHistoryTableAttachment-"+UUID.randomUUID());assertTrue(project.mkdir());ws.markCreated(project);
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(320,200,android.graphics.Bitmap.Config.ARGB_8888);bitmap.eraseColor(android.graphics.Color.BLUE);File png=new File(project,"attachment.png");try(OutputStream output=new FileOutputStream(png)){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output);}finally{bitmap.recycle();}
        IdeAgentChat.Source source=new IdeAgentChat.Source(project,"",null,project);
        IdeAgentChat.Message table=new IdeAgentChat.Message("history-table",IdeAgentChat.ASSISTANT,"","| Item | Value |\n| --- | --- |\n| stable | "+"Wrapped cell. ".repeat(10)+" |",false);
        IdeAgentChat.Message user=new IdeAgentChat.Message("attachment",IdeAgentChat.USER,"","Analyze this image",false,false,Collections.singletonList(png.toURI().toString()));
        AtomicReference<RecyclerView> chat=new AtomicReference<>();AtomicReference<TextView> body=new AtomicReference<>(),image=new AtomicReference<>();AtomicReference<io.noties.markwon.image.AsyncDrawable> drawable=new AtomicReference<>();AtomicInteger tableChanges=new AtomicInteger(),imageChanges=new AtomicInteger();int[] initial=new int[2];
        try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
            scenario.onActivity(a->{try{RecyclerView v=fixtureChat(a);chat.set(v);a.setContentView(v);fixtureShow(v,source,Arrays.asList(table,user,new IdeAgentChat.Message("thinking",IdeAgentChat.THINKING,"思考","THOUGHT",false,true)));}catch(Exception e){throw new RuntimeException(e);}});
            await(scenario,a->{RecyclerView.ViewHolder first=chat.get().findViewHolderForAdapterPosition(0),second=chat.get().findViewHolderForAdapterPosition(1);if(first==null||second==null)return false;TextView t=first.itemView.findViewById(R.id.ide_agent_message_body),v=second.itemView.findViewById(R.id.ide_agent_message_images);if(!(v.getText() instanceof android.text.Spanned))return false;
                io.noties.markwon.image.AsyncDrawableSpan[] spans=((android.text.Spanned)v.getText()).getSpans(0,v.length(),io.noties.markwon.image.AsyncDrawableSpan.class);if(spans.length!=1||!spans[0].getDrawable().hasResult())return false;body.set(t);image.set(v);drawable.set(spans[0].getDrawable());return t.getHeight()>100;},15000);
            SystemClock.sleep(400);
            scenario.onActivity(a->{initial[0]=body.get().getHeight();initial[1]=image.get().getHeight();body.get().addTextChangedListener(changeCounter(tableChanges));image.get().addTextChangedListener(changeCounter(imageChanges));});
            for(int i=0;i<20;i++){String text="THOUGHT "+"thinking ".repeat(i+1);scenario.onActivity(a->fixtureShow(chat.get(),source,Arrays.asList(table,user,new IdeAgentChat.Message("thinking",IdeAgentChat.THINKING,"思考",text,false,true))));SystemClock.sleep(140);}
            SystemClock.sleep(400);
            scenario.onActivity(a->{assertEquals("Unchanged history table rebound",0,tableChanges.get());assertEquals("Unchanged attachment rebound",0,imageChanges.get());assertEquals(initial[0],body.get().getHeight());assertEquals(initial[1],image.get().getHeight());io.noties.markwon.image.AsyncDrawableSpan[] spans=((android.text.Spanned)image.get().getText()).getSpans(0,image.get().length(),io.noties.markwon.image.AsyncDrawableSpan.class);assertEquals(1,spans.length);assertSame("Attachment restarted loading",drawable.get(),spans[0].getDrawable());assertTrue(drawable.get().hasResult());});
        }finally{InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{if(chat.get()!=null)try{((AutoCloseable)chat.get()).close();}catch(Exception e){throw new RuntimeException(e);}});ws.deleteTree(project);}
    }
    private static android.text.TextWatcher changeCounter(AtomicInteger count){return new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int n){count.incrementAndGet();}public void afterTextChanged(android.text.Editable text){}};}
    @Test(timeout=90000) public void streamingTableWithImageAttachmentDoesNotCollapseBetweenFrames()throws Exception {
        IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=ws.project("AgentTableAttachment-"+UUID.randomUUID());assertTrue(project.mkdir());ws.markCreated(project);
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(640,400,android.graphics.Bitmap.Config.ARGB_8888);bitmap.eraseColor(android.graphics.Color.BLUE);
        File png=new File(project,"attachment.png");try(OutputStream output=new FileOutputStream(png)){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output);}finally{bitmap.recycle();}
        IdeAgentChat.Source source=new IdeAgentChat.Source(project,"",null,project);
        IdeAgentChat.Message user=new IdeAgentChat.Message("attachment",IdeAgentChat.USER,"","Analyze this image",false,false,Collections.singletonList(png.toURI().toString()));
        String table="| Item | Explanation |\n| --- | --- |\n";
        for(int i=0;i<4;i++)table+="| Row "+i+" | "+"A wrapped table cell has stable content. ".repeat(5)+" |\n";
        final String prefix=table+"\nTAIL";AtomicReference<RecyclerView> chat=new AtomicReference<>();AtomicReference<TextView> body=new AtomicReference<>(),image=new AtomicReference<>();
        List<Integer> heights=new ArrayList<>();AtomicInteger imageChanges=new AtomicInteger();AtomicReference<android.view.ViewTreeObserver.OnPreDrawListener> watcher=new AtomicReference<>();
        try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
            scenario.onActivity(a->{try{RecyclerView v=fixtureChat(a);chat.set(v);a.setContentView(v);fixtureShow(v,source,Arrays.asList(user,new IdeAgentChat.Message("table",IdeAgentChat.ASSISTANT,"",prefix,false,true)));}catch(Exception e){throw new RuntimeException(e);}});
            await(scenario,a->{RecyclerView.ViewHolder row=chat.get().findViewHolderForAdapterPosition(1);if(row==null)return false;TextView v=row.itemView.findViewById(R.id.ide_agent_message_body);if(!(v.getText() instanceof android.text.Spanned))return false;
                Class<?> type;try{type=Class.forName("io.noties.markwon.ext.tables.TableRowSpan");}catch(Exception e){throw new RuntimeException(e);}Object[] spans=((android.text.Spanned)v.getText()).getSpans(0,v.length(),type);if(spans.length!=5)return false;
                try{Field layouts=type.getDeclaredField("layouts");layouts.setAccessible(true);for(Object span:spans)if(((List<?>)layouts.get(span)).isEmpty())return false;}catch(Exception e){throw new RuntimeException(e);}body.set(v);RecyclerView.ViewHolder attachment=chat.get().findViewHolderForAdapterPosition(0);if(attachment==null)return false;TextView preview=attachment.itemView.findViewById(R.id.ide_agent_message_images);if(!(preview.getText() instanceof android.text.Spanned))return false;io.noties.markwon.image.AsyncDrawableSpan[] pictures=((android.text.Spanned)preview.getText()).getSpans(0,preview.length(),io.noties.markwon.image.AsyncDrawableSpan.class);return v.getHeight()>200&&pictures.length==1&&pictures[0].getDrawable().hasResult();},15000);
            scenario.onActivity(a->{
                RecyclerView.ViewHolder row=chat.get().findViewHolderForAdapterPosition(0);if(row!=null){TextView v=row.itemView.findViewById(R.id.ide_agent_message_images);image.set(v);v.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){imageChanges.incrementAndGet();}public void afterTextChanged(android.text.Editable text){}});}
                android.view.ViewTreeObserver.OnPreDrawListener listener=()->{heights.add(body.get().getHeight());return true;};watcher.set(listener);chat.get().getViewTreeObserver().addOnPreDrawListener(listener);
            });
            for(int i=0;i<20;i++){String next=prefix+" "+"word ".repeat(i+1);scenario.onActivity(a->fixtureShow(chat.get(),source,Arrays.asList(user,new IdeAgentChat.Message("table",IdeAgentChat.ASSISTANT,"",next,false,true))));SystemClock.sleep(140);}
            SystemClock.sleep(500);AtomicInteger drops=new AtomicInteger();
            scenario.onActivity(a->{chat.get().getViewTreeObserver().removeOnPreDrawListener(watcher.get());for(int i=1;i<heights.size();i++)if(heights.get(i)<heights.get(i-1)-20)drops.incrementAndGet();});
            org.json.JSONObject proof=new org.json.JSONObject().put("kind","actual-device-table-and-image-attachment-stream").put("updates",20).put("preDrawHeights",new org.json.JSONArray(heights)).put("heightDrops",drops.get()).put("unchangedAttachmentTextChanges",imageChanges.get()).put("attachmentHolderObserved",image.get()!=null);
            Files.write(new File(app.getExternalFilesDir(null),"agent-table-attachment-proof.json").toPath(),proof.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertFalse("No frames sampled",heights.isEmpty());assertEquals("Streaming table shrank between frames; see agent-table-attachment-proof.json",0,drops.get());
        }finally{InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{if(chat.get()!=null)try{((AutoCloseable)chat.get()).close();}catch(Exception e){throw new RuntimeException(e);}});ws.deleteTree(project);}
    }
    @Test(timeout=45000) public void imageTapKeepsMessageLayoutAndOpensPreview()throws Exception {
        IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=ws.project("AgentImageTap-"+UUID.randomUUID());assertTrue(project.mkdir());ws.markCreated(project);
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(640,400,android.graphics.Bitmap.Config.ARGB_8888);bitmap.eraseColor(android.graphics.Color.BLUE);
        File png=new File(project,"image.png");try(OutputStream output=new FileOutputStream(png)){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output);}finally{bitmap.recycle();}
        AtomicReference<RecyclerView> chat=new AtomicReference<>();AtomicReference<TextView> preview=new AtomicReference<>();int[] point=new int[2],height=new int[1];
        try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
            scenario.onActivity(a->{try{RecyclerView view=fixtureChat(a);chat.set(view);a.setContentView(view);fixtureShow(view,new IdeAgentChat.Source(project,"",null,project),Collections.singletonList(new IdeAgentChat.Message("image",IdeAgentChat.USER,"","Image attachment",false,false,Collections.singletonList(png.toURI().toString()))));}catch(Exception e){throw new RuntimeException(e);}});
            await(scenario,a->{TextView v=chat.get().findViewById(R.id.ide_agent_message_images);if(v==null||!(v.getText() instanceof android.text.Spanned))return false;io.noties.markwon.image.AsyncDrawableSpan[] spans=((android.text.Spanned)v.getText()).getSpans(0,v.length(),io.noties.markwon.image.AsyncDrawableSpan.class);return spans.length==1&&spans[0].getDrawable().hasResult();},10000);
            scenario.onActivity(a->{TextView v=chat.get().findViewById(R.id.ide_agent_message_images);preview.set(v);v.getLocationOnScreen(point);point[0]+=v.getTotalPaddingLeft()+Math.max(2,v.getWidth()/3);point[1]+=v.getTotalPaddingTop()+Math.max(2,v.getHeight()/2);height[0]=v.getHeight();});
            android.app.Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();long now=SystemClock.uptimeMillis();
            instrumentation.sendPointerSync(MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,point[0],point[1],0));SystemClock.sleep(80);instrumentation.sendPointerSync(MotionEvent.obtain(now,now+80,MotionEvent.ACTION_UP,point[0],point[1],0));
            onView(withId(R.id.ide_agent_image_viewer)).check(androidx.test.espresso.assertion.ViewAssertions.matches(androidx.test.espresso.matcher.ViewMatchers.isDisplayed()));
            scenario.onActivity(a->assertEquals("Opening viewer changed the source image layout",height[0],preview.get().getHeight()));
            onView(androidx.test.espresso.matcher.ViewMatchers.withText(android.R.string.ok)).perform(androidx.test.espresso.action.ViewActions.click());
            scenario.onActivity(a->{assertEquals(height[0],preview.get().getHeight());assertFalse("Image tap selected text",preview.get().hasSelection());});
        }finally{InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{if(chat.get()!=null)try{((AutoCloseable)chat.get()).close();}catch(Exception e){throw new RuntimeException(e);}});ws.deleteTree(project);}
    }
    @Test(timeout=45000) public void streamingThoughtKeepsVisibleTextAndImageBinding()throws Exception {
        IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=ws.project("AgentFlicker-"+UUID.randomUUID());assertTrue(project.mkdir());ws.markCreated(project);
        AtomicReference<RecyclerView> chat=new AtomicReference<>();AtomicReference<TextView> body=new AtomicReference<>();AtomicInteger blanks=new AtomicInteger();StringBuilder content=new StringBuilder("THOUGHT_START\n\n"+"A stable thought paragraph.\n\n".repeat(70));
        try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
            scenario.onActivity(a->{try{RecyclerView v=fixtureChat(a);chat.set(v);a.setContentView(v);fixtureShow(v,null,Collections.singletonList(new IdeAgentChat.Message("thought",IdeAgentChat.THINKING,"思考",content.toString(),false,true)));}catch(Exception e){throw new RuntimeException(e);}});
            await(scenario,a->{TextView v=chat.get().findViewById(R.id.ide_agent_message_body);return v!=null&&v.getText().toString().contains("THOUGHT_START");},10000);
            scenario.onActivity(a->{TextView v=chat.get().findViewById(R.id.ide_agent_message_body);body.set(v);v.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){if(s.length()==0)blanks.incrementAndGet();}public void afterTextChanged(android.text.Editable text){}});});
            for(int i=0;i<40;i++){content.append("TOKEN_").append(i).append(" next thought\n");String snapshot=content.toString();scenario.onActivity(a->fixtureShow(chat.get(),null,Collections.singletonList(new IdeAgentChat.Message("thought",IdeAgentChat.THINKING,"思考",snapshot,false,true))));SystemClock.sleep(80);}
            await(scenario,a->body.get().getText().toString().contains("TOKEN_39"),5000);
            scenario.onActivity(a->{assertSame("Streaming replaced its message body",body.get(),chat.get().findViewById(R.id.ide_agent_message_body));assertEquals("Streaming temporarily erased already visible thought",0,blanks.get());});
        }finally{InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{if(chat.get()!=null)try{((AutoCloseable)chat.get()).close();}catch(Exception e){throw new RuntimeException(e);}});ws.deleteTree(project);}
    }
    private static RecyclerView fixtureChat(Context context)throws Exception {Class<?> type=Class.forName("com.termux.ui.activity.IdeAgentChatView");java.lang.reflect.Constructor<?> c=type.getDeclaredConstructor(Context.class,Runnable.class);c.setAccessible(true);return (RecyclerView)c.newInstance(context,(Runnable)()->{});}
    private static void fixtureShow(RecyclerView chat,IdeAgentChat.Source source,List<IdeAgentChat.Message> messages){try{java.lang.reflect.Method show=chat.getClass().getDeclaredMethod("show",IdeAgentChat.Source.class,List.class);show.setAccessible(true);show.invoke(chat,source,messages);}catch(Exception e){throw new RuntimeException(e);}}
    @Test(timeout=120000) public void historyWindowSlidesAcrossAllMessagesWithoutDuplicates()throws Exception {
        IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=ws.project("AgentHistoryWindow-"+UUID.randomUUID());assertTrue(project.mkdir());ws.markCreated(project);File sdk=new File(project,"sdk");assertTrue(sdk.mkdir());
        try(Writer output=new OutputStreamWriter(new FileOutputStream(new File(sdk,"history.jsonl")),java.nio.charset.StandardCharsets.UTF_8)){
            for(int i=0;i<650;i++)output.write(new org.json.JSONObject().put("type","message").put("id","history"+i).put("parentId",i==0?org.json.JSONObject.NULL:"history"+(i-1)).put("message",new org.json.JSONObject().put("role",i%2==0?"user":"assistant").put("content",i+" History message. "+"Stable paragraph. ".repeat(25))).toString()+"\n");
        }
        AtomicReference<RecyclerView> chat=new AtomicReference<>();Set<String> seen=new HashSet<>();
        try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
            scenario.onActivity(a->{try{RecyclerView v=fixtureChat(a);chat.set(v);a.setContentView(v);fixtureShow(v,new IdeAgentChat.Source(project,"",null,project),Collections.emptyList());}catch(Exception e){throw new RuntimeException(e);}});
            await(scenario,a->chat.get().getAdapter().getItemCount()==200,15000);
            for(int page=0;page<20;page++){
                AtomicInteger before=new AtomicInteger();scenario.onActivity(a->{before.set(windowStart(chat.get()));collectWindow(chat.get(),seen);((LinearLayoutManager)chat.get().getLayoutManager()).scrollToPositionWithOffset(0,0);});
                if(before.get()==0)break;
                onView(withId(R.id.ide_agent_transcript)).perform(swipeDown());await(scenario,a->windowStart(chat.get())<before.get(),8000);
            }
            scenario.onActivity(a->{assertEquals(0,windowStart(chat.get()));collectWindow(chat.get(),seen);});assertEquals("Skipped persisted historical messages",650,seen.size());
            for(int page=0;page<20;page++){
                AtomicBoolean latest=new AtomicBoolean();AtomicInteger before=new AtomicInteger();scenario.onActivity(a->{try{latest.set((Boolean)field(chat.get(),chat.get().getClass(),"latestWindow"));}catch(Exception e){throw new RuntimeException(e);}before.set(windowStart(chat.get()));collectWindow(chat.get(),seen);((LinearLayoutManager)chat.get().getLayoutManager()).scrollToPositionWithOffset(chat.get().getAdapter().getItemCount()-1,0);});
                if(latest.get())break;
                onView(withId(R.id.ide_agent_transcript)).perform(androidx.test.espresso.action.ViewActions.swipeUp());await(scenario,a->windowStart(chat.get())>before.get(),8000);
            }
            scenario.onActivity(a->{assertEquals(450,windowStart(chat.get()));collectWindow(chat.get(),seen);});
        }finally{InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{if(chat.get()!=null)try{((AutoCloseable)chat.get()).close();}catch(Exception e){throw new RuntimeException(e);}});ws.deleteTree(project);}
    }
    private static int windowStart(RecyclerView chat){try{return (Integer)field(chat,chat.getClass(),"windowStart");}catch(Exception e){throw new RuntimeException(e);}}
    private static void collectWindow(RecyclerView chat,Set<String> seen){try{List<?> rows=(List<?>)field(chat.getAdapter(),chat.getAdapter().getClass(),"items");Set<String> ids=new HashSet<>();for(Object row:rows){IdeAgentChat.Message message=(IdeAgentChat.Message)field(row,row.getClass(),"message");assertTrue("Duplicate in display window",ids.add(message.id));seen.add(message.id);}assertTrue("Entire journal rendered at once",rows.size()<=200);}catch(Exception e){throw new RuntimeException(e);}}
    private static String longAnswer(){StringBuilder s=new StringBuilder("# Markdown 标题\n\n**粗体** 和 `inline()`\n\n- 项目一\n- 项目二\n\n> 引用\n\n```java\nint sum(int a, int b) {\n    return a + b;\n}\n```\n\n[链接](https://example.com)\n\n~~删除线~~\n\n~~~c\nint answer(void) { return 42; }\n~~~\n\n```\nplain_block()\n```\n\n| 语言 | 能力 |\n| :--- | ---: |\n| Java | **高亮** |\n| C++ | `native` |\n\n");for(int i=0;i<100;i++)s.append(String.format(Locale.ROOT,"line %03d\n",i));return s.toString();}

    @Test(timeout=90000) public void thinkingStreamShowsProgressAndLengthLimitInsteadOfBlankSuccess()throws Exception {
        IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=ws.project("AgentThinking-"+UUID.randomUUID());assertTrue(project.mkdir());ws.markCreated(project);IdeAgentClient client=null;
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.tokenDelayMillis=20;model.streamField="reasoning_content";model.finishReason="length";
            model.reply=request->new org.json.JSONObject().put("reasoning_content","PRIVATE_REASONING_TEST ".repeat(12));
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            client=new IdeAgentClient(app,project,false,new IdeAgentSettings(model.url(),"fixture-model","stream-test-key-89a23e",512).withChoices(Collections.singletonList("fixture-model"),Collections.emptyList()),null);IdeAgentClient owner=client;
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,10000);
                scenario.onActivity(a->{try{Object s=field(a,IdeActivity.class,"session");Field f=s.getClass().getDeclaredField("agent");f.setAccessible(true);f.set(s,owner);com.termux.ui.activity.UiAgent.setEnabled(a,true);}catch(Exception e){throw new RuntimeException(e);}});
                await(scenario,a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot)!=null,5000);
                scenario.onActivity(a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot).performClick());
                client.prompt("THINKING_STREAM");await(scenario,a->owner.running&&messageText(a.findViewById(R.id.ide_agent_transcript),"PRIVATE_REASONING_TEST")!=null,20000);
                assertTrue(model.streaming);await(scenario,a->!owner.running,15000);model.check();assertTrue(owner.status,owner.status.contains("未完成"));
                await(scenario,a->messageText(a.findViewById(R.id.ide_agent_transcript),"输出长度上限")!=null,5000);assertFalse(client.transcript().contains("PRIVATE_REASONING_TEST"));
                List<IdeAgentChat.Message> restored=new IdeAgentChat.Source(owner.store.directory(owner.conversationId),"",null).read();assertTrue(restored.stream().anyMatch(m->m.text.contains("输出长度上限")));assertTrue(restored.stream().anyMatch(m->m.role.equals(IdeAgentChat.THINKING)&&m.text.contains("PRIVATE_REASONING_TEST")));
            }
        }finally{if(client!=null){client.close();client.awaitClosed(12000);}ws.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
    }

    @Test(timeout=90000) public void thinkingAndProseStreamWhileCodeAndTablesStayVisible()throws Exception {
        IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=ws.project("AgentBlocks-"+UUID.randomUUID());assertTrue(project.mkdir());ws.markCreated(project);IdeAgentClient client=null;
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(4,4,android.graphics.Bitmap.Config.ARGB_8888);bitmap.eraseColor(android.graphics.Color.BLUE);ByteArrayOutputStream png=new ByteArrayOutputStream();bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,png);bitmap.recycle();
        String image=android.util.Base64.encodeToString(png.toByteArray(),android.util.Base64.NO_WRAP);
        String answer="PROSE_LIVE\n\n```java\nint CODE_PENDING = 42; // "+"x".repeat(240)+"\n```\nCODE_DONE\n\n| Key | Value |\n| --- | --- |\n| TABLE_PENDING | "+"v".repeat(240)+" |\n\nTABLE_DONE\n\n![IMAGE_PENDING](data:image/png;base64,"+image+")\nIMAGE_DONE\n\n"+"tail ".repeat(100);
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            CountDownLatch codeGate=new CountDownLatch(1),tableGate=new CountDownLatch(1),imageGate=new CountDownLatch(1);
            model.onStream=(field,sent)->{if(!field.equals("content"))return;CountDownLatch gate=sent.endsWith("CODE_PENDING")?codeGate:sent.endsWith("TABLE_PENDING")?tableGate:sent.endsWith("IMAGE_PENDING")?imageGate:null;if(gate!=null)try{assertTrue("Block checkpoint not released",gate.await(15,TimeUnit.SECONDS));}catch(InterruptedException e){throw new RuntimeException(e);}};
            model.tokenDelayMillis=8;model.streamFields=new String[]{"reasoning_content","content"};model.reply=request->new org.json.JSONObject().put("reasoning_content","THOUGHT_LIVE "+"thinking ".repeat(30)).put("content",answer);
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            client=new IdeAgentClient(app,project,false,new IdeAgentSettings(model.url(),"fixture-model","fixture",0).withChoices(Collections.singletonList("fixture-model"),Collections.emptyList()).withMode("plan"),null);IdeAgentClient owner=client;
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,10000);
                scenario.onActivity(a->{try{Object session=field(a,IdeActivity.class,"session");Field f=session.getClass().getDeclaredField("agent");f.setAccessible(true);IdeAgentClient old=(IdeAgentClient)f.get(session);if(old!=null)old.close();f.set(session,owner);description(a.getWindow().getDecorView(),"Agent").performClick();}catch(Exception e){throw new RuntimeException(e);}});
                client.prompt("BLOCK_STREAM");await(scenario,a->owner.running&&messageText(a.findViewById(R.id.ide_agent_transcript),"THOUGHT_LIVE")!=null,20000);
                await(scenario,a->owner.transcript().contains("CODE_PENDING")&&!owner.transcript().contains("CODE_DONE")&&messageText(a.findViewById(R.id.ide_agent_transcript),"PROSE_LIVE")!=null,10000);
                await(scenario,a->messageText(a.findViewById(R.id.ide_agent_transcript),"CODE_PENDING")!=null,5000);assertTrue(owner.running);codeGate.countDown();
                await(scenario,a->owner.transcript().contains("TABLE_PENDING")&&!owner.transcript().contains("TABLE_DONE")&&messageText(a.findViewById(R.id.ide_agent_transcript),"CODE_DONE")!=null,10000);
                await(scenario,a->messageText(a.findViewById(R.id.ide_agent_transcript),"TABLE_PENDING")!=null,5000);scenario.onActivity(a->assertTrue(hasSpan(messageText(a.findViewById(R.id.ide_agent_transcript),"CODE_DONE"),"CodeBlockSpan")));assertTrue(owner.running);tableGate.countDown();
                await(scenario,a->owner.transcript().contains("IMAGE_PENDING")&&!owner.transcript().contains("IMAGE_DONE")&&messageText(a.findViewById(R.id.ide_agent_transcript),"TABLE_DONE")!=null,10000);
                scenario.onActivity(a->{CharSequence text=messageText(a.findViewById(R.id.ide_agent_transcript),"TABLE_DONE");assertTrue(hasSpan(text,"TableSpan"));assertFalse("Partial image was rendered",hasSpan(text,"AsyncDrawableSpan"));});imageGate.countDown();
                AtomicReference<String> imageState=new AtomicReference<>();
                try{await(scenario,a->{CharSequence text=messageText(a.findViewById(R.id.ide_agent_transcript),"IMAGE_DONE");imageState.set("running="+owner.running+", received="+owner.transcript().contains("IMAGE_DONE")+", visible="+(text!=null));if(!(text instanceof android.text.Spanned))return false;io.noties.markwon.image.AsyncDrawableSpan[] spans=((android.text.Spanned)text).getSpans(0,text.length(),io.noties.markwon.image.AsyncDrawableSpan.class);imageState.set(imageState.get()+", spans="+spans.length+", decoded="+(spans.length>0&&spans[0].getDrawable().hasResult()));return spans.length==1&&spans[0].getDrawable().hasResult();},10000);}catch(AssertionError error){throw new AssertionError(imageState.get(),error);}
                await(scenario,a->!owner.running,15000);model.check();assertFalse(owner.transcript().contains("THOUGHT_LIVE"));
            }
        }finally{if(client!=null){client.close();client.awaitClosed(12000);}ws.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
    }
    private static boolean hasSpan(CharSequence text,String name){return text instanceof android.text.Spanned&&Arrays.stream(((android.text.Spanned)text).getSpans(0,text.length(),Object.class)).anyMatch(span->span.getClass().getSimpleName().equals(name));}

    @Test(timeout=90000) public void startupSteeringAndContinuousTokensReachTheModel()throws Exception {
        File base=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-steer-").toFile(),project=new File(base,"project");assertTrue(project.mkdir());
        IdeAgentClient client=null;
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.tokenDelayMillis=10;AtomicBoolean early=new AtomicBoolean(),late=new AtomicBoolean();
            model.reply=request->{
                String user=IdeAgentMemoryDeviceTest.lastUser(request);if(user.equals("EARLY"))early.set(true);if(user.equals("LATE"))late.set(true);
                if(model.requests.get()==1)return IdeAgentMemoryDeviceTest.answer(longAnswer());
                model.tokenDelayMillis=0;return IdeAgentMemoryDeviceTest.answer(user.equals("LATE")?"FINAL_OK":"EARLY_OK");
            };
            client=new IdeAgentClient(app,project,false,new IdeAgentSettings(model.url(),"fixture-model","fixture",1024),new File(base,"private"));
            IdeAgentClient owner=client;CountDownLatch streamed=new CountDownLatch(1),done=new CountDownLatch(1);
            client.listen(new IdeAgentClient.Listener(){public void changed(){if(model.streaming&&owner.running&&owner.transcript().contains("line 005")&&!owner.transcript().contains("line 099"))streamed.countDown();}public void approval(org.json.JSONObject r){fail("No tools expected");}public void finished(){done.countDown();}});
            client.prompt("FIRST");client.steer("EARLY");
            boolean seen=streamed.await(45,TimeUnit.SECONDS);model.check();assertTrue("status="+client.status+", requests="+model.requests.get()+", running="+client.running+", closed="+client.closed()+"\n"+client.transcript(),seen);client.steer("LATE");
            boolean ended=done.await(30,TimeUnit.SECONDS);model.check();assertTrue(client.status+"\n"+client.transcript(),ended);
            assertFalse(client.transcript(),client.closed());assertFalse(client.running);assertEquals(0,client.pendingMessages());
            assertTrue(early.get());assertTrue(late.get());assertTrue(client.transcript(),client.transcript().contains("FINAL_OK"));
            assertEquals(1,client.transcript().split("你 · 追加指令\nEARLY",-1).length-1);
            assertEquals(1,client.transcript().split("你 · 追加指令\nLATE",-1).length-1);
        }finally{if(client!=null){client.close();assertTrue(client.awaitClosed(12000));}IdeAgentMemoryDeviceTest.remove(base.toPath());}
    }

    @Test(timeout=120000) public void panelStreamsFollowsSteersAndPansWithoutResizing()throws Exception {
        SharedPreferences prefs=app.getSharedPreferences("termux_ide",0);Map<String,?> before=new HashMap<>(prefs.getAll());boolean enabled=IdePreference.isEnabled(app);
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentInteraction-"+UUID.randomUUID());assertTrue(project.mkdirs());workspace.markCreated(project);
        IdeAgentClient client=null;
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.tokenDelayMillis=10;AtomicBoolean appended=new AtomicBoolean();
            CountDownLatch firstCheckpoint=new CountDownLatch(1),scrollCheckpoint=new CountDownLatch(1);AtomicBoolean firstPaused=new AtomicBoolean(),scrollPaused=new AtomicBoolean();
            model.onStream=(field,sent)->{
                if(!field.equals("content"))return;
                CountDownLatch gate=sent.contains("line 020")&&firstPaused.compareAndSet(false,true)?firstCheckpoint:sent.contains("line 070")&&scrollPaused.compareAndSet(false,true)?scrollCheckpoint:null;
                if(gate!=null)try{assertTrue("UI checkpoint was not released",gate.await(30,TimeUnit.SECONDS));}catch(InterruptedException error){throw new RuntimeException(error);}
            };
            model.reply=request->{
                if(model.requests.get()==1)return IdeAgentMemoryDeviceTest.answer(longAnswer());
                assertEquals("CHANGE",IdeAgentMemoryDeviceTest.lastUser(request));appended.set(true);model.tokenDelayMillis=0;return IdeAgentMemoryDeviceTest.answer("CHANGED_OK");
            };
            IdeAgentSettings cfg=new IdeAgentSettings(model.url(),"fixture-model","fixture",1024);
            client=new IdeAgentClient(app,project,false,cfg,null);IdeAgentClient owner=client;
            IdePreference.setEnabled(app,true);prefs.edit().putString("workspace_shortcuts","FILES,AGENT").apply();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,10000);
                scenario.onActivity(a->{try{
                    Object session=field(a,IdeActivity.class,"session");Field f=session.getClass().getDeclaredField("agent");f.setAccessible(true);IdeAgentClient old=(IdeAgentClient)f.get(session);if(old!=null)old.close();f.set(session,owner);
                    description(a.getWindow().getDecorView(),"Agent").performClick();
                }catch(Exception e){throw new RuntimeException(e);}});
                await(scenario,a->a.findViewById(R.id.ide_agent_prompt)!=null,10000);
                int[] dimensions=new int[2];
                scenario.onActivity(a->{View layer=layer(a);dimensions[0]=layer.getWidth();dimensions[1]=layer.getHeight();EditText input=a.findViewById(R.id.ide_agent_prompt);input.requestFocus();((InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);});
                await(scenario,a->{WindowInsetsCompat insets=ViewCompat.getRootWindowInsets(a.findViewById(R.id.ide_agent_prompt));View keys=a.findViewById(R.id.ide_agent_extra_keys);return insets!=null&&insets.isVisible(WindowInsetsCompat.Type.ime())&&layer(a).getTranslationY()<0&&keys!=null&&keys.isShown()&&keys.getHeight()>0;},10000);
                scenario.onActivity(a->{
                    View layer=layer(a);assertEquals(dimensions[0],layer.getWidth());assertEquals(dimensions[1],layer.getHeight());
                    View composer=a.findViewById(R.id.ide_agent_composer);int[] at=new int[2],origin=new int[2];composer.getLocationOnScreen(at);View root=layer.getRootView();root.getLocationOnScreen(origin);
                    int ime=ViewCompat.getRootWindowInsets(composer).getInsets(WindowInsetsCompat.Type.ime()).bottom;
                    View keys=a.findViewById(R.id.ide_agent_extra_keys);int[] keyAt=new int[2];keys.getLocationOnScreen(keyAt);
                    int gap=keyAt[1]-at[1]-composer.getHeight();assertTrue("Composer overlaps virtual keys",gap>=0);assertTrue("Unexpected blank space above virtual keys: "+gap,gap<=Math.ceil(12*a.getResources().getDisplayMetrics().density));
                    assertTrue("Keys do not sit above the system IME",Math.abs(keyAt[1]+keys.getHeight()-(origin[1]+root.getHeight()-ime))<=2);
                    ((InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(composer.getWindowToken(),0);
                });
                await(scenario,a->!ViewCompat.getRootWindowInsets(a.findViewById(R.id.ide_agent_prompt)).isVisible(WindowInsetsCompat.Type.ime())&&a.findViewById(R.id.ide_agent_extra_keys).isShown(),10000);
                scenario.onActivity(a->{EditText input=a.findViewById(R.id.ide_agent_prompt);input.requestFocus();((InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);});
                await(scenario,a->ViewCompat.getRootWindowInsets(a.findViewById(R.id.ide_agent_prompt)).isVisible(WindowInsetsCompat.Type.ime()),10000);
                scenario.onActivity(a->{((EditText)a.findViewById(R.id.ide_agent_prompt)).setText("FIRST");a.findViewById(R.id.ide_agent_send).performClick();});
                await(scenario,a->!ViewCompat.getRootWindowInsets(a.findViewById(R.id.ide_agent_prompt)).isVisible(WindowInsetsCompat.Type.ime())&&!a.findViewById(R.id.ide_agent_prompt).hasFocus(),5000);
                await(scenario,a->messageText(a.findViewById(R.id.ide_agent_transcript),"line 015")!=null&&owner.running,20000);
                scenario.onActivity(a->{
                    assertTrue(model.streaming);
                    CharSequence text=messageText(a.findViewById(R.id.ide_agent_transcript),"line 015");assertTrue(text instanceof android.text.Spanned);
                    assertFalse(text.toString(),text.toString().contains("**粗体**"));assertFalse(text.toString().contains("```java"));
                    assertTrue(text.toString().contains("int sum(int a, int b)"));
                    java.util.Set<String> spans=new java.util.HashSet<>();for(Object span:((android.text.Spanned)text).getSpans(0,text.length(),Object.class))spans.add(span.getClass().getSimpleName());
                    for(String expected:Arrays.asList("HeadingSpan","StrongEmphasisSpan","CodeSpan","CodeBlockSpan","BulletListItemSpan","BlockQuoteSpan","LinkSpan","StrikethroughSpan","TableSpan","TableRowSpan"))assertTrue(expected+": "+spans,spans.contains(expected));
                    int start=text.toString().indexOf("int sum("),end=text.toString().indexOf("}",start)+1;
                    assertTrue("Fenced Java code has no syntax colors",((android.text.Spanned)text).getSpans(start,end,android.text.style.ForegroundColorSpan.class).length>0);
                    assertTrue(text.toString().contains("plain_block()"));assertTrue(text.toString().contains("int answer(void)"));
                    assertEquals(View.VISIBLE,a.findViewById(R.id.ide_agent_stop_button).getVisibility());
                    EditText input=a.findViewById(R.id.ide_agent_prompt);assertFalse("Sending must release composer focus",input.hasFocus());input.requestFocus();input.setText("CHANGE");
                    assertEquals(0,owner.pendingMessages()); // Drafts do not enter model context.
                    ((InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);
                });
                await(scenario,a->ViewCompat.getRootWindowInsets(a.findViewById(R.id.ide_agent_prompt)).isVisible(WindowInsetsCompat.Type.ime()),10000);
                scenario.onActivity(a->{EditText input=a.findViewById(R.id.ide_agent_prompt);
                    a.findViewById(R.id.ide_agent_send).performClick();assertEquals("",input.getText().toString());assertFalse(input.hasFocus());assertTrue(owner.running); // The SDK may already have consumed steering; CHANGED_OK below verifies delivery.
                });
                await(scenario,a->!ViewCompat.getRootWindowInsets(a.findViewById(R.id.ide_agent_prompt)).isVisible(WindowInsetsCompat.Type.ime()),5000);
                firstCheckpoint.countDown();
                await(scenario,a->messageText(a.findViewById(R.id.ide_agent_transcript),"line 050")!=null,10000);
                scenario.onActivity(a->{RecyclerView scroll=a.findViewById(R.id.ide_agent_transcript);assertTrue("Stream did not follow bottom",bottom(scroll)<60);});
                onView(withId(R.id.ide_agent_scroll)).perform(swipeDown());scrollCheckpoint.countDown();SystemClock.sleep(600); // Let the RecyclerView gesture settle while the stream continues.
                AtomicInteger paused=new AtomicInteger();scenario.onActivity(a->paused.set(((RecyclerView)a.findViewById(R.id.ide_agent_transcript)).computeVerticalScrollOffset()));SystemClock.sleep(400);
                scenario.onActivity(a->{RecyclerView scroll=a.findViewById(R.id.ide_agent_transcript);assertEquals("Reading history must not jump",paused.get(),scroll.computeVerticalScrollOffset());end(scroll);});
                await(scenario,a->!owner.running,20000);model.check();assertTrue(appended.get());assertTrue(owner.transcript(),owner.transcript().contains("CHANGED_OK"));
                await(scenario,a->bottom((RecyclerView)a.findViewById(R.id.ide_agent_transcript))<10,5000);
                SystemClock.sleep(200);scenario.onActivity(a->home((RecyclerView)a.findViewById(R.id.ide_agent_transcript)));SystemClock.sleep(100);
                android.graphics.Bitmap shot=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
                try(OutputStream out=new FileOutputStream(new File(app.getExternalFilesDir(null),"ide-agent-markdown.png"))){shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{shot.recycle();}
            }
        }finally{
            try{if(client!=null){client.close();client.awaitClosed(12000);}}
            finally{IdePreference.setEnabled(app,enabled);restore(prefs,before);
                workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
        }
    }
    @Test(timeout=60000) public void agentKeysTypePageAndPanWithoutResizing()throws Exception {
        SharedPreferences prefs=app.getSharedPreferences("termux_ide",0);Map<String,?> before=new HashMap<>(prefs.getAll());boolean enabled=IdePreference.isEnabled(app);
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentInteraction-"+UUID.randomUUID());assertTrue(project.mkdirs());workspace.markCreated(project);
        IdeAgentClient client=null;
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.reply=request->{throw new AssertionError("Keyboard input must not send model requests");};
            com.termux.ui.ide.IdeEditorSettings keyboardSettings=new com.termux.ui.ide.IdeEditorSettings();
            ExtraKeyboardPreferences.load(app).save(app,new ExtraKeyboardSchemes("[[['CTRL','SHIFT','a','ENTER','BKSP'],['UP','DOWN','HOME','END']],[['z','1']]]",null),true);
            keyboardSettings.save(app);
            IdeAgentSettings cfg=new IdeAgentSettings(model.url(),"fixture-model","fixture",1024);
            client=new IdeAgentClient(app,project,false,cfg,null);IdeAgentClient owner=client;
            IdePreference.setEnabled(app,true);prefs.edit().putString("workspace_shortcuts","FILES,AGENT").apply();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,10000);
                scenario.onActivity(a->{try{
                    Object session=field(a,IdeActivity.class,"session");Field f=session.getClass().getDeclaredField("agent");f.setAccessible(true);IdeAgentClient old=(IdeAgentClient)f.get(session);if(old!=null)old.close();f.set(session,owner);
                    description(a.getWindow().getDecorView(),"Agent").performClick();
                }catch(Exception e){throw new RuntimeException(e);}});
                await(scenario,a->a.findViewById(R.id.ide_agent_prompt)!=null,10000);
                int[] dimensions=new int[2];AtomicInteger railTop=new AtomicInteger();
                scenario.onActivity(a->{View layer=layer(a);dimensions[0]=layer.getWidth();dimensions[1]=layer.getHeight();int[] rail=new int[2];a.findViewById(R.id.ide_workspace_toolbar).getLocationOnScreen(rail);railTop.set(rail[1]);EditText input=a.findViewById(R.id.ide_agent_prompt);input.requestFocus();((InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);});
                await(scenario,a->{WindowInsetsCompat insets=ViewCompat.getRootWindowInsets(a.findViewById(R.id.ide_agent_prompt));View keys=a.findViewById(R.id.ide_agent_extra_keys);return insets!=null&&insets.isVisible(WindowInsetsCompat.Type.ime())&&layer(a).getTranslationY()<0&&keys!=null&&keys.isShown()&&keys.getHeight()>0;},10000);
                scenario.onActivity(a->{
                    View layer=layer(a);assertEquals(dimensions[0],layer.getWidth());assertEquals(dimensions[1],layer.getHeight());
                    View composer=a.findViewById(R.id.ide_agent_composer);int[] at=new int[2],origin=new int[2];composer.getLocationOnScreen(at);View root=layer.getRootView();root.getLocationOnScreen(origin);
                    int ime=ViewCompat.getRootWindowInsets(composer).getInsets(WindowInsetsCompat.Type.ime()).bottom;
                    View keys=a.findViewById(R.id.ide_agent_extra_keys);int[] keyAt=new int[2];keys.getLocationOnScreen(keyAt);
                    int gap=keyAt[1]-at[1]-composer.getHeight();assertTrue("Composer overlaps virtual keys",gap>=0);assertTrue("Unexpected blank space above virtual keys: "+gap,gap<=Math.ceil(12*a.getResources().getDisplayMetrics().density));
                    assertTrue("Keys do not sit above the system IME",Math.abs(keyAt[1]+keys.getHeight()-(origin[1]+root.getHeight()-ime))<=2);
                    EditText input=a.findViewById(R.id.ide_agent_prompt);input.setText("ab");input.setSelection(2);
                    com.termux.ui.keyboard.ExtraKeyboardView pager=(com.termux.ui.keyboard.ExtraKeyboardView)((ViewGroup)keys).getChildAt(0);
                    assertEquals(2,pager.getAdapter().getCount());pager.setCurrentItem(0,false);
                    View conversation=a.findViewById(R.id.ide_agent_scroll),bar=a.findViewById(R.id.ide_agent_extra_keys);
                    int[] conversationAt=new int[2],barAt=new int[2];conversation.getLocationOnScreen(conversationAt);bar.getLocationOnScreen(barAt);
                    assertEquals("Keyboard left must match conversation",conversationAt[0],barAt[0]);
                    assertEquals("Keyboard right must match conversation",conversationAt[0]+conversation.getWidth(),barAt[0]+bar.getWidth());

                    press(pager,"a");assertEquals("aba",input.getText().toString());
                    press(pager,"CTRL");press(pager,"a");assertEquals(0,input.getSelectionStart());assertEquals(3,input.getSelectionEnd());press(pager,"CTRL");
                    press(pager,"SHIFT");press(pager,"a");press(pager,"a");assertEquals("AA",input.getText().toString());press(pager,"SHIFT");
                    press(pager,"ENTER");assertEquals("AA\n",input.getText().toString());press(pager,"BKSP");assertEquals("AA",input.getText().toString());
                    assertEquals(0,model.requests.get());
                });
                scenario.onActivity(a->showConversation(a,longAnswer()));
                await(scenario,a->bottom((RecyclerView)a.findViewById(R.id.ide_agent_transcript))<10&&((RecyclerView)a.findViewById(R.id.ide_agent_transcript)).computeVerticalScrollOffset()>200,10000);
                scenario.onActivity(a->{
                    RecyclerView chat=a.findViewById(R.id.ide_agent_transcript);
                    com.termux.ui.keyboard.ExtraKeyboardView pager=(com.termux.ui.keyboard.ExtraKeyboardView)((ViewGroup)a.findViewById(R.id.ide_agent_extra_keys)).getChildAt(0);
                    int bottom=chat.computeVerticalScrollOffset();press(pager,"UP");assertTrue(chat.computeVerticalScrollOffset()<bottom);int up=chat.computeVerticalScrollOffset();press(pager,"DOWN");assertTrue(chat.computeVerticalScrollOffset()>up);
                    press(pager,"HOME");showConversation(a,longAnswer()+"\nAPPENDED_WHILE_READING");
                });
                await(scenario,a->messageText(a.findViewById(R.id.ide_agent_transcript),"APPENDED_WHILE_READING")!=null,10000);
                scenario.onActivity(a->{
                    RecyclerView chat=a.findViewById(R.id.ide_agent_transcript);assertEquals("New output interrupted reading",0,chat.computeVerticalScrollOffset());
                    com.termux.ui.keyboard.ExtraKeyboardView pager=(com.termux.ui.keyboard.ExtraKeyboardView)((ViewGroup)a.findViewById(R.id.ide_agent_extra_keys)).getChildAt(0);
                    press(pager,"END");showConversation(a,longAnswer()+"\nAPPENDED_AFTER_END");
                    assertEquals("AA",((EditText)a.findViewById(R.id.ide_agent_prompt)).getText().toString());
                });
                await(scenario,a->messageText(a.findViewById(R.id.ide_agent_transcript),"APPENDED_AFTER_END")!=null&&bottom((RecyclerView)a.findViewById(R.id.ide_agent_transcript))<10,10000);
                onView(withId(R.id.ide_agent_extra_keys)).perform(androidx.test.espresso.action.ViewActions.swipeLeft());
                await(scenario,a->!((com.termux.ui.keyboard.ExtraKeyboardView)((ViewGroup)a.findViewById(R.id.ide_agent_extra_keys)).getChildAt(0)).isPaging(),3000);
                scenario.onActivity(a->{
                    ViewGroup keys=a.findViewById(R.id.ide_agent_extra_keys);
                    com.termux.ui.keyboard.ExtraKeyboardView pager=(com.termux.ui.keyboard.ExtraKeyboardView)keys.getChildAt(0);
                    assertEquals(1,pager.getCurrentItem());press(pager,"z");
                    EditText input=a.findViewById(R.id.ide_agent_prompt);assertEquals("AAz",input.getText().toString());assertEquals(0,model.requests.get());
                    // Exercise the actual Activity touch path after typing, freezing the active pan.
                    android.graphics.Rect visible=new android.graphics.Rect();a.findViewById(R.id.ide_agent_scroll).getGlobalVisibleRect(visible);
                    long now=SystemClock.uptimeMillis();float x=visible.centerX(),y=visible.centerY();
                    for(int i=0;i<3;i++){MotionEvent event=MotionEvent.obtain(now,now+i*20,i==0?MotionEvent.ACTION_DOWN:i==1?MotionEvent.ACTION_MOVE:MotionEvent.ACTION_UP,x,y+(i==0?0:80),0);try{a.dispatchTouchEvent(event);}finally{event.recycle();}}
                    ((InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(),0);
                });
                await(scenario,a->!ViewCompat.getRootWindowInsets(a.findViewById(R.id.ide_agent_prompt)).isVisible(WindowInsetsCompat.Type.ime())&&a.findViewById(R.id.ide_agent_extra_keys).isShown(),10000);
                await(scenario,a->layer(a).getTranslationY()==0,5000);
                scenario.onActivity(a->{
                    View layer=layer(a);int[] rail=new int[2],composer=new int[2],keys=new int[2];a.findViewById(R.id.ide_workspace_toolbar).getLocationOnScreen(rail);
                    a.findViewById(R.id.ide_agent_composer).getLocationOnScreen(composer);a.findViewById(R.id.ide_agent_extra_keys).getLocationOnScreen(keys);
                    assertEquals("Sidebar did not return to its original top",railTop.get(),rail[1]);assertEquals(dimensions[0],layer.getWidth());assertEquals(dimensions[1],layer.getHeight());
                    int gap=keys[1]-composer[1]-a.findViewById(R.id.ide_agent_composer).getHeight();assertTrue("Virtual keys cover composer: "+gap,gap>=0);assertTrue(gap<=Math.ceil(12*a.getResources().getDisplayMetrics().density));
                });
                scenario.onActivity(a->ExtraKeyboardPreferences.setVisible(app,false));
                await(scenario,a->layer(a).getTranslationY()==0&&a.findViewById(R.id.ide_agent_extra_keys).getVisibility()!=View.VISIBLE,10000);
                scenario.onActivity(a->ExtraKeyboardPreferences.setVisible(app,true));
                await(scenario,a->a.findViewById(R.id.ide_agent_extra_keys).isShown()&&a.findViewById(R.id.ide_agent_extra_keys).getHeight()>0,5000);
            }
        }finally{
            try{if(client!=null){client.close();client.awaitClosed(12000);}}
            finally{IdePreference.setEnabled(app,enabled);restore(prefs,before);
                workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
        }
    }
    private static void showConversation(IdeActivity activity,String text){
        View transcript=activity.findViewById(R.id.ide_agent_transcript);
        try{java.lang.reflect.Method method=transcript.getClass().getDeclaredMethod("show",IdeAgentChat.Source.class,java.util.List.class);method.setAccessible(true);
            method.invoke(transcript,null,Collections.singletonList(new IdeAgentChat.Message("keyboard-navigation",IdeAgentChat.ASSISTANT,"Agent",text,false)));
        }catch(Exception error){throw new RuntimeException(error);}
    }
    private static void press(com.termux.ui.keyboard.ExtraKeyboardView pager,String key){
        ViewGroup grid=pager.keys();for(int i=0;i<grid.getChildCount();i++)if(key.contentEquals(grid.getChildAt(i).getContentDescription())){grid.getChildAt(i).performClick();return;}fail("Missing key "+key);
    }
    private static CharSequence messageText(View view,String marker){
        if(view instanceof RecyclerView){try{Object adapter=((RecyclerView)view).getAdapter();if(adapter==null)return null;Field items=adapter.getClass().getDeclaredField("items");items.setAccessible(true);android.text.SpannableStringBuilder document=new android.text.SpannableStringBuilder();int position=0;for(Object item:(List<?>)items.get(adapter)){Field text=item.getClass().getDeclaredField("text");text.setAccessible(true);CharSequence styled=(CharSequence)text.get(item);RecyclerView.ViewHolder holder=((RecyclerView)view).findViewHolderForAdapterPosition(position++);if(holder!=null){TextView body=holder.itemView.findViewById(R.id.ide_agent_message_body);if(body==null)body=holder.itemView.findViewById(R.id.ide_agent_message_images);if(body!=null)styled=body.getText();}document.append(styled);}return containsRenderedText(document,marker)?document:null;}catch(Exception error){throw new RuntimeException(error);}}
        if(view instanceof TextView&&view.getId()==R.id.ide_agent_message_body&&containsRenderedText(((TextView)view).getText(),marker))return ((TextView)view).getText();if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){CharSequence value=messageText(group.getChildAt(i),marker);if(value!=null)return value;}}return null;}
    private static boolean containsRenderedText(CharSequence value,String marker){
        if(value.toString().contains(marker))return true;
        if(value instanceof android.text.Spanned)try{
            for(Object span:((android.text.Spanned)value).getSpans(0,value.length(),Object.class)){
                if(!span.getClass().getName().equals("io.noties.markwon.ext.tables.TableRowSpan"))continue;
                Field cells=span.getClass().getDeclaredField("cells");cells.setAccessible(true);
                for(Object cell:(List<?>)cells.get(span))if(cell.getClass().getMethod("text").invoke(cell).toString().contains(marker))return true;
            }
        }catch(Exception error){throw new RuntimeException(error);}
        return false;
    }
    private static int bottom(RecyclerView scroll){return scroll.canScrollVertically(1)?1000:0;}
    private static void home(RecyclerView scroll){navigate(scroll,"HOME");}
    private static void end(RecyclerView scroll){navigate(scroll,"END");}
    // Use the panel's navigation command, including its follow-state transition.
    // Direct LayoutManager offsets bypass that state and align oversized rows at the wrong edge.
    private static void navigate(RecyclerView scroll,String key){
        View panel=scroll;
        while(panel.getId()!=R.id.ide_agent_panel&&panel.getParent() instanceof View)panel=(View)panel.getParent();
        assertEquals("Conversation panel missing",R.id.ide_agent_panel,panel.getId());
        try{java.lang.reflect.Method command=panel.getClass().getDeclaredMethod("navigateConversation",String.class);command.setAccessible(true);assertEquals(Boolean.TRUE,command.invoke(panel,key));}
        catch(ReflectiveOperationException error){throw new RuntimeException(error);}
    }
    private interface Check{boolean get(IdeWorkspaceActivity activity);}
    private static void await(ActivityScenario<IdeWorkspaceActivity> scenario,Check check,long timeout){AtomicBoolean done=new AtomicBoolean();long end=SystemClock.uptimeMillis()+timeout;while(!done.get()&&SystemClock.uptimeMillis()<end){scenario.onActivity(a->done.set(check.get(a)));if(!done.get())SystemClock.sleep(80);}assertTrue("UI condition timed out",done.get());}
    private static Object field(Object instance,Class<?> type,String name){try{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(instance);}catch(Exception e){throw new RuntimeException(e);}}
    private static View layer(IdeActivity a){Object ime=field(a,IdeActivity.class,"imeController");return (View)field(ime,ime.getClass(),"layer");}
    private static View description(View view,String value){if(view.getContentDescription()!=null&&value.contentEquals(view.getContentDescription()))return view;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View found=description(group.getChildAt(i),value);if(found!=null)return found;}}return null;}
    private static void restore(SharedPreferences prefs,Map<String,?> before){SharedPreferences.Editor edit=prefs.edit().clear();for(Map.Entry<String,?> e:before.entrySet()){Object v=e.getValue();String k=e.getKey();if(v instanceof String)edit.putString(k,(String)v);else if(v instanceof Boolean)edit.putBoolean(k,(Boolean)v);else if(v instanceof Integer)edit.putInt(k,(Integer)v);else if(v instanceof Long)edit.putLong(k,(Long)v);else if(v instanceof Float)edit.putFloat(k,(Float)v);else if(v instanceof Set)edit.putStringSet(k,(Set<String>)v);}edit.commit();}
}
