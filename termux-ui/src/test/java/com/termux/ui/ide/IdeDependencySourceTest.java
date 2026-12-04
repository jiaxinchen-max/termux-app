package com.termux.ui.ide;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeDependencySourceTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private JSONObject json(String archive, String entry, String text) throws Exception {
        return new JSONObject().put("archive",archive).put("entry",entry).put("text",text);
    }
    private IdeDependencySource source(String text) throws Exception { return new IdeDependencySource(json("/cache/api-sources.jar","pkg/Api.java",text)); }
    @Test public void identityIncludesArchiveEntryAndContentWithoutExtractingAnyFile() throws Exception {
        File files = new File("/private/tmp/ide-dependency-source-test-no-files");
        IdeDependencySource a=source("class Api {}"), b=source("class Api { int field; }");
        assertEquals(a.virtualFile(files),new IdeDependencySource(a.toJson()).virtualFile(files));
        assertNotEquals(a.virtualFile(files),b.virtualFile(files)); assertFalse(a.virtualFile(files).exists());
        assertTrue(a.virtualFile(files).getPath().startsWith(files.getPath()+"/ide-dependency-sources/"));
        assertEquals("/cache/api-sources.jar!/pkg/Api.java",a.label());
        assertNotEquals(a.virtualFile(files),new IdeDependencySource(json("/cache/other.jar",a.entry,a.text)).virtualFile(files));
        assertNotEquals(a.virtualFile(files),new IdeDependencySource(json(a.archive,"other/Api.java",a.text)).virtualFile(files));
    }
    @Test public void malformedPathsAndOversizedTextCannotBecomeReadonlyDocuments() throws Exception {
        for(String path:new String[]{"/Api.java","../Api.java","pkg/../Api.java","pkg//Api.java","pkg\\Api.java","pkg/./Api.java","Api.class","pkg/Api\0.java"}) {
            try{new IdeDependencySource(json("/cache/source.jar",path,""));fail(path);}catch(java.io.IOException expected){}
        }
        try{new IdeDependencySource(json("relative.jar","Api.java",""));fail();}catch(java.io.IOException expected){}
        try{source("x".repeat(IdeEditorBuffer.MAX_LENGTH+1));fail();}catch(java.io.IOException expected){}
    }
    @Test public void largeSdkSourceRestoresFromDirectoryOrExactZipEntry() throws Exception {
        File files = temp.getRoot().getCanonicalFile();
        File directory = new File(files, "sdk/sources/android-34");
        String entry = "android/app/Activity.java";
        String text = "// SDK source\n".repeat(35_000) + "public class Activity {}\n";
        Path member = new File(directory, entry).toPath();
        Files.createDirectories(member.getParent());
        Files.write(member, text.getBytes(StandardCharsets.UTF_8));
        IdeDependencySource installed = new IdeDependencySource(json(directory.getPath(), entry, text));
        assertEquals(text, IdeDependencySource.restore(installed.archive, entry, files, installed.virtualFile(files)).text);
        IdeEditorSession.Document readonly = new IdeEditorSession.Document("", "", installed);
        assertEquals(text, readonly.editorText().toString());

        File zip = new File(directory.getParentFile(), "android-34.zip");
        String zipEntry = "src/" + entry;
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip.toPath()))) {
            out.putNextEntry(new ZipEntry(zipEntry));
            out.write(Files.readAllBytes(member));
            out.closeEntry();
        }
        IdeDependencySource archived = new IdeDependencySource(json(zip.getPath(), zipEntry, text));
        assertEquals(text, IdeDependencySource.restore(archived.archive, zipEntry, files, archived.virtualFile(files)).text);

        Files.write(member, "public class Activity {}\n".getBytes(StandardCharsets.UTF_8));
        assertThrows(java.io.IOException.class,
            () -> IdeDependencySource.restore(installed.archive, entry, files, installed.virtualFile(files)));
    }
    @Test public void readonlySnapshotsNeverBecomeDirtyOrProjectReplacementDrafts() throws Exception {
        IdeEditorSession session=new IdeEditorSession();IdeDependencySource source=source("class Api {}");
        IdeEditorSession.Document readonly=new IdeEditorSession.Document("ignored","ignored",source);
        session.documents.put("/virtual/Api.java",readonly);session.active="/virtual/Api.java";
        assertEquals(source.text,readonly.text);assertEquals(source.text,readonly.saved);assertFalse(readonly.dirty());
        readonly.text="programmatic mutation";assertFalse(session.dirty());assertTrue(session.replacementDrafts().isEmpty());
        session.documents.put("/workspace/Use.java",new IdeEditorSession.Document("draft","saved"));
        assertTrue(session.dirty());assertEquals(1,session.replacementDrafts().size());
        IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(new File("/workspace"),new File("/workspace/Use.java"),session);
        assertEquals(1,receipt.documents().length());assertEquals("/workspace/Use.java",receipt.documents().getJSONObject(0).getString("file"));
    }
    @Test public void historyCanReopenSourceAfterClosingItsTab() throws Exception {
        IdeDependencySource source=source("class Api {}"); IdeNavigationHistory history=new IdeNavigationHistory();
        IdeNavigationHistory.Location app=new IdeNavigationHistory.Location("/workspace/Use.java",10,20),
            library=new IdeNavigationHistory.Location("/virtual/Api.java",4,12,source);
        history.recordJump(app,library); assertTrue(history.commitBack(history.peekBack(),library));
        assertSame(source,history.peekForward().dependencySource);assertEquals(4,history.peekForward().cursor);
        assertTrue(history.commitForward(history.peekForward(),app));assertNull(history.peekBack().dependencySource);
    }
}
