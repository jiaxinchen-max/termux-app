package com.termux.ui.ide;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeDebugStateTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private File source,root;
    private IdeBreakpointStore store;
    @Before public void prepare()throws Exception{root=temp.newFolder().getCanonicalFile();source=new File(root,"src/p/build/Main.java");source.getParentFile().mkdirs();Files.write(source.toPath(),"package p.build;\nclass Main {\n int value=7;\n}\n".getBytes("UTF-8"));store=new IdeBreakpointStore(RuntimeEnvironment.getApplication(),root);}
    private String text()throws Exception{return new String(Files.readAllBytes(source.toPath()),"UTF-8");}
    @After public void close(){IdeDebugSession session=IdeDebugSession.current();if(session!=null&&session.isActive())session.finish(null);}
    @Test public void snapshotDoesNotSkipBuildPackagesAndRejectsChangedDraftsAndOutsidePaths()throws Exception {
        IdeDebugSources snapshot=IdeDebugSources.capture(root);String relative=store.relative(source);assertEquals("p/build/Main.java",snapshot.key(relative,true));assertEquals(source,snapshot.resolve("p/build/Main.java"));
        assertTrue(snapshot.matches(source,text()));assertFalse(snapshot.matches(source,text()+"// draft"));assertNull(snapshot.resolve("../../outside.java"));
        Files.write(source.toPath(),"changed".getBytes("UTF-8"));assertNull(snapshot.resolve("p/build/Main.java"));
        assertThrows(IOException.class,()->store.toggle(new File(root,"../outside.java"),1,""));assertThrows(IOException.class,()->store.toggle(source,0,text()));
    }
    @Test public void fingerprintIncludesBuildInputsButExcludesGeneratedOutput()throws Exception {
        File gradle=new File(root,"build.gradle");Files.write(gradle.toPath(),"plugins {}".getBytes("UTF-8"));
        String before=IdeDebugSources.capture(root).fingerprint();
        File generated=new File(root,"build/generated/Auto.java");generated.getParentFile().mkdirs();Files.write(generated.toPath(),"class Auto {}".getBytes("UTF-8"));
        assertEquals(before,IdeDebugSources.capture(root).fingerprint());
        Files.write(gradle.toPath(),"plugins { id 'java' }".getBytes("UTF-8"));assertNotEquals(before,IdeDebugSources.capture(root).fingerprint());
        Files.write(source.toPath(),"/* package wrong; */\npackage p.build;\nclass Main {}".getBytes("UTF-8"));assertEquals(source,IdeDebugSources.capture(root).resolve("p/build/Main.java"));
    }
    @Test public void orderedEditsMoveAnchorsPersistDisabledStateAndCoalesceDeletedLines()throws Exception {
        store.toggle(source,3,text());store.toggle(source,4,text());
        store.rebase(source,Arrays.asList(new int[]{2,0,2},new int[]{5,1,0}),text()+"\n");
        List<IdeBreakpointStore.Point> points=store.read();assertEquals(1,points.size());assertEquals(5,points.get(0).line);
        store.enabled(points.get(0),false);points=new IdeBreakpointStore(RuntimeEnvironment.getApplication(),root).read();assertFalse(points.get(0).enabled);
        store.remove(points.get(0));assertTrue(store.read().isEmpty());
    }
    @Test public void draftRebasedBreakpointNeverBindsAgainstTheOldExecutableSnapshot()throws Exception {
        store.toggle(source,3,text());IdeDebugSources snapshot=IdeDebugSources.capture(root);
        IdeDebugSession session=IdeDebugSession.begin(RuntimeEnvironment.getApplication(),root,UUID.randomUUID().toString(),true,snapshot);
        List<List<String>> commands=new CopyOnWriteArrayList<>();session.backend(new IdeDebugBackend(){public List<String> call(String method,String... args){List<String> row=new ArrayList<>();row.add(method);row.addAll(Arrays.asList(args));commands.add(row);return Collections.emptyList();}public void close(){}});
        session.synchronizeBreakpoints();assertEquals(Arrays.asList("breakpoints","p/build/Main.java","3"),commands.get(0));
        store.rebase(source,Arrays.asList(new int[]{2,0,1}),text()+"\n");session.synchronizeBreakpoints();
        assertEquals(Arrays.asList("breakpoints","p/build/Main.java"),commands.get(1));assertEquals("source changed",session.snapshot().bindings.get("p/build/Main.java:4"));
    }
    @Test public void startupControlsCannotResumeBeforeBreakpointsAreInstalledAndStopIsIdempotent()throws Exception {
        IdeDebugSession session=IdeDebugSession.begin(RuntimeEnvironment.getApplication(),root,UUID.randomUUID().toString(),true,IdeDebugSources.capture(root));
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);List<String> commands=new CopyOnWriteArrayList<>();
        session.backend(new IdeDebugBackend(){public List<String> call(String method,String... args)throws Exception{commands.add(method);if(method.equals("threads")){entered.countDown();release.await(3,TimeUnit.SECONDS);}return Collections.emptyList();}public void close(){release.countDown();}});
        session.event("stopped",Arrays.asList("1","1","p/build/Main.java","3","entry"));assertTrue(entered.await(3,TimeUnit.SECONDS));
        session.control("continue");session.ready();release.countDown();CompletableFuture<Void> first=session.requestStop();assertSame(first,session.requestStop());first.get(3,TimeUnit.SECONDS);
        assertFalse(commands.contains("continue"));assertEquals(1,Collections.frequency(commands,"close"));
    }
    @Test public void resumedSessionClearsVariablesAndLateStackResultsCannotReappear()throws Exception {
        IdeDebugSession session=IdeDebugSession.begin(RuntimeEnvironment.getApplication(),root,UUID.randomUUID().toString(),true,IdeDebugSources.capture(root));
        CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1),loaded=new CountDownLatch(1);
        session.backend(new IdeDebugBackend(){public List<String> call(String method,String... args)throws Exception{if(method.equals("stack")){entered.countDown();release.await(3,TimeUnit.SECONDS);}if(method.equals("locals")){loaded.countDown();return Arrays.asList("secret","7","int","");}return Collections.emptyList();}public void close(){release.countDown();}});
        session.event("stopped",Arrays.asList("1","9","p/build/Main.java","3","breakpoint"));assertTrue(entered.await(3,TimeUnit.SECONDS));
        session.event("running",Collections.emptyList());release.countDown();assertTrue(loaded.await(3,TimeUnit.SECONDS));Thread.sleep(50);
        assertFalse(session.snapshot().paused);assertTrue(session.snapshot().variables.isEmpty());assertTrue(session.snapshot().frames.isEmpty());
    }
}
