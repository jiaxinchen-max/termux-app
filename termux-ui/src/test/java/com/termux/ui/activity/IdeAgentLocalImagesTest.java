package com.termux.ui.activity;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.file.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeAgentLocalImagesTest {
    @Rule public org.junit.rules.TemporaryFolder temporary=new org.junit.rules.TemporaryFolder();
    @Test public void resolvesProjectPathsAndRejectsTraversalAndLinkedOutsideFiles()throws Exception {
        File project=temporary.newFolder("project"),conversation=temporary.newFolder("conversation"),other=temporary.newFile("outside.png");
        File image=new File(project,"some image.png");Files.write(image.toPath(),new byte[]{1});IdeAgentLocalImages files=new IdeAgentLocalImages(project,conversation);
        assertEquals(image.getCanonicalFile(),files.checked("some%20image.png"));assertEquals(image.getCanonicalFile(),files.checked(image.toURI().toString()));
        assertThrows(IOException.class,()->files.checked("../outside.png"));assertThrows(IOException.class,()->files.checked(".ssh/private.png"));assertThrows(IOException.class,()->files.checked("content://outside/image"));
        Files.createSymbolicLink(new File(project,"linked.png").toPath(),other.toPath());assertThrows(IOException.class,()->files.checked("linked.png"));
        Files.createSymbolicLink(new File(conversation,"images").toPath(),temporary.getRoot().toPath());assertThrows(IOException.class,()->files.checked(other.toURI().toString()));
    }
}
