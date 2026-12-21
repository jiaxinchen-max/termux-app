package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.os.Bundle;
import android.view.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.*;
import com.termux.ui.ide.*;
import com.termux.ui.ide.agent.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

/** Real SDK -> host protocol -> real IDE foreground build/run/debug, with a loopback model. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentAutomationDeviceTest {
    @org.junit.Rule public final IdeAgentUiStateRule uiState=new IdeAgentUiStateRule();
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private File project(String prefix)throws Exception{
        IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File p=ws.project(prefix+UUID.randomUUID());assertTrue(p.mkdirs());ws.markCreated(p);
        Files.write(new File(p,IdeLinuxProject.MARKER).toPath(),"{\"version\":2,\"environment\":\"termux-native\",\"type\":\"c-console\"}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(p,"CMakeLists.txt").toPath(),"cmake_minimum_required(VERSION 3.20)\nproject(agent_fixture C)\nadd_executable(agent_fixture main.c)\n".getBytes(StandardCharsets.UTF_8));return p;
    }
    @Test(timeout=420000) public void screenshotSendsRealX11PixelsToVisionProvider()throws Exception{
        Assume.assumeFalse("Preserve an existing user job",IdeJobStore.active(new IdeJobStore(app).read()));
        File p=project("AgentVisual-");IdeAgentClient client=null;
        Files.write(new File(p,IdeLinuxProject.MARKER).toPath(),"{\"version\":2,\"environment\":\"termux-native\",\"type\":\"gtk3\"}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(p,"CMakeLists.txt").toPath(),("cmake_minimum_required(VERSION 3.20)\nproject(agent_visual C)\nfind_package(PkgConfig REQUIRED)\npkg_check_modules(GTK REQUIRED IMPORTED_TARGET gtk+-3.0)\nadd_executable(agent_visual main.c)\ntarget_link_libraries(agent_visual PRIVATE PkgConfig::GTK)\n").getBytes(StandardCharsets.UTF_8));
        try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("ide-agent-visual.c")){Files.copy(in,new File(p,"main.c").toPath());}
        AtomicInteger stage=new AtomicInteger(),polls=new AtomicInteger(),approvals=new AtomicInteger();String[] job={""};AtomicBoolean received=new AtomicBoolean();
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.reply=request->{
                int step=stage.get();Bundle progress=new Bundle();progress.putInt("visual_step",step);InstrumentationRegistry.getInstrumentation().sendStatus(2,progress);
                if(step==0){stage.incrementAndGet();return call("ide_build",new JSONObject().put("action","prepare"));}
                JSONObject last=result(request);
                if(step==1){job[0]=last.getString("id");stage.incrementAndGet();return waitJob(job[0]);}
                if(step==2){if(last.optBoolean("active"))return waitJob(job[0]);assertEquals(last.toString(),"succeeded",last.getString("state"));stage.incrementAndGet();return call("ide_run",new JSONObject().put("target","agent_visual"));}
                if(step==3){job[0]=last.getString("id");stage.incrementAndGet();return call("ide_status",new JSONObject());}
                if(step==4){JSONObject state=last.getJSONObject("job");assertTrue(last.toString(),state.optBoolean("active"));if(!"running".equals(state.optString("linuxPhase"))){assertTrue(polls.incrementAndGet()<90);Thread.sleep(200);return call("ide_status",new JSONObject());}stage.incrementAndGet();return call("ide_screenshot",new JSONObject().put("max_edge",640));}
                assertEquals(5,step);
                String image=null;JSONArray messages=request.getJSONArray("messages");
                for(int i=0;i<messages.length();i++){JSONArray content=messages.getJSONObject(i).optJSONArray("content");if(content==null)continue;for(int j=0;j<content.length();j++){JSONObject block=content.getJSONObject(j);if("image_url".equals(block.optString("type")))image=block.getJSONObject("image_url").getString("url");}}
                if(image==null){assertTrue(last.toString(),polls.incrementAndGet()<100);Thread.sleep(200);return call("ide_screenshot",new JSONObject().put("max_edge",640));}
                assertTrue(image.startsWith("data:image/jpeg;base64,"));byte[] bytes=android.util.Base64.decode(image.substring(image.indexOf(',')+1),android.util.Base64.DEFAULT);assertTrue(bytes.length<=240*1024);
                android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length);assertNotNull(bitmap);
                try{
                    assertTrue(bitmap.getWidth()<=640&&bitmap.getHeight()<=640);int[] colors=new int[3];
                    for(int y=0;y<bitmap.getHeight();y+=3)for(int x=0;x<bitmap.getWidth();x+=3){int pixel=bitmap.getPixel(x,y),r=android.graphics.Color.red(pixel),g=android.graphics.Color.green(pixel),b=android.graphics.Color.blue(pixel);if(r>200&&g<50&&b<50)colors[0]++;if(g>200&&r<50&&b<50)colors[1]++;if(b>200&&r<50&&g<50)colors[2]++;}
                    if(Arrays.stream(colors).anyMatch(count->count<=200)&&polls.incrementAndGet()<100){Thread.sleep(200);return call("ide_screenshot",new JSONObject().put("max_edge",640));}
                    for(int count:colors)assertTrue("Missing RGB fixture pixels: "+Arrays.toString(colors),count>200);
                    Files.write(new File(app.getCacheDir(),"agent-x11-capture.jpg").toPath(),bytes);
                    Files.write(new File(app.getCacheDir(),"agent-x11-capture.json").toPath(),new JSONObject().put("width",bitmap.getWidth()).put("height",bitmap.getHeight()).put("bytes",bytes.length).put("rgb_samples",new JSONArray(colors)).put("provider_received_image",true).toString().getBytes(StandardCharsets.UTF_8));
                }finally{bitmap.recycle();}
                received.set(true);stage.incrementAndGet();return IdeAgentMemoryDeviceTest.answer("VISION_PIXELS_OK");
            };
            client=new IdeAgentClient(app,p,false,new IdeAgentSettings(model.url(),"fixture-model","vision-test-key-8e762a",1024).withMode("auto"),null);IdeAgentClient owner=client;CountDownLatch done=new CountDownLatch(1);enableIde(app,true);
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",p.getName()))){
                AtomicBoolean ready=new AtomicBoolean();long until=SystemClock.uptimeMillis()+10000;while(!ready.get()&&SystemClock.uptimeMillis()<until){scenario.onActivity(a->ready.set(description(a.getWindow().getDecorView(),"Agent")!=null));if(!ready.get())SystemClock.sleep(50);}assertTrue(ready.get());
                scenario.onActivity(a->{try{Object session=field(a,IdeActivity.class,"session");Field f=session.getClass().getDeclaredField("agent");f.setAccessible(true);f.set(session,owner);description(a.getWindow().getDecorView(),"Agent").performClick();}catch(Exception e){throw new RuntimeException(e);}});
                client.listen(new IdeAgentClient.Listener(){public void changed(){}public void approval(JSONObject event){approvals.incrementAndGet();owner.approve(event.optString("id"),false);}public void finished(){done.countDown();}});
                client.prompt("RUN_AND_INSPECT");assertTrue("stage="+stage+"\n"+client.transcript(),done.await(350,TimeUnit.SECONDS));model.check();assertTrue(client.transcript(),received.get());assertEquals(0,approvals.get());assertTrue(client.transcript().contains("VISION_PIXELS_OK"));
            }
        }finally{if(client!=null){client.close();client.awaitClosed(12000);}IdeBuildService.finishWorkspace(app,p.getName());remove(p);}
    }
    /** Requires the candidate host APK and GTK toolchain; never reuses a user's project/job. */
    @Test(timeout=420000) public void delayedGuiInputObservesPixelsWithoutReplayAndKeepsImageScale()throws Exception{
        Assume.assumeFalse("Preserve an existing user job",IdeJobStore.active(new IdeJobStore(app).read()));
        File p=project("AgentDelayedInput-");IdeAgentClient client=null;
        Files.write(new File(p,IdeLinuxProject.MARKER).toPath(),"{\"version\":2,\"environment\":\"termux-native\",\"type\":\"gtk3\"}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(p,"CMakeLists.txt").toPath(),("cmake_minimum_required(VERSION 3.20)\nproject(agent_visual C)\nfind_package(PkgConfig REQUIRED)\npkg_check_modules(GTK REQUIRED IMPORTED_TARGET gtk+-3.0)\nadd_executable(agent_visual main.c)\ntarget_link_libraries(agent_visual PRIVATE PkgConfig::GTK)\n").getBytes(StandardCharsets.UTF_8));
        try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("ide-agent-delayed-input.c")){Files.copy(in,new File(p,"main.c").toPath());}
        AtomicInteger stage=new AtomicInteger(),polls=new AtomicInteger(),inputs=new AtomicInteger();String[] job={""},frame={""};int[] dimensions={0,0};
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.reply=request->{
                int step=stage.get();if(step==0){stage.incrementAndGet();return call("ide_build",new JSONObject().put("action","prepare"));}
                JSONObject last=result(request);
                if(step==1){job[0]=last.getString("id");stage.incrementAndGet();return waitJob(job[0]);}
                if(step==2){if(last.optBoolean("active"))return waitJob(job[0]);assertEquals(last.toString(),"succeeded",last.getString("state"));stage.incrementAndGet();return call("ide_run",new JSONObject().put("target","agent_visual"));}
                if(step==3){job[0]=last.getString("id");stage.incrementAndGet();return call("ide_status",new JSONObject());}
                if(step==4){JSONObject state=last.getJSONObject("job");assertTrue(last.toString(),state.optBoolean("active"));if(!"running".equals(state.optString("linuxPhase"))){assertTrue(polls.incrementAndGet()<90);Thread.sleep(200);return call("ide_status",new JSONObject());}stage.incrementAndGet();return call("ide_screenshot",new JSONObject().put("max_edge",1000));}
                if(step==5||step==6||step==7||step==9){
                    android.graphics.Bitmap bitmap=latestGuiImage(request);
                    try {
                        int expected=step==5?0:step==9?2:1,count=0;
                        for(int y=0;y<bitmap.getHeight();y+=3)for(int x=0;x<bitmap.getWidth();x+=3){int pixel=bitmap.getPixel(x,y),r=android.graphics.Color.red(pixel),g=android.graphics.Color.green(pixel),b=android.graphics.Color.blue(pixel);if(expected==0?r>200&&g<50&&b<50:expected==1?g>200&&r<50&&b<50:b>200&&r<50&&g<50)count++;}
                        if(step==5&&count<200){assertTrue(polls.incrementAndGet()<90);Thread.sleep(200);return call("ide_screenshot",new JSONObject().put("max_edge",1000));}
                        assertTrue("Delayed fixture pixels missing at step "+step+": "+last,count>200);
                        if(step==5){dimensions[0]=bitmap.getWidth();dimensions[1]=bitmap.getHeight();}
                        assertEquals(dimensions[0],bitmap.getWidth());assertEquals(dimensions[1],bitmap.getHeight());
                    }finally{bitmap.recycle();}
                    stage.incrementAndGet();
                    if(step==5){inputs.incrementAndGet();return call("ide_input",new JSONObject().put("frame_id",last.getString("frame_id")).put("action","text").put("text","mean(L1)"));}
                    if(step==6||step==9){assertTrue(last.toString(),last.getBoolean("completed"));assertEquals("pixels_changed",last.getJSONObject("observation").getString("state"));assertFalse(last.getJSONObject("observation").getBoolean("application_acknowledged"));}
                    if(step==6)return call("ide_screenshot",new JSONObject());
                    if(step==7){frame[0]=last.getString("frame_id");return call("ide_logs",new JSONObject().put("source","runtime").put("job_id",job[0]));}
                    return call("ide_logs",new JSONObject().put("source","runtime").put("job_id",job[0]));
                }
                if(step==8){assertTrue(last.toString(),last.getString("text").contains("INPUT_BUFFER:mean(L1)"));assertFalse(last.toString(),last.getString("text").contains("mean(L1)mean(L1)"));stage.incrementAndGet();inputs.incrementAndGet();return call("ide_input",new JSONObject().put("frame_id",frame[0]).put("action","key").put("key","Backspace"));}
                if(step==10){assertTrue(last.getString("text").contains("INPUT_BUFFER:mean(L1\n"));stage.incrementAndGet();return IdeAgentMemoryDeviceTest.answer("DELAYED_GUI_OK");}
                throw new AssertionError("Unexpected delayed GUI step "+step);
            };
            client=new IdeAgentClient(app,p,false,new IdeAgentSettings(model.url(),"fixture-model","delayed-test-key",1024).withMode("auto"),null);IdeAgentClient owner=client;CountDownLatch done=new CountDownLatch(1);enableIde(app,true);
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",p.getName()))){
                AtomicBoolean ready=new AtomicBoolean();long until=SystemClock.uptimeMillis()+10000;while(!ready.get()&&SystemClock.uptimeMillis()<until){scenario.onActivity(a->ready.set(description(a.getWindow().getDecorView(),"Agent")!=null));if(!ready.get())SystemClock.sleep(50);}assertTrue(ready.get());
                scenario.onActivity(a->{try{Object session=field(a,IdeActivity.class,"session");Field f=session.getClass().getDeclaredField("agent");f.setAccessible(true);f.set(session,owner);description(a.getWindow().getDecorView(),"Agent").performClick();}catch(Exception e){throw new RuntimeException(e);}});
                client.listen(new IdeAgentClient.Listener(){public void changed(){}public void approval(JSONObject event){owner.approve(event.optString("id"),false);}public void finished(){done.countDown();}});
                client.prompt("DELAYED_INPUT_CHECK");assertTrue(client.transcript(),done.await(350,TimeUnit.SECONDS));model.check();assertTrue(client.transcript().contains("DELAYED_GUI_OK"));assertEquals(2,inputs.get());
            }
        }finally{if(client!=null){client.close();client.awaitClosed(12000);}IdeBuildService.finishWorkspace(app,p.getName());remove(p);}
    }
    private static android.graphics.Bitmap latestGuiImage(JSONObject request)throws Exception {
        String image=null;JSONArray messages=request.getJSONArray("messages");
        for(int i=0;i<messages.length();i++){JSONArray content=messages.getJSONObject(i).optJSONArray("content");if(content==null)continue;for(int j=0;j<content.length();j++){JSONObject block=content.getJSONObject(j);if("image_url".equals(block.optString("type")))image=block.getJSONObject("image_url").getString("url");}}
        assertNotNull("No GUI image",image);byte[] bytes=android.util.Base64.decode(image.substring(image.indexOf(',')+1),android.util.Base64.DEFAULT);
        android.graphics.Bitmap bitmap=android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length);assertNotNull(bitmap);return bitmap;
    }
    @Test(timeout=360000) public void autoRepairsBuildsRunsDelegatesAndControlsNativeDebugger()throws Exception{
        Assume.assumeFalse("Preserve an existing user job",IdeJobStore.active(new IdeJobStore(app).read()));File p=project("AgentAuto-");IdeAgentClient client=null;
        Files.write(new File(p,"main.c").toPath(),"#include <stdio.h>\nint main(void) {\n  int value=42;\n  BROKEN_STATEMENT;\n  return value==42?0:1;\n}\n".getBytes(StandardCharsets.UTF_8));
        AtomicInteger stage=new AtomicInteger(),approvals=new AtomicInteger(),polls=new AtomicInteger();AtomicBoolean child=new AtomicBoolean();String[] job={""},childId={""};long[] pause={0};
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.reply=request->{
                if(IdeAgentMemoryDeviceTest.lastUser(request).equals("AUDIT_SOURCE")){
                    Set<String> tools=tools(request);assertFalse(tools.contains("write"));assertFalse(tools.contains("bash"));assertFalse(tools.contains("ide_build"));assertFalse(tools.contains("subagent"));child.set(true);return IdeAgentMemoryDeviceTest.answer("AUDIT_OK");
                }
                int step=stage.get();android.os.Bundle progress=new android.os.Bundle();progress.putInt("agent_step",step);InstrumentationRegistry.getInstrumentation().sendStatus(2,progress);JSONObject last=step==0?new JSONObject():result(request);
                switch(step){
                    case 0:stage.incrementAndGet();return call("ide_build",new JSONObject().put("action","prepare"));
                    case 1:job[0]=last.getString("id");stage.incrementAndGet();return waitJob(job[0]);
                    case 2:if(last.optBoolean("active"))return waitJob(job[0]);assertEquals(last.toString(),"succeeded",last.getString("state"));stage.incrementAndGet();return call("ide_build",new JSONObject().put("action","build"));
                    case 3:job[0]=last.getString("id");stage.incrementAndGet();return waitJob(job[0]);
                    case 4:if(last.optBoolean("active"))return waitJob(job[0]);assertEquals(last.toString(),"failed",last.getString("state"));stage.incrementAndGet();return call("ide_logs",new JSONObject().put("job_id",job[0]));
                    case 5:assertTrue(last.toString(),last.getString("text").contains("BROKEN_STATEMENT"));stage.incrementAndGet();return call("edit",new JSONObject().put("path","main.c").put("oldText","BROKEN_STATEMENT;").put("newText","puts(\"AGENT_IDE_OK\");"));
                    case 6:stage.incrementAndGet();return call("ide_build",new JSONObject().put("action","build"));
                    case 7:job[0]=last.getString("id");stage.incrementAndGet();return waitJob(job[0]);
                    case 8:if(last.optBoolean("active"))return waitJob(job[0]);assertEquals(last.toString(),"succeeded",last.getString("state"));stage.incrementAndGet();return call("ide_run",new JSONObject().put("action","start").put("target","agent_fixture"));
                    case 9:job[0]=last.getString("id");stage.incrementAndGet();return waitJob(job[0]);
                    case 10:if(last.optBoolean("active"))return waitJob(job[0]);assertEquals(last.toString(),"succeeded",last.getString("state"));stage.incrementAndGet();return call("ide_logs",new JSONObject().put("job_id",job[0]));
                    case 11:assertTrue(last.toString(),last.getString("text").contains("AGENT_IDE_OK"));stage.incrementAndGet();return call("subagent",new JSONObject().put("action","spawn").put("task","AUDIT_SOURCE"));
                    case 12:childId[0]=last.getString("id");stage.incrementAndGet();return call("subagent",new JSONObject().put("action","wait").put("id",childId[0]));
                    case 13:if("running".equals(last.optString("state")))return call("subagent",new JSONObject().put("action","wait").put("id",childId[0]));assertEquals(last.toString(),"completed",last.getString("state"));assertEquals("AUDIT_OK",last.getString("text"));stage.incrementAndGet();return call("ide_debug",new JSONObject().put("action","breakpoint").put("path","main.c").put("line",4));
                    case 14:stage.incrementAndGet();return call("ide_debug",new JSONObject().put("action","start").put("target","agent_fixture"));
                    case 15:job[0]=last.getString("id");stage.incrementAndGet();return call("ide_debug",new JSONObject().put("action","status"));
                    case 16:
                        if(last.has("job"))assertNotEquals(last.toString(),"failed",last.getJSONObject("job").optString("state"));
                        assertTrue(last.toString(),polls.incrementAndGet()<160);if(!last.optBoolean("paused")||!last.optBoolean("ready")||last.optJSONArray("frames").length()==0){Thread.sleep(100);return call("ide_debug",new JSONObject().put("action","status"));}
                        assertTrue(last.toString(),last.getString("source").contains("main.c"));pause[0]=last.getLong("pause_id");stage.incrementAndGet();return call("ide_debug",new JSONObject().put("action","step-over").put("pause_id",pause[0]));
                    case 17:stage.incrementAndGet();return call("ide_debug",new JSONObject().put("action","status"));
                    case 18:
                        if(!last.optBoolean("paused")||last.optLong("pause_id")==pause[0]){assertTrue(polls.incrementAndGet()<200);Thread.sleep(100);return call("ide_debug",new JSONObject().put("action","status"));}
                        assertTrue(last.toString(),last.getJSONArray("variables").toString().contains("42"));stage.incrementAndGet();return call("ide_debug",new JSONObject().put("action","continue").put("pause_id",last.getLong("pause_id")));
                    case 19:stage.incrementAndGet();return waitJob(job[0]);
                    case 20:if(last.optBoolean("active"))return waitJob(job[0]);assertEquals(last.toString(),"succeeded",last.getString("state"));stage.incrementAndGet();return IdeAgentMemoryDeviceTest.answer("IDE_AUTOMATION_OK");
                    default:throw new AssertionError("Unexpected model step "+step);
                }
            };
            IdeAgentSettings cfg=new IdeAgentSettings(model.url(),"fixture-model","automation-test-key-7f6dbb",1024).withMode("auto");
            client=new IdeAgentClient(app,p,false,cfg,null);IdeAgentClient owner=client;CountDownLatch done=new CountDownLatch(1);
            enableIde(app,true);
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",p.getName()))){
                AtomicBoolean ready=new AtomicBoolean();long until=SystemClock.uptimeMillis()+10000;while(!ready.get()&&SystemClock.uptimeMillis()<until){scenario.onActivity(a->ready.set(description(a.getWindow().getDecorView(),"Agent")!=null));if(!ready.get())SystemClock.sleep(50);}assertTrue("Agent entry missing",ready.get());
                scenario.onActivity(a->{try{Object session=field(a,IdeActivity.class,"session");Field f=session.getClass().getDeclaredField("agent");f.setAccessible(true);f.set(session,owner);View entry=description(a.getWindow().getDecorView(),"Agent");assertNotNull(entry);entry.performClick();}catch(Exception e){throw new RuntimeException(e);}});
                client.listen(new IdeAgentClient.Listener(){public void changed(){}public void approval(JSONObject event){approvals.incrementAndGet();owner.approve(event.optString("id"),false);}public void finished(){done.countDown();}});
                client.prompt("BUILD_FIX");assertTrue("stage="+stage+", status="+client.status+"\n"+client.transcript(),done.await(300,TimeUnit.SECONDS));model.check();
                assertEquals(client.transcript(),21,stage.get());assertTrue(child.get());assertEquals(0,approvals.get());assertTrue(client.transcript(),client.transcript().contains("IDE_AUTOMATION_OK"));
                assertTrue(new String(Files.readAllBytes(new File(p,"main.c").toPath()),StandardCharsets.UTF_8).contains("AGENT_IDE_OK"));assertEquals("completed",client.subagents().getJSONObject(0).getString("state"));
            }
        }finally{if(client!=null){client.close();client.awaitClosed(12000);}IdeBuildService.finishWorkspace(app,p.getName());remove(p);}
    }
    @Test(timeout=120000) public void manualEditsAndPlanEnforcePermissionsAndSubagentsAreIndependent()throws Exception{
        for(String mode:Arrays.asList("manual","accept_edits","plan")){
            File p=project("AgentMode-");File source=new File(p,"main.c");Files.write(source.toPath(),"original".getBytes(StandardCharsets.UTF_8));AtomicInteger step=new AtomicInteger(),approvals=new AtomicInteger();IdeAgentClient client=null;
            try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
                model.reply=request->{
                    if(step.getAndIncrement()==0){if(mode.equals("plan")){Set<String> exposed=tools(request);assertFalse(exposed.contains("write"));assertFalse(exposed.contains("bash"));assertFalse(exposed.contains("ide_build"));}return call("write",new JSONObject().put("path","main.c").put("content","changed"));}
                    if(step.get()==2)return call("ide_debug",new JSONObject().put("action","breakpoint").put("path","main.c").put("line",1));
                    return IdeAgentMemoryDeviceTest.answer("MODE_OK");
                };
                client=new IdeAgentClient(app,p,false,new IdeAgentSettings(model.url(),"fixture-model","automation-test-key-7f6dbb",1024).withMode(mode),null);IdeAgentClient owner=client;CountDownLatch done=new CountDownLatch(1);
                client.listen(new IdeAgentClient.Listener(){public void changed(){}public void approval(JSONObject event){approvals.incrementAndGet();owner.approve(event.optString("id"),true);}public void finished(){done.countDown();}});
                client.prompt("MODE_TEST");assertTrue(client.status,done.await(35,TimeUnit.SECONDS));model.check();assertTrue(client.transcript(),client.transcript().contains("MODE_OK"));
                assertEquals(mode,mode.equals("manual")?2:mode.equals("accept_edits")?1:0,approvals.get());
                assertEquals(mode.equals("plan")?"original":"changed",new String(Files.readAllBytes(source.toPath()),StandardCharsets.UTF_8));
                assertEquals(mode.equals("plan")?0:1,new IdeBreakpointStore(app,p).read().size());
            }finally{if(client!=null){client.close();client.awaitClosed(12000);}remove(p);}
        }
    }
    @Test(timeout=60000) public void policyAndSubagentLimitsCancelAndDisposeAllSessions()throws Exception{
        File p=project("AgentPool-");File state=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-pool-").toFile();Process child=null;
        try{
            IdeAgentRuntime runtime=new IdeAgentRuntime(app);File engine=runtime.prepare(value->{}),script=new File(state,"pool.mjs");
            try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("ide-agent-automation-policy.mjs")){Files.copy(in,script.toPath());}
            IdeToolchain tools=new IdeToolchain(app);List<String> command=IdeSupervisor.command(app,state,Arrays.asList(new File(tools.prefix,"bin/node").getPath(),script.getPath(),new File(runtime.root,"ide-tools.mjs").getPath(),new File(engine,"package.json").getPath()));
            ProcessBuilder builder=new ProcessBuilder(command).directory(p).redirectErrorStream(true);builder.environment().clear();builder.environment().putAll(IdeAgentEnvironment.environment(app,p,tools));child=builder.start();child.getOutputStream().close();
            assertTrue("Policy process did not exit",child.waitFor(25,TimeUnit.SECONDS));String text=new String(child.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
            assertEquals(text,0,child.exitValue());assertTrue(text,text.contains("POLICY_SUBAGENTS_OK"));assertTrue(IdeSupervisor.complete(state));
        }finally{IdeSupervisor.stop(state);if(child!=null&&child.isAlive()){child.destroyForcibly();child.waitFor(5,TimeUnit.SECONDS);}remove(p);IdeAgentMemoryDeviceTest.remove(state.toPath());}
    }
    @Test public void explicitToolSelectionSurvivesSchemaMigration()throws Exception {
        File root=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-mode-settings-").toFile();Context isolated=new ContextWrapper(app){@Override public File getNoBackupFilesDir(){return root;}};
        try{
            IdeAgentSettings cfg=new IdeAgentSettings("http://127.0.0.1:1/v1","fixture-model","automation-test-key-7f6dbb",1024).withMode("accept_edits").withReasoning("high","reasoning_effort");
            cfg.withChoices(cfg.models,IdeAgentSettings.TOOL_NAMES.subList(0,9)).save(isolated);IdeAgentSettings saved=IdeAgentSettings.load(isolated);
            assertEquals(9,saved.tools.size());assertEquals("accept_edits",saved.mode);assertEquals("high",saved.reasoningLevel);
            File file=new File(root,"ide-agent-settings.json");JSONObject json=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));json.remove("toolSchemaVersion");json.remove("mode");Files.write(file.toPath(),json.toString().getBytes(StandardCharsets.UTF_8));
            saved=IdeAgentSettings.load(isolated);assertEquals(IdeAgentSettings.TOOL_NAMES,saved.tools);assertEquals("manual",saved.mode);
            json.put("toolSchemaVersion",2).put("tools",new JSONArray(IdeAgentSettings.TOOL_NAMES.subList(0,16)));Files.write(file.toPath(),json.toString().getBytes(StandardCharsets.UTF_8));
            assertTrue(IdeAgentSettings.load(isolated).tools.contains("ide_screenshot"));
            cfg.withChoices(cfg.models,IdeAgentSettings.TOOL_NAMES.subList(0,16)).save(isolated);
            assertFalse(IdeAgentSettings.load(isolated).tools.contains("ide_screenshot"));
        }finally{IdeAgentMemoryDeviceTest.remove(root.toPath());}
    }
    private void enableIde(Context context,boolean value){com.termux.ui.platform.IdePreference.setEnabled(context,value);context.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").apply();}
    private static Set<String> tools(JSONObject request)throws Exception{Set<String> names=new HashSet<>();JSONArray tools=request.optJSONArray("tools");if(tools!=null)for(int i=0;i<tools.length();i++)names.add(tools.getJSONObject(i).getJSONObject("function").getString("name"));return names;}
    private static JSONObject result(JSONObject request)throws Exception{JSONArray messages=request.getJSONArray("messages");for(int i=messages.length()-1;i>=0;i--){JSONObject m=messages.getJSONObject(i);if("tool".equals(m.optString("role"))){String content=m.getString("content");try{return new JSONObject(content);}catch(JSONException plain){return new JSONObject().put("text",content);}}}throw new AssertionError("No tool result");}
    private static JSONObject call(String name,JSONObject args)throws Exception{return new JSONObject().put("tool_calls",new JSONArray().put(new JSONObject().put("id","call_"+UUID.randomUUID()).put("type","function").put("function",new JSONObject().put("name",name).put("arguments",args.toString()))));}
    private static JSONObject waitJob(String id)throws Exception{return call("ide_wait",new JSONObject().put("job_id",id).put("timeout_seconds",60));}
    private void remove(File p)throws Exception{new IdeWorkspace(new File(app.getFilesDir(),"home/projects")).deleteTree(p);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),p).projectDirectory.toPath());}
    private static Object field(Object instance,Class<?> type,String name)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(instance);}
    private static View description(View view,String expected){if(expected.equals(String.valueOf(view.getContentDescription())))return view;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View found=description(group.getChildAt(i),expected);if(found!=null)return found;}}return null;}
}
