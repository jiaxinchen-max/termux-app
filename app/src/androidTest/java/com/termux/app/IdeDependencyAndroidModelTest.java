package com.termux.app;

import android.content.Context;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.ide.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Exercises the changed AGP Library copier against an actual external compile dependency. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=26)
public class IdeDependencyAndroidModelTest {
    @Test(timeout=900000) public void agpExternalJarSyncPreservesOptionalSourceAndNativeAnalysis() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project;
        String reuse=InstrumentationRegistry.getArguments().getString("ideDependencyAndroidProject");
        if(reuse!=null)project=workspace.project(reuse);
        else try(InputStream wrapper=context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");InputStream license=context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project=IdeTemplate.create(workspace,"ui-dependency-android-"+UUID.randomUUID(),"test.dependency.model",wrapper,license);
        }
        IdeJobStore jobs=new IdeJobStore(context);JSONObject metrics=new JSONObject().put("project",project.getName());
        boolean keep="true".equals(InstrumentationRegistry.getArguments().getString("ideDependencyAndroidKeep"));
        try {
            File source=new File(project,"app/src/main/java/test/dependency/model/Probe.java");
            String text="package test.dependency.model; class Probe {int run(){return new fixture.Api<Integer>(1).pick(42);}}\n";
            if(reuse==null) {
            workspace.write(new File(project,"settings.gradle"),"pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositories { maven { url uri('repo') }; google(); mavenCentral() } }\nrootProject.name='DependencyAndroid'\ninclude ':app'\n");
            workspace.write(new File(project,"gradle.properties"),"org.gradle.jvmargs=-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8\norg.gradle.workers.max=2\norg.gradle.vfs.watch=false\n");
            File build=new File(project,"app/build.gradle");workspace.write(build,new String(Files.readAllBytes(build.toPath()),StandardCharsets.UTF_8)+"\ndependencies { implementation 'fixture:api:1.0' }\n");
            try(ZipInputStream zip=new ZipInputStream(InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("ide/dependency-navigation.zip"))) {
                ZipEntry entry;while((entry=zip.getNextEntry())!=null) {
                    assertTrue(Arrays.asList("api-1.0.jar","api-1.0-sources.jar","api-1.0.pom").contains(entry.getName()));
                    File target=workspace.checked(new File(project,"repo/fixture/api/1.0/"+entry.getName()));assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());
                    try(OutputStream output=new FileOutputStream(target)){byte[] bytes=new byte[4096];int n;while((n=zip.read(bytes))!=-1)output.write(bytes,0,n);}
                }
            }
            workspace.deleteTree(new File(project,"app/src/main/java/test/dependency/model/MainActivity.java"));
            workspace.write(source,text);
            String before=jobs.read().getProperty("id");long start=SystemClock.uptimeMillis();IdeBuildService.start(context,"sync",project.getName());boolean done=false;
            while(SystemClock.uptimeMillis()-start<600000) {
                Properties task=jobs.read();if(task.getProperty("id")!=null&&!task.getProperty("id").equals(before)&&!IdeJobStore.active(task)) {
                    assertEquals(jobs.log(task),"succeeded",task.getProperty("state"));metrics.put("job_id",task.getProperty("id"));done=true;break;
                }SystemClock.sleep(200);
            }
            assertTrue("AGP sync timed out",done);metrics.put("sync_ms",SystemClock.uptimeMillis()-start);
            } else {
                Properties task=jobs.read();assertEquals(project.getName(),task.getProperty("project"));assertEquals("succeeded",task.getProperty("state"));
                metrics.put("job_id",task.getProperty("id")).put("real_model_reused",true);
                assertEquals(text,new String(Files.readAllBytes(source.toPath()),StandardCharsets.UTF_8));
            }
            JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());
            IdeModuleContexts.Module module=new IdeModuleContexts(model).forFile(source);assertNotNull(module);assertEquals("Android",module.type);
            JSONArray modules=model.getJSONArray("modules");JSONObject library=null;
            for(int i=0;i<modules.length();i++) {
                JSONObject libraries=modules.getJSONObject(i).optJSONObject("libraries");if(libraries==null)continue;
                for(Iterator<String> keys=libraries.keys();keys.hasNext();) {
                    JSONObject candidate=libraries.getJSONObject(keys.next()),info=candidate.optJSONObject("libraryInfo");
                    if(info!=null&&"fixture".equals(info.optString("group"))&&"api".equals(info.optString("name")))library=candidate;
                }
            }
            assertNotNull("AGP did not return the external library",library);assertTrue("JAVA_LIBRARY".equals(library.optString("type"))||library.optInt("type",-1)==2);
            File binary=new File(library.getString("artifact")).getCanonicalFile();assertTrue(module.classpaths.contains(binary));assertTrue(binary.isFile());
            boolean attached=!library.isNull("srcJar");metrics.put("agp_srcJar_provided",attached).put("library",library).put("synced_at",model.getLong("syncedAt"));
            if(attached)assertEquals(new File(library.getString("srcJar")).getCanonicalFile(),module.sourceAttachments.get(binary));
            JSONObject diagnostics=new IdeNativeLanguageClient().request(context,project,source,text,1,0,new JSONArray(),"diagnostics");
            JSONArray errors=diagnostics.getJSONArray("diagnostics");for(int i=0;i<errors.length();i++)assertNotEquals(errors.getJSONObject(i).toString(),"ERROR",errors.getJSONObject(i).getString("severity"));
            JSONObject result=new IdeNativeLanguageClient().request(context,project,source,text,2,text.indexOf("pick")+1,new JSONArray(),"definition");
            assertEquals(attached?1:0,result.getJSONArray("locations").length());
            metrics.put("native_platform_and_external_jar_resolved",true).put("definition_consistent_with_optional_attachment",true);
            write(new File(context.getCacheDir(),"ide-dependency-android-metrics.json"),metrics);write(new File(context.getCacheDir(),"ide-dependency-android-model.json"),model);
        } finally {
            if(!keep) {
                StringBuilder key=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8)))key.append(String.format(Locale.ROOT,"%02x",b&255));
                workspace.deleteProject(project);for(String suffix:new String[]{".json",".json.bak",".json.new"})new File(context.getFilesDir(),"ide-project-models/"+key+suffix).delete();
            }
        }
    }
    private static void write(File target,JSONObject value)throws Exception{try(OutputStream output=new FileOutputStream(target)){output.write(value.toString(2).getBytes(StandardCharsets.UTF_8));}}
}
