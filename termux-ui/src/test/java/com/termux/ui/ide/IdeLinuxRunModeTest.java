package com.termux.ui.ide;

import android.content.Context;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeLinuxRunModeTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    IdeLinuxProject project(String framework)throws Exception {
        File root=temp.newFolder();Files.write(new File(root,"CMakeLists.txt").toPath(),new byte[0]);
        if(framework!=null)Files.write(new File(root,IdeLinuxProject.MARKER).toPath(),
            ("{\"version\":1,\"environment\":\"termux-native\",\"framework\":\""+framework+"\"}").getBytes(StandardCharsets.UTF_8));
        return new IdeLinuxProject(root);
    }
    @Test public void defaultsRespectGuiMarkersAndPlainCmakeNeedsNoGraphics()throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        for(String framework:new String[]{"gtk3","qt6"})assertEquals("graphics",IdeLinuxRunMode.read(context,project(framework),"app"));
        assertEquals("console",IdeLinuxRunMode.read(context,project("console"),"hello"));
        assertEquals("console",IdeLinuxRunMode.read(context,project(null),"app"));
    }
    @Test public void oldPreferencesCannotOverrideCreationTimeType()throws Exception {
        Context context=RuntimeEnvironment.getApplication();IdeLinuxProject first=project("gtk3"),second=project(null);
        context.getSharedPreferences("termux_ide",0).edit().putString("linux-run-mode:"+first.root+":app","console")
            .putString("linux-run-mode:"+second.root+":app","graphics").commit();
        assertEquals("graphics",IdeLinuxRunMode.read(context,first,"app"));
        assertEquals("console",IdeLinuxRunMode.read(context,second,"app"));
        assertThrows(IOException.class,()->IdeLinuxRunMode.require("guess"));
    }
}
