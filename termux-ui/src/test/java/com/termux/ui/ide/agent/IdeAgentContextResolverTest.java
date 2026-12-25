package com.termux.ui.ide.agent;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.*;
import static org.junit.Assert.*;

public class IdeAgentContextResolverTest {
    private static File testRoot(){File root=new File("build/agent-tmp");root.mkdirs();return root;}
    @Rule public TemporaryFolder temporary=new TemporaryFolder(testRoot());
    private IdeAgentSettings settings(){return new IdeAgentSettings("https://models.example/v1","chat","not-a-real-credential",0);}
    @Test public void freshDetectionWinsThenPersistsAcrossResolverInstancesWithoutSavingSecrets()throws Exception {
        File root=temporary.newFolder();IdeAgentSettings configured=settings();
        IdeAgentContextResolver.Resolution found=new IdeAgentContextResolver(root).resolve(configured,()->1048576);
        assertEquals("detected",found.source);assertEquals(1048576,found.settings.contextWindow);
        IdeAgentContextResolver.Resolution cached=new IdeAgentContextResolver(root).resolve(configured,()->{throw new IOException("offline");});
        assertEquals("cached",cached.source);assertEquals(1048576,cached.settings.contextWindow);
        assertEquals(131072,configured.contextWindow);
        String json=new String(Files.readAllBytes(new File(root,"model-context-cache.json").toPath()),StandardCharsets.UTF_8);
        assertFalse(json.contains(configured.apiKey));assertFalse(json.contains(configured.baseUrl));assertFalse(json.contains("\"chat\""));
        assertEquals(0,cached.settings.maxTokens);assertEquals(0,cached.settings.taskTimeoutSeconds);assertEquals(0,cached.settings.apiTimeoutSeconds);assertEquals(0,cached.settings.thinkingTimeoutSeconds);
    }
    @Test public void serviceRecoveryAndSmallerLoadedWindowReplaceEarlierFallbackAndCache()throws Exception {
        AtomicLong time=new AtomicLong(1000);IdeAgentContextResolver resolver=new IdeAgentContextResolver(temporary.newFolder(),time::get);
        assertEquals("configured",resolver.resolve(settings(),()->0).source);
        assertEquals("configured",resolver.resolve(settings(),()->{fail("cooldown must avoid the network");return 1048576;}).source);
        time.addAndGet(30000);
        assertEquals(1048576,resolver.resolve(settings(),()->1048576).settings.contextWindow);
        resolver.invalidate(settings());
        assertEquals(32768,resolver.resolve(settings(),()->32768).settings.contextWindow);
        assertEquals(32768,resolver.resolve(settings(),()->0).settings.contextWindow);
    }
    @Test public void cacheNeverCrossesModelEndpointOrCredentialIdentity()throws Exception {
        IdeAgentContextResolver resolver=new IdeAgentContextResolver(temporary.newFolder());resolver.resolve(settings(),()->1048576);
        for(IdeAgentSettings different:new IdeAgentSettings[]{new IdeAgentSettings("https://models.example/v1","other","not-a-real-credential",0),new IdeAgentSettings("https://other.example/v1","chat","not-a-real-credential",0),new IdeAgentSettings("https://models.example/v1","chat","rotated-credential",0),settings().withConnection("another-connection")})
            assertEquals("configured",resolver.resolve(different,()->0).source);
    }
    @Test public void successfulWindowSurvivesTimeAndProcessRestartWithoutAnotherProbe()throws Exception {
        File root=temporary.newFolder();AtomicLong time=new AtomicLong(1000);AtomicInteger calls=new AtomicInteger();
        IdeAgentContextResolver resolver=new IdeAgentContextResolver(root,time::get);
        resolver.resolve(settings(),()->{calls.incrementAndGet();return 1048576;});
        for(long elapsed:new long[]{300000,86400000,864000000}){
            time.set(1000+elapsed);
            assertEquals(1048576,resolver.resolve(settings(),()->{calls.incrementAndGet();return 32768;}).settings.contextWindow);
        }
        java.lang.reflect.Field states=IdeAgentContextResolver.class.getDeclaredField("STATES");states.setAccessible(true);((java.util.Map<?,?>)states.get(null)).clear();
        assertEquals("cached",new IdeAgentContextResolver(root,time::get).resolve(settings(),()->{calls.incrementAndGet();return 32768;}).source);
        assertEquals(1,calls.get());
    }
    @Test public void corruptCacheAndUnwritableCacheDoNotBreakFallbackOrValidDiscovery()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"model-context-cache.json");Files.write(file.toPath(),"bad json".getBytes(StandardCharsets.UTF_8));
        AtomicLong time=new AtomicLong(1000);IdeAgentContextResolver resolver=new IdeAgentContextResolver(root,time::get);
        assertEquals("configured",resolver.resolve(settings(),()->0).source);time.addAndGet(30000);
        assertEquals("detected",resolver.resolve(settings(),()->1048576).source);
        File notDirectory=temporary.newFile();
        assertEquals("detected",new IdeAgentContextResolver(notDirectory).resolve(settings(),()->1048576).source);
    }
    @Test public void cancellingDiscoveryCannotConsumeCachedWindowOrRewriteCache()throws Exception {
        File root=temporary.newFolder(),file=new File(root,"model-context-cache.json");IdeAgentContextResolver resolver=new IdeAgentContextResolver(root);resolver.resolve(settings(),()->1048576);
        byte[] before=Files.readAllBytes(file.toPath());
        Thread.currentThread().interrupt();
        try{assertThrows(InterruptedException.class,()->resolver.resolve(settings(),()->{fail("cancelled caller must not query");return 0;}));}
        finally{Thread.interrupted();}
        assertArrayEquals(before,Files.readAllBytes(file.toPath()));
    }
    @Test public void knownSmallerWindowCannotBeSilentlyOverriddenByAnOutputConflict()throws Exception {
        IdeAgentContextResolver resolver=new IdeAgentContextResolver(temporary.newFolder());
        IdeAgentSettings configured=new IdeAgentSettings("https://models.example/v1","chat","not-a-real-credential",40000);
        assertThrows(IllegalArgumentException.class,()->resolver.resolve(configured,()->32768));
    }
    @Test public void cacheIsBoundedAndExplicitThresholdsStayOnlyInRuntimeCopies()throws Exception {
        File root=temporary.newFolder();AtomicLong time=new AtomicLong(1000);IdeAgentContextResolver resolver=new IdeAgentContextResolver(root,time::get);
        for(int i=0;i<35;i++){time.incrementAndGet();resolver.resolve(new IdeAgentSettings("https://models.example/v1","chat-"+i,"not-a-real-credential",0),()->32768);}
        org.json.JSONObject entries=new org.json.JSONObject(new String(Files.readAllBytes(new File(root,"model-context-cache.json").toPath()),StandardCharsets.UTF_8)).getJSONObject("entries");
        assertEquals(32,entries.length());
        IdeAgentSettings configured=settings().withContext(131072,100000);
        assertEquals(32768,resolver.resolve(configured,()->32768).settings.contextTriggerTokens);assertEquals(100000,configured.contextTriggerTokens);
        for(int threshold:new int[]{-1,0})assertEquals(threshold,resolver.resolve(configured.withContext(131072,threshold),()->32768).settings.contextTriggerTokens);
    }
    @Test public void cancellationDoesNotCreateFailureCooldown()throws Exception {
        IdeAgentContextResolver resolver=new IdeAgentContextResolver(temporary.newFolder());
        assertThrows(InterruptedException.class,()->resolver.resolve(settings(),()->{throw new InterruptedException();}));
        assertEquals("detected",resolver.resolve(settings(),()->32768).source);
    }
    @Test public void concurrentCallersShareSuccessfulQueryAndCancellingWaiterDoesNotCancelOwner()throws Exception {
        IdeAgentContextResolver resolver=new IdeAgentContextResolver(temporary.newFolder());AtomicInteger calls=new AtomicInteger();
        CountDownLatch entered=new CountDownLatch(1),finish=new CountDownLatch(1);ExecutorService executor=Executors.newFixedThreadPool(3);
        try{
            Future<?> first=executor.submit(()->{try{resolver.resolve(settings(),()->{calls.incrementAndGet();entered.countDown();assertTrue(finish.await(5,TimeUnit.SECONDS));return 1048576;});}catch(Exception e){throw new RuntimeException(e);}});
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            Future<?> cancelled=executor.submit(()->{try{resolver.resolve(settings(),()->{calls.incrementAndGet();return 32768;});}catch(InterruptedException stopped){Thread.currentThread().interrupt();}catch(Exception e){throw new RuntimeException(e);}});
            cancelled.cancel(true);
            Future<Integer> next=executor.submit(()->resolver.resolve(settings(),()->{calls.incrementAndGet();return 32768;}).settings.contextWindow);
            finish.countDown();first.get(5,TimeUnit.SECONDS);assertEquals(Integer.valueOf(1048576),next.get(5,TimeUnit.SECONDS));assertEquals(1,calls.get());
        }finally{finish.countDown();executor.shutdownNow();}
    }
    @Test public void manualInvalidationRejectsRacingOldResultAndAllowsSmallerWindow()throws Exception {
        IdeAgentContextResolver resolver=new IdeAgentContextResolver(temporary.newFolder());ExecutorService executor=Executors.newSingleThreadExecutor();
        CountDownLatch entered=new CountDownLatch(1),finish=new CountDownLatch(1);
        try{
            Future<String> old=executor.submit(()->resolver.resolve(settings(),()->{entered.countDown();assertTrue(finish.await(5,TimeUnit.SECONDS));return 1048576;}).source);
            assertTrue(entered.await(5,TimeUnit.SECONDS));resolver.invalidate(settings());finish.countDown();assertEquals("configured",old.get(5,TimeUnit.SECONDS));
            assertEquals(32768,resolver.resolve(settings(),()->32768).settings.contextWindow);
        }finally{finish.countDown();executor.shutdownNow();}
    }

}
