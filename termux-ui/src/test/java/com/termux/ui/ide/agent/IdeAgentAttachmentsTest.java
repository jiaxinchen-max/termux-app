package com.termux.ui.ide.agent;

import android.graphics.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeAgentAttachmentsTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    @Test public void pageSelectionIsExplicitAndBounded()throws Exception{
        assertEquals(Arrays.asList(1,2,3,5),IdeAgentAttachments.pages("1-3,5,2",10));
        for(String range:Arrays.asList("","0","2-1","1-21","9","1-2-3","1,"))try{IdeAgentAttachments.pages(range,8);fail(range);}catch(IOException expected){}
    }
    @Test public void unknownLengthStreamsStopOnActualByteLimit()throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream();try{IdeAgentAttachments.copy(new ByteArrayInputStream(new byte[65]),out,64);fail();}catch(IOException expected){assertTrue(out.size()<=64);}
    }
    @Test public void messageCarriesRealFileTextAndRestoresCompactDisplay()throws Exception{
        File conversation=temporary.newFolder();File directory=new File(conversation,"attachments/"+UUID.randomUUID());assertTrue(directory.mkdirs());Files.write(new File(directory,"source").toPath(),"ATTACHMENT_CONTENT".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        IdeAgentAttachments.Entry entry=IdeAgentAttachments.convert(new IdeAgentAttachments.Prepared(directory,"notes.txt",0),"");
        IdeAgentAttachments.Message message=IdeAgentAttachments.message(conversation,"Summarize",Collections.singletonList(entry));assertTrue(message.text.contains("ATTACHMENT_CONTENT"));assertEquals("Summarize\n📎 notes.txt",message.display);assertEquals(0,message.images.length());
        IdeAgentAttachments.Message history=IdeAgentAttachments.restore(conversation,message.text);assertNotNull(history);assertEquals(message.display,history.display);assertFalse(history.display.contains("ATTACHMENT_CONTENT"));assertTrue(new File(directory,".sent").isFile());
        assertNull(IdeAgentAttachments.restore(temporary.newFolder(),message.text));
    }
    @Test public void onlyAttachmentMessageIsNonemptyAndImagesUseReferences()throws Exception{
        File conversation=temporary.newFolder(),directory=new File(conversation,"attachments/"+UUID.randomUUID());assertTrue(directory.mkdirs());
        Files.write(new File(directory,"source").toPath(),Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jQZkAAAAASUVORK5CYII="));
        IdeAgentAttachments.Entry entry=IdeAgentAttachments.convert(new IdeAgentAttachments.Prepared(directory,"blue.png",0),"");
        IdeAgentAttachments.Message message=IdeAgentAttachments.message(conversation,"",Collections.singletonList(entry));assertTrue(message.text.contains("请分析以下附件"));assertEquals(1,message.images.length());assertTrue(message.images.getJSONObject(0).getString("path").startsWith("attachments/"));assertFalse(message.images.toString().contains("base64"));assertEquals(1,IdeAgentAttachments.restore(conversation,message.text).previews.size());
    }
}
