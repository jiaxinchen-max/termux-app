package com.termux.ui.ide.agent;

import android.content.Context;
import android.os.Looper;
import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import java.io.File;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeAgentSessionForkTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    @Test public void completedLiveTurnBecomesDurableAndForkableWithoutReopening()throws Exception {
        Context context=RuntimeEnvironment.getApplication();File project=temp.newFolder();IdeAgentClient client=new IdeAgentClient(context,project,true,new IdeAgentSettings("http://127.0.0.1:1/v1","fixture","fixture",0).withMode("plan"),temp.newFolder());
        try{
            Field chatField=IdeAgentClient.class.getDeclaredField("chat");chatField.setAccessible(true);IdeAgentChat.Buffer chat=(IdeAgentChat.Buffer)chatField.get(client);chat.append("你","question");chat.delta("answer");assertEquals(2,client.chatSnapshot().live.size());
            File sdk=new File(client.transcriptDirectory(),"sdk");assertTrue(sdk.mkdirs());String journal=new JSONObject().put("type","session").put("version",3).put("id","session").put("cwd",project.getCanonicalPath())+"\n"+
                "{\"type\":\"message\",\"id\":\"u\",\"parentId\":null,\"message\":{\"role\":\"user\",\"content\":\"question\"}}\n"+
                "{\"type\":\"message\",\"id\":\"a\",\"parentId\":\"u\",\"message\":{\"role\":\"assistant\",\"stopReason\":\"stop\",\"content\":[{\"type\":\"text\",\"text\":\"answer\"}]}}\n";
            Files.write(new File(sdk,"history.jsonl").toPath(),journal.getBytes(StandardCharsets.UTF_8));client.running=true;
            Method event=IdeAgentClient.class.getDeclaredMethod("event",JSONObject.class);event.setAccessible(true);event.invoke(client,new JSONObject().put("type","done"));
            long deadline=System.nanoTime()+5_000_000_000L;while(!client.chatSnapshot().live.isEmpty()&&System.nanoTime()<deadline){Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.sleep(10);}
            IdeAgentChat.Snapshot current=client.chatSnapshot();assertTrue(current.live.isEmpty());assertEquals(2,current.history.read().size());assertEquals("a",current.history.read().get(1).forkPoint.entryId);assertFalse(client.running);
        }finally{client.close();}
    }
    @Test public void offlineForkDoesNotInstallMissingEngine()throws Exception {
        Context context=new android.content.ContextWrapper(RuntimeEnvironment.getApplication()){
            final File files=temp.newFolder();@Override public Context getApplicationContext(){return this;}@Override public File getFilesDir(){return files;}
        };
        IdeAgentRuntime runtime=new IdeAgentRuntime(context);assertFalse(runtime.installed());assertThrows(java.io.IOException.class,runtime::offlineForkScript);assertFalse(runtime.root.exists());
    }
}
