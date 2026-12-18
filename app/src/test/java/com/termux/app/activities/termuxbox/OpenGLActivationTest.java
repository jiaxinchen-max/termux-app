package com.termux.app.activities.termuxbox;
import com.termux.ui.wine.domain.OpenGLComponents;
import java.io.*;import java.nio.file.*;
import org.junit.*;import org.junit.rules.TemporaryFolder;import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;import org.robolectric.RuntimeEnvironment;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
public class OpenGLActivationTest {
 @Rule public TemporaryFolder temp=new TemporaryFolder();
 @Test public void selectedServerIsPrivateAndBadReplacementPreservesBothPreviousAndOtherVersion()throws Exception{
  File files=temp.newFolder(),source=temp.newFolder();elf(new File(source,"bin/virgl_test_server"),1);elf(new File(source,"lib/libvirglrenderer.so"),1);
  TermuxBoxRepository repo=new TermuxBoxRepository(RuntimeEnvironment.getApplication(),files);
  String a=OpenGLComponents.DEFAULT_HOST,b=OpenGLComponents.HOSTS.get(1);
  repo.installPackageFromPreparedDirectory(spec(a),source,null);repo.installPackageFromPreparedDirectory(spec(b),source,null);
  File selected=OpenGLComponents.publishedDirectory(files,a),other=OpenGLComponents.publishedDirectory(files,b);
  assertTrue(new File(selected,"bin/virgl_test_server").isFile());
  elf(new File(source,"bin/virgl_test_server"),2);Files.delete(new File(source,"lib/libvirglrenderer.so").toPath());
  try{repo.installPackageFromPreparedDirectory(spec(a),source,null);fail();}catch(IOException expected){}
  assertEquals(1,Files.readAllBytes(new File(selected,"bin/virgl_test_server").toPath())[23]);
  assertTrue(new File(other,"bin/virgl_test_server").isFile());assertFalse(new File(files,"usr/bin/virgl_test_server").exists());
 }
 private TermuxBoxPackageSpec spec(String id){return new TermuxBoxPackageSpec(id,1,"runtime","https://example.com/original.deb",100,"a".repeat(64));}
 private void elf(File f,int marker)throws Exception{f.getParentFile().mkdirs();byte[] b=new byte[128];b[0]=0x7f;b[1]='E';b[2]='L';b[3]='F';b[4]=2;b[5]=1;b[18]=(byte)183;b[23]=(byte)marker;Files.write(f.toPath(),b);f.setExecutable(true);}
}
