package com.termux.app;

import android.content.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.ide.*;
import com.termux.ui.ide.agent.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeAgentOutputLimitDeviceTest {
 private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
 private static void noCap(JSONObject body){for(String key:Arrays.asList("max_tokens","max_completion_tokens","max_output_tokens"))assertFalse("Unexpected output limit: "+key,body.has(key));}
 @Test(timeout=90000) public void parentAndChildRequestsUseServerDefault()throws Exception {
  File base=Files.createTempDirectory(app.getCacheDir().toPath(),"no-output-cap-").toFile(),project=new File(base,"project");assertTrue(project.mkdir());IdeAgentClient client=null;AtomicBoolean child=new AtomicBoolean();AtomicInteger step=new AtomicInteger();String[] childId={""};
  try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
   model.reply=body->{noCap(body);if(IdeAgentMemoryDeviceTest.lastUser(body).equals("CHILD_NO_CAP")){child.set(true);return IdeAgentMemoryDeviceTest.answer("CHILD_OK");}int current=step.getAndIncrement();if(current==0)return call(new JSONObject().put("action","spawn").put("task","CHILD_NO_CAP"));JSONObject last=result(body);if(current==1)childId[0]=last.getString("id");else if(last.optString("state").equals("completed"))return IdeAgentMemoryDeviceTest.answer("NO_CAP_OK");return call(new JSONObject().put("action","wait").put("id",childId[0]));};
   client=new IdeAgentClient(app,project,false,new IdeAgentSettings(model.url(),"fixture-model","limit-fixture-key",0).withChoices(Collections.singletonList("fixture-model"),Collections.singletonList("subagent")).withMode("plan"),new File(base,"private"));CountDownLatch done=new CountDownLatch(1);client.listen(new IdeAgentClient.Listener(){public void changed(){}public void approval(JSONObject event){fail("Read-only task");}public void finished(){done.countDown();}});client.prompt("PARENT_NO_CAP");assertTrue(client.status+"\n"+client.transcript(),done.await(40,TimeUnit.SECONDS));model.check();assertTrue(child.get());assertTrue(client.transcript().contains("NO_CAP_OK"));
  }finally{if(client!=null){client.close();client.awaitClosed(12000);}IdeAgentMemoryDeviceTest.remove(base.toPath());}
 }
 @Test(timeout=60000) public void sdkInjectedSummaryLimitIsRemovedAtFinalTransportBoundary()throws Exception {
  File base=Files.createTempDirectory(app.getCacheDir().toPath(),"summary-output-cap-").toFile();Process process=null;AtomicInteger count=new AtomicInteger();
  try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
   model.reply=body->{if(count.getAndIncrement()==0)noCap(body);else assertEquals(5000000,body.getInt("max_tokens"));return IdeAgentMemoryDeviceTest.answer("SUMMARY_OK");};
   IdeAgentRuntime runtime=new IdeAgentRuntime(app);File engine=runtime.prepare(value->{}),script=new File(base,"probe.mjs");try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("ide-agent-output-limits.mjs")){Files.copy(in,script.toPath());}
   IdeToolchain tools=new IdeToolchain(app);ProcessBuilder builder=new ProcessBuilder(IdeSupervisor.command(app,base,Arrays.asList(new File(tools.prefix,"bin/node").getPath(),script.getPath(),new File(engine,"package.json").getPath(),new File(runtime.root,"ide-tools.mjs").getPath(),model.url()))).redirectErrorStream(true);builder.environment().clear();builder.environment().putAll(tools.environment(app));process=builder.start();process.getOutputStream().close();assertTrue(process.waitFor(30,TimeUnit.SECONDS));String text=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);model.check();assertEquals(text,0,process.exitValue());assertTrue(text,text.contains("OUTPUT_TRANSPORT_OK"));assertEquals(2,count.get());assertTrue(IdeSupervisor.complete(base));
  }finally{IdeSupervisor.stop(base);if(process!=null&&process.isAlive()){process.destroyForcibly();process.waitFor(5,TimeUnit.SECONDS);}IdeAgentMemoryDeviceTest.remove(base.toPath());}
 }
 @Test public void legacyDefaultMigratesButNewExplicitLimitSurvives()throws Exception {
  File base=Files.createTempDirectory(app.getCacheDir().toPath(),"limit-migration-").toFile();Context isolated=new ContextWrapper(app){public File getNoBackupFilesDir(){return base;}};
  try{new IdeAgentSettings("http://127.0.0.1:1/v1","fixture-model","fixture-only",8192).save(isolated);File file=new File(base,"ide-agent-settings.json");JSONObject value=new JSONObject(new String(Files.readAllBytes(file.toPath()),java.nio.charset.StandardCharsets.UTF_8));assertEquals(8192,IdeAgentSettings.load(isolated).maxTokens);value.remove("outputLimitVersion");Files.write(file.toPath(),value.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));assertEquals(0,IdeAgentSettings.load(isolated).maxTokens);assertEquals("fixture-only",IdeAgentSettings.load(isolated).apiKey);}finally{IdeAgentMemoryDeviceTest.remove(base.toPath());}
 }
 private static JSONObject result(JSONObject body)throws Exception {JSONArray messages=body.getJSONArray("messages");for(int i=messages.length()-1;i>=0;i--){JSONObject message=messages.getJSONObject(i);if(message.optString("role").equals("tool"))return new JSONObject(message.getString("content"));}throw new AssertionError("No tool result");}
 private static JSONObject call(JSONObject args)throws Exception {return new JSONObject().put("tool_calls",new JSONArray().put(new JSONObject().put("id","call_"+UUID.randomUUID()).put("type","function").put("function",new JSONObject().put("name","subagent").put("arguments",args.toString()))));}
}
