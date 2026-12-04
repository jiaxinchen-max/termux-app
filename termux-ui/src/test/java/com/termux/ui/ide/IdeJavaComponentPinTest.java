package com.termux.ui.ide;

import java.io.*;
import java.util.Properties;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeJavaComponentPinTest {
    @Test public void pinMatchesRebuiltComponentAndCannotBeExecutedAsGradleTooling() throws Exception {
        File jar = new File(System.getProperty("ide.java.jar"));
        IdeToolingRuntime.Pin javaPin, toolingPin;
        try (InputStream input = getClass().getResourceAsStream("/ide/java/component.properties")) {
            assertNotNull(input); javaPin = new IdeToolingRuntime.Pin(input, "java-language", "Termux-Java-Language-Protocol");
        }
        try (InputStream input = getClass().getResourceAsStream("/ide/java/component.properties")) { toolingPin = new IdeToolingRuntime.Pin(input); }
        assertTrue(IdeToolingRuntime.valid(jar, javaPin));
        assertFalse(IdeToolingRuntime.valid(jar, toolingPin));
        assertTrue(javaPin.url.endsWith("androidide-java-language-" + javaPin.sha256 + ".jar"));
    }
}
