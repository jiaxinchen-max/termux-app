package com.termux.ui.components.offline;

import com.termux.ui.components.*;
import com.termux.ui.components.index.*;
import com.termux.ui.components.delivery.*;
import com.termux.ui.components.install.*;
import com.termux.ui.data.*;
import com.termux.ui.domain.*;
import com.termux.ui.service.RuntimeInstallationGate;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.*;
import static org.junit.Assert.*;

public class OfflineBundleTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private static final OfflineBundleArchive.Monitor CONTINUE = new OfflineBundleArchive.Monitor() {
        public void check() { }
        public void progress(String component, long bytes, long total) { }
    };
    private File tool() { return new File(System.getProperty("offline.7z", "/nonexistent/7z")); }
    private byte[] payload = "original binary archive; unchanged bytes\n".getBytes(StandardCharsets.UTF_8);
    private ComponentIndex index() throws Exception {
        JSONObject row = new JSONObject().put("id", "glibc_scripts_29").put("category", "runtime").put("version", 1)
            .put("url", "https://example.invalid/test.deb").put("size", payload.length)
            .put("sha256", OfflineBundleArchive.hex(OfflineBundleArchive.sha256().digest(payload))).put("type", "runtime_support")
            .put("displayName", "Test support").put("versionName", "1").put("summary", "Test support")
            .put("framework", "test").put("base", false).put("recommended", false).put("hidden", false).put("profileValue", "")
            .put("runtimeBackends", new JSONArray().put("rootfs_proot"));
        return new ComponentIndexParser().parse(new ByteArrayInputStream(new JSONObject().put("schemaVersion", 2)
            .put("generatedAt", "2026-01-01T00:00:00Z").put("packages", new JSONArray().put(row)).toString().getBytes(StandardCharsets.UTF_8)));
    }
    private JSONObject manifest(ComponentIndex index) throws Exception {
        ComponentDescriptor descriptor = index.getComponents().get(0);
        return new JSONObject().put("schemaVersion", 2).put("components", new JSONArray().put(new JSONObject()
            .put("id", descriptor.getId()).put("version", descriptor.getVersion()).put("size", descriptor.getSize())
            .put("sha256", descriptor.getSha256()).put("path", OfflineBundleManifest.path(descriptor))));
    }
    private File zip(ComponentIndex index, JSONObject manifest, String path, byte[] bytes) throws Exception {
        File output = temp.newFile();
        try (ZipOutputStream stream = new ZipOutputStream(new FileOutputStream(output))) {
            entry(stream, "bundle.json", manifest.toString().getBytes(StandardCharsets.UTF_8));
            entry(stream, path, bytes);
        }
        return output;
    }
    private static void entry(ZipOutputStream stream, String path, byte[] value) throws IOException {
        ZipEntry entry = new ZipEntry(path); entry.setMethod(ZipEntry.STORED); entry.setSize(value.length); entry.setCompressedSize(value.length);
        CRC32 crc = new CRC32(); crc.update(value); entry.setCrc(crc.getValue()); stream.putNextEntry(entry); stream.write(value); stream.closeEntry();
    }
    private File stage() throws Exception { return new File(temp.newFolder(), "staged"); }
    private void reject(Throwing action, String code) throws Exception {
        try { action.run(); fail("Expected " + code); } catch (IOException e) { assertTrue(e.getMessage(), e.getMessage().toLowerCase(Locale.US).contains(code.toLowerCase(Locale.US))); }
    }
    private interface Throwing { void run() throws Exception; }

    @Test public void storedZipStagesExactOriginalBytesAndManifest() throws Exception {
        ComponentIndex index = index(); File stage = stage();
        File zip = zip(index, manifest(index), OfflineBundleManifest.path(index.getComponents().get(0)), payload);
        OfflineBundleManifest result = new OfflineBundleArchive(index, null, CONTINUE).stage(zip, stage);
        assertEquals(1, result.components.size()); assertArrayEquals(payload, Files.readAllBytes(new File(stage, "glibc_scripts_29.archive").toPath()));
        assertEquals(2, stage.listFiles().length);
    }
    @Test public void manifestRejectsWrongVersionSizeDigestAndPath() throws Exception {
        ComponentIndex index = index();
        for (String field : Arrays.asList("version", "size", "sha256", "path", "id")) {
            JSONObject m = manifest(index); m.getJSONArray("components").getJSONObject(0).put(field, "wrong");
            reject(() -> OfflineBundleManifest.parse(m.toString().getBytes(StandardCharsets.UTF_8), index), "offline_");
        }
    }
    @Test public void previousSchemaAndFlatPathsAreRejected() throws Exception {
        ComponentIndex index=index(); JSONObject old=manifest(index).put("schemaVersion",1);
        reject(()->OfflineBundleManifest.parse(old.toString().getBytes(StandardCharsets.UTF_8),index),"offline_manifest_schema");
        JSONObject flat=manifest(index);
        flat.getJSONArray("components").getJSONObject(0).put("path","artifacts/glibc_scripts_29-1.archive");
        reject(()->OfflineBundleManifest.parse(flat.toString().getBytes(StandardCharsets.UTF_8),index),"offline_component_mismatch");
    }
    @Test public void solidSevenZipInspectionAndSubsetRetainOnlySelectedPayloads() throws Exception {
        JSONObject one=new JSONObject(new String(indexSource(),StandardCharsets.UTF_8));
        JSONObject second=new JSONObject(one.getJSONArray("packages").getJSONObject(0).toString()).put("id","glibc_fonts_1");
        one.getJSONArray("packages").put(second);
        ComponentIndex index=new ComponentIndexParser().parse(new ByteArrayInputStream(one.toString().getBytes(StandardCharsets.UTF_8)));
        JSONObject m=manifest(index); ComponentDescriptor other=index.getComponents().get(1);
        m.getJSONArray("components").put(new JSONObject().put("id",other.getId()).put("version",other.getVersion())
            .put("size",other.getSize()).put("sha256",other.getSha256()).put("path",OfflineBundleManifest.path(other)));
        File source=temp.newFolder(); Files.write(new File(source,"bundle.json").toPath(),m.toString().getBytes(StandardCharsets.UTF_8));
        List<String> command=new ArrayList<>(Arrays.asList(tool().getPath(),"a","-t7z","-m0=LZMA2","-ms=on","-bd"));
        File archive=new File(temp.newFolder(),"subset.7z"); command.add(archive.getPath());command.add("bundle.json");
        for(ComponentDescriptor d:index.getComponents()) {
            File file=new File(source,OfflineBundleManifest.path(d));file.getParentFile().mkdirs();Files.write(file.toPath(),payload);
            command.add(OfflineBundleManifest.path(d));
        }
        Process process=new ProcessBuilder(command).directory(source).redirectOutput(ProcessBuilder.Redirect.INHERIT).start();
        assertEquals(0,process.waitFor());
        List<String> itemEvents=new ArrayList<>();List<Long> decoded=new ArrayList<>();
        OfflineBundleArchive reader=new OfflineBundleArchive(index,tool(),new OfflineBundleArchive.Monitor(){
            public void check() { }
            public void progress(String id,long bytes,long total) { decoded.add(bytes); }
            public void itemProgress(String id,long bytes,long total,boolean verified) {
                assertEquals("glibc_fonts_1",id);assertEquals(payload.length,total);assertTrue(bytes<=total);
                itemEvents.add(id+":"+bytes+":"+verified);
            }
        });File catalog=stage(), selected=stage();
        assertEquals(2,reader.inspect(archive,catalog).components.size());assertEquals(1,catalog.listFiles().length);
        assertEquals(Collections.singleton("glibc_fonts_1"),reader.stage(archive,selected,Collections.singleton("glibc_fonts_1")).ids());
        assertEquals(new HashSet<>(Arrays.asList("bundle.json","glibc_fonts_1.archive")),new HashSet<>(Arrays.asList(selected.list())));
        assertArrayEquals(payload,Files.readAllBytes(new File(selected,"glibc_fonts_1.archive").toPath()));
        assertTrue(itemEvents.contains("glibc_fonts_1:0:false"));
        assertTrue(itemEvents.contains("glibc_fonts_1:"+payload.length+":true"));
        assertTrue(Collections.max(decoded)>payload.length);

    }
    private byte[] indexSource() throws Exception {
        ComponentDescriptor d=index().getComponents().get(0);
        JSONObject row=new JSONObject().put("id",d.getId()).put("category","runtime").put("version",1)
            .put("url",d.getUrl()).put("size",d.getSize()).put("sha256",d.getSha256()).put("type","runtime_support")
            .put("displayName","Test").put("versionName","1").put("summary","Test").put("framework","test")
            .put("base",false).put("recommended",false).put("hidden",false).put("profileValue","")
            .put("runtimeBackends",new JSONArray().put("rootfs_proot"));
        return new JSONObject().put("schemaVersion",2).put("generatedAt","2026-01-01").put("packages",new JSONArray().put(row)).toString().getBytes(StandardCharsets.UTF_8);
    }
    @Test public void manifestRejectsDuplicateIdsFieldsUnknownFieldsEmptyAndDeepInput() throws Exception {
        ComponentIndex index = index(); JSONObject m = manifest(index); JSONArray a = m.getJSONArray("components"); a.put(a.get(0));
        reject(() -> OfflineBundleManifest.parse(m.toString().getBytes(StandardCharsets.UTF_8), index), "offline_manifest_count");
        reject(() -> OfflineBundleManifest.parse("{\"schemaVersion\":2,\"schemaVersion\":2,\"components\":[]}".getBytes(StandardCharsets.UTF_8), index), "duplicate");
        JSONObject extra = manifest(index).put("url", "https://evil.invalid");
        reject(() -> OfflineBundleManifest.parse(extra.toString().getBytes(StandardCharsets.UTF_8), index), "offline_manifest_fields");
        reject(() -> OfflineBundleManifest.parse("{\"schemaVersion\":2,\"components\":[]}".getBytes(StandardCharsets.UTF_8), index), "offline_manifest_count");
        reject(() -> OfflineBundleManifest.parse("[[[[[[]]]]]]".getBytes(StandardCharsets.UTF_8), index), "offline_manifest_depth");
    }
    @Test public void rejectsUnknownTraversalAndDigestMismatchAndCleansStage() throws Exception {
        ComponentIndex index = index();
        for (String path : Arrays.asList("../outside", "/tmp/outside", "artifacts\\test.archive", "unknown")) {
            File zip = zip(index, manifest(index), path, payload); File stage = stage();
            reject(() -> new OfflineBundleArchive(index, null, CONTINUE).stage(zip, stage), "offline_payload_identity"); assertFalse(stage.exists());
        }
        byte[] wrong = payload.clone(); wrong[0] ^= 1;
        File zip = zip(index, manifest(index), OfflineBundleManifest.path(index.getComponents().get(0)), wrong); File stage = stage();
        reject(() -> new OfflineBundleArchive(index, null, CONTINUE).stage(zip, stage), "offline_payload_sha256"); assertFalse(stage.exists());
    }
    @Test public void missingPayloadCannotBeHiddenByManifest() throws Exception {
        ComponentIndex index = index(); File zip = temp.newFile();
        try (ZipOutputStream output = new ZipOutputStream(new FileOutputStream(zip))) { entry(output, "bundle.json", manifest(index).toString().getBytes(StandardCharsets.UTF_8)); }
        reject(() -> new OfflineBundleArchive(index, null, CONTINUE).stage(zip, stage()), "offline_manifest_payload_set");
    }
    @Test public void rejectsSpaceOverflowAndInsufficientSpace() throws Exception {
        reject(() -> OfflineBundleArchive.space(temp.getRoot(), Long.MAX_VALUE), "offline_storage_insufficient");
        reject(() -> OfflineBundleArchive.space(temp.getRoot(), temp.getRoot().getUsableSpace()), "offline_storage_insufficient");
    }
    @Test public void listingRejectsDuplicateFieldsAndIncompleteRecords() throws Exception {
        reject(() -> OfflineBundleArchive.parseSevenZipListing("Path = a\nSize = 1\nPath = b\n"), "offline_7z_duplicate_field");
        reject(() -> OfflineBundleArchive.parseSevenZipListing("Path = a\n\n"), "offline_7z_listing");
    }
    @Test public void zip64DirectoryIsAcceptedAndOversizedMetadataIsRejectedBeforeOpening() throws Exception {
        ComponentIndex index=index(); File file=zip(index,manifest(index),OfflineBundleManifest.path(index.getComponents().get(0)),payload);
        byte[] original=Files.readAllBytes(file.toPath()); int end=original.length-22;
        java.nio.ByteBuffer old=java.nio.ByteBuffer.wrap(original,end,22).slice().order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int entries=old.getShort(10)&65535; long size=old.getInt(12)&0xffffffffL,offset=old.getInt(16)&0xffffffffL;
        java.nio.ByteBuffer output=java.nio.ByteBuffer.allocate(original.length+76).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        output.put(original,0,end).putInt(0x06064b50).putLong(44).putShort((short)45).putShort((short)45).putInt(0).putInt(0)
            .putLong(entries).putLong(entries).putLong(size).putLong(offset).putInt(0x07064b50).putInt(0).putLong(end).putInt(1);
        output.putInt(0x06054b50).putShort((short)0).putShort((short)0).putShort((short)-1).putShort((short)-1).putInt(-1).putInt(-1).putShort((short)0);
        Files.write(file.toPath(),output.array()); File stage=stage(); new OfflineBundleArchive(index,null,CONTINUE).stage(file,stage);
        assertArrayEquals(payload,Files.readAllBytes(new File(stage,"glibc_scripts_29.archive").toPath()));
        java.nio.ByteBuffer.wrap(original).order(java.nio.ByteOrder.LITTLE_ENDIAN).putInt(end+12,2*1024*1024);
        Files.write(file.toPath(),original);
        reject(()->new OfflineBundleArchive(index,null,CONTINUE).stage(file,stage()),"offline_zip_directory_limit");
    }
    @Test public void nativeExitFailureAndUnsupportedMethodCannotPublishStaging() throws Exception {
        ComponentIndex index=index(); File magic=temp.newFile();Files.write(magic.toPath(),new byte[]{0x37,0x7a,(byte)0xbc,(byte)0xaf,0x27,0x1c});
        File script=temp.newFile();Files.write(script.toPath(),"#!/bin/sh\nexit 2\n".getBytes(StandardCharsets.UTF_8));assertTrue(script.setExecutable(true));
        reject(()->new OfflineBundleArchive(index,script,CONTINUE).stage(magic,stage()),"offline_7z_failed:2");
        String listing="Path = bundle.json\nSize = 10\nEncrypted = -\nAttributes = A -rw-r--r--\nMethod = LZMA2:30\n\n";
        Files.write(script.toPath(),("#!/bin/sh\ncat <<'LISTING'\n"+listing+"LISTING\n").getBytes(StandardCharsets.UTF_8));
        reject(()->new OfflineBundleArchive(index,script,CONTINUE).stage(magic,stage()),"offline_7z_method_or_attributes");
    }
    @Test public void cancellationRemovesUnpublishedStage() throws Exception {
        ComponentIndex index = index(); AtomicInteger checks = new AtomicInteger(); File stage = stage();
        File zip = zip(index, manifest(index), OfflineBundleManifest.path(index.getComponents().get(0)), payload);
        reject(() -> new OfflineBundleArchive(index, null, new OfflineBundleArchive.Monitor() {
            public void check() throws IOException { if (checks.incrementAndGet() > 1) throw new IOException("cancelled"); }
            public void progress(String id, long bytes, long total) { }
        }).stage(zip, stage), "cancelled"); assertFalse(stage.exists());
    }
    @Test public void actualSolidSevenZipDecodesListingOrderAndPreservesBytes() throws Exception {
        assertTrue("Pass -Doffline.7z=/path/to/7zz", tool().canExecute()); ComponentIndex index = index(); File source = temp.newFolder();
        Files.write(new File(source, "bundle.json").toPath(), manifest(index).toString().getBytes(StandardCharsets.UTF_8));
        String path = OfflineBundleManifest.path(index.getComponents().get(0));
        new File(source, path).getParentFile().mkdirs();
        Files.write(new File(source, path).toPath(), payload);
        File archive = new File(temp.newFolder(), "bundle.7z");
        Process process = new ProcessBuilder(tool().getPath(), "a", "-t7z", "-m0=LZMA2", "-md=256m", "-ms=on", archive.getPath(), "bundle.json", path)
            .directory(source).redirectOutput(ProcessBuilder.Redirect.INHERIT).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        assertEquals(0, process.waitFor()); File stage = stage();
        new OfflineBundleArchive(index, tool(), CONTINUE).stage(archive, stage);
        assertArrayEquals(payload, Files.readAllBytes(new File(stage, "glibc_scripts_29.archive").toPath()));
        File missing = stage(); reject(() -> new OfflineBundleArchive(index, null, CONTINUE).stage(archive, missing), "offline_tool_missing:7z");
    }
    @Test public void localInstallNeverDownloadsOrActivatesAndNetworkRecoveryExcludesLocalChildren() throws Exception {
        ComponentDescriptor descriptor = index().getComponents().get(0); File root = temp.newFolder();
        FileComponentTaskRepository repository = new FileComponentTaskRepository(new File(root, "tasks"));
        ComponentInstaller installer = new ComponentInstaller(repository, new File(root, "install"), operations());
        installer.setRuntimeComponentActivator((task, directory) -> { throw new AssertionError("must not activate"); });
        installer.setInstallationPublisher((task, directory) -> { throw new AssertionError("must not publish"); });
        ComponentDeliveryCoordinator coordinator = new ComponentDeliveryCoordinator(repository, new ComponentDownloader(repository, new File(root, "downloads"),
            url -> { throw new AssertionError("network must never run"); }), installer, new File(root, "downloads"));
        File archive = temp.newFile(); Files.write(archive.toPath(), payload);
        coordinator.enqueue(descriptor, "offline.test"); assertTrue(coordinator.recoverableTaskIds().isEmpty());
        reject(() -> coordinator.execute("offline.test", ComponentTaskListener.NONE), "offline_retry_from_bundle_page");
        InstalledComponent installed = coordinator.executeLocal("offline.test", archive, DownloadControl.CONTINUE, ComponentTaskListener.NONE);
        assertEquals(descriptor.getSha256(), installed.getSha256()); assertEquals(ComponentTaskState.INSTALLED, repository.find("offline.test").get().getState());
        assertEquals(installed.getDirectory(), new ComponentInstallationReader(new File(root, "install")).read(descriptor.getId()).getActive().get().getDirectory());
        assertArrayEquals(payload, Files.readAllBytes(new File(installed.getDirectory(), "test.deb").toPath()));
        String fingerprint = OfflinePayloads.fingerprint(installed.getDirectory(), () -> {});
        Files.write(new File(installed.getDirectory(), "test.deb").toPath(), new byte[payload.length]);
        assertNotEquals(fingerprint, OfflinePayloads.fingerprint(installed.getDirectory(), () -> {}));
        coordinator.enqueue(descriptor, "offline.bad");
        Files.write(archive.toPath(), new byte[payload.length]);
        reject(() -> coordinator.executeLocal("offline.bad", archive, DownloadControl.CONTINUE, ComponentTaskListener.NONE), "offline_payload_mismatch");
        assertEquals(ComponentTaskState.FAILED, repository.find("offline.bad").get().getState());
    }
    @Test public void installationLeaseBlocksNormalMutatorsAndReleasesOnClose() throws Exception {
        File files = temp.newFolder();
        try (OfflineBundleLease lease = OfflineBundleLease.acquire(files)) {
            reject(() -> RuntimeInstallationGate.requireComponentSlot(files, "component"), "offline_installation_busy");
            reject(() -> RuntimeInstallationGate.requireRootfsSlot(files, "rootfs"), "offline_installation_busy");
            reject(() -> RuntimeInstallationGate.requireResetSlot(files, "reset"), "offline_installation_busy");
            reject(() -> RuntimeInstallationGate.requireWineUninstallSlot(files, "uninstall"), "offline_installation_busy");
            Process probe = new ProcessBuilder("python3", "-c", "import fcntl,sys\nf=open(sys.argv[1], 'r+')\ntry: fcntl.lockf(f, fcntl.LOCK_EX|fcntl.LOCK_NB)\nexcept BlockingIOError: sys.exit(0)\nsys.exit(1)",
                new File(new OfflineBundleStore(files).root(), "installation.lock").getPath()).start();
            assertEquals("A rejected same-process probe must not release the OS lock", 0, probe.waitFor());
        }
        OfflineBundleLease.requireAvailable(files);
    }
    @Test public void storeRetainsProgressAndOnlyCleansOwnedWork() throws Exception {
        OfflineBundleStore store = new OfflineBundleStore(temp.newFolder()); OfflineBundleStore.Job job = store.create();
        job.phase = OfflineBundleStore.Phase.INSTALLING; job.component = "glibc_scripts_29"; store.save(job);
        assertEquals("glibc_scripts_29", store.load(job.id).component);
        Properties properties = new Properties();
        try (InputStream input = new FileInputStream(new File(store.root(), "tasks/" + job.id + ".properties"))) { properties.load(input); }
        String diagnostic = com.termux.ui.diagnostics.DiagnosticLog.summary(properties);
        assertTrue(diagnostic.contains("componentId=glibc_scripts_29")); assertTrue(diagnostic.contains("state=INSTALLING"));
        assertTrue(diagnostic.contains("completedComponents=0"));
        reject(store::create, "offline_clear_previous_first");
        OfflineBundleArchive.delete(store.work(job.id)); assertNotNull(store.create());
    }
    static ArchiveFileOperations operations() { return new ArchiveFileOperations() {
        public void createSymbolicLink(String target, File link) throws IOException { Files.createSymbolicLink(link.toPath(), Paths.get(target)); }
        public void createHardLink(File target, File link) throws IOException { Files.createLink(link.toPath(), target.toPath()); }
        public void applyMode(File file, int mode) { file.setExecutable((mode & 0111) != 0, false); }
        public boolean isSymbolicLink(File file) { return Files.isSymbolicLink(file.toPath()); }
    }; }
}
