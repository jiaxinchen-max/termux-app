package com.termux.app;

import android.content.Context;
import android.content.ComponentName;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.text.Spanned;
import android.widget.TextView;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.platform.UiThemePreference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

/** Read the user's actual transcript without changing it, saving only aggregate rendering counts. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentRenderingDeviceTest {
    @Test public void timedOutTestRestoresIsolatedSettings()throws Throwable {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File directory=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-rule-").toFile();String prefix="agent-rule-"+java.util.UUID.randomUUID()+"-";
        Context isolated=new android.content.ContextWrapper(app){
            @Override public File getNoBackupFilesDir(){return directory;}
            @Override public android.content.SharedPreferences getSharedPreferences(String name,int mode){return app.getSharedPreferences(prefix+name,mode);}
        };
        File config=new File(directory,"ide-agent-settings.json");byte[] original="encrypted-original-fixture".getBytes(StandardCharsets.UTF_8);Files.write(config.toPath(),original);
        isolated.getSharedPreferences("termux_ide",0).edit().putString("guard","original").commit();
        try {
            org.junit.runners.model.Statement body=new org.junit.runners.model.Statement(){public void evaluate()throws Throwable{
                Files.write(config.toPath(),"temporary-fixture".getBytes(StandardCharsets.UTF_8));
                isolated.getSharedPreferences("termux_ide",0).edit().putString("guard","changed").commit();
                throw new org.junit.runners.model.TestTimedOutException(1,TimeUnit.MILLISECONDS);
            }};
            try{new IdeAgentUiStateRule(isolated).apply(body,org.junit.runner.Description.createTestDescription(getClass(),"timeout-fixture")).evaluate();fail("Expected timeout");}
            catch(org.junit.runners.model.TestTimedOutException expected){}
            assertArrayEquals(original,Files.readAllBytes(config.toPath()));assertEquals("original",isolated.getSharedPreferences("termux_ide",0).getString("guard",""));
            assertEquals(1,directory.list().length);
        }finally{IdeAgentMemoryDeviceTest.remove(directory.toPath());for(String name:java.util.Arrays.asList("termux_ide","termux_ide_recent_projects","local_games_settings","termux_ide_editor"))app.deleteSharedPreferences(prefix+name);}
    }
    @Test(timeout=30000) public void actualPhoneHistoryAndTermuxLauncherNames()throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File root=new File(app.getNoBackupFilesDir(),"ide-agent/projects"),latest=null;
        if(root.isDirectory())try(java.util.stream.Stream<java.nio.file.Path> paths=Files.walk(root.toPath())){
            latest=paths.filter(p->p.getFileName().toString().equals("transcript.txt")).map(java.nio.file.Path::toFile)
                .max(java.util.Comparator.comparingLong(File::lastModified)).orElse(null);
        }
        assertNotNull("The requested phone has no saved Agent history",latest);
        String raw=new String(Files.readAllBytes(latest.toPath()),StandardCharsets.UTF_8);File conversation=latest.getParentFile();
        CountDownLatch rendered=new CountDownLatch(1);AtomicReference<CountDownLatch> signal=new AtomicReference<>(rendered);AtomicReference<TextView> view=new AtomicReference<>();AtomicReference<AutoCloseable> renderer=new AtomicReference<>();
        try {
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
                Context context=new ContextThemeWrapper(app,com.termux.ui.R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);UiThemePreference.applyPalette(context);
                TextView output=new TextView(context);view.set(output);
                Class<?> type=Class.forName("com.termux.ui.activity.IdeAgentMarkdown");Constructor<?> constructor=type.getDeclaredConstructor(TextView.class,Runnable.class);constructor.setAccessible(true);
                Object adapter=constructor.newInstance(output,(Runnable)()->signal.get().countDown());renderer.set((AutoCloseable)adapter);
                Method render=type.getDeclaredMethod("render",String.class,File.class,java.util.List.class);render.setAccessible(true);render.invoke(adapter,raw,conversation,java.util.Collections.emptyList());
            }catch(Exception e){throw new RuntimeException(e);}});
            assertTrue("Actual transcript did not render",rendered.await(10,TimeUnit.SECONDS));
            Spanned text=(Spanned)view.get().getText();int code=0,rows=0;
            for(Object span:text.getSpans(0,text.length(),Object.class)){
                if(span.getClass().getSimpleName().equals("CodeBlockSpan"))code++;
                if(span.getClass().getSimpleName().equals("TableRowSpan"))rows++;
            }
            assertTrue("Actual tool results were not rendered as code",code>1);assertTrue("Actual table was not rendered",rows>1);
            CountDownLatch highlighted=new CountDownLatch(1);signal.set(highlighted);
            String fixture="```java\nint sum(int a,int b) { return a+b; }\n```\n\n~~~c\nint answer(void) { return 42; }\n~~~\n\n```\nplain_block()\n```\n\n| Language | Feature |\n| :--- | ---: |\n| Java | **color** |\n| C++ | `native` |\n";
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{Method method=renderer.get().getClass().getDeclaredMethod("render",String.class);method.setAccessible(true);method.invoke(renderer.get(),fixture);}catch(Exception e){throw new RuntimeException(e);}});
            assertTrue(highlighted.await(10,TimeUnit.SECONDS));Spanned rich=(Spanned)view.get().getText();int blocks=0,fixtureRows=0;
            for(Object span:rich.getSpans(0,rich.length(),Object.class)){if(span.getClass().getSimpleName().equals("CodeBlockSpan"))blocks++;if(span.getClass().getSimpleName().equals("TableRowSpan"))fixtureRows++;}
            assertEquals(3,blocks);assertEquals(3,fixtureRows);assertFalse(rich.toString().contains("```"));assertTrue(rich.toString().contains("plain_block()"));
            int start=rich.toString().indexOf("int sum"),end=rich.toString().indexOf('}',start)+1;
            int colors=rich.getSpans(start,end,android.text.style.ForegroundColorSpan.class).length;assertTrue("Java syntax has no colors",colors>0);
            PackageManager pm=app.getPackageManager();
            ActivityInfo terminal=pm.getActivityInfo(new ComponentName(app.getPackageName(),app.getPackageName()+".TerminalLauncher"),PackageManager.MATCH_DISABLED_COMPONENTS);
            ActivityInfo ui=pm.getActivityInfo(new ComponentName(app.getPackageName(),app.getPackageName()+".UiLauncher"),PackageManager.MATCH_DISABLED_COMPONENTS);
            assertEquals("Termux",terminal.loadLabel(pm).toString());assertEquals("Termux",ui.loadLabel(pm).toString());assertNotEquals(terminal.getIconResource(),ui.getIconResource());
            for(Locale locale:new Locale[]{Locale.ENGLISH,Locale.SIMPLIFIED_CHINESE}){Configuration config=new Configuration(app.getResources().getConfiguration());config.setLocale(locale);assertEquals("Termux",app.createConfigurationContext(config).getString(com.termux.R.string.application_name));}
            JSONObject proof=new JSONObject().put("actualHistory",true).put("codeBlocks",code).put("tableRows",rows).put("launcherLabels","Termux").put("iconsDiffer",true).put("fixtureCodeBlocks",blocks).put("fixtureTableRows",fixtureRows).put("syntaxColorSpans",colors).put("userDataChanged",false);
            Files.write(new File(app.getExternalFilesDir(null),"ide-agent-rendering-proof.json").toPath(),proof.toString().getBytes(StandardCharsets.UTF_8));
        }finally{InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{if(renderer.get()!=null)renderer.get().close();}catch(Exception e){throw new RuntimeException(e);}});}
    }
}
