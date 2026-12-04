package com.termux.ui.ide;

import java.io.IOException;
import java.util.Collections;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeImportActionTest {
    @Test public void deletedImportMapsUnchangedBodyAndSelectionByActualDelta() throws Exception {
        String before = "package demo;\r\nimport java.util.List;\r\nimport java.util.Set;\r\n/** docs 😀 */\r\nclass Demo {List<?> xs;}\r\n";
        String after = before.replace("import java.util.Set;\r\n", "");
        IdeImportAction.Plan plan = IdeImportAction.plan(before, after);
        assertTrue(plan.changed()); assertEquals(after, before.substring(0, plan.start) + plan.replacement + before.substring(plan.end));
        assertEquals(after.indexOf("xs"), plan.map(before.indexOf("xs")));
        assertEquals(after.indexOf("xs") + 2, plan.map(before.indexOf("xs") + 2));
        assertTrue(plan.previewBefore.contains("import java.util.Set;")); assertFalse(plan.previewAfter.contains("import java.util.Set;"));
        assertFalse(plan.matches(before + " "));
    }
    @Test public void commonPrefixAndSuffixNeverSplitSurrogatesOrCrLf() throws Exception {
        for (String[] pair : new String[][]{{"a😀z", "a😁z"}, {"a\r\nb", "a\nb"}, {"😀\r\nx", "😀\r\ny"}, {"ab", ""}, {"", "abc"}}) {
            IdeImportAction.Plan plan = IdeImportAction.plan(pair[0], pair[1]);
            assertEquals(pair[1], pair[0].substring(0, plan.start) + plan.replacement + pair[0].substring(plan.end));
            if (plan.start > 0 && plan.start < pair[0].length()) {
                assertFalse(Character.isHighSurrogate(pair[0].charAt(plan.start - 1)));
                assertFalse(pair[0].charAt(plan.start - 1) == '\r' && pair[0].charAt(plan.start) == '\n');
            }
            if (plan.end > 0 && plan.end < pair[0].length()) {
                assertFalse(Character.isHighSurrogate(pair[0].charAt(plan.end - 1)));
                assertFalse(pair[0].charAt(plan.end - 1) == '\r' && pair[0].charAt(plan.end) == '\n');
            }
        }
    }
    @Test public void reorderedBlockProvidesWholeLinePreviewAndClampsChangedHeaderCursor() throws Exception {
        String before = "import z.Z;\nimport a.A;\nclass Demo{}";
        String after = "import a.A;\nimport z.Z;\nclass Demo{}";
        IdeImportAction.Plan plan = IdeImportAction.plan(before, after);
        assertTrue(plan.previewBefore.startsWith("import z.Z;")); assertTrue(plan.previewAfter.startsWith("import a.A;"));
        assertTrue(plan.map(plan.start + 1) >= plan.start); assertTrue(plan.map(plan.end) <= after.length());
        assertEquals(after.indexOf("class"), plan.map(before.indexOf("class")));
    }
    @Test public void noChangeAndCapacityAreExplicit() throws Exception {
        for (String value : new String[]{"", "class Demo{}\r\n"}) assertFalse(IdeImportAction.plan(value, value).changed());
        String tooLarge = String.join("", Collections.nCopies(IdeEditorBuffer.MAX_LENGTH + 1, "x"));
        try { IdeImportAction.plan("class Demo{}", tooLarge); fail("Oversized preview accepted"); } catch (IOException expected) { }
    }
}
