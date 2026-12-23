package com.termux.ui.wine.runtime;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class GameControllerReadinessTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void publishesExactTaskForShellAndResetsStaleReadyBeforeRetry() throws Exception {
        File spec = temporary.newFile("launch-1.launchspec");
        File ready = GameControllerReadiness.fileFor(spec);
        assertFalse(ready.exists());
        GameControllerReadiness.publish(spec,"launch-1");
        assertEquals("launch-1\n",new String(Files.readAllBytes(ready.toPath()),StandardCharsets.UTF_8));
        GameControllerReadiness.reset(spec);
        assertFalse(ready.exists());
        assertTrue(spec.isFile());
    }

    @Test public void anotherLaunchCannotSatisfyThisLaunchReadiness() throws Exception {
        File first=temporary.newFile("launch-1.launchspec"), second=temporary.newFile("launch-2.launchspec");
        GameControllerReadiness.publish(first,"launch-1");
        assertFalse(GameControllerReadiness.fileFor(second).exists());
        GameControllerReadiness.publish(second,"launch-2");
        GameControllerReadiness.reset(first);
        assertTrue(GameControllerReadiness.fileFor(second).isFile());
    }
}
