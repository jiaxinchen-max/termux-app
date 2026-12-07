package com.termux.ui.ide;

import com.termux.ide.debug.DebugWire;
import org.junit.Test;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

public class IdeDebugProtocolTest {
    @Test public void fragmentedFramesPreserveUnicodeEscapesEmptyFieldsAndBoundaries()throws Exception {
        List<String> fields=Arrays.asList("1","event","/a b/中文\\file.java","\n\t\u0000","");
        ByteArrayOutputStream out=new ByteArrayOutputStream();DebugWire.write(out,fields);DebugWire.write(out,"2","result","");
        InputStream split=new FilterInputStream(new ByteArrayInputStream(out.toByteArray())){@Override public int read(byte[] b,int o,int n)throws IOException{return super.read(b,o,Math.min(1,n));}};
        assertEquals(fields,DebugWire.read(split));assertEquals(Arrays.asList("2","result",""),DebugWire.read(split));assertNull(DebugWire.read(split));
    }
    @Test public void invalidFramesCannotAllocateUnboundedOrReturnPartialMessages()throws Exception {
        for(byte[] invalid:new byte[][]{{0,0,0,0},{127,-1,-1,-1},{0,0,0,4,65,65},{0,0,0,1,37}})
            assertThrows(IOException.class,()->DebugWire.read(new ByteArrayInputStream(invalid)));
    }
    @Test public void codecMatchesStandardBase64AndRejectsInvalidPadding()throws Exception {
        Random random=new Random(1701);
        for(int length=0;length<128;length++) {
            StringBuilder text=new StringBuilder();for(int n=0;n<length;n++)text.append((char)random.nextInt(0xd7ff));
            List<String> values=Arrays.asList("wire",text.toString(),"", "路径🧪");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();DebugWire.write(bytes,values);
            DataInputStream input=new DataInputStream(new ByteArrayInputStream(bytes.toByteArray()));int count=input.readInt();byte[] payload=new byte[count];input.readFully(payload);
            String[] encoded=new String(payload,"US-ASCII").split("\t",-1);
            for(int n=0;n<values.size();n++)assertEquals(Base64.getEncoder().encodeToString(values.get(n).getBytes("UTF-8")),encoded[n]);
            assertEquals(values,DebugWire.read(new ByteArrayInputStream(bytes.toByteArray())));
        }
        for(String bad:Arrays.asList("=AAA","A=AA","AA=A","AB==","AAB=","AA==AAAA","AAA","AAAA=")) {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream data=new DataOutputStream(bytes);data.writeInt(bad.length());data.writeBytes(bad);
            assertThrows(bad,IOException.class,()->DebugWire.read(new ByteArrayInputStream(bytes.toByteArray())));
        }
    }
    @Test public void miResultsAsyncStreamsAndRepeatedNamedListEntriesAreParsed()throws Exception {
        IdeMi record=IdeMi.parse("17^done,stack=[frame={level=\"0\",func=\"twice\",fullname=\"/tmp/a b.c\",line=\"4\"},frame={level=\"1\",func=\"main\"}]");
        assertEquals("17",record.token);assertEquals('^',record.type);assertEquals("done",record.kind);
        List<Object> frames=IdeMi.list(record.values.get("stack"));assertEquals(2,frames.size());assertEquals("main",IdeMi.text(IdeMi.object(IdeMi.object(frames.get(1)).get("frame")),"func"));
        assertEquals("breakpoint-hit",IdeMi.text(IdeMi.parse("*stopped,reason=\"breakpoint-hit\",thread-id=\"1\"").values,"reason"));
        assertEquals("hello\n中文\\\"",IdeMi.parse("~\"hello\\n\\344\\270\\255\\346\\226\\207\\\\\\\"\"").text);
        String path="/a \"b\"/中文\n\\c.c";assertEquals(path,IdeMi.parse("@"+IdeMi.quote(path)).text);
    }
    @Test public void gdb18StyledStartupAcceptsGnuEscapeAndSubsequentResults()throws Exception {
        // Captured from Termux GDB 18.1 before the MI command loop starts.
        String[] records={
            "~\"\\e[32;49;22;23;24;27mhttp://www.gnu.org/software/gdb/documentation/\\e[m.\\n\"",
            "~\"For help, type \\\"\\e[39;49;1;23;24;27mhelp\\e[m\\\".\\n\"",
            "~\"Type \\\"\\e[39;49;1;23;24;27mapropos word\\e[m\\\" to search for commands related to \\\"word\\\".\\n\""
        };
        String esc="\u001b";
        String[] decoded={esc+"[32;49;22;23;24;27mhttp://www.gnu.org/software/gdb/documentation/"+esc+"[m.\n",
            "For help, type \""+esc+"[39;49;1;23;24;27mhelp"+esc+"[m\".\n",
            "Type \""+esc+"[39;49;1;23;24;27mapropos word"+esc+"[m\" to search for commands related to \"word\".\n"};
        for(int n=0;n<records.length;n++)assertEquals(decoded[n],IdeMi.parse(records[n]).text);
        assertEquals("done",IdeMi.parse("1^done").kind);
        assertEquals("breakpoint-hit",IdeMi.text(IdeMi.parse("*stopped,reason=\"breakpoint-hit\"").values,"reason"));
    }
    @Test public void malformedOrExcessivelyNestedMiFailsClosed() {
        for(String bad:Arrays.asList("^done,a=\"unterminated","^done,a=\"x\",a=\"y\"","^done,a=[{x=\"v\"}","^done,a=\"\\q\"","^done,a="+String.join("",Collections.nCopies(40,"["))+"\"v\""+String.join("",Collections.nCopies(40,"]"))))
            assertThrows(bad,IOException.class,()->IdeMi.parse(bad));
    }
}
