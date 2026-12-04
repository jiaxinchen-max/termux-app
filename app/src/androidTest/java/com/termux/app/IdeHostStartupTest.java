package com.termux.app;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.shared.file.FileUtils;
import java.io.File;
import java.io.FileOutputStream;
import java.util.UUID;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Run in the real application: a test-only Application must not hide startup failures. */
@RunWith(AndroidJUnit4.class)
public class IdeHostStartupTest {
    @Test public void realApplicationRetainsGuavaFileApisNeededBySocketStartup() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getApplicationContext() instanceof TermuxApplication);
        assertNotNull(Class.forName("com.google.common.io.RecursiveDeleteOption", true, context.getClassLoader()));
        File root = new File(context.getCacheDir(), "ide-startup-" + UUID.randomUUID());
        File nested = new File(root, "nested"); assertTrue(nested.mkdirs());
        try {
            try (FileOutputStream output = new FileOutputStream(new File(nested, "probe"))) { output.write(42); }
            assertNull(FileUtils.deleteFile("startup regression", root.getPath(), true));
            assertFalse(root.exists());
        } finally {
            FileUtils.deleteFile("startup regression cleanup", root.getPath(), true);
        }
    }
}
