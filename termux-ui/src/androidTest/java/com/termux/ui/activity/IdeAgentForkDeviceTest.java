package com.termux.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.ide.agent.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.junit.Assert.*;

/** Real controls in the library's isolated test app; never touches a user's Agent state. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentForkDeviceTest {
    private static final String TEXT="Fork selected user message";
    @Test public void textAndImageOnlyBubblesExposeTheSameMessageAction()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();File root=new File(context.getCacheDir(),"agent-fork-menu-"+UUID.randomUUID());assertTrue(root.mkdirs());
        try{
            for(boolean imageOnly:new boolean[]{false,true}){
                File project=new File(root,"project-"+imageOnly),conversation=new File(root,UUID.randomUUID().toString());assertTrue(project.mkdir());assertTrue(conversation.mkdir());writeJournal(project,conversation,imageOnly);
                IdeAgentChat.Source source=new IdeAgentChat.Source(conversation,"",null,project);AtomicReference<IdeAgentChat.ForkPoint> chosen=new AtomicReference<>();IdeAgentChatView[] chat={null};
                try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                    scenario.onActivity(activity->{activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);chat[0]=new IdeAgentChatView(activity,()->{});activity.setContentView(chat[0]);chat[0].forks(()->true,chosen::set);chat[0].show(source,Collections.emptyList());});
                    awaitRows(scenario,chat,1);
                    scenario.onActivity(activity->{TextView body=chat[0].getChildAt(0).findViewById(R.id.ide_agent_message_body);TextView preview=chat[0].getChildAt(0).findViewById(R.id.ide_agent_message_images);if(imageOnly){assertEquals(View.GONE,body.getVisibility());assertEquals(View.VISIBLE,preview.getVisibility());assertTrue(preview.getMovementMethod() instanceof android.text.method.LinkMovementMethod);}assertTrue(((View)body.getParent()).performLongClick());});
                    onView(withText(R.string.ide_agent_fork_message)).check(matches(isDisplayed())).perform(click());
                    assertNotNull(chosen.get());assertEquals("selected",chosen.get().entryId);assertEquals(conversation.getName(),chosen.get().conversationId);
                    scenario.onActivity(activity->chat[0].close());
                }
            }
        }finally{remove(root);}
    }
    @Test public void cancelledDraftConfirmationAndOfflineFailureKeepDraftAndSource()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();File root=new File(context.getCacheDir(),"agent-fork-panel-"+UUID.randomUUID());assertTrue(root.mkdirs());File project=new File(root,"project"),storage=new File(root,"state");assertTrue(project.mkdir());
        IdeAgentSettings settings=new IdeAgentSettings("http://127.0.0.1:1/v1","fixture","fake-no-request",0).withMode("plan");IdeAgentClient[] client={null};IdeAgentPanel[] panel={null};IdeImeController[] ime={null};String[] original={null};
        try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
            scenario.onActivity(activity->{try{
                activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);FrameLayout frame=new FrameLayout(activity);activity.setContentView(frame);
                client[0]=new IdeAgentClient(activity,project,true,settings,storage);original[0]=client[0].conversationId;client[0].store.snapshot(original[0],TEXT,"idle",TEXT,true,null);writeJournal(project,client[0].transcriptDirectory(),false);client[0].close();client[0]=new IdeAgentClient(activity,project,false,settings,storage);
                ime[0]=new IdeImeController(activity,frame,focus->null);
                panel[0]=new IdeAgentPanel(activity,new IdeAgentPanel.Host(){
                    public boolean global(){return true;}
                    public IdeAgentClient client(boolean fresh){return client[0];}
                    public IdeAgentClient resume(String id)throws Exception{client[0].store.activate(id);client[0]=new IdeAgentClient(activity,project,false,settings,storage);return client[0];}
                    public void beforeSend(Runnable send){throw new AssertionError("Fork must not send prompts");}
                    public IdeAgentKeysBar keyboard(EditText input,java.util.function.BooleanSupplier visible,java.util.function.Predicate<String> navigate){return new IdeAgentKeysBar(activity,frame,input,visible,ime[0],navigate);}
                    public void runningChanged(){} public void finished(){} public String selection(){return "";}
                },()->{});frame.addView(panel[0],new FrameLayout.LayoutParams(-1,-1));((EditText)panel[0].findViewById(R.id.ide_agent_prompt)).setText("DO_NOT_LOSE_DRAFT");
            }catch(Exception error){throw new RuntimeException(error);}});
            IdeAgentChatView[] chat={null};scenario.onActivity(a->chat[0]=panel[0].findViewById(R.id.ide_agent_transcript));awaitRows(scenario,chat,1);
            openFork(scenario,chat);onView(withText(R.string.ide_agent_fork_draft_note)).check(matches(isDisplayed()));onView(withText(android.R.string.cancel)).perform(click());
            scenario.onActivity(a->{assertEquals("DO_NOT_LOSE_DRAFT",((EditText)panel[0].findViewById(R.id.ide_agent_prompt)).getText().toString());assertFalse(client[0].closed());});
            // The isolated test APK has no engine. Verify the real failure/reopen UI path.
            assertFalse(new IdeAgentRuntime(context).installed());openFork(scenario,chat);onView(withText(R.string.ide_agent_fork_discard)).perform(click());
            long deadline=System.nanoTime()+10_000_000_000L;boolean[] ready={false};
            do{scenario.onActivity(a->ready[0]=!client[0].closed()&&panel[0].findViewById(R.id.ide_agent_prompt).isEnabled());if(!ready[0])Thread.sleep(30);}while(!ready[0]&&System.nanoTime()<deadline);
            assertTrue("Failed fork must reopen source",ready[0]);
            scenario.onActivity(a->{try{assertEquals(original[0],client[0].conversationId);assertEquals(original[0],client[0].store.current(false).id);assertEquals(1,client[0].store.list().size());assertEquals("DO_NOT_LOSE_DRAFT",((EditText)panel[0].findViewById(R.id.ide_agent_prompt)).getText().toString());assertFalse(client[0].running);panel[0].detach();ime[0].close();}catch(Exception error){throw new RuntimeException(error);}});
        }finally{if(client[0]!=null)client[0].close();remove(root);}
    }
    private static void openFork(ActivityScenario<IdeActivity> scenario,IdeAgentChatView[] chat){scenario.onActivity(a->{TextView body=chat[0].getChildAt(0).findViewById(R.id.ide_agent_message_body);assertTrue(((View)body.getParent()).performLongClick());});onView(withText(R.string.ide_agent_fork_message)).perform(click());}
    private static void awaitRows(ActivityScenario<IdeActivity> scenario,IdeAgentChatView[] chat,int count)throws Exception {long deadline=System.nanoTime()+10_000_000_000L;boolean[] ready={false};do{scenario.onActivity(a->ready[0]=chat[0].getAdapter().getItemCount()==count&&chat[0].getChildCount()>0&&chat[0].getChildAt(0).findViewById(R.id.ide_agent_message_body)!=null);if(!ready[0])Thread.sleep(30);}while(!ready[0]&&System.nanoTime()<deadline);assertTrue("History view did not load",ready[0]);}
    private static void writeJournal(File project,File conversation,boolean imageOnly)throws Exception {
        File sdk=new File(conversation,"sdk");assertTrue(sdk.mkdirs());Object content=TEXT;
        if(imageOnly){byte[] image=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jKfkAAAAASUVORK5CYII=");String file="images/"+"a".repeat(64)+".png";assertTrue(new File(conversation,"images").mkdir());Files.write(new File(conversation,file).toPath(),image);content=new JSONArray().put(new JSONObject().put("type","image").put("mimeType","image/png").put("data","").put("termuxImage",file));}
        String text=new JSONObject().put("type","session").put("version",3).put("id",UUID.randomUUID().toString()).put("cwd",project.getCanonicalPath())+"\n"+new JSONObject().put("type","message").put("id","selected").put("parentId",JSONObject.NULL).put("message",new JSONObject().put("role","user").put("content",content))+"\n";Files.write(new File(sdk,"history.jsonl").toPath(),text.getBytes(StandardCharsets.UTF_8));
    }
    private static void remove(File file)throws Exception{if(file.isDirectory())try(java.nio.file.DirectoryStream<java.nio.file.Path> children=Files.newDirectoryStream(file.toPath())){for(java.nio.file.Path child:children)remove(child.toFile());}Files.deleteIfExists(file.toPath());}
}
