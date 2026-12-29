package com.termux.ui.ide.agent;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import static org.junit.Assert.*;

public class IdeAgentStoreTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    @Test public void restoresTurnsTranscriptPlanAndSeparateConversations()throws Exception {
        File root=temp.newFolder(),project=temp.newFolder();IdeAgentStore store=new IdeAgentStore(root,project);
        String first=store.current(false).id;JSONArray plan=new JSONArray().put(new JSONObject().put("step","实现").put("status","in_progress"));
        store.snapshot(first,"first transcript","running","实现\n任务",true,plan);
        IdeAgentStore again=new IdeAgentStore(root,project);IdeAgentStore.Conversation restored=again.current(false);
        assertEquals(first,restored.id);assertEquals("first transcript",restored.transcript);assertEquals("running",restored.status);assertEquals("实现 任务",restored.title);assertEquals("实现",restored.plan.getJSONObject(0).getString("step"));
        String second=store.current(true).id;assertNotEquals(first,second);store.snapshot(second,"second transcript","idle","另一任务",true,null);
        assertEquals(2,again.list().size());store.activate(first);assertEquals(first,again.current(false).id);
        store.rename(first,"自定名称");assertEquals("自定名称",again.load(first).title);
        store.delete(second);assertEquals(1,store.list().size());assertEquals("first transcript",store.load(first).transcript);
    }
    @Test public void attachmentTitlesExcludeModelEnvelopeAndKeepRecoveryPrompt()throws Exception {
        IdeAgentStore store=new IdeAgentStore(temp.newFolder(),temp.newFolder());
        for(String user:new String[]{"请分析以下附件。","请比较这两个文档"}){
            String id=store.current(true).id;
            String prompt=user+"\n\n[附件消息 "+java.util.UUID.randomUUID()+"]\n以下是用户选择的附件内容：\n[文件 \"sample.txt\"]\nPRIVATE_DOCUMENT_BODY";
            store.snapshot(id,"text","running",prompt,true,null);
            IdeAgentStore.Conversation saved=store.load(id);assertEquals(user,saved.title);assertEquals(prompt,saved.lastPrompt);
            store.rename(id,"自定附件标题");store.snapshot(id,"text","running",prompt,true,null);assertEquals("自定附件标题",store.load(id).title);
        }
    }
    @Test public void scopesProjectFactsButSharesUserPreferencesAndPreservesThemWhenDeletingChats()throws Exception {
        File root=temp.newFolder();IdeAgentStore a=new IdeAgentStore(root,temp.newFolder()),b=new IdeAgentStore(root,temp.newFolder());
        a.memory(false,"只属于项目 A");a.memory(true,"使用中文回答");assertEquals("",b.memory(false));assertEquals("使用中文回答",b.memory(true));
        String chat=a.current(false).id;a.snapshot(chat,"text","idle","task",true,null);a.delete(chat);
        assertEquals("只属于项目 A",a.memory(false));assertEquals("使用中文回答",b.memory(true));
    }
    @Test public void preventsConcurrentOwnersAndStorageEscape()throws Exception {
        IdeAgentStore store=new IdeAgentStore(temp.newFolder(),temp.newFolder());String id=store.current(false).id;
        try(IdeAgentStore.Lease lease=store.lease(id)){assertThrows(IOException.class,()->store.lease(id));assertThrows(IOException.class,()->store.delete(id));}
        assertThrows(IOException.class,()->store.directory("../../outside"));
        assertThrows(IOException.class,()->store.memory(false,new String(new char[16001]).replace('\0','x')));
        String alias=java.util.UUID.randomUUID().toString();Files.createSymbolicLink(new File(store.conversations,alias).toPath(),temp.newFolder().toPath());
        assertThrows(IOException.class,()->store.directory(alias));
    }
    private IdeAgentChat.ForkPoint point(IdeAgentStore store)throws Exception {
        String id=store.current(false).id;store.snapshot(id,"original future transcript","idle","original title",true,new JSONArray().put("future"));
        File sdk=new File(store.directory(id),"sdk");assertTrue(sdk.mkdir());File journal=new File(sdk,"history.jsonl");Files.write(journal.toPath(),"original journal\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return new IdeAgentChat.ForkPoint(id,journal.getName(),journal.length(),"selected");
    }
    private void materialize(File stage)throws Exception {
        File sdk=new File(stage,"sdk");assertTrue(sdk.mkdir());Files.write(new File(sdk,"branch.jsonl").toPath(),"complete SDK journal\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        JSONObject value=new JSONObject().put("turns",1).put("lastPrompt","past prompt").put("transcript","past transcript").put("plan",new JSONArray().put("past plan"));
        Files.write(new File(stage,"fork-result.json").toPath(),value.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    @Test public void forkPublishesIndependentMetadataThenActivatesAndPreservesSource()throws Exception {
        IdeAgentStore store=new IdeAgentStore(temp.newFolder(),temp.newFolder());IdeAgentChat.ForkPoint p=point(store);
        String id=store.fork(p,(source,stage,destination)->{assertEquals(p.conversationId,source.getName());assertTrue(stage.getName().startsWith(".fork-"));assertEquals(p.conversationId,store.current(false).id);materialize(stage);},()->false);
        assertEquals(id,store.current(false).id);assertEquals(2,store.list().size());assertNotEquals(p.conversationId,id);
        IdeAgentStore.Conversation fork=store.load(id);assertEquals("original title · 分支",fork.title);assertEquals("past transcript",fork.transcript);assertEquals("past prompt",fork.lastPrompt);assertEquals("idle",fork.status);assertEquals("past plan",fork.plan.getString(0));assertEquals(1,fork.turns);
        JSONObject meta=new JSONObject(new String(Files.readAllBytes(new File(store.directory(id),"conversation.json").toPath()),java.nio.charset.StandardCharsets.UTF_8));assertEquals("selected",meta.getJSONObject("origin").getString("entry"));
        assertEquals("original future transcript",store.load(p.conversationId).transcript);
        store.snapshot(id,"new branch content","idle","next",true,null);assertEquals("original title · 分支",store.load(id).title);
        store.delete(p.conversationId);assertEquals("new branch content",store.load(id).transcript);
    }
    @Test public void failedOrCancelledForkCleansOnlyItsStagingAndRetainsActive()throws Exception {
        IdeAgentStore store=new IdeAgentStore(temp.newFolder(),temp.newFolder());IdeAgentChat.ForkPoint p=point(store);
        File unrelated=new File(store.conversations,"keep-this");assertTrue(unrelated.mkdir());
        assertThrows(IOException.class,()->store.fork(p,(source,stage,id)->{Files.write(new File(stage,"partial").toPath(),new byte[]{1});throw new IOException("disk full");},()->false));
        java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean();
        assertThrows(IOException.class,()->store.fork(p,(source,stage,id)->{materialize(stage);cancelled.set(true);},cancelled::get));
        assertEquals(p.conversationId,store.current(false).id);assertTrue(unrelated.isDirectory());assertEquals(1,store.list().size());
        assertEquals(0,store.conversations.listFiles(f->f.getName().startsWith(".fork-")).length);
    }
    @Test public void forkRejectsLocksChangedSourceAndIncompleteOutput()throws Exception {
        IdeAgentStore store=new IdeAgentStore(temp.newFolder(),temp.newFolder());IdeAgentChat.ForkPoint p=point(store);
        try(IdeAgentStore.Lease locked=store.lease(p.conversationId)){assertThrows(IOException.class,()->store.fork(p,(source,stage,id)->fail("locked source must not be copied"),()->false));}
        IdeAgentChat.ForkPoint changed=new IdeAgentChat.ForkPoint(p.conversationId,p.journal,p.length+1,p.entryId);
        assertThrows(IOException.class,()->store.fork(changed,(source,stage,id)->fail("changed source must not be copied"),()->false));
        assertThrows(IOException.class,()->store.fork(p,(source,stage,id)->{materialize(stage);Files.delete(new File(stage,"sdk/branch.jsonl").toPath());},()->false));
        assertEquals(p.conversationId,store.current(false).id);assertEquals(1,store.list().size());
    }
    @Test public void selectingAnotherConversationDoesNotInvalidateSourceForkOrStealSelection()throws Exception {
        File root=temp.newFolder(),project=temp.newFolder();IdeAgentStore store=new IdeAgentStore(root,project);IdeAgentChat.ForkPoint p=point(store);
        File orphan=new File(store.conversations,".fork-"+java.util.UUID.randomUUID());assertTrue(orphan.mkdir());Files.write(new File(orphan,"partial").toPath(),new byte[]{1});
        IdeAgentStore other=new IdeAgentStore(root,project);String[] switched={null};
        String branch=store.fork(p,(source,stage,id)->{materialize(stage);switched[0]=other.current(true).id;},()->false);
        assertEquals("past transcript",store.load(branch).transcript);assertEquals("original future transcript",store.load(p.conversationId).transcript);
        assertEquals(switched[0],store.current(false).id);assertFalse(orphan.exists());assertEquals(0,store.conversations.listFiles(f->f.getName().startsWith(".fork-")).length);
    }
    @Test public void memoryEditorRejectsStaleTextAndActiveMemoryLease()throws Exception {
        IdeAgentStore store=new IdeAgentStore(temp.newFolder(),temp.newFolder());store.memory(false,"one");
        store.memory(false,"two","one");assertThrows(IOException.class,()->store.memory(false,"stale","one"));assertEquals("two",store.memory(false));
        Object owner=new Object();try{IdeAgentResources.acquire(owner,"memory","memory:"+store.projectMemory.getCanonicalPath(),()->false,()->{});assertThrows(IOException.class,()->store.memory(false,"overwrite","two"));}finally{IdeAgentResources.releaseAll(owner);}
    }
    @Test public void oversizedSerializedMetadataNeverBecomesAnUnreadablePublishedConversation()throws Exception {
        IdeAgentStore store=new IdeAgentStore(temp.newFolder(),temp.newFolder());IdeAgentChat.ForkPoint p=point(store);
        assertThrows(IOException.class,()->store.fork(p,(source,stage,id)->{
            materialize(stage);File file=new File(stage,"fork-result.json");
            JSONObject result=new JSONObject(new String(Files.readAllBytes(file.toPath()),java.nio.charset.StandardCharsets.UTF_8));
            result.put("lastPrompt",new String(new char[64000]).replace('\0','字'));
            result.put("plan",new JSONArray().put(new String(new char[120000]).replace('\0','字')));
            Files.write(file.toPath(),result.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        },()->false));
        assertEquals(p.conversationId,store.current(false).id);assertEquals(1,store.list().size());
        assertEquals(0,store.conversations.listFiles(f->f.getName().startsWith(".fork-")).length);
    }
}
