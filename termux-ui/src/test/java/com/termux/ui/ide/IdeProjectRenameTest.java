package com.termux.ui.ide;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=26)
public class IdeProjectRenameTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private IdeWorkspace workspace;private File project,files;private IdeProjectModelStore models;
    @Before public void setup()throws Exception {
        workspace=new IdeWorkspace(temporary.newFolder("projects"));project=workspace.project("app");assertTrue(project.mkdir());files=temporary.newFolder("private");models=new IdeProjectModelStore(files);
    }
    // Synthetic persistence fixtures only; no semantic language/model synchronization is claimed.
    private JSONObject model(File root)throws Exception{return new JSONObject().put("project",root.getCanonicalPath()).put("modules",new JSONArray()).put("marker",root.getName());}
    private IdeFileActions.Plan plan()throws Exception{return IdeFileActions.inspectProject(workspace,project);}
    @Test public void rootMoveRetainsBuffersUndoSelectionHistoryAndInvalidatesBothModelKeys()throws Exception {
        File a=new File(project,"src/A.txt"),other=workspace.project("app2"),target=workspace.project("Renamed 项目");assertTrue(other.mkdir());workspace.write(a,"saved");workspace.write(new File(project,"settings.gradle"),"rootProject.name='unchanged'\n");
        models.write(project,model(project));models.write(target,model(target));models.write(other,model(other));String unrelated=models.read(other).toString();
        IdeEditorSession session=new IdeEditorSession();IdeEditorSession.Document draft=new IdeEditorSession.Document("saved draft😀","saved");draft.buffer=new IdeEditorBuffer("saved");draft.buffer.insert(0,5," draft😀");draft.cursor=2;draft.selectionEnd=4;draft.scroll=31;
        session.documents.put(a.getPath(),draft);session.documents.put(new File(other,"Keep.txt").getPath(),new IdeEditorSession.Document("keep","keep"));session.active=a.getPath();session.expanded.add(project.getPath());session.expanded.add(a.getParent());
        session.navigation.recordJump(new IdeNavigationHistory.Location(a.getPath(),1,2),new IdeNavigationHistory.Location(a.getPath(),3,4));
        IdeFileActions.Plan plan=plan();session.requireRenameAvailable(plan,target.getName());IdeFileMutation operation=new IdeFileMutation(plan,project,target.getName());operation.execute(workspace,()->{},files);assertTrue(operation.done);assertNull(operation.failure);assertNotNull(operation.result);session.applyFileMutation(operation.result);
        File moved=new File(target,"src/A.txt");assertFalse(project.exists());assertEquals("saved",new String(Files.readAllBytes(moved.toPath()),java.nio.charset.StandardCharsets.UTF_8));assertEquals("rootProject.name='unchanged'\n",new String(Files.readAllBytes(new File(target,"settings.gradle").toPath()),java.nio.charset.StandardCharsets.UTF_8));
        assertSame(draft,session.documents.get(moved.getPath()));assertEquals(moved.getPath(),session.active);assertEquals(2,draft.cursor);assertEquals(4,draft.selectionEnd);assertEquals(31,draft.scroll);assertTrue(draft.dirty());draft.buffer.undo();assertEquals("saved",draft.buffer.toString());
        assertTrue(session.expanded.contains(target.getPath()));assertEquals(moved.getPath(),session.navigation.peekBack().path);assertTrue(session.documents.containsKey(new File(other,"Keep.txt").getPath()));
        assertNull(models.read(project));assertNull(models.read(target));assertEquals(unrelated,models.read(other).toString());
        try{models.readForLanguage(target,"tools");fail();}catch(IdeProjectModelStore.StaleModelException expected){}
    }
    @Test public void collisionsAndInvalidNamesAreRejectedBeforeEvictingModels()throws Exception {
        File target=workspace.project("existing");assertTrue(target.mkdir());models.write(project,model(project));models.write(target,model(target));
        String before=models.read(project).toString(),other=models.read(target).toString();
        for(String name:new String[]{"existing","../escape","hidden/name",".hidden","",new String(new char[81]).replace('\0','x')})
            try{models.renameProject(plan(),name);fail(name);}catch(IOException expected){}
        assertTrue(project.isDirectory());assertTrue(target.isDirectory());assertEquals(before,models.read(project).toString());assertEquals(other,models.read(target).toString());
    }
    @Test public void replacementRootAndLinkedAliasesCannotRedirectTheOperation()throws Exception {
        models.write(project,model(project));IdeFileActions.Plan plan=plan();File moved=workspace.project("held");Files.move(project.toPath(),moved.toPath());Files.createSymbolicLink(project.toPath(),moved.toPath());
        try {try{models.renameProject(plan,"new");fail();}catch(IOException expected){}try{IdeFileActions.inspectProject(workspace,project);fail();}catch(IOException expected){}assertFalse(workspace.project("new").exists());}
        finally{Files.delete(project.toPath());Files.move(moved.toPath(),project.toPath());}
        assertNotNull(models.read(project));
    }
    @Test public void activeGuardAndMissingModelCoordinatorLeaveRootAndModelsIntact()throws Exception {
        models.write(project,model(project));IdeFileMutation blocked=new IdeFileMutation(plan(),project,"new");blocked.execute(workspace,()->{throw new IOException("active task");},files);assertTrue(blocked.done);assertNotNull(blocked.failure);assertNull(blocked.result);
        IdeFileMutation uncoordinated=new IdeFileMutation(plan(),project,"new");uncoordinated.execute(workspace,()->{});assertNotNull(uncoordinated.failure);assertTrue(project.isDirectory());assertNotNull(models.read(project));assertFalse(workspace.project("new").exists());
    }
    @Test public void sameNameKeepsModelAndProjectRootCannotUseEntryDelete()throws Exception {
        models.write(project,model(project));String before=models.read(project).toString();IdeFileActions.Plan plan=plan();IdeFileActions.Result same=models.renameProject(plan,project.getName());assertEquals(project,same.target);assertEquals(before,models.read(project).toString());
        try{IdeFileActions.delete(workspace,plan);fail();}catch(IOException expected){}assertTrue(project.isDirectory());
    }
    @Test public void taskStartingWhileModelLockIsHeldIsRejectedBeforeMoving()throws Exception {
        models.write(project,model(project));IdeFileMutation operation=new IdeFileMutation(plan(),project,"new");
        java.lang.reflect.Field field=IdeProjectModelStore.class.getDeclaredField("LOCK");field.setAccessible(true);Object lock=field.get(null);
        java.util.concurrent.CountDownLatch checked=new java.util.concurrent.CountDownLatch(1);java.util.concurrent.atomic.AtomicBoolean active=new java.util.concurrent.atomic.AtomicBoolean();
        Thread worker=new Thread(()->operation.execute(workspace,()->{checked.countDown();if(active.get())throw new IOException("new active task");},files));
        synchronized(lock){worker.start();assertTrue(checked.await(5,java.util.concurrent.TimeUnit.SECONDS));active.set(true);}
        worker.join(5000);assertFalse(worker.isAlive());assertNotNull(operation.failure);assertNull(operation.result);assertTrue(project.isDirectory());assertNotNull(models.read(project));
    }
    @Test public void orphanDestinationDraftPreventsRootPathMigration()throws Exception {
        File a=new File(project,"A.txt");workspace.write(a,"a");IdeEditorSession session=new IdeEditorSession();session.documents.put(a.getPath(),new IdeEditorSession.Document("draft","a"));session.documents.put(new File(workspace.root,"new/A.txt").getPath(),new IdeEditorSession.Document("orphan",""));
        try{session.requireRenameAvailable(plan(),"new");fail();}catch(IOException expected){}assertTrue(a.exists());assertFalse(workspace.project("new").exists());
    }
}
