package com.termux.app;

import android.content.Context;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.ide.agent.*;
import com.termux.ui.ide.IdeSupervisor;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

/** Actual device SDK and filesystem; a loopback model keeps user services/credentials untouched. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentMemoryDeviceTest {
    private static final String KEY="fixture-secret-not-a-real-api-key";
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private Model fixture;
    @Test(timeout=120000) public void environmentGuideIsCreatedPreservedAndSentToModel()throws Exception {
        File base=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-environment-").toFile();File project=new File(base,"project");assertTrue(project.mkdir());
        File storage=new File(base,"private");List<IdeAgentClient> clients=new ArrayList<>();
        Files.write(new File(project,".termux-ide-linux.json").toPath(),"{\"version\":2,\"environment\":\"termux-native\",\"type\":\"java-console\"}".getBytes(StandardCharsets.UTF_8));
        for(String name:Arrays.asList("gradlew","settings.gradle","build.gradle"))Files.write(new File(project,name).toPath(),new byte[0]);
        com.termux.ui.ide.IdeToolchain tools=new com.termux.ui.ide.IdeToolchain(app);
        Map<String,String> actual=IdeAgentEnvironment.environment(app,project,tools);assertFalse(actual.containsKey("ANDROID_HOME"));assertFalse(actual.containsKey("ANDROID_SDK_ROOT"));assertFalse(actual.containsKey("IDE_AAPT2"));
        actual.put("UNRELATED_PRIVATE_VALUE","MUST_NOT_BE_DUMPED");assertFalse(IdeAgentEnvironment.snapshot(app,project,tools,actual).contains("MUST_NOT_BE_DUMPED"));
        try(Model model=new Model()){
            fixture=model;
            model.reply=request->{
                String user=lastUser(request),text=request.getJSONArray("messages").getJSONObject(0).getString("content");
                assertTrue("Platform guide missing",text.contains("Termux/Bionic"));assertTrue(text.contains("android.aapt2FromMavenOverride"));
                assertTrue(text.contains(tools.javaHome.getPath()));assertTrue(text.contains("ANDROID_HOME=<未设置>"));
                assertTrue(text.contains("java-console")||text.contains("Java · Gradle · CMD"));
                assertEquals("Guide must not be duplicated",1,text.split(java.util.regex.Pattern.quote("# Termux IDE 项目环境"),-1).length-1);
                if(user.equals("ENV_DEFAULT"))return answer("ENV_DEFAULT_OK");
                assertEquals("ENV_CUSTOM",user);assertTrue(text.contains("CUSTOM_BUILD_CONVENTIONS"));return answer("ENV_CUSTOM_OK");
            };
            IdeAgentSettings cfg=new IdeAgentSettings(model.url(),"fixture-model",KEY,1024);
            IdeAgentClient first=client(project,storage,cfg,false,clients);File instructions=new File(project,"AGENTS.md");
            assertEquals(IdeAgentEnvironment.guideText(app),new String(Files.readAllBytes(instructions.toPath()),StandardCharsets.UTF_8));
            turn(first,"ENV_DEFAULT","ENV_DEFAULT_OK");first.close();assertTrue(first.awaitClosed(12000));
            Files.delete(new File(project,"build.gradle").toPath());
            assertTrue(IdeAgentEnvironment.snapshot(app,project,tools,actual).contains("工程配置不完整"));
            byte[] custom="CUSTOM_BUILD_CONVENTIONS".getBytes(StandardCharsets.UTF_8);Files.write(instructions.toPath(),custom);
            IdeAgentClient second=client(project,storage,cfg,true,clients);assertArrayEquals(custom,Files.readAllBytes(instructions.toPath()));
            turn(second,"ENV_CUSTOM","ENV_CUSTOM_OK");assertArrayEquals(custom,Files.readAllBytes(instructions.toPath()));model.check();
        }finally{for(IdeAgentClient c:clients){c.close();c.awaitClosed(12000);}remove(base.toPath());}
    }
    @Test(timeout=120000) public void selectedModelAndToolsReachSdkAndSurviveResume()throws Exception {
        File base=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-choices-").toFile();File project=new File(base,"project");assertTrue(project.mkdir());
        File storage=new File(base,"private");List<IdeAgentClient> clients=new ArrayList<>();
        try(Model model=new Model()){
            fixture=model;
            model.reply=request->{
                String user=lastUser(request);JSONArray tools=request.optJSONArray("tools");Set<String> names=new HashSet<>();
                if(tools!=null)for(int i=0;i<tools.length();i++)names.add(tools.getJSONObject(i).getJSONObject("function").getString("name"));
                if(user.equals("MODEL_A")){
                    assertEquals("fixture-a",request.getString("model"));assertEquals(new HashSet<>(Arrays.asList("read","ls")),names);
                    if(toolResults(request)==0)return calls(call("write",new JSONObject().put("path","blocked.txt").put("content","must not exist")));
                    return answer("MODEL_A_OK");
                }
                assertEquals("MODEL_B",user);assertEquals("fixture-b",request.getString("model"));assertTrue(names.toString(),names.isEmpty());
                assertTrue(request.toString().contains("MODEL_A_OK"));return answer("MODEL_B_OK");
            };
            IdeAgentSettings cfg=new IdeAgentSettings(model.url(),"fixture-a",KEY,1024).withChoices(Arrays.asList("fixture-a","fixture-b"),Arrays.asList("read","ls"));
            IdeAgentClient first=client(project,storage,cfg,false,clients);turn(first,"MODEL_A","MODEL_A_OK");assertFalse(new File(project,"blocked.txt").exists());
            String id=first.conversationId;first.close();assertTrue(first.awaitClosed(12000));
            IdeAgentClient next=client(project,storage,cfg.withModel("fixture-b").withChoices(cfg.models,Collections.emptyList()),false,clients);
            assertEquals(id,next.conversationId);turn(next,"MODEL_B","MODEL_B_OK");assertFalse(new File(project,"blocked.txt").exists());model.check();
        }finally{for(IdeAgentClient c:clients){c.close();c.awaitClosed(12000);}remove(base.toPath());}
    }
    @Test(timeout=120000) public void interruptedCommandStopsAndCanResume()throws Exception {
        File base=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-interrupted-").toFile();
        File project=new File(base,"project");assertTrue(project.mkdir());File storage=new File(base,"private");
        IdeAgentClient first=null,second=null;CountDownLatch approved=new CountDownLatch(1);
        try(Model model=new Model()){
            fixture=model;
            model.reply=request->{
                String user=lastUser(request);
                if(user.equals("INTERRUPT"))return calls(call("bash",new JSONObject().put("command","sleep 20").put("timeout",30)));
                assertEquals("CONTINUE",user);assertTrue(request.toString().contains("INTERRUPT"));return answer("INTERRUPTION_RECOVERED");
            };
            IdeAgentSettings cfg=new IdeAgentSettings(model.url(),"fixture-model",KEY,1024);
            first=new IdeAgentClient(app,project,false,cfg,storage);IdeAgentClient owner=first;
            first.listen(new IdeAgentClient.Listener(){public void changed(){}public void finished(){}public void approval(JSONObject r){
                boolean safe=r.optString("tool").equals("bash")&&r.optJSONObject("input").optString("command").equals("sleep 20");owner.approve(r.optString("id"),safe);if(safe)approved.countDown();
            }});
            first.prompt("INTERRUPT");assertTrue(first.transcript(),approved.await(30,TimeUnit.SECONDS));SystemClock.sleep(500);String id=first.conversationId;
            java.lang.reflect.Field jobField=IdeAgentClient.class.getDeclaredField("job");jobField.setAccessible(true);File job=(File)jobField.get(first);
            first.close();assertTrue("Stop did not reap engine/command",first.awaitClosed(12000));
            assertTrue("Native supervisor did not confirm complete cleanup",IdeSupervisor.complete(job));assertFalse(IdeSupervisor.running(job));
            assertEquals("interrupted",first.store.load(id).status);
            second=new IdeAgentClient(app,project,false,cfg,storage);assertEquals(id,second.conversationId);assertTrue(second.status.contains("中断"));
            turn(second,"CONTINUE","INTERRUPTION_RECOVERED");assertEquals("idle",second.store.load(id).status);model.check();
        }finally{if(first!=null){first.close();first.awaitClosed(12000);}if(second!=null){second.close();second.awaitClosed(12000);}remove(base.toPath());}
    }
    @Test(timeout=240000) public void sdkRestoresContextAndSeparatesLongTermMemory()throws Exception {
        File base=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-durable-").toFile();
        File a=new File(base,"a"),b=new File(base,"b"),storage=new File(base,"private");assertTrue(a.mkdir());assertTrue(b.mkdir());
        Files.write(new File(a,"AGENTS.md").toPath(),"AGENTS_ROOT_MARKER".getBytes(StandardCharsets.UTF_8));
        assertTrue(new File(a,"child").mkdir());Files.write(new File(a,"child/AGENTS.md").toPath(),"AGENTS_CHILD_MARKER".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(a,"child/code.txt").toPath(),"before\n".getBytes(StandardCharsets.UTF_8));
        List<String> proofs=Collections.synchronizedList(new ArrayList<>());List<IdeAgentClient> clients=new ArrayList<>();
        try(Model server=new Model()) {
            fixture=server;
            IdeAgentSettings cfg=new IdeAgentSettings(server.url(),"fixture-model",KEY,1024);
            server.reply=request->{
                String user=lastUser(request),text=request.toString();int results=toolResults(request);
                if(user.equals("FIRST")){
                    assertTrue(text,text.contains("AGENTS_ROOT_MARKER"));
                    if(results==0)return calls(call("update_plan",new JSONObject().put("steps",new JSONArray().put(new JSONObject().put("step","保存记忆").put("status","in_progress")))),
                        call("memory",new JSONObject().put("scope","project").put("action","remember").put("text","PROJECT_FACT_X")),
                        call("memory",new JSONObject().put("scope","user").put("action","remember").put("text","USER_PREF_X")));
                    assertTrue(text.contains("PROJECT_FACT_X"));assertTrue(text.contains("USER_PREF_X"));
                    if(results==3)return calls(call("update_plan",new JSONObject().put("steps",new JSONArray().put(new JSONObject().put("step","保存记忆").put("status","completed")))));
                    return answer("FIRST_SAVED "+KEY);
                }
                if(user.equals("RESUME")){assertTrue(text.contains("FIRST_SAVED"));assertTrue(text.contains("PROJECT_FACT_X"));assertFalse(text.contains(KEY));proofs.add("model-context-restored");return answer("RESUME_OK");}
                if(user.equals("FRESH")){assertFalse(text.contains("FIRST_SAVED"));assertTrue(text.contains("PROJECT_FACT_X"));assertTrue(text.contains("USER_PREF_X"));proofs.add("fresh-chat-memory-retained");return answer("FRESH_OK");}
                if(user.equals("OTHER")){assertTrue(text.contains("USER_PREF_X"));assertFalse(text.contains("PROJECT_FACT_X"));assertFalse(text.contains("AGENTS_ROOT_MARKER"));proofs.add("project-isolation-user-preference-shared");return answer("OTHER_OK");}
                if(user.equals("NESTED")){
                    if(results<2)return calls(call("edit",new JSONObject().put("path","child/code.txt").put("oldText","before").put("newText","after")));
                    assertTrue(text.contains("AGENTS_CHILD_MARKER"));proofs.add("nested-instructions-before-edit");return answer("NESTED_OK");
                }
                throw new AssertionError("Unexpected fixture prompt "+user);
            };
            IdeAgentClient first=client(a,storage,cfg,false,clients);try{turn(first,"FIRST","FIRST_SAVED");}catch(Throwable error){server.check();throw error;}String id=first.conversationId;
            assertEquals("completed",first.plan().getJSONObject(0).getString("status"));first.close();assertTrue(first.awaitClosed(12000));
            IdeAgentClient restored=client(a,storage,cfg,false,clients);assertEquals(id,restored.conversationId);assertTrue(restored.transcript().contains("FIRST_SAVED"));assertFalse(restored.transcript().contains(KEY));
            assertEquals("completed",restored.plan().getJSONObject(0).getString("status"));turn(restored,"RESUME","RESUME_OK");turn(restored,"NESTED","NESTED_OK");
            assertEquals("after\n",new String(Files.readAllBytes(new File(a,"child/code.txt").toPath()),StandardCharsets.UTF_8));
            restored.close();assertTrue(restored.awaitClosed(12000));
            IdeAgentClient fresh=client(a,storage,cfg,true,clients);assertNotEquals(id,fresh.conversationId);assertEquals("",fresh.transcript());turn(fresh,"FRESH","FRESH_OK");fresh.close();assertTrue(fresh.awaitClosed(12000));
            IdeAgentClient other=client(b,storage,cfg,false,clients);turn(other,"OTHER","OTHER_OK");other.close();assertTrue(other.awaitClosed(12000));
            IdeAgentStore store=restored.store;
            try(java.util.stream.Stream<Path> paths=Files.walk(storage.toPath())){paths.filter(Files::isRegularFile).filter(p->!p.toString().endsWith("owner.lock")).forEach(p->{try{assertFalse(p.toString(),new String(Files.readAllBytes(p),StandardCharsets.UTF_8).contains(KEY));}catch(IOException e){throw new RuntimeException(e);}});}
            store.delete(id);assertTrue(store.memory(false).contains("PROJECT_FACT_X"));assertTrue(store.memory(true).contains("USER_PREF_X"));
            server.check();assertEquals(4,proofs.size());
            Files.write(new File(app.getExternalFilesDir(null),"ide-agent-memory-proof.json").toPath(),new JSONObject().put("checks",new JSONArray(proofs)).put("httpRequests",server.requests.get()).put("realServiceUsed",false).toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{for(IdeAgentClient c:clients){c.close();c.awaitClosed(12000);}remove(base.toPath());}
    }
    private IdeAgentClient client(File project,File storage,IdeAgentSettings cfg,boolean fresh,List<IdeAgentClient> values)throws Exception{IdeAgentClient c=new IdeAgentClient(app,project,fresh,cfg,storage);values.add(c);return c;}
    private void turn(IdeAgentClient client,String message,String expected)throws Exception {
        CountDownLatch done=new CountDownLatch(1);
        client.listen(new IdeAgentClient.Listener(){public void changed(){}public void finished(){done.countDown();}public void approval(JSONObject r){
            JSONObject in=r.optJSONObject("input");String tool=r.optString("tool");boolean safe=tool.equals("memory")&&in!=null&&Arrays.asList("PROJECT_FACT_X","USER_PREF_X").contains(in.optString("text"))
                ||tool.equals("edit")&&in!=null&&in.optString("path").equals("child/code.txt");client.approve(r.optString("id"),safe);
        }});
        client.prompt(message);long deadline=SystemClock.uptimeMillis()+45000;
        while(!done.await(100,TimeUnit.MILLISECONDS)&&!client.closed()&&SystemClock.uptimeMillis()<deadline){if(fixture!=null)fixture.check();}
        Files.write(new File(app.getExternalFilesDir(null),"ide-agent-memory-trace.log").toPath(),client.transcript().getBytes(StandardCharsets.UTF_8));
        assertFalse(client.transcript(),client.closed());assertFalse(client.transcript(),client.running);assertTrue(client.transcript(),client.transcript().contains(expected));
    }
    static String lastUser(JSONObject request)throws Exception{
        JSONArray m=request.getJSONArray("messages");for(int i=m.length()-1;i>=0;i--)if(m.getJSONObject(i).optString("role").equals("user")){
            Object content=m.getJSONObject(i).opt("content");if(content instanceof JSONArray){StringBuilder text=new StringBuilder();JSONArray a=(JSONArray)content;for(int j=0;j<a.length();j++)if(a.getJSONObject(j).optString("type").equals("text"))text.append(a.getJSONObject(j).optString("text"));return text.toString();}return String.valueOf(content);
        }return "";
    }
    private static int toolResults(JSONObject request)throws Exception{JSONArray m=request.getJSONArray("messages");int n=0;for(int i=m.length()-1;i>=0;i--){String role=m.getJSONObject(i).optString("role");if(role.equals("user"))break;if(role.equals("tool"))n++;}return n;}
    static JSONObject answer(String text)throws Exception{return new JSONObject().put("content",text);}
    private static JSONObject call(String name,JSONObject args)throws Exception{return new JSONObject().put("id","call_"+UUID.randomUUID()).put("type","function").put("function",new JSONObject().put("name",name).put("arguments",args.toString()));}
    private static JSONObject calls(JSONObject... calls)throws Exception{return new JSONObject().put("tool_calls",new JSONArray(Arrays.asList(calls)));}
    static void remove(Path path)throws IOException{if(Files.isDirectory(path,LinkOption.NOFOLLOW_LINKS))try(DirectoryStream<Path> stream=Files.newDirectoryStream(path)){for(Path p:stream)remove(p);}Files.deleteIfExists(path);}
    interface Reply{JSONObject respond(JSONObject request)throws Exception;}
    static final class Model implements AutoCloseable {
        final ServerSocket server=new ServerSocket(0,8,InetAddress.getByName("127.0.0.1"));
        volatile int tokenDelayMillis,toolArgumentChunkSize;volatile boolean streaming;volatile String streamField="content",finishReason="stop";volatile String[] streamFields;volatile java.util.function.BiConsumer<String,String> onStream;
        volatile Runnable onHeaders;volatile Reply reply;volatile Throwable failure;final AtomicInteger requests=new AtomicInteger();volatile boolean closed;
        Model()throws Exception{Thread t=new Thread(this::loop,"agent-model-fixture");t.setDaemon(true);t.start();}
        String url(){return "http://127.0.0.1:"+server.getLocalPort()+"/v1";}
        void loop(){while(!closed)try(Socket socket=server.accept()){
            socket.setSoTimeout(30000);InputStream in=socket.getInputStream();ByteArrayOutputStream header=new ByteArrayOutputStream();int value;
            while((value=in.read())!=-1){header.write(value);byte[] bytes=header.toByteArray();int n=bytes.length;if(n>=4&&bytes[n-4]==13&&bytes[n-3]==10&&bytes[n-2]==13&&bytes[n-1]==10)break;if(n>32768)throw new IOException("Header too large");}
            String h=header.toString("UTF-8");
            if(h.startsWith("GET ")){byte[] metadata="{\"data\":[{\"id\":\"fixture-model\",\"context_length\":131072}]}".getBytes(StandardCharsets.UTF_8);OutputStream meta=socket.getOutputStream();meta.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "+metadata.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));meta.write(metadata);meta.flush();continue;}
            int length=-1;for(String line:h.split("\r\n"))if(line.toLowerCase(Locale.ROOT).startsWith("content-length:"))length=Integer.parseInt(line.substring(15).trim());
            if(length<0||length>2*1024*1024)throw new IOException("Invalid request length");byte[] body=new byte[length];new DataInputStream(in).readFully(body);requests.incrementAndGet();
            JSONObject delta=reply.respond(new JSONObject(new String(body,StandardCharsets.UTF_8)));boolean tools=delta.has("tool_calls");delta.put("role","assistant");
            if(tools){JSONArray a=delta.getJSONArray("tool_calls");for(int i=0;i<a.length();i++)a.getJSONObject(i).put("index",i);}
            JSONObject chunk=new JSONObject().put("id","fixture").put("object","chat.completion.chunk").put("created",1).put("model","fixture-model");
            String data="data: "+new JSONObject(chunk.toString()).put("choices",new JSONArray().put(new JSONObject().put("index",0).put("delta",delta).put("finish_reason",JSONObject.NULL)))+"\n\n";
            data+="data: "+new JSONObject(chunk.toString()).put("choices",new JSONArray().put(new JSONObject().put("index",0).put("delta",new JSONObject()).put("finish_reason",tools?"tool_calls":finishReason)))+"\n\ndata: [DONE]\n\n";
            OutputStream out=socket.getOutputStream();
            if(tools&&toolArgumentChunkSize>0){
                out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));out.flush();streaming=true;if(onHeaders!=null)onHeaders.run();
                JSONArray calls=delta.getJSONArray("tool_calls");for(int c=0;c<calls.length();c++){
                    JSONObject call=calls.getJSONObject(c),function=call.getJSONObject("function");String arguments=function.getString("arguments");
                    for(int i=0;i<arguments.length();i+=toolArgumentChunkSize){
                        JSONObject part=new JSONObject().put("index",c).put("function",new JSONObject().put("arguments",arguments.substring(i,Math.min(arguments.length(),i+toolArgumentChunkSize))));
                        if(i==0){part.put("id",call.getString("id")).put("type","function");part.getJSONObject("function").put("name",function.getString("name"));}
                        JSONObject update=new JSONObject().put("tool_calls",new JSONArray().put(part));
                        out.write(("data: "+new JSONObject(chunk.toString()).put("choices",new JSONArray().put(new JSONObject().put("index",0).put("delta",update).put("finish_reason",JSONObject.NULL)))+"\n\n").getBytes(StandardCharsets.UTF_8));out.flush();
                        if(onStream!=null)onStream.accept("tool_arguments",arguments.substring(0,Math.min(arguments.length(),i+toolArgumentChunkSize)));if(tokenDelayMillis>0)Thread.sleep(tokenDelayMillis);
                    }
                }
                out.write(("data: "+new JSONObject(chunk.toString()).put("choices",new JSONArray().put(new JSONObject().put("index",0).put("delta",new JSONObject()).put("finish_reason","tool_calls")))+"\n\ndata: [DONE]\n\n").getBytes(StandardCharsets.UTF_8));out.flush();streaming=false;
            }else if(tokenDelayMillis>0&&!tools){
                out.write("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));out.flush();streaming=true;if(onHeaders!=null)onHeaders.run();
                for(String field:streamFields==null?new String[]{streamField}:streamFields){String text=delta.optString(field);
                for(int i=0;i<text.length();i++){
                    JSONObject part=new JSONObject().put(field,text.substring(i,i+1));if(i==0)part.put("role","assistant");
                    out.write(("data: "+new JSONObject(chunk.toString()).put("choices",new JSONArray().put(new JSONObject().put("index",0).put("delta",part).put("finish_reason",JSONObject.NULL)))+"\n\n").getBytes(StandardCharsets.UTF_8));out.flush();if(onStream!=null)onStream.accept(field,text.substring(0,i+1));Thread.sleep(tokenDelayMillis);
                }}
                out.write(("data: "+new JSONObject(chunk.toString()).put("choices",new JSONArray().put(new JSONObject().put("index",0).put("delta",new JSONObject()).put("finish_reason",finishReason)))+"\n\ndata: [DONE]\n\n").getBytes(StandardCharsets.UTF_8));out.flush();streaming=false;
            }else{
                byte[] response=data.getBytes(StandardCharsets.UTF_8);out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nContent-Length: "+response.length+"\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));out.write(response);out.flush();
            }
        }catch(Throwable error){if(!closed){failure=error;try{server.close();}catch(IOException ignored){}break;}}}
        void check(){if(failure!=null)throw new AssertionError("Fixture failed",failure);}
        @Override public void close()throws IOException{closed=true;server.close();}
    }
}
