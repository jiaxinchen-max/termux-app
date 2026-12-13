package com.termux.app;

import android.content.Context;
import android.os.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.ide.agent.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Explicitly opt-in, bounded real-service probe; never changes connection settings or user chats. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentConfiguredStreamProbeTest {
    @Test(timeout=150000) public void configuredProviderStreamsToIsolatedClient()throws Exception {
        Assume.assumeTrue(Boolean.parseBoolean(InstrumentationRegistry.getArguments().getString("agent_real_probe","false")));
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File settings=new File(app.getNoBackupFilesDir(),"ide-agent-settings.json");byte[] before=Files.readAllBytes(settings.toPath());
        IdeAgentSettings saved=IdeAgentSettings.load(app);File base=Files.createTempDirectory(app.getCacheDir().toPath(),"real-stream-probe-").toFile(),project=new File(base,"project");assertTrue(project.mkdir());IdeAgentClient client=null;
        try{
            int outputLimit=Integer.parseInt(InstrumentationRegistry.getArguments().getString("agent_probe_output_limit","0"));
            IdeAgentSettings cfg=new IdeAgentSettings(saved.baseUrl,saved.model,saved.apiKey,outputLimit).withChoices(Collections.singletonList(saved.model),Collections.emptyList()).withMode("plan").withReasoning(saved.reasoningLevel,saved.reasoningFormat);
            client=new IdeAgentClient(app,project,false,cfg,new File(base,"private"));IdeAgentClient owner=client;AtomicLong firstActivity=new AtomicLong(),firstThinking=new AtomicLong(),firstText=new AtomicLong();CountDownLatch done=new CountDownLatch(1);long start=SystemClock.elapsedRealtime();
            client.listen(new IdeAgentClient.Listener(){public void changed(){if(owner.running&&(owner.status.contains("正在思考")||owner.status.contains("正在输出")))firstActivity.compareAndSet(0,SystemClock.elapsedRealtime()-start);if(owner.running&&owner.chatMessages().stream().anyMatch(m->m.role.equals(IdeAgentChat.THINKING)&&!m.text.isEmpty()))firstThinking.compareAndSet(0,SystemClock.elapsedRealtime()-start);if(owner.running&&owner.chatMessages().stream().anyMatch(m->m.role.equals(IdeAgentChat.ASSISTANT)&&m.text.contains("STREAM_PROBE_OK")))firstText.compareAndSet(0,SystemClock.elapsedRealtime()-start);}public void approval(JSONObject event){owner.approve(event.optString("id"),false);}public void finished(){done.countDown();}});
            client.prompt("只回复 STREAM_PROBE_OK，不使用工具，回答不要解释。");assertTrue("Configured provider did not finish within probe deadline",done.await(120,TimeUnit.SECONDS));assertTrue("No streamed reasoning/text activity received",firstActivity.get()>0);
            Bundle proof=new Bundle();proof.putString("stream_probe",new JSONObject().put("request_output_limit",cfg.maxTokens).put("saved_effective_output_limit",saved.maxTokens).put("live_activity_ms",firstActivity.get()).put("live_thinking_ms",firstThinking.get()).put("live_text_ms",firstText.get()).put("elapsed_ms",SystemClock.elapsedRealtime()-start).put("output_limited",owner.transcript().contains("输出长度上限")).put("answer_received",owner.chatMessages().stream().anyMatch(m->m.role.equals(IdeAgentChat.ASSISTANT)&&m.text.contains("STREAM_PROBE_OK"))).toString());InstrumentationRegistry.getInstrumentation().sendStatus(2,proof);
        }finally{if(client!=null){client.close();client.awaitClosed(12000);}assertArrayEquals("User model settings changed",before,Files.readAllBytes(settings.toPath()));IdeAgentMemoryDeviceTest.remove(base.toPath());}
    }
}
