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
    @Test public void missingSdkJournalRetainsExistingHistory(){List<IdeAgentChat.Message> messages=new IdeAgentChat.Source(temporary.getRoot(),"legacy history",null).read();assertEquals(1,messages.size());assertEquals("legacy history",messages.get(0).text);}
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
}
