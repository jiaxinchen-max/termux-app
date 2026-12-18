package com.termux.app.activities.termuxbox;

import com.termux.ui.wine.domain.SharedDxvkComponents;
import java.io.*;
import java.nio.file.Files;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
public class SharedDxvkActivationTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    @Test public void publishesRawUpstreamPayloadsSideBySideAndReinstallDoesNotRetainStaleDlls() throws Exception {
        File files=temp.newFolder("files");
        TermuxBoxRepository repository=new TermuxBoxRepository(RuntimeEnvironment.getApplication(),files);
        File prepared=temp.newFolder("prepared"); payload(new File(prepared,"dxvk"),1);
        String first="shared-dxvk-2.7.1",second="shared-dxvk-gplasync-2.7.1-1";
        repository.installPackageFromPreparedDirectory(spec(first),prepared,null);
        repository.installPackageFromPreparedDirectory(spec(second),prepared,null);
        File published=new File(files,"usr/glibc/components/"+first);
        assertEquals(published,SharedDxvkComponents.payloadRoot(published));
        File stale=new File(published,"x64/d3d8.dll");Files.write(stale.toPath(),new byte[]{1});
        payload(new File(prepared,"dxvk"),2);
        repository.installPackageFromPreparedDirectory(spec(first),prepared,null);
        assertFalse(stale.exists());
        assertEquals(2,Files.readAllBytes(new File(published,"x64/d3d11.dll").toPath())[150]);
        assertEquals(1,Files.readAllBytes(new File(files,"usr/glibc/components/"+second+"/x64/d3d11.dll").toPath())[150]);
        assertTrue(new File(files,"usr/glibc/termux-box/package-manager/installed/"+first).isFile());
    }
    @Test public void rejectsMissing32BitBeforeReplacingThePublishedVersion() throws Exception {
        File files=temp.newFolder("files");
        TermuxBoxRepository repository=new TermuxBoxRepository(RuntimeEnvironment.getApplication(),files);
        File prepared=temp.newFolder("prepared");payload(prepared,1);
        String id="shared-dxvk-2.7.1";
        repository.installPackageFromPreparedDirectory(spec(id),prepared,null);
        assertTrue(new File(prepared,"x32/d3d11.dll").delete());
        try { repository.installPackageFromPreparedDirectory(spec(id),prepared,null);fail(); }
        catch(IOException expected) { assertTrue(expected.getMessage().contains("shared_dxvk_")); }
        assertEquals(1,Files.readAllBytes(new File(files,"usr/glibc/components/"+id+"/x64/d3d11.dll").toPath())[150]);
    }
    private TermuxBoxPackageSpec spec(String id) {
        return new TermuxBoxPackageSpec(id,1,"runtime","https://example.com/dxvk.tar.gz",100,"a".repeat(64));
    }
    private void payload(File root,int marker) throws Exception {
        for(String bits:new String[]{"x64","x32"})for(String name:new String[]{"d3d9.dll","d3d11.dll","dxgi.dll"}) {
            File dll=new File(root,bits+"/"+name);dll.getParentFile().mkdirs();byte[] bytes=new byte[160];
            bytes[0]='M';bytes[1]='Z';bytes[0x3c]=0x40;bytes[0x40]='P';bytes[0x41]='E';
            int machine=bits.equals("x64")?0x8664:0x14c;bytes[0x44]=(byte)machine;bytes[0x45]=(byte)(machine>>8);
            bytes[150]=(byte)marker;Files.write(dll.toPath(),bytes);
        }
    }
}
