package com.termux.ui.ide;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeDebugBuildTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private void write(File root,String name,String text)throws Exception{File file=new File(root,name);file.getParentFile().mkdirs();Files.write(file.toPath(),text.getBytes("UTF-8"));}
    @Test public void distributionIdentityCoversLibrariesAndRejectsSymlinkEscapes()throws Exception {
        File root=temporary.newFolder(),executable=new File(root,"bin/application");write(root,"bin/application","java main");write(root,"lib/main.jar","first");
        String before=IdeDebugTask.artifact(executable,true);write(root,"lib/main.jar","changed");assertNotEquals(before,IdeDebugTask.artifact(executable,true));
        Files.createSymbolicLink(new File(root,"lib/escape.jar").toPath(),temporary.newFile().toPath());assertThrows(IOException.class,()->IdeDebugTask.artifact(executable,true));
    }
    @Test public void nativeArtifactUsesStreamingSha256AndChangesWithTheExecutable()throws Exception {
        File executable=temporary.newFile();
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",IdeDebugTask.artifact(executable,false));
        Files.write(executable.toPath(),"abc".getBytes("UTF-8"));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",IdeDebugTask.artifact(executable,false));
    }
    @Test public void realGradleBuildKeepsModuleOutputsSeparateAndAddsSourceAndVariableTables()throws Exception {
        File root=temporary.newFolder(),debug=new File(root,"build/termux-debug-java"),job=temporary.newFolder();
        write(root,"settings.gradle","rootProject.name='debug-app'\ninclude 'lib'\n");
        write(root,"build.gradle","plugins { id 'application' }\ndependencies { implementation project(':lib') }\napplication { mainClass='Main' }\n");
        write(root,"lib/build.gradle","plugins { id 'java-library' }\n");
        write(root,"src/main/java/Main.java","public class Main { public static void main(String[] args) { int value=Lib.value(); System.out.println(value); } }\n");
        write(root,"lib/src/main/java/Lib.java","public class Lib { public static int value(){ return 7; } }\n");
        File init=IdeDebugTask.javaInit(job,debug),log=new File(job,"gradle.log");
        ProcessBuilder builder=new ProcessBuilder(new File(System.getProperty("ide.tooling.gradle"),"bin/gradle").getPath(),"--no-daemon","--offline","--console=plain","--max-workers=2","-I",init.getPath(),"installDist").directory(root).redirectErrorStream(true).redirectOutput(log);
        builder.environment().put("GRADLE_USER_HOME",new File(job,"gradle-user").getPath());
        Process process=builder.start();
        try{assertTrue("Nested Gradle timeout: "+log,process.waitFor(90,TimeUnit.SECONDS));assertEquals(new String(Files.readAllBytes(log.toPath()),"UTF-8"),0,process.exitValue());}finally{process.destroyForcibly();}
        File main=new File(debug,"classes/java/main/Main.class"),library=new File(debug,"modules/lib/classes/java/main/Lib.class");assertTrue(main.isFile());assertTrue(library.isFile());
        String bytecode=new String(Files.readAllBytes(main.toPath()),java.nio.charset.StandardCharsets.ISO_8859_1);assertTrue(bytecode.contains("SourceFile"));assertTrue(bytecode.contains("LineNumberTable"));assertTrue(bytecode.contains("LocalVariableTable"));
        assertTrue(new File(debug,"install/debug-app/bin/debug-app").isFile());assertFalse(new File(root,"build/classes").exists());assertFalse(new File(root,"lib/build").exists());
        assertFalse(new String(Files.readAllBytes(new File(root,"build.gradle").toPath()),"UTF-8").contains("debugLevel"));
    }
}
