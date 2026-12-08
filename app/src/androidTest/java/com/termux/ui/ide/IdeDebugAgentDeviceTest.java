package com.termux.ui.ide;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.debug.DebugWire;
import com.termux.ui.components.DownloadControl;
import java.io.File;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeDebugAgentDeviceTest {
    @Test(timeout = 90000)
    public void pinnedBridgeDownloadsAndStartsInTermuxJdk() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeToolchain tools = new IdeToolchain(app);
        File agent = IdeToolingRuntime.prepareDebugAgent(app, DownloadControl.CONTINUE, (done, total) -> {});
        assertEquals(new File(app.getFilesDir(), "ide-components/install").getCanonicalFile(),
            agent.getCanonicalFile().getParentFile());
        ProcessBuilder command = new ProcessBuilder(new File(tools.javaHome, "bin/java").getPath(),
            "--add-modules", "jdk.jdi", "-jar", agent.getPath());
        command.environment().clear();
        command.environment().putAll(tools.environment(app));
        Process worker = command.start();
        try {
            worker.getOutputStream().close();
            assertTrue("Java debugger did not exit on EOF", worker.waitFor(25, TimeUnit.SECONDS));
            assertEquals(0, worker.exitValue());
            assertEquals(Arrays.asList("0", "hello", Integer.toString(DebugWire.VERSION)),
                DebugWire.read(worker.getInputStream()));
            assertNull(DebugWire.read(worker.getInputStream()));
        } finally {
            if (worker.isAlive()) {
                worker.destroyForcibly();
                assertTrue(worker.waitFor(5, TimeUnit.SECONDS));
            }
        }
    }
}
