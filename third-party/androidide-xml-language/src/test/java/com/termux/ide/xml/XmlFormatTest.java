package com.termux.ide.xml;

import org.junit.Test;
import static org.junit.Assert.*;

public class XmlFormatTest {
    private String format(String text) throws Exception { return XmlFormat.format(text, "file:///project/layout.xml"); }
    @Test public void androidLayoutAndManifestAreFormattedAndIdempotent() throws Exception {
        for (String xml : new String[] {
            "<?xml version=\"1.0\" encoding=\"utf-8\"?><LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\" android:layout_width=\"match_parent\" android:layout_height=\"match_parent\"><TextView android:text=\"@string/hello\" android:layout_width=\"wrap_content\" android:layout_height=\"wrap_content\"/></LinearLayout>",
            "<manifest xmlns:android=\"http://schemas.android.com/apk/res/android\" package=\"example\"><application android:label=\"@string/app_name\"><activity android:name=\".MainActivity\"/></application></manifest>"
        }) {
            String result = format(xml);
            assertTrue(result.contains("\n")); assertTrue(result.contains("    <"));
            assertEquals(result, format(result));
        }
    }
    @Test public void androidResourceMixedContentAndEscapesRemainByteExact() throws Exception {
        String content = " Hello  <b>world 😀</b>  &amp; &#x41;\\n ";
        String result = format("<resources><string name=\"hello\">" + content + "</string><string name=\"blank\">   </string>"
            + "<string name=\"empty_markup\"> <b/> </string></resources>");
        assertTrue(result, result.contains(">" + content + "</string>"));
        assertTrue(result.contains(">   </string>")); assertEquals(result, format(result));
        assertTrue(result.contains("> <b/> </string>"));
    }
    @Test public void xmlSpaceCommentsCdataAndProcessingInstructionsSurvive() throws Exception {
        String content = "\n <a>  x  </a>\n  <b/> \n";
        String xml = "<?test value?><root><!--line one\nline two--><pre xml:space=\"preserve\">" + content
            + "</pre><data><![CDATA[ <x> & text\n  value ]]></data></root>";
        String result = format(xml);
        assertTrue(result.contains(content));
        assertTrue(result.contains("<!--line one\nline two-->"));
        assertTrue(result.contains("<![CDATA[ <x> & text\n  value ]]>"));
        assertTrue(result.contains("<?test value?>"));
    }
    @Test public void crlfAndBomAreRetained() throws Exception {
        String result = format("\ufeff<root>\r\n<a/>\r\n</root>\r\n");
        assertTrue(result.startsWith("\ufeff"));
        assertTrue(result.contains("\r\n"));
        assertFalse(result.replace("\r\n", "").contains("\n"));
    }
    @Test public void malformedEntitiesDoctypeDepthAndSizeAreRejected() throws Exception {
        for (String xml : new String[] {"<root><unclosed></root>", "<root>&unknown;</root>",
            "<!DOCTYPE root [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><root>&x;</root>",
            "<x>".repeat(257) + "</x>".repeat(257), "<root>" + "x".repeat(128 * 1024) + "</root>"}) {
            try { format(xml); fail("Accepted unsupported XML"); } catch (Exception expected) { }
        }
    }
}
