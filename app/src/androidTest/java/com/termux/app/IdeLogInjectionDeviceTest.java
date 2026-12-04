package com.termux.app;

import android.content.*;
import android.content.pm.*;
import android.os.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.ide.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** New feature check: real native Gradle/AGP APK assembly, without another model sync. */
@RunWith(AndroidJUnit4.class) @SdkSuppress(minSdkVersion=26)
public class IdeLogInjectionDeviceTest {
    @Test(timeout=600000) public void actualAgpBuildInjectsOnlyDebuggableVariantAndLeavesProjectUntouched()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project;
        try(InputStream wrapper=context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");InputStream license=context.getAssets().open("ide/GRADLE-LICENSE.txt")){
            project=IdeTemplate.create(workspace,"ui-log-injection-"+UUID.randomUUID(),"com.termux.loginjection",wrapper,license);
        }
        File job=new File(context.getCacheDir(),"ide-log-injection-"+UUID.randomUUID());assertTrue(job.mkdir());java.lang.Process process=null;
        String original=read(new File(project,"app/build.gradle")),manifest=read(new File(project,"app/src/main/AndroidManifest.xml"));
        try {
            Properties pin=new Properties();try(InputStream in=context.getAssets().open("ide/logsender/component.properties")){pin.load(in);}
            File component=new File(context.getFilesDir(),"ide-components/install/logsender-"+pin.getProperty("sha256")+".jar");assertTrue(component.isFile());File aar=new File(job,"logsender.aar");Files.copy(component.toPath(),aar.toPath());
            java.lang.reflect.Method method=IdeLogInjection.class.getDeclaredMethod("script",String.class);method.setAccessible(true);String init=(String)method.invoke(null,aar.getAbsolutePath());File initFile=new File(job,"logsender.init.gradle");write(initFile,"gradle.startParameter.offline = true\n"+init);
            IdeToolchain tools=new IdeToolchain(context);File bash=new File(tools.prefix,"bin/bash"),setsid=new File(tools.prefix,"bin/setsid");if(!setsid.canExecute())setsid=new File("/system/bin/setsid");
            File runner=new File(job,"runner.sh"),script=new File(job,"toolchain.sh"),log=new File(job,"output.log");write(runner,IdeProcessIdentity.RUNNER_SCRIPT);
            write(script,"set -eu\nbash ./gradlew --offline --no-daemon --max-workers=2 --no-watch-fs --console=plain "+IdeToolchain.quote("-Pandroid.aapt2FromMavenOverride="+tools.aapt2)+" "+IdeToolchain.quote("-Dorg.gradle.java.home="+tools.javaHome)+" --init-script "+IdeToolchain.quote(initFile.getPath())+" :app:assembleDebug :app:assembleRelease\n");
            ProcessBuilder builder=new ProcessBuilder(setsid.getPath(),bash.getPath(),runner.getPath()).directory(project).redirectErrorStream(true).redirectOutput(log);builder.environment().clear();builder.environment().putAll(tools.environment(context));builder.environment().put("IDE_JOB_DIR",job.getPath());long start=SystemClock.elapsedRealtime();process=builder.start();process.getOutputStream().close();assertTrue("Native build timeout",process.waitFor(480,TimeUnit.SECONDS));
            String output=read(log);assertEquals(output,0,process.exitValue());long elapsed=SystemClock.elapsedRealtime()-start;
            File debug=new File(project,"app/build/outputs/apk/debug/app-debug.apk"),release=new File(project,"app/build/outputs/apk/release/app-release-unsigned.apk");assertTrue(debug.isFile());assertTrue(release.isFile());
            PackageInfo debugInfo=context.getPackageManager().getPackageArchiveInfo(debug.getPath(),PackageManager.GET_PROVIDERS|PackageManager.GET_RECEIVERS),releaseInfo=context.getPackageManager().getPackageArchiveInfo(release.getPath(),PackageManager.GET_PROVIDERS|PackageManager.GET_RECEIVERS);
            Files.copy(log.toPath(),new File(context.getCacheDir(),"ide-log-injection-build.log").toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.copy(debug.toPath(),new File(context.getCacheDir(),"ide-log-injection-debug.apk").toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.copy(release.toPath(),new File(context.getCacheDir(),"ide-log-injection-release.apk").toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            assertNotNull(debugInfo);assertNotNull(releaseInfo);assertTrue("Debug provider absent: "+java.util.Arrays.toString(debugInfo.providers),hasProvider(debugInfo));assertFalse(hasProvider(releaseInfo));String debugXml=dump(tools,context,debug),releaseXml=dump(tools,context,release);assertTrue(debugXml,java.util.regex.Pattern.compile("android:debuggable[^\\n]*=true").matcher(debugXml).find());assertFalse(releaseXml,java.util.regex.Pattern.compile("android:debuggable[^\\n]*=true").matcher(releaseXml).find());
            assertEquals(original,read(new File(project,"app/build.gradle")));assertEquals(manifest,read(new File(project,"app/src/main/AndroidManifest.xml")));
            JSONObject metrics=new JSONObject().put("real_native_gradle_agp",true).put("build_ms",elapsed).put("debug_manifest_contains_client",true).put("release_manifest_excludes_client",true).put("project_gradle_and_manifest_unchanged",true).put("gradle_sync_runs",0).put("debug_apk_bytes",debug.length()).put("release_apk_bytes",release.length());write(new File(context.getCacheDir(),"ide-log-injection-metrics.json"),metrics.toString(2));
            Files.copy(log.toPath(),new File(context.getCacheDir(),"ide-log-injection-build.log").toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }finally{
            // Reuse the product's /proc-verified private group cleanup, including failures.
            java.lang.reflect.Method kill=IdeBuildService.class.getDeclaredMethod("killGroup",File.class);kill.setAccessible(true);kill.invoke(null,job);if(process!=null)process.destroy();workspace.deleteProject(project);delete(job);
        }
    }
    private static String dump(IdeToolchain tools,Context context,File apk)throws Exception{ProcessBuilder builder=new ProcessBuilder(tools.aapt2.getPath(),"dump","xmltree",apk.getPath(),"--file","AndroidManifest.xml").redirectErrorStream(true);builder.environment().clear();builder.environment().putAll(tools.environment(context));java.lang.Process process=builder.start();try(InputStream in=process.getInputStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1)bytes.write(buffer,0,n);assertEquals(0,process.waitFor());return new String(bytes.toByteArray(),StandardCharsets.UTF_8);}finally{process.destroy();}}
    private static boolean hasProvider(PackageInfo info){if(info.providers!=null)for(ProviderInfo provider:info.providers)if(provider.name.equals("com.termux.ide.logsender.LogSenderInstaller"))return true;return false;}
    private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private static void write(File file,String text)throws IOException{Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private static void delete(File file){if(file.isDirectory()){File[] children=file.listFiles();if(children!=null)for(File child:children)delete(child);}file.delete();}
}
