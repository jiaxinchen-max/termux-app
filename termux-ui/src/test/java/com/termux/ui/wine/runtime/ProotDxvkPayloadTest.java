package com.termux.ui.wine.runtime;

import com.termux.ui.wine.domain.ProotDxvkPayload;
import com.termux.ui.wine.domain.RuntimeTranslator;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ProotDxvkPayloadTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private File payload(int high) throws Exception {
        File root = temp.newFolder();
        pair(root, high == 0x8664 ? "x64" : "arm64ec", high);
        pair(root, "x32", 0x14c);
        return root;
    }
    private void pair(File root, String bits, int machine) throws Exception {
        File directory = new File(root, bits); directory.mkdirs();
        for (String name : Arrays.asList("d3d9.dll", "d3d11.dll", "dxgi.dll")) {
            byte[] pe = new byte[128]; pe[0]='M';pe[1]='Z';pe[60]=64;pe[64]='P';pe[65]='E';
            pe[68]=(byte)machine;pe[69]=(byte)(machine>>>8);pe[87]=0x20;
            Files.write(new File(directory,name).toPath(),pe);
        }
    }
    @Test public void existingX64X86WorksOnBothWineArchitectures() throws Exception {
        File root=payload(0x8664);
        for(RuntimeTranslator translator:Arrays.asList(RuntimeTranslator.BOX64,RuntimeTranslator.HANGOVER)) {
            File[] selected=ProotDxvkPayload.resolve(root,translator);
            assertEquals("x64",selected[0].getName());assertEquals("x32",selected[1].getName());
        }
    }
    @Test public void hangoverPrefersArm64ecFromSamePackageWhileBox64KeepsX64() throws Exception {
        File root=payload(0x8664);pair(root,"arm64ec",0xa641);
        assertEquals("arm64ec",ProotDxvkPayload.resolve(root,RuntimeTranslator.HANGOVER)[0].getName());
        assertEquals("x64",ProotDxvkPayload.resolve(root,RuntimeTranslator.BOX64)[0].getName());
    }
    @Test public void arm64ecOnlyAndArm64xAreSupportedOnlyForHangover() throws Exception {
        for(int machine: new int[]{0xa641,0xa64e}) {
            File root=payload(machine);
            assertEquals("arm64ec",ProotDxvkPayload.resolve(root,RuntimeTranslator.HANGOVER)[0].getName());
            assertThrows(IOException.class,()->ProotDxvkPayload.resolve(root,RuntimeTranslator.BOX64));
        }
    }
    @Test public void ordinaryArm64IsNotArm64ec() throws Exception {
        File root=payload(0xaa64);
        assertThrows(IOException.class,()->ProotDxvkPayload.resolve(root,RuntimeTranslator.HANGOVER));
    }
    @Test public void brokenPreferredArchitectureDoesNotSilentlySelectX64() throws Exception {
        File root=payload(0x8664);pair(root,"arm64ec",0xa641);
        Files.delete(new File(root,"arm64ec/dxgi.dll").toPath());
        assertThrows(IOException.class,()->ProotDxvkPayload.resolve(root,RuntimeTranslator.HANGOVER));
    }
    @Test public void mixedLowAndHighLibrariesAndNotDllAreRejected() throws Exception {
        File root=payload(0x8664);
        Files.copy(new File(root,"x32/d3d11.dll").toPath(),new File(root,"x64/foreign.dll").toPath());
        assertThrows(IOException.class,()->ProotDxvkPayload.resolve(root,RuntimeTranslator.HANGOVER));
        Files.delete(new File(root,"x64/foreign.dll").toPath());
        byte[] pe=Files.readAllBytes(new File(root,"x64/d3d11.dll").toPath());pe[87]=0;
        Files.write(new File(root,"x64/d3d11.dll").toPath(),pe);
        assertThrows(IOException.class,()->ProotDxvkPayload.resolve(root,RuntimeTranslator.HANGOVER));
    }
    @Test public void wrapperAndX86AliasAcceptedButAmbiguityRejected() throws Exception {
        File root=payload(0x8664),outer=temp.newFolder();
        assertTrue(new File(root,"x32").renameTo(new File(root,"x86")));
        assertTrue(root.renameTo(new File(outer,"release")));
        assertEquals("x86",ProotDxvkPayload.resolve(outer,RuntimeTranslator.HANGOVER)[1].getName());
        pair(new File(outer,"another"),"x64",0x8664);
        assertThrows(IOException.class,()->ProotDxvkPayload.resolve(outer,RuntimeTranslator.HANGOVER));
    }
    @Test public void symlinkedDllCannotEscapeFrozenPayload() throws Exception {
        File root=payload(0x8664),target=new File(root,"x64/dxgi.dll"),outside=temp.newFile();
        Files.copy(target.toPath(),outside.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.delete(target.toPath());Files.createSymbolicLink(target.toPath(),outside.toPath());
        assertThrows(IOException.class,()->ProotDxvkPayload.resolve(root,RuntimeTranslator.HANGOVER));
    }
}
