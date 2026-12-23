package com.termux.ui.components.install;

import com.termux.ui.components.DownloadControl;
import com.termux.ui.components.index.*;
import com.termux.ui.wine.domain.OpenGLComponents;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class OpenGLComponentExtractorTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    @Test public void realZinkArchiveInstallsCancelsRetriesAndPreservesActiveOnFailure() throws Exception {
        String resource = System.getProperty("zink.archive");
        Assume.assumeNotNull(resource);
        File archive = new File(resource), files = temp.newFolder();
        String id = com.termux.ui.wine.domain.ZinkComponents.DEFAULT_ID;
        assertEquals(5903020L, archive.length());
        assertEquals("553643c35e6e6686a18c62024bce5238a6226d24b01a175687265e96cbc70014", ComponentInstaller.sha256(archive));
        com.termux.ui.data.FileComponentTaskRepository tasks = new com.termux.ui.data.FileComponentTaskRepository(new File(files, "tasks"));
        ComponentInstaller installer = new ComponentInstaller(tasks, new File(files, "install"), ops);
        // This normalized archive requires neither a native 7z helper nor a guest package manager.
        installer.setOpenGLToolsDirectory(temp.newFolder());
        com.termux.ui.domain.ComponentTask first = zinkTask("first", archive); tasks.save(first);
        InstalledComponent initial = installer.install(first, archive, ComponentInstallListener.NONE);
        OpenGLComponents.validatePayload(initial.getDirectory(), id);
        assertFalse(new File(initial.getDirectory(), ".decode").exists());
        com.termux.ui.domain.ComponentTask cancel = zinkTask("cancel", archive); tasks.save(cancel);
        java.util.concurrent.atomic.AtomicInteger checks = new java.util.concurrent.atomic.AtomicInteger();
        assertThrows(IOException.class, () -> installer.install(cancel, archive,
            () -> checks.incrementAndGet() > 5 ? DownloadControl.Decision.CANCEL : DownloadControl.Decision.CONTINUE,
            ComponentInstallListener.NONE, true));
        assertEquals(initial.getDirectory(), new ComponentInstallationReader(new File(files, "install")).read(id).getActive().get().getDirectory());
        OpenGLComponents.validatePayload(initial.getDirectory(), id);
        com.termux.ui.domain.ComponentTask retry = zinkTask("retry", archive); tasks.save(retry);
        InstalledComponent replacement = installer.install(retry, archive, DownloadControl.CONTINUE, ComponentInstallListener.NONE, true);
        OpenGLComponents.validatePayload(replacement.getDirectory(), id);
        assertNotEquals(initial.getDirectory(), replacement.getDirectory());
        installer.setInstallationPublisher((task, directory) -> { throw new IOException("injected publication failure"); });
        com.termux.ui.domain.ComponentTask failure = zinkTask("failure", archive); tasks.save(failure);
        assertThrows(IOException.class, () -> installer.install(failure, archive, DownloadControl.CONTINUE, ComponentInstallListener.NONE, true));
        assertEquals(replacement.getDirectory(), new ComponentInstallationReader(new File(files, "install")).read(id).getActive().get().getDirectory());
        OpenGLComponents.validatePayload(replacement.getDirectory(), id);
    }

    @Test public void realVortekInstallsCancelsRetriesAndKeepsFrozenBindingUntilExplicitRefresh() throws Exception {
        String resource = System.getProperty("vortek.archive");
        Assume.assumeNotNull(resource);
        File archive = new File(resource), files = temp.newFolder();
        String id = com.termux.ui.wine.domain.VortekComponents.ID;
        com.termux.ui.data.FileComponentTaskRepository tasks = new com.termux.ui.data.FileComponentTaskRepository(new File(files, "tasks"));
        File install = new File(files,"install");
        ComponentInstaller installer = new ComponentInstaller(tasks, install, ops);
        installer.setOpenGLToolsDirectory(temp.newFolder());
        com.termux.ui.domain.ComponentTask first = vortekTask("vfirst", archive); tasks.save(first);
        InstalledComponent initial = installer.install(first, archive, ComponentInstallListener.NONE);
        OpenGLComponents.validatePayload(initial.getDirectory(), id);
        com.termux.ui.wine.runtime.ProotBindingResolver resolver = new com.termux.ui.wine.runtime.ProotBindingResolver(install);
        java.util.List<com.termux.ui.wine.domain.ProotComponentBinding> frozen = resolver.bind(initial);
        assertEquals(1,frozen.size());
        assertEquals(com.termux.ui.wine.domain.ProotComponentBinding.Role.VORTEK, frozen.get(0).getRole());
        assertEquals("",frozen.get(0).getContentRelativePath());
        com.termux.ui.domain.ComponentTask cancel = vortekTask("vcancel",archive); tasks.save(cancel);
        java.util.concurrent.atomic.AtomicInteger checks = new java.util.concurrent.atomic.AtomicInteger();
        assertThrows(IOException.class, () -> installer.install(cancel, archive,
            () -> checks.incrementAndGet() > 5 ? DownloadControl.Decision.CANCEL : DownloadControl.Decision.CONTINUE,
            ComponentInstallListener.NONE, true));
        assertEquals(initial.getDirectory(),installer.findActive(id).get().getDirectory());
        com.termux.ui.domain.ComponentTask retry = vortekTask("vretry",archive); tasks.save(retry);
        InstalledComponent replacement = installer.install(retry,archive,DownloadControl.CONTINUE,ComponentInstallListener.NONE,true);
        resolver.validate(frozen, com.termux.ui.wine.domain.RuntimeTranslator.HANGOVER);
        assertEquals(initial.getDirectory().getCanonicalPath(),frozen.get(0).getVersionDirectory());
        assertNotEquals(initial.getDirectory(),replacement.getDirectory());
        // A current failed/corrupted installation is replaced in a fresh directory.
        Files.write(new File(initial.getDirectory(),"lib/libvulkan_vortek.so").toPath(),new byte[]{1});
        assertThrows(IOException.class, () -> resolver.validate(frozen));
        com.termux.ui.domain.ComponentTask repair = vortekTask("vrepair",archive); tasks.save(repair);
        InstalledComponent repaired = installer.install(repair,archive,ComponentInstallListener.NONE);
        assertNotEquals(initial.getDirectory(),repaired.getDirectory());
        OpenGLComponents.validatePayload(repaired.getDirectory(),id);
        installer.setInstallationPublisher((t,d) -> { throw new IOException("injected publication failure"); });
        com.termux.ui.domain.ComponentTask fail = vortekTask("vfail",archive); tasks.save(fail);
        assertThrows(IOException.class, () -> installer.install(fail,archive,DownloadControl.CONTINUE,ComponentInstallListener.NONE,true));
        assertEquals(repaired.getDirectory(),installer.findActive(id).get().getDirectory());
        OpenGLComponents.validatePayload(repaired.getDirectory(),id);
    }

    private com.termux.ui.domain.ComponentTask vortekTask(String task, File archive) throws Exception {
        return new com.termux.ui.domain.ComponentTask(task, com.termux.ui.wine.domain.VortekComponents.ID, 1,
            "https://example.invalid/pinned-vortek.tar.xz",archive.length(),ComponentInstaller.sha256(archive),archive.length(),
            "","",com.termux.ui.domain.ComponentTaskState.VERIFIED,"","");
    }

    private com.termux.ui.domain.ComponentTask zinkTask(String task, File archive) throws Exception {
        return new com.termux.ui.domain.ComponentTask(task, com.termux.ui.wine.domain.ZinkComponents.DEFAULT_ID, 1,
            "https://example.invalid/pinned-zink.tar.xz", archive.length(), ComponentInstaller.sha256(archive),
            archive.length(), "", "", com.termux.ui.domain.ComponentTaskState.VERIFIED, "", "");
    }
    private final ArchiveFileOperations ops = new ArchiveFileOperations() {
        public void createSymbolicLink(String target, File link) throws IOException { Files.createSymbolicLink(link.toPath(), Paths.get(target)); }
        public void createHardLink(File target, File link) throws IOException { Files.createLink(link.toPath(),target.toPath()); }
        public void applyMode(File file,int mode) { if ((mode & 0100)!=0) file.setExecutable(true); }
        public boolean isSymbolicLink(File file) { return Files.isSymbolicLink(file.toPath()); }
    };
    @Test public void productionExtractorNormalizesEveryOriginalArchiveAndChecksPublishedDigest() throws Exception {
        String resources=System.getProperty("opengl.resources"),tools=System.getProperty("opengl.tools");
        Assume.assumeNotNull(resources,tools);
        ComponentIndex index;
        try(InputStream in=getClass().getClassLoader().getResourceAsStream("termux-app-packages/index-v1.json")) {
            index=new ComponentIndexParser().parse(in);
        }
        List<String> ids=new ArrayList<>();ids.addAll(OpenGLComponents.WINED3D);ids.addAll(OpenGLComponents.CLIENTS);ids.addAll(OpenGLComponents.HOSTS);
        assertEquals(15,ids.size());
        for(String id:ids) {
            ComponentDescriptor d=index.find(id).get();
            String name=d.getUrl().substring(d.getUrl().lastIndexOf('/')+1);
            File archive=new File(resources,"payloads/"+name);
            if(!archive.isFile())archive=new File(resources,"newer-client-research/"+name);
            assertEquals(id,d.getSize(),archive.length());assertEquals(id,d.getSha256(),ComponentInstaller.sha256(archive));
            File dest=temp.newFolder(id);
            new OpenGLComponentExtractor(new File(tools),ops).extract(archive,dest,id,()->DownloadControl.Decision.CONTINUE);
            OpenGLComponents.validatePayload(dest,id);
            assertFalse(new File(dest,".decode").exists());
            if(OpenGLComponents.isWineD3d(id))assertFalse(new File(dest,"system32/d3d12.dll").exists());
            if(OpenGLComponents.isHost(id))assertTrue(new File(dest,"bin/virgl_test_server").canExecute());
            if(OpenGLComponents.isClient(id)) for(String library:new String[]{"libGL.so.1","libglapi.so.0"}) {
                Process readelf=new ProcessBuilder("readelf","-d",new File(dest,"lib/"+library).getPath()).start();
                String dynamic=new String(readelf.getInputStream().readAllBytes(),"UTF-8");
                assertEquals(0,readelf.waitFor());
                assertFalse(id+" must honor the private library path",dynamic.contains("(RPATH)"));
            }
        }
    }
    @Test public void clientRelocationChangesOnlyRpathTagAndRejectsOldPayloads() throws Exception {
        File library=temp.newFile();
        byte[] original=dynamicElf();Files.write(library.toPath(),original);
        try{com.termux.ui.wine.domain.ClientElfSearchPath.validate(library);fail();}
        catch(IOException expected){assertEquals("virgl_client_rpath_requires_reinstall",expected.getMessage());}
        com.termux.ui.wine.domain.ClientElfSearchPath.relocate(library);
        byte[] expected=original.clone();expected[128]=29;
        assertArrayEquals(expected,Files.readAllBytes(library.toPath()));
        com.termux.ui.wine.domain.ClientElfSearchPath.validate(library);
        com.termux.ui.wine.domain.ClientElfSearchPath.relocate(library);
        assertArrayEquals(expected,Files.readAllBytes(library.toPath()));
    }
    @Test public void malformedDynamicTablesCannotWriteOutsideValidatedRanges() throws Exception {
        for(int corruption=0;corruption<4;corruption++) {
            byte[] bytes=dynamicElf();java.nio.ByteBuffer b=java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            if(corruption==0)b.putLong(32,Long.MAX_VALUE);
            if(corruption==1)b.putLong(72,Long.MAX_VALUE);
            if(corruption==2)b.putLong(96,Long.MAX_VALUE);
            if(corruption==3)b.putLong(160,15);
            File library=temp.newFile();Files.write(library.toPath(),bytes);
            try{com.termux.ui.wine.domain.ClientElfSearchPath.relocate(library);fail();}catch(IOException expected){}
            assertArrayEquals(bytes,Files.readAllBytes(library.toPath()));
        }
    }
    @Test public void clientNormalizationUsesANewImmutableDirectoryWithoutOverwritingOldInstall() throws Exception {
        String resources=System.getProperty("opengl.resources"),tools=System.getProperty("opengl.tools");
        Assume.assumeNotNull(resources,tools);
        File archive=new File(resources,"payloads/virgl-mesa-24.7z"),root=temp.newFolder();
        String sha=ComponentInstaller.sha256(archive),id="mesa-virgl-24.0.0-devel";
        com.termux.ui.data.FileComponentTaskRepository tasks=new com.termux.ui.data.FileComponentTaskRepository(new File(root,"tasks"));
        ComponentInstaller installer=new ComponentInstaller(tasks,new File(root,"install"),ops);installer.setOpenGLToolsDirectory(new File(tools));
        com.termux.ui.domain.ComponentTask first=new com.termux.ui.domain.ComponentTask("first",id,1,"https://example.com/original.7z",archive.length(),sha,archive.length(),"","",com.termux.ui.domain.ComponentTaskState.VERIFIED,"","");
        tasks.save(first);InstalledComponent initial=installer.install(first,archive,ComponentInstallListener.NONE);
        File old=new File(initial.getDirectory().getParentFile(),"v1-"+sha.substring(0,12));assertTrue(initial.getDirectory().renameTo(old));
        String oldHash=ComponentInstaller.sha256(new File(old,"lib/libGL.so.1"));
        File pointer=new File(root,"install/"+id+"/active.properties");
        Files.write(pointer.toPath(),("schemaVersion=1\nactive="+old.getName()+"\nprevious=\n").getBytes("UTF-8"));
        com.termux.ui.domain.ComponentTask next=new com.termux.ui.domain.ComponentTask("next",id,1,first.getUrl(),archive.length(),sha,archive.length(),"","",com.termux.ui.domain.ComponentTaskState.VERIFIED,"","");
        tasks.save(next);InstalledComponent normalized=installer.install(next,archive,ComponentInstallListener.NONE);
        assertTrue(normalized.getDirectory().getName().endsWith("-runpath1"));
        assertNotEquals(old,normalized.getDirectory());assertTrue(old.isDirectory());
        assertEquals(oldHash,ComponentInstaller.sha256(new File(old,"lib/libGL.so.1")));
        OpenGLComponents.validatePayload(normalized.getDirectory(),id);
    }
    @Test public void reviewedTurnipArchivesProduceArm64LibrariesWithoutChangingNativeArchive() throws Exception {
        String downloads = System.getProperty("turnip.resources"), tools = System.getProperty("opengl.tools");
        Assume.assumeNotNull(downloads, tools);
        for (String id : com.termux.ui.wine.runtime.NativeTurnipVersions.IDS) {
            File archive = new File(downloads, id + ".tar.xz"), dest = temp.newFolder();
            new OpenGLComponentExtractor(new File(tools), ops).extract(archive, dest, id, DownloadControl.CONTINUE);
            com.termux.ui.wine.domain.TurnipComponents.validatePayload(dest);
            assertTrue(new File(dest, "lib/vulkan-api-version").isFile());
            String nested = "glibc/opt/libs/mesa/" + id.substring(7) + ".7z";
            assertArrayEquals(Files.readAllBytes(new File(downloads, id + "/" + nested).toPath()),
                Files.readAllBytes(new File(dest, nested).toPath()));
            assertFalse(new File(dest, ".decode").exists());
        }
    }
    private static byte[] dynamicElf() {
        java.nio.ByteBuffer b=java.nio.ByteBuffer.allocate(256).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{0x7f,'E','L','F',2,1});b.putShort(18,(short)183);b.putLong(32,64);b.putShort(54,(short)56);b.putShort(56,(short)1);
        b.putInt(64,2);b.putLong(72,128);b.putLong(96,48);b.putLong(128,15);b.putLong(136,224);b.putLong(144,1);b.putLong(152,216);
        return b.array();
    }
    @Test public void failedCommitRestoresPreviousPointerAndPublishedPayload() throws Exception {
        String resources=System.getProperty("opengl.resources"),tools=System.getProperty("opengl.tools");
        Assume.assumeNotNull(resources,tools);
        File archive=new File(resources,"newer-client-research/virglrenderer-bin_1.3.0-3_aarch64.deb");
        File root=temp.newFolder(),published=new File(root,"publication");
        com.termux.ui.data.FileComponentTaskRepository tasks=new com.termux.ui.data.FileComponentTaskRepository(new File(root,"tasks"));
        ComponentInstaller installer=new ComponentInstaller(tasks,new File(root,"install"),ops);
        installer.setOpenGLToolsDirectory(new File(tools));
        installer.setRuntimeComponentActivator(new RuntimeComponentActivator(){
            public void activate(com.termux.ui.domain.ComponentTask t,File dir)throws IOException{Files.write(published.toPath(),t.getTaskId().getBytes("UTF-8"));}
            public void restore(com.termux.ui.domain.ComponentTask t,InstalledComponent prev)throws IOException{Files.write(published.toPath(),"original".getBytes("UTF-8"));}
        });
        com.termux.ui.domain.ComponentTask first=verified("original",archive,ComponentInstaller.sha256(archive));tasks.save(first);
        InstalledComponent previous=installer.install(first,archive,ComponentInstallListener.NONE);
        installer.setInstallationPublisher((t,dir)->{throw new IOException("injected pointer publication failure");});
        com.termux.ui.domain.ComponentTask replacement=verified("replacement",archive,ComponentInstaller.sha256(archive));tasks.save(replacement);
        try{installer.install(replacement,archive,DownloadControl.CONTINUE,ComponentInstallListener.NONE,true);fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("injected"));}
        assertEquals(previous.getDirectory(),installer.findActive(first.getPackageName()).get().getDirectory());
        assertEquals("original",new String(Files.readAllBytes(published.toPath()),"UTF-8"));
        assertEquals(com.termux.ui.domain.ComponentTaskState.FAILED,tasks.find("replacement").get().getState());
        com.termux.ui.domain.ComponentTask tampered=verified("tampered",archive,"0".repeat(64));tasks.save(tampered);
        try{installer.install(tampered,archive,ComponentInstallListener.NONE);fail();}catch(ComponentInstallException expected){assertEquals("archive_digest_mismatch",expected.getErrorCode());}
    }
    private com.termux.ui.domain.ComponentTask verified(String task,File archive,String sha){
        return new com.termux.ui.domain.ComponentTask(task,OpenGLComponents.DEFAULT_HOST,1,"https://example.com/original.deb",archive.length(),sha,archive.length(),"","",com.termux.ui.domain.ComponentTaskState.VERIFIED,"","");
    }
    @Test(timeout=5000) public void cancellationInterruptsAnActiveDecoderProcess() throws Exception {
        File tools=temp.newFolder(),tool=new File(tools,"7z");
        Files.write(tool.toPath(),"#!/bin/sh\nexec sleep 30\n".getBytes("UTF-8"));tool.setExecutable(true);
        File archive=temp.newFile();Files.write(archive.toPath(),new byte[]{0x37,0x7a,(byte)0xbc,(byte)0xaf,0x27,0x1c,0,0});
        long start=System.nanoTime();
        try{new OpenGLComponentExtractor(tools,ops).extract(archive,temp.newFolder(),OpenGLComponents.CLIENTS.get(0),()->System.nanoTime()-start>250000000L?DownloadControl.Decision.CANCEL:DownloadControl.Decision.CONTINUE);fail();}
        catch(IOException expected){assertTrue(expected instanceof InstallInterruptedException);}
    }
    @Test public void cancellationIsHonoredBeforeDecoding() throws Exception {
        try { new OpenGLComponentExtractor(null,ops).extract(temp.newFile(),temp.newFolder(),OpenGLComponents.CLIENTS.get(0),()->DownloadControl.Decision.CANCEL);fail(); }
        catch(InstallInterruptedException expected) { }
    }
    @Test public void missingRealDecoderFailsInsteadOfReportingInstalled() throws Exception {
        File archive=temp.newFile();Files.write(archive.toPath(),new byte[]{0x37,0x7a,(byte)0xbc,(byte)0xaf,0x27,0x1c,0,0});
        try { new OpenGLComponentExtractor(temp.newFolder(),ops).extract(archive,temp.newFolder(),OpenGLComponents.CLIENTS.get(0),()->DownloadControl.Decision.CONTINUE);fail(); }
        catch(IOException expected){assertTrue(expected.getMessage(),expected.getMessage().contains("opengl_extractor_tool_missing:7z"));}
    }
    @Test public void rejectsTraversalFromUntrustedListingBeforeWritingAnyPayload() throws Exception {
        File tools=temp.newFolder(),tool=new File(tools,"7z");
        Files.write(tool.toPath(),"#!/bin/sh\nprintf 'Path = ../escape\\nSize = 1\\n\\n'\n".getBytes("UTF-8"));tool.setExecutable(true);
        File archive=temp.newFile();Files.write(archive.toPath(),new byte[]{0x37,0x7a,(byte)0xbc,(byte)0xaf,0x27,0x1c,0,0});
        try {new OpenGLComponentExtractor(tools,ops).extract(archive,temp.newFolder(),OpenGLComponents.CLIENTS.get(0),()->DownloadControl.Decision.CONTINUE);fail();}
        catch(IOException expected){assertEquals("opengl_archive_unsafe_entry",expected.getMessage());}
        assertFalse(new File(temp.getRoot(),"escape").exists());
    }
}
