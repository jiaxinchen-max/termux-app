package com.termux.ui.ide.agent;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class IdeAgentTextBlocksTest {
    @Test public void partitionsReconstructOriginalAndNeverCutSurrogatePairs() {
        for(String source:Arrays.asList("", "段落。".repeat(20000), "x😀".repeat(20000),
            "# Heading\n\nparagraph\n\n```java\nx\n\ny\n```\n\nend",
            "- one\n\n  nested\n\n- two\n\nend", "> first\n\n> second\n\nend")) {
            StringBuilder reconstructed=new StringBuilder();int end=0;
            for(IdeAgentTextBlocks.Part part:IdeAgentTextBlocks.split(source)) {
                assertEquals(end,part.start);assertEquals(source.substring(part.start,part.end),part.text);
                assertEquals(part.end,IdeAgentTextBlocks.unicodeBoundary(source,part.end));
                reconstructed.append(part.text);end=part.end;
            }
            assertEquals(source,reconstructed.toString());
        }
    }
    @Test public void preservesFencesLooseListsQuotesAndReferenceContext() {
        for(String source:Arrays.asList("```java\nx\n\ny\n```", "~~~\nx\n\ny\n~~~",
            "- first\n\n- second", "- first\n\n  continuation", "> first\n\n> second",
            "[link][ref]\n\nother\n\n[ref]: https://example.org"))
            assertEquals(source,1,IdeAgentTextBlocks.split(source).size());
    }
    @Test public void completedParagraphBoundariesStayStableDuringAppend() {
        String prefix="First **paragraph**.\n\n```java\nint n=2;\n```\n\n";
        List<IdeAgentTextBlocks.Part> first=IdeAgentTextBlocks.split(prefix+"tail");
        List<IdeAgentTextBlocks.Part> next=IdeAgentTextBlocks.split(prefix+"tail grows longer");
        assertEquals(3,first.size());assertEquals(first.get(0).text,next.get(0).text);
        assertEquals(first.get(1).text,next.get(1).text);
        for(IdeAgentTextBlocks.Part part:IdeAgentTextBlocks.split("普通文本。".repeat(32000)))assertTrue(part.text.length()<=4096);
    }
    @Test public void incrementalScanMatchesFreshBoundariesIncludingLateReferences(){
        String source="First **paragraph**.\n\n```java\nint a=1;\n\nint b=2;\n```\n\nTail\n\n[reference][r]\n\n[r]: https://example.org";
        IdeAgentTextBlocks.Cursor cursor=new IdeAgentTextBlocks.Cursor();
        for(int end=0;end<=source.length();end++){
            String snapshot=source.substring(0,end);List<IdeAgentTextBlocks.Part> actual=cursor.split(snapshot),expected=IdeAgentTextBlocks.split(snapshot);
            assertEquals(snapshot,expected.size(),actual.size());
            for(int i=0;i<expected.size();i++){assertEquals(expected.get(i).text,actual.get(i).text);assertEquals(expected.get(i).start,actual.get(i).start);}
        }
        assertEquals(1,cursor.split("replacement").size());
    }
}
