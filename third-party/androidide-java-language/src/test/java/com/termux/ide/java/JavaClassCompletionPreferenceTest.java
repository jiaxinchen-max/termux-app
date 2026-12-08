package com.termux.ide.java;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaClassCompletionPreferenceTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private List<JavaAnalysis.Item> complete(String marked, Boolean setting) throws Exception {
        File project = temporary.newFolder();
        File demo = new File(project, "Demo.java");
        List<JavaAnalysis.Input> inputs = Arrays.asList(
            new JavaAnalysis.Input(demo, marked.replace("|", "")),
            new JavaAnalysis.Input(new File(project, "RainbowWidget.java"), "package lib; public class RainbowWidget { public int rainbowMember; }"));
        try (JavaAnalysis analysis = new JavaAnalysis(inputs, Collections.emptyList(), Collections.emptyList(), "17", false)) {
            return analysis.complete(demo, marked.indexOf('|'), setting);
        }
    }

    private static JavaAnalysis.Item item(List<JavaAnalysis.Item> items, String name) {
        return items.stream().filter(item -> item.name.equals(name)).findFirst().orElse(null);
    }

    @Test public void lowercaseOptionEnablesClassLookupAndKeepsScopeMembers() throws Exception {
        String text = "class Demo { int rainbowLocal; int m() { return rainbowW|; } int n() { return rainbowL|; } }";
        String classRequest = text.replace("rainbowL|", "0");
        assertNull(item(complete(classRequest, false), "RainbowWidget"));
        assertNull(item(complete(classRequest, null), "RainbowWidget"));
        JavaAnalysis.Item found = item(complete(classRequest, true), "RainbowWidget");
        assertNotNull(found);
        assertEquals("CASE_INSENSITIVE_PREFIX", found.identifierClassMatch);
        assertEquals("lib.RainbowWidget", found.importEdit.name);
        String scopeRequest = text.replace("rainbowW|", "0");
        for (Boolean setting : Arrays.asList(false, true)) {
            JavaAnalysis.Item member = item(complete(scopeRequest, setting), "rainbowLocal");
            assertNotNull(member);
            assertNull(member.identifierClassMatch);
        }
    }

    @Test public void uppercaseStillQueriesClassesAndUpstreamFuzzyMatchIsApplied() throws Exception {
        assertNotNull(item(complete("class Demo { Rain| value; }", false), "RainbowWidget"));
        JavaAnalysis.Item partial = item(complete("class Demo { RainbowWidgt| value; }", false), "RainbowWidget");
        assertNotNull(partial);
        assertEquals("PARTIAL_MATCH", partial.identifierClassMatch);
        assertEquals("lib.RainbowWidget", partial.importEdit.name);
    }

    @Test public void importPathAndReceiverDoNotUseIdentifierMatching() throws Exception {
        assertNull(item(complete("import lib.rain|; class Demo {}", true), "RainbowWidget"));
        JavaAnalysis.Item imported = item(complete("import lib.Rain|; class Demo {}", true), "RainbowWidget");
        assertNotNull(imported);
        assertNull(imported.identifierClassMatch);
        String receiver = "import lib.RainbowWidget; class Demo { int x = new RainbowWidget().rain|; }";
        JavaAnalysis.Item member = item(complete(receiver, true), "rainbowMember");
        assertNotNull(member);
        assertNull(member.identifierClassMatch);
        assertNull(item(complete(receiver, true), "RainbowWidget"));
    }
}
