package com.termux.ui.ide.agent;

import android.content.Context;
import com.termux.ui.ide.IdeJobStore;
import com.termux.ui.ide.IdeLinuxConsole;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeAgentGuiToolsTest {
    private Context context;private File project;private IdeJobStore jobs;private Properties task;private IdeAgentIdeTools tools;
    @Before public void setup()throws Exception {
        context=RuntimeEnvironment.getApplication();project=new File(context.getFilesDir(),"home/projects/gui-"+UUID.randomUUID());
        assertTrue(project.mkdirs());Files.write(new File(project,"CMakeLists.txt").toPath(),"project(fixture)".getBytes(StandardCharsets.UTF_8));
        jobs=new IdeJobStore(context);task=new Properties();task.setProperty("id",UUID.randomUUID().toString());
        task.setProperty("project",project.getName());task.setProperty("state","running");task.setProperty("operation","linux");
        task.setProperty("linuxRequest",UUID.randomUUID().toString());task.setProperty("linuxPhase","running");jobs.write(task);
        tools=new IdeAgentIdeTools(context,project);
    }
    private JSONObject call(String tool,JSONObject args)throws Exception{return tools.execute(tool,args,()->false);}
    @Test public void crashedLinuxRuntimeLogsReturnConsoleAndExitWithoutAndroidModel()throws Exception {
        task.setProperty("state","failed");task.setProperty("exit","134");jobs.write(task);
        File directory=jobs.directory(task.getProperty("id"));assertTrue(directory.mkdirs());IdeLinuxConsole.save(directory,"Qt: application aborted\n");
        JSONObject out=call("ide_logs",new JSONObject().put("source","runtime").put("job_id",task.getProperty("id")));
        assertTrue(out.getString("text").contains("Qt: application aborted"));assertEquals("134",out.getJSONObject("job").getString("exit"));
        assertFalse(out.getJSONObject("job").getBoolean("active"));
    }
    @Test public void androidRuntimeLogsStillRequireAndroidModelAndApplicationOwnership()throws Exception {
        assertTrue(new File(project,"CMakeLists.txt").delete());
        Exception error=assertThrows(Exception.class,()->call("ide_logs",new JSONObject().put("source","runtime")));
        assertTrue(error.toString(),error.getClass().getSimpleName().contains("StaleModel"));
    }
    @Test public void noActiveTaskIsDefiniteRefusalAndIncludesExitState()throws Exception {
        task.setProperty("state","failed");task.setProperty("exit","134");jobs.write(task);
        AtomicInteger calls=new AtomicInteger();tools.ui((action,args,cancel)->{calls.incrementAndGet();return CompletableFuture.completedFuture(new JSONObject());});
        JSONObject out=call("ide_input",new JSONObject().put("frame_id","old").put("action","text").put("text","once"));
        assertEquals(0,calls.get());assertEquals("no_active_gui_task",out.getString("error_code"));assertFalse(out.getBoolean("submitted"));
        assertEquals("134",out.getJSONObject("job").getString("exit"));
    }
    @Test public void defaultScreenshotAllowsPanelToInheritScaleAndExplicitSizeIsForwarded()throws Exception {
        tools.ui((action,args,cancel)->CompletableFuture.completedFuture(args));
        assertEquals(0,call("ide_screenshot",new JSONObject()).getInt("max_edge"));
        assertEquals(1000,call("ide_screenshot",new JSONObject().put("max_edge",1000)).getInt("max_edge"));
        assertEquals("invalid_capture_size",call("ide_screenshot",new JSONObject().put("max_edge",42)).getString("error_code"));
    }
    @Test public void preDispatchRefusalAndUnknownBridgeResultRemainDistinctAndNeverRetry()throws Exception {
        for(boolean refused:new boolean[]{true,false}) {
            AtomicInteger calls=new AtomicInteger();
            tools.ui((action,args,cancel)->{calls.incrementAndGet();CompletableFuture<JSONObject> f=new CompletableFuture<>();
                f.completeExceptionally(refused?new IdeGuiToolError("window_unfocused","失焦","回前台截图"):new TimeoutException("bridge timeout"));return f;});
            JSONObject out=call("ide_input",new JSONObject().put("frame_id","frame").put("action","text").put("text","once"));
            assertEquals(1,calls.get());assertEquals(refused?"rejected":"unknown",out.getString("state"));
            if(refused)assertFalse(out.getBoolean("submitted"));else assertTrue(out.isNull("submitted"));
            assertTrue(out.has("recovery"));
        }
    }
}
