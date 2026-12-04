package com.termux.ui.ide;

import java.io.*;
import java.util.Properties;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeXmlComponentPinTest {
    @Test public void xmlRequiresTheExactPublishedToolingAndCannotBeUsedAsJavaOrGradleServer() throws Exception {
        IdeToolingRuntime.Pin xml, javaPin, tooling;
        try (InputStream input = getClass().getResourceAsStream("/ide/xml/component.properties")) {
            assertNotNull(input); xml = new IdeToolingRuntime.Pin(input, "xml-language", "Termux-XML-Language-Protocol");
        }
        try (InputStream input = getClass().getResourceAsStream("/ide/tooling/component.properties")) { tooling = new IdeToolingRuntime.Pin(input); }
        try (InputStream input = getClass().getResourceAsStream("/ide/xml/component.properties")) {
            javaPin = new IdeToolingRuntime.Pin(input, "java-language", "Termux-Java-Language-Protocol");
        }
        File jar = new File(System.getProperty("ide.xml.jar"));
        assertEquals(tooling.sha256, xml.toolingSha256);
        assertTrue(xml.url.endsWith("androidide-xml-language-" + xml.sha256 + ".jar"));
        assertTrue(IdeToolingRuntime.valid(jar, xml));
        assertFalse(IdeToolingRuntime.valid(jar, javaPin));
        Properties changed = new Properties();
        try (InputStream input = getClass().getResourceAsStream("/ide/xml/component.properties")) { changed.load(input); }
        changed.setProperty("toolingSha256", "0".repeat(64));
        ByteArrayOutputStream output = new ByteArrayOutputStream(); changed.store(output, null);
        IdeToolingRuntime.Pin incompatible = new IdeToolingRuntime.Pin(new ByteArrayInputStream(output.toByteArray()), "xml-language", "Termux-XML-Language-Protocol");
        assertFalse(IdeToolingRuntime.valid(jar, incompatible));
    }
}
