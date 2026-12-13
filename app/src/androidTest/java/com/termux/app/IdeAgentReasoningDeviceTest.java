package com.termux.app;

import android.content.Context;
import android.content.ContextWrapper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.ide.agent.*;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

/** The pinned device SDK talks only to loopback fixtures; user service settings are never written. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentReasoningDeviceTest {
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test(timeout=240000) public void pinnedSdkSendsEffortAndQwenSwitchesWithoutOverridingDefaults()throws Exception {
        File base=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-reasoning-").toFile();
        int index=0;
        try {
            for(String format:IdeAgentSettings.REASONING_FORMATS)for(String level:IdeAgentSettings.reasoningLevels(format)){
                File project=new File(base,"case-"+(index++));assertTrue(project.mkdir());
                IdeAgentClient client=null;
                try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
                    model.reply=request->{
                        assertFalse(request.toString(),request.has("temperature")&&!"default".equals(level));
                        if("default".equals(level)){
                            assertFalse(request.toString(),request.has("reasoning_effort"));assertFalse(request.has("enable_thinking"));assertFalse(request.has("chat_template_kwargs"));
                        }else if("reasoning_effort".equals(format)){
                            assertEquals("off".equals(level)?"none":level,request.getString("reasoning_effort"));assertFalse(request.has("enable_thinking"));
                        }else if("qwen".equals(format)){
                            assertEquals(!"off".equals(level),request.getBoolean("enable_thinking"));assertFalse(request.has("reasoning_effort"));
                        }else{
                            assertEquals(!"off".equals(level),request.getJSONObject("chat_template_kwargs").getBoolean("enable_thinking"));assertFalse(request.has("reasoning_effort"));
                        }
                        return IdeAgentMemoryDeviceTest.answer("REASONING_OK");
                    };
                    IdeAgentSettings cfg=new IdeAgentSettings(model.url(),"fixture-model","fixture-only",1024)
                        .withReasoning(level,format).withChoices(Collections.singletonList("fixture-model"),Collections.emptyList());
                    client=new IdeAgentClient(app,project,false,cfg,new File(project,"private"));IdeAgentClient owner=client;CountDownLatch done=new CountDownLatch(1);
                    client.listen(new IdeAgentClient.Listener(){public void changed(){}public void approval(JSONObject request){fail("No tool expected");}public void finished(){done.countDown();}});
                    client.prompt("Check configured reasoning parameter");assertTrue(format+"/"+level,done.await(30,TimeUnit.SECONDS));model.check();
                    assertTrue(format+"/"+level+": "+owner.status,owner.transcript().contains("REASONING_OK"));assertEquals(1,model.requests.get());
                }finally{if(client!=null){client.close();assertTrue(client.awaitClosed(12000));}}
            }
            assertEquals(13,index);
        }finally{IdeAgentMemoryDeviceTest.remove(base.toPath());}
    }

    @Test public void isolatedEncryptedSettingsPersistAndLegacyConfigUsesServerDefaults()throws Exception {
        File base=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-reasoning-settings-").toFile();
        Context isolated=new ContextWrapper(app){@Override public File getNoBackupFilesDir(){return base;}};
        try{
            IdeAgentSettings cfg=new IdeAgentSettings("http://127.0.0.1:1/v1","fixture-model","fixture-only",1024).withReasoning("high","qwen-chat-template");
            cfg.save(isolated);IdeAgentSettings saved=IdeAgentSettings.load(isolated);
            assertEquals("high",saved.reasoningLevel);assertEquals("qwen-chat-template",saved.reasoningFormat);assertEquals(cfg.apiKey,saved.apiKey);
            File file=new File(base,"ide-agent-settings.json");JSONObject json=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
            assertFalse(json.toString().contains(cfg.apiKey));json.remove("reasoningLevel");json.remove("reasoningFormat");Files.write(file.toPath(),json.toString().getBytes(StandardCharsets.UTF_8));
            saved=IdeAgentSettings.load(isolated);assertEquals("default",saved.reasoningLevel);assertEquals("reasoning_effort",saved.reasoningFormat);assertEquals(cfg.apiKey,saved.apiKey);
        }finally{IdeAgentMemoryDeviceTest.remove(base.toPath());}
    }
}
