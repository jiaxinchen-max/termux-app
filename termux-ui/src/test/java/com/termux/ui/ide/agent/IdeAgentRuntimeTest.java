package com.termux.ui.ide.agent;

import android.content.Context;
import android.content.ContextWrapper;
import java.io.File;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class IdeAgentRuntimeTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private Context context;
    private IdeAgentRuntime runtime;

    @Before public void create() throws Exception {
        File files = temporary.newFolder("files");
        context = new ContextWrapper(RuntimeEnvironment.getApplication()) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getFilesDir() { return files; }
        };
        runtime = new IdeAgentRuntime(context);
        Files.createDirectories(runtime.root.toPath());
    }

    @Test public void freshRuntimeContainsEveryBundledModule() throws Exception {
        copyBridge();
        int modules = 0;
        for (String name : context.getAssets().list("ide/agent")) {
            if (!name.endsWith(".mjs")) continue;
            modules++;
            File installed = new File(runtime.root, name);
            assertTrue("Missing runtime module: " + name, installed.isFile());
            try (InputStream asset = context.getAssets().open("ide/agent/" + name)) {
                assertArrayEquals(name, read(asset), Files.readAllBytes(installed.toPath()));
            }
        }
        assertTrue("Agent modules must be present in the test assets", modules > 0);
    }

    @Test public void refreshRestoresMissingDependencyWithoutChangingEngineOrState() throws Exception {
        Files.createDirectories(runtime.engine.toPath());
        File marker = new File(runtime.engine, ".verified");
        File state = new File(runtime.root, "existing-state.json");
        byte[] saved = "existing installation data".getBytes(StandardCharsets.UTF_8);
        Files.write(marker.toPath(), saved);
        Files.write(state.toPath(), saved);
        copyBridge();
        File dependency = new File(runtime.root, "reasoning-budget.mjs");
        Files.deleteIfExists(dependency.toPath());
        Files.write(new File(runtime.root, "request-policy.mjs").toPath(), new byte[0]);

        copyBridge();

        assertTrue("Upgrade must repair a missing imported module", dependency.isFile());
        try (InputStream asset = context.getAssets().open("ide/agent/reasoning-budget.mjs")) {
            assertArrayEquals(read(asset), Files.readAllBytes(dependency.toPath()));
        }
        try (InputStream asset = context.getAssets().open("ide/agent/request-policy.mjs")) {
            assertArrayEquals(read(asset), Files.readAllBytes(new File(runtime.root, "request-policy.mjs").toPath()));
        }
        assertArrayEquals(saved, Files.readAllBytes(marker.toPath()));
        assertArrayEquals(saved, Files.readAllBytes(state.toPath()));
    }

    private void copyBridge() throws Exception {
        Method copy = IdeAgentRuntime.class.getDeclaredMethod("copyBridge");
        copy.setAccessible(true);
        copy.invoke(runtime);
    }

    private static byte[] read(InputStream input) throws Exception {
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int size; (size = input.read(buffer)) != -1;) output.write(buffer, 0, size);
        return output.toByteArray();
    }
}
