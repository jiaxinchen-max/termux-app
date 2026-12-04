package com.termux.ui.ide;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.components.DownloadControl;
import com.termux.ui.data.FileComponentTaskRepository;
import com.termux.ui.domain.ComponentTask;
import com.termux.ui.domain.ComponentTaskState;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.jar.JarFile;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Public production downloader and build-injection entry, with genuinely empty private storage. */
@RunWith(AndroidJUnit4.class)
public class IdeLogSenderPublicDownloadTest {
    @Test(timeout=180000) public void productionInjectionDownloadsPublishedAarWithoutPrivateCandidate() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File isolated=new File(app.getCacheDir(),"ide-logsender-public-"+UUID.randomUUID());assertTrue(isolated.mkdir());
        File job=new File(isolated,"job");assertTrue(job.mkdir());long started=SystemClock.elapsedRealtime();
        Context clean=new ContextWrapper(app){@Override public File getFilesDir(){return isolated;}};
        try {
            Properties pin=new Properties();try(InputStream in=app.getAssets().open("ide/logsender/component.properties")){pin.load(in);}
            String sha=pin.getProperty("sha256"),url=pin.getProperty("url");long size=Long.parseLong(pin.getProperty("size"));
            assertTrue(url.startsWith("https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/"));
            assertFalse(new File(isolated,"ide-components").exists());final long[] progress={0};
            File init=IdeLogInjection.prepare(clean,job,()->DownloadControl.Decision.CONTINUE,(done,total)->{assertEquals(size,total);assertTrue(done>=0&&done<=size);progress[0]=Math.max(progress[0],done);});
            File aar=new File(job,"termux-ide-logsender.aar");assertEquals(size,aar.length());assertEquals(size,progress[0]);assertEquals(sha,digest(aar));
            assertTrue(new String(Files.readAllBytes(init.toPath()),StandardCharsets.UTF_8).contains("bt.debuggable"));
            try(JarFile archive=new JarFile(aar)){assertEquals("1",archive.getManifest().getMainAttributes().getValue("Termux-LogSender-Protocol"));assertNotNull(archive.getEntry("classes.jar"));assertNotNull(archive.getEntry("AndroidManifest.xml"));}
            List<ComponentTask> tasks=new FileComponentTaskRepository(new File(isolated,"ide-components/tasks")).list();assertEquals(1,tasks.size());ComponentTask task=tasks.get(0);
            assertEquals(ComponentTaskState.VERIFIED,task.getState());assertEquals(url,task.getUrl());assertEquals(sha,task.getSha256());assertEquals(size,task.getDownloadedBytes());
            JSONObject metrics=new JSONObject().put("status","passed").put("url",url).put("sha256",sha).put("bytes",size).put("elapsed_ms",SystemClock.elapsedRealtime()-started)
                .put("empty_isolated_private_storage",true).put("production_IdeLogInjection_prepare",true).put("test_or_private_payload_seeded",false).put("user_component_cache_untouched",true);
            Files.write(new File(app.getCacheDir(),"ide-logsender-public-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
        } finally { delete(isolated); }
    }
    private static String digest(File file)throws Exception{MessageDigest md=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(file)){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}StringBuilder out=new StringBuilder();for(byte b:md.digest())out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}
    private static void delete(File file)throws IOException{if(file.isDirectory()&&!Files.isSymbolicLink(file.toPath()))for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))delete(child);Files.deleteIfExists(file.toPath());}
}
