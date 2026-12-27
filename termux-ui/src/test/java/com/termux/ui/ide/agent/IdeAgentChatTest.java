package com.termux.ui.ide.agent;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import static org.junit.Assert.*;

public class IdeAgentChatTest {
    @Test public void forkIdentityBelongsToPersistedLogicalMessagesNotDisplayChunksOrNotices()throws Exception {
        File project=temporary.newFolder(),dir=new File(temporary.newFolder(),java.util.UUID.randomUUID().toString()),sdk=new File(dir,"sdk");assertTrue(sdk.mkdirs());File journal=new File(sdk,"history.jsonl");
        String header=new org.json.JSONObject().put("type","session").put("version",3).put("id","session").put("cwd",project.getPath())+"\n";
        String data=header+"{\"type\":\"message\",\"id\":\"user\",\"parentId\":null,\"message\":{\"role\":\"user\",\"content\":\"same\"}}\n"+
            "{\"type\":\"message\",\"id\":\"reply\",\"parentId\":\"user\",\"message\":{\"role\":\"assistant\",\"stopReason\":\"stop\",\"content\":[{\"type\":\"text\",\"text\":\"same\"},{\"type\":\"thinking\",\"thinking\":\"thought\"},{\"type\":\"text\",\"text\":\"last\"}]}}\n"+
            "{\"type\":\"custom\",\"id\":\"notice\",\"parentId\":\"reply\",\"customType\":\"termux-unprocessed-steering\",\"data\":{\"text\":\"same\"}}\n";
        Files.write(journal.toPath(),data.getBytes(StandardCharsets.UTF_8));IdeAgentChat.Source source=new IdeAgentChat.Source(dir,"",null,project);List<IdeAgentChat.Message> rows=source.read();assertTrue(source.durable());
        assertEquals(5,rows.size());assertEquals("user",rows.get(0).forkPoint.entryId);assertEquals("reply",rows.get(1).forkPoint.entryId);assertNull(rows.get(2).forkPoint);assertEquals(rows.get(1).forkPoint,rows.get(3).forkPoint);assertNull(rows.get(4).forkPoint);
        assertEquals(dir.getName(),rows.get(1).forkPoint.conversationId);assertEquals(journal.length(),rows.get(1).forkPoint.length);assertEquals("history.jsonl",rows.get(1).forkPoint.journal);
    }
    @Test public void toolsFailuresAndUnverifiedTextNeverBecomeForkTargets()throws Exception {
        File project=temporary.newFolder(),dir=temporary.newFolder(),sdk=new File(dir,"sdk");assertTrue(sdk.mkdir());File journal=new File(sdk,"history.jsonl");
        String header=new org.json.JSONObject().put("type","session").put("version",3).put("id","session").put("cwd",project.getPath())+"\n";
        for(String reason:new String[]{"error","length","aborted","toolUse"}){
            String content=reason.equals("toolUse")?"[{\"type\":\"text\",\"text\":\"plan\"},{\"type\":\"toolCall\",\"id\":\"call\",\"name\":\"read\"}]":"[{\"type\":\"text\",\"text\":\"partial\"}]";
            String record="{\"type\":\"message\",\"id\":\"a\",\"parentId\":null,\"message\":{\"role\":\"assistant\",\"stopReason\":\""+reason+"\",\"content\":"+content+"}}\n";
            Files.write(journal.toPath(),(header+record).getBytes(StandardCharsets.UTF_8));for(IdeAgentChat.Message row:new IdeAgentChat.Source(dir,"",null,project).read())assertNull(reason,row.forkPoint);
        }
        assertNull(new IdeAgentChat.Source(null,"text only",null,project).read().get(0).forkPoint);
        IdeAgentChat.Buffer live=new IdeAgentChat.Buffer();live.append("你","q");live.delta("a");live.finish();for(IdeAgentChat.Message row:live.snapshot(false))assertNull(row.forkPoint);live.clear();assertTrue(live.snapshot(false).isEmpty());
    }
    @Test public void contextNoticesRestoreWithoutHidingOriginalHistory()throws Exception {
        File dir=temporary.newFolder(),sdk=new File(dir,"sdk");assertTrue(sdk.mkdir());File journal=new File(sdk,"history.jsonl");
        String original=new org.json.JSONObject().put("type","message").put("id","a").put("message",new org.json.JSONObject().put("role","user").put("content","original task"))+"\n"+
            new org.json.JSONObject().put("type","custom").put("id","b").put("parentId","a").put("customType","termux-context-notice").put("data",new org.json.JSONObject().put("phase","complete").put("text","上下文已整理 38000 → 14000"))+"\n";
        Files.write(journal.toPath(),original.getBytes(StandardCharsets.UTF_8));List<IdeAgentChat.Message> rows=new IdeAgentChat.Source(dir,"",null).read();
        assertEquals(2,rows.size());assertEquals("original task",rows.get(0).text);assertTrue(rows.get(1).text.contains("14000"));assertFalse(rows.get(1).error);
        assertEquals(original,new String(Files.readAllBytes(journal.toPath()),StandardCharsets.UTF_8));
    }
    @Test public void structuredPreviewKeepsMissingEmptyAndImmutableSnapshotsDistinct()throws Exception{
        IdeAgentChat.Buffer buffer=new IdeAgentChat.Buffer();
        buffer.toolCode(new org.json.JSONObject().put("id","write").put("tool","write").put("path","Demo.java"));
        IdeAgentChat.Message missing=buffer.snapshot(true).get(0);assertNull(missing.code.content);
        buffer.toolCode(new org.json.JSONObject().put("id","write").put("tool","write").put("field","content").put("text",""));
        IdeAgentChat.Message empty=buffer.snapshot(true).get(0);assertEquals(missing.text,empty.text);assertNotEquals(missing.code,empty.code);assertEquals("",empty.code.content);
        buffer.toolCode(new org.json.JSONObject().put("id","write").put("tool","write").put("field","content").put("text","int value = 42;"));
        assertNull(missing.code.content);assertEquals("",empty.code.content);assertEquals("int value = 42;",buffer.snapshot(true).get(0).code.content);
        buffer.finish();assertFalse(buffer.snapshot(false).get(0).streaming);assertEquals("int value = 42;",buffer.snapshot(false).get(0).code.content);
    }
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    @Test public void toolResultsDoNotMergeWithAssistantReplies(){
        IdeAgentChat.Buffer buffer=new IdeAgentChat.Buffer();buffer.append("你","question");buffer.append("Agent","");buffer.delta("plan");buffer.append("工具 · read","int main() {}");buffer.delta("answer");
        List<IdeAgentChat.Message> first=buffer.snapshot(true);assertEquals(4,first.size());assertEquals(IdeAgentChat.USER,first.get(0).role);assertEquals(IdeAgentChat.TOOL,first.get(2).role);assertEquals("int main() {}",first.get(2).text);assertEquals(IdeAgentChat.ASSISTANT,first.get(3).role);
        buffer.delta(" more");List<IdeAgentChat.Message> next=buffer.snapshot(true);assertEquals(first.get(3).id,next.get(3).id);assertEquals("answer more",next.get(3).text);assertEquals("question",next.get(0).text);
    }
    @Test public void restoresSelectedSdkBranchAndIgnoresLaterLiveAppend()throws Exception {
        File directory=temporary.newFolder(),sdk=new File(directory,"sdk");assertTrue(sdk.mkdir());File journal=new File(sdk,"history.jsonl");
        String initial="{\"type\":\"message\",\"id\":\"a\",\"parentId\":null,\"message\":{\"role\":\"user\",\"content\":\"question\"}}\n"+
            "{\"type\":\"message\",\"id\":\"b\",\"parentId\":\"a\",\"message\":{\"role\":\"assistant\",\"content\":[{\"type\":\"text\",\"text\":\"abandoned\"}]}}\n"+
            "{\"type\":\"message\",\"id\":\"c\",\"parentId\":\"a\",\"message\":{\"role\":\"assistant\",\"content\":[{\"type\":\"text\",\"text\":\"selected\"}]}}\n";
        Files.write(journal.toPath(),initial.getBytes(StandardCharsets.UTF_8));IdeAgentChat.Source source=new IdeAgentChat.Source(directory,"",null);
        Files.write(journal.toPath(),"{\"type\":\"message\",\"id\":\"d\",\"parentId\":\"c\",\"message\":{\"role\":\"user\",\"content\":\"live\"}}\n".getBytes(StandardCharsets.UTF_8),java.nio.file.StandardOpenOption.APPEND);
        List<IdeAgentChat.Message> messages=source.read();assertEquals(2,messages.size());assertEquals("question",messages.get(0).text);assertEquals("selected",messages.get(1).text);
    }
    @Test public void adjacentSdkTextBlocksMergeOnlyWithinNaturalBoundaries()throws Exception {
        File dir=temporary.newFolder(),sdk=new File(dir,"sdk");assertTrue(sdk.mkdir());File journal=new File(sdk,"history.jsonl");
        org.json.JSONArray blocks=new org.json.JSONArray();
        for(String[] part:new String[][]{{"thinking","think "},{"thinking","more"},{"text","first\n\n"},{"text","1. one\n\n2. two"},{"toolCall","read"},{"text","after tool"},{"thinking","second thought"},{"text","final"}}){
            blocks.put(new org.json.JSONObject().put("type",part[0]).put(part[0].equals("thinking")?"thinking":"text",part[1]));
        }
        String original=new org.json.JSONObject().put("type","message").put("id","a").put("parentId",org.json.JSONObject.NULL).put("message",new org.json.JSONObject().put("role","assistant").put("content",blocks)).toString()+"\n";
        Files.write(journal.toPath(),original.getBytes(StandardCharsets.UTF_8));
        List<IdeAgentChat.Message> messages=new IdeAgentChat.Source(dir,"",null).read();
        assertEquals(5,messages.size());assertEquals(IdeAgentChat.THINKING,messages.get(0).role);assertEquals("think more",messages.get(0).text);
        assertEquals("first\n\n1. one\n\n2. two",messages.get(1).text);assertEquals("after tool",messages.get(2).text);
        assertEquals(IdeAgentChat.THINKING,messages.get(3).role);assertEquals("final",messages.get(4).text);
        assertEquals(original,new String(Files.readAllBytes(journal.toPath()),StandardCharsets.UTF_8));
    }
    @Test public void restoresWriteAndEditCodeAlongsideResultsWithoutChangingTheJournal()throws Exception {
        File dir=temporary.newFolder(),sdk=new File(dir,"sdk");assertTrue(sdk.mkdir());File journal=new File(sdk,"history.jsonl");
        String code="#include <iostream>\n// 中文😀 \"quoted\"\n"+"int value = 1;\n".repeat(12000);
        org.json.JSONArray blocks=new org.json.JSONArray().put(new org.json.JSONObject().put("type","text").put("text","Creating source"))
            .put(new org.json.JSONObject().put("type","toolCall").put("id","w").put("name","write").put("arguments",new org.json.JSONObject().put("path","ti84.cpp").put("content",code)))
            .put(new org.json.JSONObject().put("type","toolCall").put("id","e").put("name","edit").put("arguments",new org.json.JSONObject().put("path","ti84.cpp").put("oldText","value = 1").put("newText","value = 2")));
        String original=new org.json.JSONObject().put("type","message").put("id","a").put("message",new org.json.JSONObject().put("role","assistant").put("content",blocks))+"\n"+
            new org.json.JSONObject().put("type","message").put("id","b").put("parentId","a").put("message",new org.json.JSONObject().put("role","toolResult").put("toolName","write").put("toolCallId","w").put("content","Successfully wrote source"))+"\n";
        Files.write(journal.toPath(),original.getBytes(StandardCharsets.UTF_8));List<IdeAgentChat.Message> rows=new IdeAgentChat.Source(dir,"",null).indexed();
        assertEquals(4,rows.size());assertEquals("tool_code",rows.get(1).role);assertTrue(rows.get(1).text.contains(code));assertFalse(rows.get(1).streaming);
        assertNotNull(rows.get(1).code);assertEquals(code,rows.get(1).code.content);assertEquals("ti84.cpp",rows.get(1).code.path);
        assertEquals("value = 1",rows.get(2).code.edits.get(0).before);assertEquals("value = 2",rows.get(2).code.edits.get(0).after);
        assertEquals("tool_code",rows.get(2).role);assertTrue(rows.get(2).text.contains("value = 1"));assertTrue(rows.get(2).text.contains("value = 2"));
        assertEquals(IdeAgentChat.TOOL,rows.get(3).role);assertEquals("Successfully wrote source",rows.get(3).text);
        assertEquals(original,new String(Files.readAllBytes(journal.toPath()),StandardCharsets.UTF_8));
    }
    @Test public void toolCodeKeepsStableNaturalRowsAndResetsOnlyTheCorrectField()throws Exception {
        IdeAgentChat.Buffer buffer=new IdeAgentChat.Buffer();buffer.append("Agent","");
        buffer.toolCode(new org.json.JSONObject().put("id","w").put("tool","write").put("path","ti84.cpp").put("field","content").put("text","first\n"));
        List<IdeAgentChat.Message> first=buffer.snapshot(true);assertEquals(1,first.size());assertTrue(first.get(0).streaming);String id=first.get(0).id;
        buffer.activity("正在准备工具调用");buffer.toolCode(new org.json.JSONObject().put("id","w").put("tool","write").put("field","content").put("text","last"));
        assertEquals(id,buffer.snapshot(true).get(0).id);assertTrue(buffer.snapshot(true).get(0).text.endsWith("first\nlast"));
        buffer.toolCode(new org.json.JSONObject().put("id","e").put("tool","edit").put("path","ti84.cpp").put("field","oldText").put("text","old"));
        buffer.toolCode(new org.json.JSONObject().put("id","e").put("tool","edit").put("field","newText").put("text","new"));
        buffer.toolCode(new org.json.JSONObject().put("id","e").put("tool","edit").put("field","newText").put("reset",true).put("text","corrected"));
        List<IdeAgentChat.Message> parallel=buffer.snapshot(true);assertEquals(2,parallel.size());assertTrue(parallel.get(1).text.contains("old"));assertTrue(parallel.get(1).text.contains("corrected"));assertFalse(parallel.get(1).text.contains("new"));
        buffer.toolCode(new org.json.JSONObject().put("id","w").put("tool","write").put("done",true));assertFalse(buffer.snapshot(true).get(0).streaming);assertTrue(buffer.snapshot(true).get(1).streaming);
        buffer.finish();assertFalse(buffer.snapshot(true).get(1).streaming);assertEquals(2,buffer.snapshot(false).size());
        assertSame(buffer.snapshot(false).get(0),buffer.snapshot(false).get(0));
    }
    @Test public void missingSdkJournalRetainsExistingHistory(){List<IdeAgentChat.Message> messages=new IdeAgentChat.Source(temporary.getRoot(),"legacy history",null).read();assertEquals(1,messages.size());assertEquals("legacy history",messages.get(0).text);}
    @Test public void indexesWholeBranchBeyondDisplayBudgetAndKeepsUtf8Snapshot()throws Exception {
        File dir=temporary.newFolder(),sdk=new File(dir,"sdk");assertTrue(sdk.mkdir());File journal=new File(sdk,"history.jsonl");StringBuilder lines=new StringBuilder();
        for(int i=0;i<650;i++)lines.append(new org.json.JSONObject().put("type","message").put("id","m"+i).put("parentId",i==0?org.json.JSONObject.NULL:"m"+(i-1)).put("message",new org.json.JSONObject().put("role",i%2==0?"user":"assistant").put("content",i+" 中文😀 "+"body ".repeat(100)))).append("\r\n");
        Files.write(journal.toPath(),lines.toString().getBytes(StandardCharsets.UTF_8));IdeAgentChat.Source source=new IdeAgentChat.Source(dir,"",null);
        Files.write(journal.toPath(),"{\"type\":\"message\",\"id\":\"later\",\"parentId\":\"m649\",\"message\":{\"role\":\"user\",\"content\":\"NOT_IN_SNAPSHOT\"}}\n".getBytes(StandardCharsets.UTF_8),java.nio.file.StandardOpenOption.APPEND);
        List<IdeAgentChat.Message> all=source.indexed();assertEquals(650,all.size());
        for(int i:new int[]{649,300,0,500,1,648}){assertEquals("sdk:m"+i,all.get(i).id);assertTrue(all.get(i).text.startsWith(i+" 中文😀 "));}
        assertTrue(source.read().size()<=200);assertEquals(650,source.indexed().size());assertTrue(all.get(0).text.startsWith("0 "));
    }
    @Test public void lazyReadFailureRemainsAnExplicitMessageRatherThanHistoryEnd()throws Exception {
        File dir=temporary.newFolder(),sdk=new File(dir,"sdk");assertTrue(sdk.mkdir());File journal=new File(sdk,"history.jsonl");
        Files.write(journal.toPath(),"{\"type\":\"message\",\"id\":\"a\",\"parentId\":null,\"message\":{\"role\":\"user\",\"content\":\"saved\"}}\n".getBytes(StandardCharsets.UTF_8));
        List<IdeAgentChat.Message> history=new IdeAgentChat.Source(dir,"",null).indexed();assertEquals(1,history.size());assertTrue(journal.delete());
        assertEquals(1,history.size());assertTrue(history.get(0).error);assertTrue(history.get(0).text.contains("重试"));
    }
    @Test public void liveHistoryUsesDisplayWindowWithoutDroppingMessagesOrLongResponsePrefix(){
        IdeAgentChat.Buffer b=new IdeAgentChat.Buffer();for(int i=0;i<450;i++)b.append("你","question "+i);
        String response="START "+"a".repeat(180000)+" END";b.delta(response);
        List<IdeAgentChat.Message> first=b.snapshot(true);assertEquals(451,first.size());assertEquals("question 0",first.get(0).text);assertEquals(response,first.get(450).text);
        b.delta(" more");List<IdeAgentChat.Message> second=b.snapshot(true);assertSame("Completed text should not be copied on every token",first.get(0),second.get(0));assertEquals(response+" more",second.get(450).text);
    }
    @Test public void activityIsTransientAndNeverPrefixesTheAnswer(){
        IdeAgentChat.Buffer b=new IdeAgentChat.Buffer();b.append("Agent","");b.activity("正在思考 · 已接收 200 字符");assertTrue(b.snapshot(true).get(0).text.contains("200"));assertTrue(b.snapshot(false).isEmpty());b.delta("answer");assertEquals("answer",b.snapshot(true).get(0).text);
    }
    @Test public void thinkingIsASeparateStreamingChannelAndNeverPrefixesTheAnswer(){
        IdeAgentChat.Buffer b=new IdeAgentChat.Buffer();b.append("Agent","");b.thinking("先检查");assertEquals(IdeAgentChat.THINKING,b.snapshot(true).get(0).role);assertTrue(b.snapshot(true).get(0).streaming);b.thinking("源码");b.delta("实际答案");List<IdeAgentChat.Message> rows=b.snapshot(true);assertEquals("先检查源码",rows.get(0).text);assertFalse(rows.get(0).streaming);assertEquals("实际答案",rows.get(1).text);b.finish();assertFalse(b.snapshot(true).get(1).streaming);
    }
    @Test public void thinkingOnlyLengthRestoresThinkingAndExplicitFailureSeparately()throws Exception {
        File dir=temporary.newFolder(),sdk=new File(dir,"sdk");assertTrue(sdk.mkdir());Files.write(new File(sdk,"history.jsonl").toPath(),("{\"type\":\"message\",\"id\":\"a\",\"parentId\":null,\"message\":{\"role\":\"assistant\",\"stopReason\":\"length\",\"content\":[{\"type\":\"thinking\",\"thinking\":\"PRIVATE_REASONING\"}]}}\n").getBytes(StandardCharsets.UTF_8));
        List<IdeAgentChat.Message> messages=new IdeAgentChat.Source(dir,"",null).read();assertEquals(2,messages.size());assertEquals(IdeAgentChat.THINKING,messages.get(0).role);assertEquals("PRIVATE_REASONING",messages.get(0).text);assertTrue(messages.get(1).error);assertTrue(messages.get(1).text.contains("输出长度上限"));
    }
    @Test public void restoresSdkEditArraysAndStringifiedArraysAsOnePairedMessage()throws Exception {
        for(boolean stringified:new boolean[]{false,true}){
            File dir=temporary.newFolder(),sdk=new File(dir,"sdk");assertTrue(sdk.mkdir());File journal=new File(sdk,"history.jsonl");
            org.json.JSONArray edits=new org.json.JSONArray().put(new org.json.JSONObject().put("oldText","BEFORE_0").put("newText",""))
                .put(new org.json.JSONObject().put("oldText","BEFORE_1").put("newText","AFTER_1"));
            org.json.JSONObject args=new org.json.JSONObject().put("path","a.cpp").put("edits",stringified?edits.toString():edits);
            String original=new org.json.JSONObject().put("id","a").put("type","message").put("message",new org.json.JSONObject().put("role","assistant").put("content",new org.json.JSONArray().put(new org.json.JSONObject().put("type","toolCall").put("name","edit").put("arguments",args))))+"\n";
            Files.write(journal.toPath(),original.getBytes(StandardCharsets.UTF_8));List<IdeAgentChat.Message> rows=new IdeAgentChat.Source(dir,"",null).indexed();assertEquals(1,rows.size());String text=rows.get(0).text;
            assertTrue(text,text.contains("BEFORE_0"));assertTrue(text,text.contains("（空内容）"));assertTrue(text,text.indexOf("BEFORE_0")<text.indexOf("BEFORE_1"));assertTrue(text,text.contains("AFTER_1"));assertEquals(original,new String(Files.readAllBytes(journal.toPath()),StandardCharsets.UTF_8));
        }
    }
    @Test public void liveEditPairsKeepTheirFieldsAndStableRowWhenArrayIsCorrected()throws Exception {
        IdeAgentChat.Buffer b=new IdeAgentChat.Buffer();
        for(int i=0;i<2;i++)for(String field:new String[]{"oldText","newText"})b.toolCode(new org.json.JSONObject().put("id","e").put("tool","edit").put("path","a.cpp").put("editCount",2).put("editIndex",i).put("field",field).put("text",field+i));
        List<IdeAgentChat.Message> first=b.snapshot(true);assertEquals(1,first.size());String id=first.get(0).id,text=first.get(0).text;
        assertTrue(text,text.indexOf("oldText0")<text.indexOf("newText0"));assertTrue(text,text.indexOf("newText0")<text.indexOf("oldText1"));assertTrue(text,text.contains("newText1"));
        b.toolCode(new org.json.JSONObject().put("id","e").put("tool","edit").put("editCount",1).put("editIndex",0).put("field","newText").put("reset",true).put("text",""));
        b.toolCode(new org.json.JSONObject().put("id","e").put("tool","edit").put("editCount",1).put("done",true));
        IdeAgentChat.Message last=b.snapshot(false).get(0);assertEquals(id,last.id);assertFalse(last.streaming);assertTrue(last.text,last.text.contains("oldText0"));assertFalse(last.text,last.text.contains("oldText1"));assertTrue(last.text,last.text.contains("（空内容）"));
    }
    @Test public void emptyAndMissingEditParametersHaveExplicitDifferentPreviews()throws Exception {
        IdeAgentChat.Buffer b=new IdeAgentChat.Buffer();b.toolCode(new org.json.JSONObject().put("id","e").put("tool","edit").put("path","a.cpp"));
        assertTrue(b.snapshot(true).get(0).text.contains("正在接收修改内容"));b.toolCode(new org.json.JSONObject().put("id","e").put("tool","edit").put("done",true));
        assertTrue(b.snapshot(false).get(0).text.contains("未收到可显示的修改内容"));
        IdeAgentChat.Buffer cancelled=new IdeAgentChat.Buffer();cancelled.toolCode(new org.json.JSONObject().put("id","e").put("tool","edit"));assertTrue(cancelled.snapshot(true).get(0).text.contains("正在接收修改内容"));assertTrue(cancelled.snapshot(false).get(0).text.contains("未收到可显示的修改内容"));
    }

}
