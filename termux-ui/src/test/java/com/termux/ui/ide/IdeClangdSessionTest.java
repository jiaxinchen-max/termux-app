package com.termux.ui.ide;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeClangdSessionTest {
    @Test public void nativeEditsReproduceDraftsWithoutReplacingTheUnchangedPreamble() throws Exception {
        String before="#include <vector>\nvoid f(){ values.siTail; }\n";
        String after=before.replace("siTail","sizTail");
        JSONObject change=IdeClangdSession.change(before,after);
        assertEquals("z",change.getString("text"));
        assertEquals(1,change.getJSONObject("range").getJSONObject("start").getInt("line"));
        assertEquals(after,apply(before,change));
    }
    @Test public void editsKeepEmojiAndWindowsNewlineBoundariesValid() throws Exception {
        String[][] pairs={{"a😀b","a😺b"},{"a\r\nb","a\r\nc"},{"a\r\nb","a\nb"},
            {"a\nb","a\r\nb"},{"😀\r\n","x😀\r\n"},{"a",""},{"","😀\r\n"},{"same","same"},
            {"a\r\nb\r\nc","a\r\nlong\r\nc"}};
        for(String[] pair:pairs)assertEquals(pair[0]+" -> "+pair[1],pair[1],apply(pair[0],IdeClangdSession.change(pair[0],pair[1])));
    }
    private static String apply(String before,JSONObject edit) throws Exception {
        JSONObject range=edit.getJSONObject("range");
        int start=offset(before,range.getJSONObject("start")),end=offset(before,range.getJSONObject("end"));
        assertTrue(end>=start);
        return before.substring(0,start)+edit.getString("text")+before.substring(end);
    }
    private static int offset(String text,JSONObject position) throws Exception {
        int line=position.getInt("line"),column=position.getInt("character"),index=0;
        for(int row=0;row<line;row++) {
            while(index<text.length()&&text.charAt(index)!='\r'&&text.charAt(index)!='\n')index++;
            if(text.charAt(index++)=='\r'&&index<text.length()&&text.charAt(index)=='\n')index++;
        }
        int result=index+column;
        assertFalse(result>0&&result<text.length()&&Character.isHighSurrogate(text.charAt(result-1))&&Character.isLowSurrogate(text.charAt(result)));
        assertFalse(result>0&&result<text.length()&&text.charAt(result-1)=='\r'&&text.charAt(result)=='\n');
        return result;
    }
}
