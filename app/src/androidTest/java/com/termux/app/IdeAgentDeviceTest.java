package com.termux.app;

import android.content.Context;
import android.os.SystemClock;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import androidx.test.core.app.ActivityScenario;
import com.termux.ui.activity.IdeWorkspaceActivity;
import com.termux.ui.R;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.ide.IdeSupervisor;
import com.termux.ui.ide.IdeToolchain;
import com.termux.ui.ide.IdeCodeEditor;
import com.termux.ui.ide.IdeEditorSession;
import com.termux.ui.activity.IdeActivity;
import android.widget.EditText;
import java.lang.reflect.*;
import java.util.concurrent.atomic.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import com.termux.ui.platform.IdePreference;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.ide.agent.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeAgentDeviceTest {
    @org.junit.Rule public final IdeAgentUiStateRule uiState=new IdeAgentUiStateRule();
    private final Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test public void clearOnlyExplicitTestConfiguration() throws Exception {
        String expected=InstrumentationRegistry.getArguments().getString("agentTestEndpoint");
        Assume.assumeTrue("Requires an explicit test endpoint to clear",expected!=null);
        IdeAgentSettings current=IdeAgentSettings.load(context);
        if(current.configured())assertEquals("Refusing to clear another user's service",expected,current.baseUrl);
        Files.deleteIfExists(new File(context.getNoBackupFilesDir(),"ide-agent-settings.json").toPath());
        IdeAgentSettings empty=IdeAgentSettings.load(context);
        assertFalse(empty.configured());assertEquals("",empty.baseUrl);assertEquals("",empty.model);assertEquals("",empty.apiKey);
        assertFalse(new File(context.getNoBackupFilesDir(),"ide-agent-settings.json").exists());
    }
    @Test(timeout=60000) public void unconfiguredPanelRequestsUserService() throws Exception {
        Assume.assumeFalse("Preserve an existing user's service",IdeAgentSettings.load(context).configured());
        SharedPreferences prefs=context.getSharedPreferences("termux_ide",0);Map<String,?> before=new HashMap<>(prefs.getAll());
        boolean enabled=IdePreference.isEnabled(context);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        File project=workspace.project("AgentSetup-"+UUID.randomUUID());assertTrue(project.mkdirs());workspace.markCreated(project);
        try {
            IdePreference.setEnabled(context,true);prefs.edit().putString("workspace_shortcuts","FILES,AGENT").apply();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(context,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))) {
                AtomicBoolean opened=new AtomicBoolean();long deadline=SystemClock.uptimeMillis()+10000;
                while(!opened.get()&&SystemClock.uptimeMillis()<deadline){scenario.onActivity(a->{View icon=description(a.getWindow().getDecorView(),"Agent");if(icon!=null){icon.performClick();opened.set(true);}});SystemClock.sleep(100);}
                assertTrue(opened.get());
                scenario.onActivity(a->{((EditText)a.findViewById(R.id.ide_agent_prompt)).setText("未配置服务时，不应发送此请求");a.findViewById(R.id.ide_agent_send).performClick();});
                assertFalse(IdeAgentSettings.load(context).configured());
                scenario.onActivity(a->{try{
                    Field f=IdeActivity.class.getDeclaredField("session");f.setAccessible(true);assertFalse(((IdeEditorSession)f.get(a)).agents.running());
                    Field settings=IdeActivity.class.getDeclaredField("settingsDialog");settings.setAccessible(true);
                    androidx.appcompat.app.AlertDialog dialog=(androidx.appcompat.app.AlertDialog)settings.get(a);assertNotNull(dialog);assertTrue(dialog.isShowing());
                    for(int id:new int[]{R.id.ide_agent_url_input,R.id.ide_agent_model_input,R.id.ide_agent_key_input})
                        assertEquals("",((EditText)dialog.findViewById(id)).getText().toString());
                    dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).performClick();
                }catch(Exception e){throw new RuntimeException(e);}});
            }
        }finally {
            IdePreference.setEnabled(context,enabled);SharedPreferences.Editor edit=prefs.edit().clear();
            for(Map.Entry<String,?> e:before.entrySet()){Object v=e.getValue();String k=e.getKey();if(v instanceof String)edit.putString(k,(String)v);else if(v instanceof Boolean)edit.putBoolean(k,(Boolean)v);else if(v instanceof Integer)edit.putInt(k,(Integer)v);else if(v instanceof Long)edit.putLong(k,(Long)v);else if(v instanceof Float)edit.putFloat(k,(Float)v);else if(v instanceof Set)edit.putStringSet(k,(Set<String>)v);}
            edit.commit();workspace.deleteTree(project);
        }
    }
    @Test(timeout=60000) public void filePolicyRejectsEscapesAndCredentials() throws Exception {
        IdeAgentRuntime runtime=new IdeAgentRuntime(context);runtime.prepare(line->{});
        File script=new File(context.getCacheDir(),"ide-agent-policy-test.mjs");
        try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("ide-agent-policy.mjs")){
            Files.copy(in,script.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        File job=new File(context.getCacheDir(),"agent-policy-job-"+UUID.randomUUID());Process process=null;
        try {
            IdeToolchain tools=new IdeToolchain(context);
            ProcessBuilder builder=new ProcessBuilder(IdeSupervisor.command(context,job,Arrays.asList(new File(tools.prefix,"bin/node").getPath(),script.getPath(),new File(runtime.root,"policy.mjs").getPath()))).redirectErrorStream(true);
            builder.environment().clear();builder.environment().putAll(tools.environment(context));process=builder.start();process.getOutputStream().close();
            assertTrue(process.waitFor(30,TimeUnit.SECONDS));ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[4096];
            for(int n;(n=process.getInputStream().read(buffer))!=-1;)out.write(buffer,0,n);
            String result=out.toString("UTF-8");assertEquals(result,0,process.exitValue());assertTrue(result,result.contains("POLICY_OK"));
        } finally { IdeSupervisor.stop(job);if(process!=null&&process.isAlive())process.destroyForcibly().waitFor();script.delete();runtime.cancel(); }
    }
    @Test(timeout=180000) public void panelLivesInWorkspaceAndSurvivesRotation() throws Exception {
        Assume.assumeTrue("Requires a user-provided test service",IdeAgentSettings.load(context).configured());
        SharedPreferences prefs=context.getSharedPreferences("termux_ide",0);Map<String,?> before=new HashMap<>(prefs.getAll());
        boolean enabled=IdePreference.isEnabled(context);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        File project=workspace.project("AgentUi-"+UUID.randomUUID());assertTrue(project.mkdirs());
        File source = new File(project,"input.txt");workspace.write(source,"value=41\n");workspace.markCreated(project);
        try {
            IdePreference.setEnabled(context,true);
            prefs.edit().putString("workspace_shortcuts","FILES,AGENT").putBoolean("workspace_sidebar_pinned",true).apply();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(context,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))) {
                scenario.onActivity(a->{try{Method open=IdeActivity.class.getDeclaredMethod("openFile",File.class,String.class,String.class);open.setAccessible(true);open.invoke(a,source,null,null);}catch(Exception e){throw new RuntimeException(e);}});
                long deadline=SystemClock.uptimeMillis()+10000;java.util.concurrent.atomic.AtomicBoolean opened=new java.util.concurrent.atomic.AtomicBoolean();
                while(!opened.get()&&SystemClock.uptimeMillis()<deadline){scenario.onActivity(a->{View icon=description(a.getWindow().getDecorView(),"Agent");if(icon!=null&&a.findViewById(R.id.ide_workspace_editor)!=null){icon.performClick();opened.set(true);}});SystemClock.sleep(100);}
                assertTrue("Agent rail entry missing",opened.get());
                scenario.onActivity(a->{assertNotNull(a.findViewById(R.id.ide_agent_panel));assertTrue(a.findViewById(R.id.ide_agent_panel).isShown());});
                scenario.onActivity(a->{((EditText)a.findViewById(R.id.ide_agent_prompt)).setText("受控 UI 测试：先 read 读取相对路径 input.txt，再用 edit 将 value=41 改为 value=42。不要用 bash 写入，不操作其他文件，不执行命令。完成只回复 UI_AGENT_OK。");a.findViewById(R.id.ide_agent_send).performClick();});
                AtomicBoolean locked=new AtomicBoolean(),complete=new AtomicBoolean();AtomicReference<IdeAgentClient> owner=new AtomicReference<>();
                deadline=SystemClock.uptimeMillis()+120000;
                while(!complete.get()&&SystemClock.uptimeMillis()<deadline){
                    scenario.onActivity(a->{try{
                        Field field=IdeActivity.class.getDeclaredField("session");field.setAccessible(true);IdeEditorSession current=(IdeEditorSession)field.get(a);owner.set(current.agents.current());
                        IdeCodeEditor editor=a.findViewById(R.id.ide_workspace_editor);
                        if(current.agents!=null&&current.agents.running()&&(editor==null||!editor.isEditable()))locked.set(true);
                        if(current.agents!=null&&!current.agents.running()&&current.agents.current().transcript().contains("UI_AGENT_OK")&&(editor==null||editor.isEditable())&&new String(java.nio.file.Files.readAllBytes(source.toPath()),java.nio.charset.StandardCharsets.UTF_8).equals("value=42\n"))complete.set(true);
                    }catch(Exception e){throw new RuntimeException(e);}});
                    IdeAgentClient client=owner.get();JSONObject request=client==null?null:client.approval;
                    if(request!=null){
                        assertEquals("edit",request.getString("tool"));assertEquals(source.getCanonicalFile(),new File(project,request.getJSONObject("input").getString("path")).getCanonicalFile());
                        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                        onView(withText(context.getString(R.string.ide_agent_allow))).perform(click());
                    }
                    if(client!=null&&client.closed())fail("Agent UI run failed; inspect model log");
                    SystemClock.sleep(100);
                }
                assertTrue("Editor was not locked while agent ran",locked.get());assertTrue("Agent result was not refreshed in the open editor",complete.get());
                scenario.recreate();
                scenario.onActivity(a->{assertNotNull(a.findViewById(R.id.ide_agent_panel));assertTrue(a.findViewById(R.id.ide_agent_panel).isShown());});
                android.graphics.Bitmap shot=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();assertNotNull(shot);
                try(OutputStream out=new FileOutputStream(new File(context.getExternalFilesDir(null),"ide-agent-panel.png"))){shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{shot.recycle();}
            }
        } finally {
            IdePreference.setEnabled(context,enabled);SharedPreferences.Editor edit=prefs.edit().clear();
            for(Map.Entry<String,?> e:before.entrySet()){Object v=e.getValue();String k=e.getKey();if(v instanceof String)edit.putString(k,(String)v);else if(v instanceof Boolean)edit.putBoolean(k,(Boolean)v);else if(v instanceof Integer)edit.putInt(k,(Integer)v);else if(v instanceof Long)edit.putLong(k,(Long)v);else if(v instanceof Float)edit.putFloat(k,(Float)v);else if(v instanceof Set)edit.putStringSet(k,(Set<String>)v);}
            edit.commit();workspace.deleteTree(project);
        }
    }
    private static View description(View view,String value){
        if(view.getContentDescription()!=null&&value.contentEquals(view.getContentDescription()))return view;
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View result=description(group.getChildAt(i),value);if(result!=null)return result;}}
        return null;
    }
    @Test public void importProvidedConfiguration() throws Exception {
        File source=new File(context.getExternalFilesDir(null),"ide-agent-setup.json");
        Assume.assumeTrue("Requires a user-provided temporary setup file",source.isFile());
        try {
            JSONObject json=new JSONObject(new String(Files.readAllBytes(source.toPath()),StandardCharsets.UTF_8));
            IdeAgentSettings settings=new IdeAgentSettings(json.getString("baseUrl"),json.getString("model"),json.getString("apiKey"),json.getInt("maxTokens"));
            settings.save(context);
            assertEquals(settings.apiKey,IdeAgentSettings.load(context).apiKey);
            String stored=new String(Files.readAllBytes(new File(context.getNoBackupFilesDir(),"ide-agent-settings.json").toPath()),StandardCharsets.UTF_8);
            assertFalse("Credential must not be plaintext",stored.contains(settings.apiKey));
        } finally { assertTrue(source.delete()); }
    }
    @Test(timeout=900000) public void prepareOptionalRuntime() throws Exception {
        StringBuilder log=new StringBuilder();IdeAgentRuntime runtime=new IdeAgentRuntime(context);
        try {
            File engine=runtime.prepare(line->{synchronized(log){log.append(line).append('\n');if(log.length()>64000)log.delete(0,log.length()-48000);}});
            assertTrue(runtime.installed());assertTrue(new File(engine,"node_modules/@mariozechner/pi-coding-agent/dist/index.js").isFile());
        } finally {
            synchronized(log){Files.write(new File(context.getExternalFilesDir(null),"ide-agent-install.log").toPath(),log.toString().getBytes(StandardCharsets.UTF_8));}
            runtime.cancel();
        }
    }
    @Test(timeout=360000) public void realModelReadsEditsAndRunsFixture() throws Exception {
        Assume.assumeTrue("Requires a user-provided test service",IdeAgentSettings.load(context).configured());
        File project=new File(context.getCacheDir(),"ide-agent-check-"+UUID.randomUUID());assertTrue(project.mkdirs());
        File file=new File(project,"input.txt");Files.write(file.toPath(),"value=41\n".getBytes(StandardCharsets.UTF_8));
        CountDownLatch finished=new CountDownLatch(1);List<String> allowed=Collections.synchronizedList(new ArrayList<>());
        IdeAgentClient client=new IdeAgentClient(context,project);
        try {
            client.listen(new IdeAgentClient.Listener(){
                public void changed(){}
                public void finished(){finished.countDown();}
                public void approval(JSONObject request){
                    JSONObject input=request.optJSONObject("input");String tool=request.optString("tool");
                    boolean safe=input!=null&&((tool.equals("edit")||tool.equals("write"))&&input.optString("path").equals("input.txt")
                        ||tool.equals("bash")&&input.optString("command").equals("cat input.txt"));
                    if(safe)allowed.add(tool);client.approve(request.optString("id"),safe);
                }
            });
            client.prompt("这是一个受控集成测试。必须先调用 read 读取相对路径 input.txt；然后调用 edit（不要用 bash 写文件）将 value=41 改成 value=42；最后调用 bash 执行且仅执行命令 cat input.txt 验证修改。不要操作其他路径，不要用其他命令。完成后只回复 AGENT_TEST_PASSED。");
            long deadline=SystemClock.uptimeMillis()+300000;
            while(!finished.await(1,TimeUnit.SECONDS)&&!client.closed()&&SystemClock.uptimeMillis()<deadline){}
            String transcript=client.transcript();
            Files.write(new File(context.getExternalFilesDir(null),"ide-agent-model-test.log").toPath(),transcript.getBytes(StandardCharsets.UTF_8));
            assertFalse("Agent failed; inspect redacted device log",client.closed());
            assertEquals("value=42\n",new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
            assertTrue("Expected a confirmed edit",allowed.contains("edit"));assertTrue("Expected a confirmed command",allowed.contains("bash"));
            assertTrue("Expected verified model completion",transcript.contains("AGENT_TEST_PASSED"));
        } finally {
            client.listen(null);client.close();file.delete();project.delete();
        }
    }
}
