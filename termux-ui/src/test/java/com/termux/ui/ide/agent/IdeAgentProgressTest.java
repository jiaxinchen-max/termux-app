package com.termux.ui.ide.agent;

import android.os.Looper;
import org.json.JSONObject;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.lang.reflect.Method;
import java.time.Duration;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeAgentProgressTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private IdeAgentClient client;
    @Before public void create()throws Exception {
        client=new IdeAgentClient(RuntimeEnvironment.getApplication(),temporary.newFolder("project"),true,new IdeAgentSettings("http://127.0.0.1:1/v1","fixture","fixture",0).withMode("plan"),temporary.newFolder("state"));client.running=true;
    }
    @After public void close(){client.close();Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));}
    private void event(String type,String... fields)throws Exception {JSONObject value=new JSONObject().put("type",type);for(int i=0;i<fields.length;i+=2)value.put(fields[i],fields[i+1]);Method m=IdeAgentClient.class.getDeclaredMethod("event",JSONObject.class);m.setAccessible(true);m.invoke(client,value);}
    private void activity(String phase)throws Exception {event("activity","phase",phase);}
    private void advance(int seconds){Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds));}
    @Test public void contextUsageAndCompletionAreVisibleWithoutAddingModelText()throws Exception {
        event("context_usage","tokens","14000","trigger","32768","window","131072","source","estimated");
        assertTrue(client.contextInfo().contains("14000"));assertTrue(client.contextInfo().contains("本地估算"));
        event("context_compaction","phase","start","text","正在整理会话上下文");assertTrue(client.status.contains("正在整理"));
        event("context_compaction","phase","complete","text","已整理：38000 → 14000");
        assertTrue(client.chatMessages().stream().anyMatch(m->m.text.contains("38000 → 14000")));
        assertTrue(client.running);
    }
    @Test public void manualCompactionUsesProtocolCommandAndDoesNotInventUserTurns()throws Exception {
        client.running=false;java.io.StringWriter output=new java.io.StringWriter();
        for(String name:new String[]{"ready","input"}){java.lang.reflect.Field f=IdeAgentClient.class.getDeclaredField(name);f.setAccessible(true);f.set(client,name.equals("ready")?Boolean.TRUE:new java.io.BufferedWriter(output));}
        int turns=client.store.load(client.conversationId).turns;client.compactContext();
        assertTrue(client.compacting());assertThrows(java.io.IOException.class,()->client.steer("draft"));
        assertTrue(output.toString().contains("compact"));assertFalse(output.toString().contains("prompt"));assertTrue(client.running);
        event("done");assertFalse(client.running);assertEquals(turns,client.store.load(client.conversationId).turns);
        assertFalse(client.chatMessages().stream().anyMatch(m->IdeAgentChat.USER.equals(m.role)));
    }
    @Test public void stoppingManualCompactionPreservesPriorTaskRecoveryState()throws Exception {
        client.running=false;
        for(String name:new String[]{"ready","input","lease"}){
            java.lang.reflect.Field field=IdeAgentClient.class.getDeclaredField(name);field.setAccessible(true);
            field.set(client,name.equals("ready")?Boolean.TRUE:name.equals("input")?new java.io.BufferedWriter(new java.io.StringWriter()):client.store.lease(client.conversationId));
        }
        client.compactContext();client.close();
        assertEquals("idle",client.store.load(client.conversationId).status);
        assertEquals(0,client.store.load(client.conversationId).turns);
    }
    @Test public void connectingAndConnectedCountOnlyTheirOwnWaitWithoutPersistingIt()throws Exception {
        activity("connecting");assertEquals("连接模型服务 · 0秒",client.status);String row=client.chatMessages().get(0).id;
        advance(2);assertEquals("连接模型服务 · 2秒",client.status);assertEquals(row,client.chatMessages().get(0).id);assertEquals(client.status,client.chatMessages().get(0).text);
        activity("connected");assertEquals("已连接，等待内容 · 0秒",client.status);advance(1);activity("connected");assertEquals("已连接，等待内容 · 1秒",client.status);
        assertFalse(client.transcript().contains("等待内容"));assertFalse(client.transcript().contains("连接模型服务"));
    }
    @Test public void thinkingCancelsWaitAndLateConnectionCannotReplaceContent()throws Exception {
        activity("connecting");activity("connected");event("thinking","text","正在分析图片");advance(3);activity("connected");
        assertEquals("正在思考",client.status);assertTrue(client.chatMessages().stream().anyMatch(m->m.text.equals("正在分析图片")));
        activity("connecting");assertEquals("连接模型服务 · 0秒",client.status);
    }
    @Test public void textCancelsWaitAndUnknownActivityDoesNotFallBackToWaiting()throws Exception {
        activity("connecting");activity("connected");event("text","text","Already received");activity("heartbeat");advance(2);
        assertEquals("正在输出",client.status);assertEquals("Already received",client.chatMessages().get(0).text);
    }
    @Test public void parallelCodePreviewsKeepGenerationStatusUntilTheToolStarts()throws Exception {
        activity("connecting");activity("connected");
        event("tool_code","id","a","tool","write","field","content","text","int a;");
        event("tool_code","id","b","tool","edit","field","newText","text","int b;");
        event("tool_code","id","a","tool","write","done","true");activity("tool_arguments");advance(2);
        assertEquals("正在生成代码",client.status);assertEquals(2,client.chatMessages().size());
        event("tool_start","tool","write");assertEquals("工具：write",client.status);advance(2);assertEquals("工具：write",client.status);
    }
    @Test public void approvalAndErrorsStopTheWaitingTimer()throws Exception {
        activity("connecting");event("approval","id","fixture","tool","write");advance(3);assertEquals("等待操作确认",client.status);
        client.approval=null;event("error","message","fixture error");advance(2);assertEquals("模型请求失败",client.status);
    }
    @Test public void completionAndCloseDoNotKeepRefreshingWaiting()throws Exception {
        activity("connecting");activity("connected");event("done");advance(3);assertEquals("就绪",client.status);assertFalse(client.running);
        client.running=true;activity("connecting");client.close();advance(2);assertEquals("已停止",client.status);
    }
    @Test public void toolExecutionReplacesAnEmptyWaitPlaceholder()throws Exception {
        activity("connecting");activity("connected");event("tool_start","tool","read");advance(2);
        assertEquals("工具：read",client.status);assertEquals("工具：read",client.chatMessages().get(0).text);
    }
}
