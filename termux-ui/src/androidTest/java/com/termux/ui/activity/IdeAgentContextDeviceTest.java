package com.termux.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.ide.agent.IdeAgentClient;
import com.termux.ui.ide.agent.IdeAgentConnections;
import com.termux.ui.ide.agent.IdeAgentSettings;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.action.ViewActions.click;
import static org.hamcrest.Matchers.hasToString;
import static org.junit.Assert.*;

/** Production controls in the isolated library test APK; no user connections are changed. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentContextDeviceTest {
    @Test public void settingsUsageAndManualContextActionWorkOnDevice() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File directory=new File(context.getCacheDir(),"agent-context-ui-"+UUID.randomUUID());
        assertTrue(directory.mkdirs());
        StringWriter commands=new StringWriter();
        IdeAgentClient[] client={null};IdeAgentPanel[] panel={null};IdeImeController[] ime={null};
        try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
            scenario.onActivity(activity->{
                try{
                    activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
                    FrameLayout root=new FrameLayout(activity);activity.setContentView(root);
                    client[0]=new IdeAgentClient(activity,new File(directory,"project"),true,
                        new IdeAgentSettings("http://127.0.0.1:1/v1","context-test","test-key",0).withMode("plan"),new File(directory,"state"));
                    set(client[0],"ready",true);set(client[0],"input",new BufferedWriter(commands));
                    ime[0]=new IdeImeController(activity,root,focus->null);
                    panel[0]=new IdeAgentPanel(activity,new IdeAgentPanel.Host(){
                        public IdeAgentClient client(boolean fresh){return client[0];}
                        public IdeAgentClient resume(String id){return client[0];}
                        public void beforeSend(Runnable send){send.run();}
                        public IdeAgentKeysBar keyboard(EditText input,java.util.function.BooleanSupplier visible,java.util.function.Predicate<String> navigate){return new IdeAgentKeysBar(activity,root,input,visible,ime[0],navigate);}
                        public void runningChanged(){} public void finished(){} public String selection(){return "";}
                    },()->{});
                    root.addView(panel[0],new FrameLayout.LayoutParams(-1,-1));
                    event(client[0],new JSONObject().put("type","context_usage").put("tokens",14000).put("trigger",32768).put("window",131072).put("source","estimated").put("windowSource","cached"));
                }catch(Exception error){throw new RuntimeException(error);}
            });
            long deadline=android.os.SystemClock.uptimeMillis()+5000;
            AtomicBoolean accessible=new AtomicBoolean();
            do{
                scenario.onActivity(activity->accessible.set(hasDescription(panel[0],"14000")));
                if(!accessible.get())Thread.sleep(30);
            }while(!accessible.get()&&android.os.SystemClock.uptimeMillis()<deadline);
            scenario.onActivity(activity->{
                try{
                    assertTrue("Context estimate must be accessible",hasDescription(panel[0],"14000"));
                    assertTrue("Cached metadata must be identified",hasDescription(panel[0],"最近验证缓存"));
                    Method menu=IdeAgentPanel.class.getDeclaredMethod("menu",View.class);menu.setAccessible(true);menu.invoke(panel[0],panel[0].findViewById(R.id.ide_agent_history));
                }catch(Exception error){throw new RuntimeException(error);}
            });
            onData(hasToString(context.getString(R.string.ide_agent_compact))).perform(click());
            awaitCommand(commands,"compact",1);
            assertTrue(commands.toString(),commands.toString().contains("\"type\":\"compact\""));
            assertFalse(commands.toString().contains("\"type\":\"prompt\""));
            scenario.onActivity(activity->{
                try{
                    event(client[0],new JSONObject().put("type","context_usage").put("tokens",14000).put("trigger",702258).put("window",1048576).put("source","estimated").put("windowSource","detected"));
                    assertTrue(client[0].contextInfo().contains("模型接口"));
                    event(client[0],new JSONObject().put("type","activity").put("phase","thinking"));
                    event(client[0],new JSONObject().put("type","context_compaction").put("phase","start").put("text","正在整理会话上下文"));
                }catch(Exception error){throw new RuntimeException(error);}
            });
            awaitTranscriptText(scenario,panel,"正在整理会话上下文");
            scenario.onActivity(activity->assertFalse("The body must not retain the generic thinking placeholder",hasText(panel[0].findViewById(R.id.ide_agent_transcript),"正在思考")));
            screenshot(context,"context-progress-ui.png");
            scenario.onActivity(activity->{
                try{
                    event(client[0],new JSONObject().put("type","context_compaction").put("phase","progress").put("text","已保存整理进度"));
                    event(client[0],new JSONObject().put("type","context_compaction").put("phase","recovering").put("text","正在恢复整理：缩小分块，剩余 4 次"));
                }catch(Exception error){throw new RuntimeException(error);}
            });
            awaitTranscriptText(scenario,panel,"正在恢复整理：缩小分块，剩余 4 次");
            scenario.onActivity(activity->{
                assertFalse(client[0].transcript().contains("已保存整理进度"));
                assertFalse(client[0].transcript().contains("正在恢复整理"));
                assertFalse(hasText(panel[0].findViewById(R.id.ide_agent_transcript),"正在整理会话上下文"));
            });
            screenshot(context,"context-incremental-ui.png");
            scenario.onActivity(activity->{
                try{
                    event(client[0],new JSONObject().put("type","context_compaction").put("phase","complete").put("text","会话上下文已整理：约 38000 → 14000 token"));
                    event(client[0],new JSONObject().put("type","done"));
                    assertFalse(client[0].running);assertEquals(0,client[0].store.load(client[0].conversationId).turns);
                }catch(Exception error){throw new RuntimeException(error);}
            });
            awaitTranscriptText(scenario,panel,"会话上下文已整理：约 38000 → 14000 token");
            scenario.onActivity(activity->assertFalse(hasText(panel[0].findViewById(R.id.ide_agent_transcript),"正在整理会话上下文")));
            screenshot(context,"context-ui.png");
            scenario.onActivity(activity->{
                try{
                    client[0].compactContext();
                }catch(Exception error){throw new RuntimeException(error);}
            });
            awaitCommand(commands,"compact",2);
            scenario.onActivity(activity->{
                try{
                    event(client[0],new JSONObject().put("type","context_compaction").put("phase","start").put("text","正在整理会话上下文"));
                    event(client[0],new JSONObject().put("type","context_compaction").put("phase","failed").put("text","上下文整理失败，原始记录已保留"));
                    event(client[0],new JSONObject().put("type","error").put("message","会话内容超过模型可用上下文，本轮未发送到模型"));
                    event(client[0],new JSONObject().put("type","done"));
                }catch(Exception error){throw new RuntimeException(error);}
            });
            awaitTranscriptText(scenario,panel,"本轮未发送到模型");
            scenario.onActivity(activity->{
                assertFalse(client[0].running);assertFalse(client[0].compacting());
                assertTrue(panel[0].findViewById(R.id.ide_agent_send).isEnabled());
                ((EditText)panel[0].findViewById(R.id.ide_agent_prompt)).setText("失败后继续当前任务");
                panel[0].findViewById(R.id.ide_agent_send).performClick();
                assertTrue(client[0].running);
            });
            awaitCommand(commands,"prompt",1);
            scenario.onActivity(activity->{
                assertTrue(commands.toString().contains("\"type\":\"context_config\""));
                assertFalse(commands.toString().contains("\"type\":\"steer\""));
                try{
                    event(client[0],new JSONObject().put("type","text").put("text","失败恢复后的回答"));
                    event(client[0],new JSONObject().put("type","done"));
                }catch(Exception error){throw new RuntimeException(error);}
            });
            awaitTranscriptText(scenario,panel,"失败恢复后的回答");
            screenshot(context,"context-recovery-ui.png");
            scenario.onActivity(activity->{
                AtomicBoolean saved=new AtomicBoolean();AlertDialog dialog=IdeAgentSettingsDialog.edit(activity,null,()->saved.set(true));assertNotNull(dialog);
                assertEquals("131072",((EditText)dialog.findViewById(R.id.ide_agent_context_window)).getText().toString());
                assertEquals("",((EditText)dialog.findViewById(R.id.ide_agent_context_trigger)).getText().toString());
                assertNotNull(dialog.findViewById(R.id.ide_agent_context_trigger).getTooltipText());
                assertEquals(activity.getString(R.string.ide_agent_context_window_hint),dialog.findViewById(R.id.ide_agent_context_window).getTooltipText().toString());
                dialog.dismiss();assertFalse(saved.get());
            });
        }finally{if(panel[0]!=null)panel[0].detach();if(ime[0]!=null)ime[0].close();if(client[0]!=null)client[0].close();delete(directory);}
    }
    @Test public void automaticThresholdPersistsWithMillionTokenWindow() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertEquals("Isolate settings from the installed application", "com.termux.ui.test",context.getPackageName());
        String name="context-policy-"+UUID.randomUUID();String[] id={null};
        try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
            for(int threshold:new int[]{-1,0,32768,-1})scenario.onActivity(activity->{
                try{
                    activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
                    IdeAgentConnections.Entry entry=id[0]==null?null:IdeAgentConnections.load(context).find(id[0]);
                    AtomicBoolean saved=new AtomicBoolean();
                    AlertDialog dialog=IdeAgentSettingsDialog.edit(activity,entry,()->saved.set(true));assertNotNull(dialog);
                    if(entry==null){
                        ((EditText)dialog.findViewById(R.id.ui_agent_connection_name)).setText(name);
                        ((EditText)dialog.findViewById(R.id.ide_agent_url_input)).setText("http://127.0.0.1:1/v1");
                        ((EditText)dialog.findViewById(R.id.ide_agent_key_input)).setText("isolated-context-test-key");
                        ((EditText)dialog.findViewById(R.id.ide_agent_model_input)).setText("context-test");
                    }else assertEquals(entry.settings.contextTriggerTokens<0?"":Integer.toString(entry.settings.contextTriggerTokens),((EditText)dialog.findViewById(R.id.ide_agent_context_trigger)).getText().toString());
                    ((EditText)dialog.findViewById(R.id.ide_agent_context_window)).setText("1000000");
                    ((EditText)dialog.findViewById(R.id.ide_agent_context_trigger)).setText(threshold<0?"":Integer.toString(threshold));
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                    assertTrue("Settings dialog must accept the threshold",saved.get());
                    for(IdeAgentConnections.Entry candidate:IdeAgentConnections.load(context).entries)if(candidate.name.equals(name))id[0]=candidate.id;
                    assertNotNull(id[0]);IdeAgentSettings actual=IdeAgentConnections.load(context).find(id[0]).settings;
                    assertEquals(1000000,actual.contextWindow);assertEquals(threshold,actual.contextTriggerTokens);
                    assertEquals(threshold,actual.wire().getInt("contextTriggerTokens"));
                    assertEquals(0,actual.maxTokens);assertEquals(0,actual.taskTimeoutSeconds);
                    assertEquals(0,actual.apiTimeoutSeconds);assertEquals(0,actual.thinkingTimeoutSeconds);
                }catch(Exception error){throw new RuntimeException(error);}
            });
        }finally{if(id[0]!=null)IdeAgentConnections.remove(context,id[0]);}
    }
    private static void awaitTranscriptText(ActivityScenario<IdeActivity> scenario,IdeAgentPanel[] panel,String text)throws InterruptedException{
        AtomicBoolean found=new AtomicBoolean();long deadline=android.os.SystemClock.uptimeMillis()+5000;
        do{scenario.onActivity(activity->found.set(hasText(panel[0].findViewById(R.id.ide_agent_transcript),text)));if(!found.get())Thread.sleep(30);}
        while(!found.get()&&android.os.SystemClock.uptimeMillis()<deadline);
        assertTrue("Missing body text: "+text,found.get());
    }
    private static void awaitCommand(StringWriter commands,String type,int count)throws InterruptedException{
        String marker="\"type\":\""+type+"\"";long deadline=android.os.SystemClock.uptimeMillis()+10000;
        while(commands.toString().split(java.util.regex.Pattern.quote(marker),-1).length-1<count&&android.os.SystemClock.uptimeMillis()<deadline)Thread.sleep(30);
        assertTrue("Missing command "+type,commands.toString().split(java.util.regex.Pattern.quote(marker),-1).length-1>=count);
    }
    private static boolean hasText(View view,String text){if(view instanceof TextView&&((TextView)view).getText().toString().contains(text))return true;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(hasText(((ViewGroup)view).getChildAt(i),text))return true;return false;}
    private static void screenshot(Context context,String name)throws Exception{
        // View assertions can precede the frame presented by the compositor.
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        InstrumentationRegistry.getInstrumentation().getUiAutomation().waitForIdle(300,5000);
        Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        try(FileOutputStream stream=new FileOutputStream(new File(context.getCacheDir(),name))){assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,stream));}finally{bitmap.recycle();}
    }
    private static void set(Object value,String name,Object data)throws Exception{Field field=value.getClass().getDeclaredField(name);field.setAccessible(true);field.set(value,data);}
    private static void event(IdeAgentClient client,JSONObject value)throws Exception{Method method=IdeAgentClient.class.getDeclaredMethod("event",JSONObject.class);method.setAccessible(true);method.invoke(client,value);}
    private static boolean hasDescription(View view,String text){if(view.getContentDescription()!=null&&view.getContentDescription().toString().contains(text))return true;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(hasDescription(((ViewGroup)view).getChildAt(i),text))return true;return false;}
    private static void delete(File file){if(file.isDirectory()){File[] children=file.listFiles();if(children!=null)for(File child:children)delete(child);}file.delete();}
}
