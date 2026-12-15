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
public class IdeAgentRetryTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private IdeAgentClient client;
    @Before public void create()throws Exception {
        client=new IdeAgentClient(RuntimeEnvironment.getApplication(),temporary.newFolder("project"),true,new IdeAgentSettings("http://127.0.0.1:1/v1","fixture","fixture",0).withMode("plan"),temporary.newFolder("state"));client.running=true;
    }
    @After public void close(){client.close();advance(2);}
    private void event(String type,Object... fields)throws Exception {JSONObject value=new JSONObject().put("type",type);for(int i=0;i<fields.length;i+=2)value.put((String)fields[i],fields[i+1]);Method m=IdeAgentClient.class.getDeclaredMethod("event",JSONObject.class);m.setAccessible(true);m.invoke(client,value);}
    private void request(String id,int attempt)throws Exception {event("request_state","phase","attempt","request_id",id,"attempt",attempt);event("activity","phase","connecting","request_id",id,"attempt",attempt);}
    private void retry(String id,int attempt)throws Exception {event("request_state","phase","waiting","request_id",id,"attempt",attempt,"retry",attempt+1,"delay_ms",4000,"reason","模型服务暂不可用（HTTP 503）");}
    private void advance(int seconds){Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds));}
    private String visible(){StringBuilder text=new StringBuilder();for(IdeAgentChat.Message m:client.chatMessages())text.append(m.text);return text.toString();}
    @Test public void correctionResetsOnlyFailedOutputAndExhaustionRemainsPausedAfterDone()throws Exception {
        event("text","text","completed earlier response");request("a",0);event("thinking","text","repeated logic","request_id","a","attempt",0);
        event("request_state","phase","correcting","request_id","a","attempt",0,"reason","正在自动纠偏（1/1）");
        event("request_state","phase","attempt","request_id","a","attempt",1,"correction",1);event("activity","phase","connecting","request_id","a","attempt",1);
        assertTrue(client.status.contains("自动纠偏"));assertTrue(visible().contains("completed earlier response"));assertFalse(visible().contains("repeated logic"));
        event("request_state","phase","paused","request_id","a","attempt",1,"reason","思考时限再次用尽，工程进度已保留");
        event("error","message","思考时限再次用尽，工程进度已保留","request_id","a","attempt",1);event("message_complete","request_id","a","attempt",1);event("done");advance(5);
        assertFalse(client.running);assertTrue(client.status.startsWith("已暂停"));assertTrue(client.status.contains("工程进度已保留"));
        event("request_state","phase","correcting","request_id","a","attempt",0,"reason","stale");assertFalse(client.status.contains("stale"));
    }
    @Test public void countdownKeepsTurnRunningAndDoesNotPersistTransientFailure()throws Exception {
        request("a",0);String row=client.chatMessages().get(0).id;retry("a",0);
        assertTrue(client.running);assertTrue(client.status.contains("第 1 次重试"));assertTrue(client.status.contains("4 秒后"));
        advance(1);assertTrue(client.status.contains("3 秒后"));assertEquals(row,client.chatMessages().get(0).id);assertFalse(client.transcript().contains("重试"));
        request("a",1);event("text","text","恢复成功","request_id","a","attempt",1);event("message_complete","request_id","a","attempt",1);event("done");advance(5);
        assertEquals("就绪",client.status);assertFalse(client.running);assertEquals("恢复成功",visible());
    }
    @Test public void newAttemptReplacesPartialTableAndCodeButPreservesPreviousToolResults()throws Exception {
        event("tool_end","tool","read","text","PREVIOUS_TOOL_RESULT");request("a",0);
        event("text","text","| old table |","request_id","a","attempt",0);
        event("tool_code","id","old","tool","edit","field","newText","text","OLD_CODE","request_id","a","attempt",0);
        retry("a",0);request("a",1);
        event("text","text","| new table |","request_id","a","attempt",1);
        assertTrue(visible().contains("PREVIOUS_TOOL_RESULT"));assertTrue(visible().contains("new table"));assertFalse(visible().contains("old table"));assertFalse(visible().contains("OLD_CODE"));
        assertFalse(client.transcript().contains("old table"));assertTrue(client.transcript().contains("new table"));
    }
    @Test public void staleAttemptEventsCannotOverrideRecoveredOutput()throws Exception {
        request("a",0);retry("a",0);request("a",1);event("text","text","CURRENT","request_id","a","attempt",1);
        retry("a",0);event("activity","phase","connected","request_id","a","attempt",0);event("tool_code","id","old","tool","write","field","content","text","STALE","request_id","a","attempt",0);advance(5);
        assertEquals("正在输出",client.status);assertEquals("CURRENT",visible());
    }
    @Test public void retiredRequestCannotRestartAfterNextRequestOrCompletion()throws Exception {
        request("a",0);event("text","text","FIRST","request_id","a","attempt",0);event("message_complete","request_id","a","attempt",0);
        request("b",0);request("a",1);retry("a",1);event("text","text","SECOND","request_id","b","attempt",0);event("message_complete","request_id","b","attempt",0);retry("b",0);event("done");advance(5);
        assertEquals("就绪",client.status);assertTrue(visible().contains("FIRST"));assertTrue(visible().contains("SECOND"));
    }
    @Test public void closeCancelsRetryClockAndIgnoresLateStates()throws Exception {
        request("a",0);retry("a",0);client.close();advance(5);request("a",1);retry("a",1);assertEquals("已停止",client.status);assertFalse(client.running);
    }
    @Test public void terminalFailureStopsCountdownAndKeepsActualReason()throws Exception {
        request("a",0);retry("a",0);request("a",1);event("error","message","401 unauthorized","request_id","a","attempt",1);event("message_complete","request_id","a","attempt",1);event("done");advance(5);
        assertTrue(client.status.startsWith("未完成"));assertTrue(visible().contains("401 unauthorized"));assertFalse(client.status.contains("秒后"));
    }
    @Test public void taskDeadlineCancelsBackoffThroughTheExistingClosePath()throws Exception {
        request("a",0);retry("a",0);java.lang.reflect.Field field=IdeAgentClient.class.getDeclaredField("deadline");field.setAccessible(true);((Runnable)field.get(client)).run();advance(5);
        assertEquals("已停止",client.status);assertFalse(client.running);assertTrue(visible().contains("本轮超时"));
    }
    @Test public void resettingOnlyTheCurrentRequestKeepsPreviousImagesAndStablePlaceholder() {
        IdeAgentChat.Buffer buffer=new IdeAgentChat.Buffer();buffer.append("你","IMAGE_PROMPT");buffer.attachImages(java.util.Collections.singletonList("attachments/prior.jpg"));buffer.beginRequest();buffer.activity("connecting");String id=buffer.snapshot(true).get(1).id;
        buffer.delta("discarded");buffer.thinking("discarded thinking");buffer.resetRequest();buffer.activity("retry");
        assertEquals(id,buffer.snapshot(true).get(1).id);assertEquals("attachments/prior.jpg",buffer.snapshot(true).get(0).images.get(0));
        buffer.delta("recovered");assertEquals(2,buffer.snapshot(true).size());assertEquals("recovered",buffer.snapshot(true).get(1).text);
    }
    @Test public void pausedQueuedInstructionsRemainVisibleInRestoredHistory()throws Exception {
        java.io.File conversation=temporary.newFolder("pending-history"),sdk=new java.io.File(conversation,"sdk");assertTrue(sdk.mkdir());
        JSONObject entry=new JSONObject().put("type","custom").put("id","pending").put("customType","termux-unprocessed-steering").put("data",new JSONObject().put("text","queued requirement").put("reason","任务已暂停，尚未执行"));
        java.nio.file.Files.write(new java.io.File(sdk,"session.jsonl").toPath(),(entry.toString()+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.util.List<IdeAgentChat.Message> rows=new IdeAgentChat.Source(conversation,"",null).read();assertEquals(1,rows.size());assertTrue(rows.get(0).text.contains("queued requirement"));assertTrue(rows.get(0).text.contains("尚未执行"));
    }
    @Test public void pauseKeepsRejectedQueuedInstructionsVisibleAfterClearingPartialOutput()throws Exception {
        request("a",0);event("thinking","text","failed thinking","request_id","a","attempt",0);
        java.lang.reflect.Field pending=IdeAgentClient.class.getDeclaredField("steering");pending.setAccessible(true);
        ((java.util.Map<String,String>)pending.get(client)).put("queued","queued requirement");
        event("request_state","phase","paused","request_id","a","attempt",0,"reason","任务已暂停");
        event("steering_rejected","id","queued","message","追加指令尚未执行，请重新发送。","idle",false);
        event("error","message","思考时限再次用尽","request_id","a","attempt",0);
        event("message_complete","request_id","a","attempt",0);event("done");
        assertFalse(client.running);assertEquals(0,client.pendingMessages());assertFalse(visible().contains("failed thinking"));
        assertTrue(visible().contains("queued requirement"));assertTrue(visible().contains("尚未执行"));assertTrue(client.transcript().contains("queued requirement"));
    }
    @Test public void historyRetainsTheReasonWhenThinkingProtectionAbortsTheResponse()throws Exception {
        java.io.File conversation=temporary.newFolder("paused-history"),sdk=new java.io.File(conversation,"sdk");assertTrue(sdk.mkdir());
        JSONObject message=new JSONObject().put("role","assistant").put("stopReason","aborted").put("reasoningBudgetExhausted",true).put("errorMessage","思考时限再次用尽，工程进度已保留").put("content",new org.json.JSONArray());
        String entry=new JSONObject().put("type","message").put("id","paused").put("message",message).toString();
        java.nio.file.Files.write(new java.io.File(sdk,"session.jsonl").toPath(),(entry+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.util.List<IdeAgentChat.Message> rows=new IdeAgentChat.Source(conversation,"",null).read();assertEquals(1,rows.size());assertTrue(rows.get(0).text.contains("工程进度已保留"));
    }
    @Test public void historyMarksPartialFinalErrorsAsIncomplete()throws Exception {
        java.io.File conversation=temporary.newFolder("history"),sdk=new java.io.File(conversation,"sdk");assertTrue(sdk.mkdir());
        String entry=new JSONObject().put("type","message").put("id","a").put("message",new JSONObject().put("role","assistant").put("stopReason","error").put("errorMessage","401 unauthorized").put("content",new org.json.JSONArray().put(new JSONObject().put("type","text").put("text","partial response")))).toString();
        java.nio.file.Files.write(new java.io.File(sdk,"session.jsonl").toPath(),(entry+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        java.util.List<IdeAgentChat.Message> rows=new IdeAgentChat.Source(conversation,"",null).read();assertEquals(2,rows.size());assertEquals("partial response",rows.get(0).text);assertTrue(rows.get(1).error);assertEquals("401 unauthorized",rows.get(1).text);
    }
}
