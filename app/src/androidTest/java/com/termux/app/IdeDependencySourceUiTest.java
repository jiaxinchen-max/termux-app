package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.zip.*;
import org.hamcrest.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static org.hamcrest.Matchers.equalTo;

/** Actual Gradle IDEA attachments, native JVM symbol resolution, and the readonly Sora navigation path. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeDependencySourceUiTest {
    private static final String SOURCE_PREFIX = "fixture-module/src/main/java/";

    @Test(timeout = 360000) public void navigatesSelectedLocalAgpTestFixtures() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
        IdeJobStore jobs = new IdeJobStore(app);
        Properties previous = jobs.read();
        assertFalse(IdeJobStore.active(previous));
        File project;
        try (InputStream wrapper = app.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
             InputStream license = app.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "ui-agp-fixtures-" + UUID.randomUUID(), "test.agp.fixtures", wrapper, license);
        }
        try {
            File settings = new File(project, "settings.gradle");
            workspace.write(settings, new String(Files.readAllBytes(settings.toPath()), StandardCharsets.UTF_8) + "\ninclude ':library'\n");
            workspace.write(new File(project, "gradle.properties"),
                "org.gradle.jvmargs=-Xmx768m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8\norg.gradle.workers.max=2\n");
            String flavors = "flavorDimensions += 'tier'; productFlavors { paid { dimension 'tier' } }";
            File build = new File(project, "app/build.gradle");
            workspace.write(build, new String(Files.readAllBytes(build.toPath()), StandardCharsets.UTF_8) + "\nandroid { " + flavors
                + " }\ndependencies { implementation(testFixtures(project(':library'))) }\n");
            workspace.write(new File(project, "library/build.gradle"), "plugins { id 'com.android.library' }\n"
                + "android { namespace 'test.fixture'; compileSdk 34; " + flavors + "; testFixtures { enable = true }; "
                + "sourceSets { testFixtures { java.srcDirs = ['custom/fixtures'] } } }\n");
            workspace.write(new File(project, "library/src/main/AndroidManifest.xml"), "<manifest/>");
            File main = new File(project, "library/src/main/java/test/fixture/MainApi.java");
            workspace.write(main, "package test.fixture; public class MainApi { static int answer() { return 42; } }");
            File shared = new File(project, "library/custom/fixtures/test/fixture/FixtureApi.java");
            String fixture = "package test.fixture; public class FixtureApi { public static int value(int arg) { return MainApi.answer(); } "
                + "public static String value(String arg) { return arg; } }";
            workspace.write(shared, fixture);
            File paid = new File(project, "library/src/testFixturesPaidDebug/java/test/fixture/VariantApi.java");
            workspace.write(paid, "package test.fixture; public class VariantApi { public static int id() { return 1; } }");
            workspace.write(new File(project, "library/src/testFixturesPaidRelease/java/test/fixture/VariantApi.java"),
                "package test.fixture; public class VariantApi { public static String id() { return \"release\"; } }");
            File caller = new File(project, "app/src/main/java/Probe.java");
            IdeBuildService.start(app, "sync", project.getName());
            long deadline = SystemClock.uptimeMillis() + 275000;
            boolean synced = false;
            while (SystemClock.uptimeMillis() < deadline) {
                Properties job = jobs.read();
                if (project.getName().equals(job.getProperty("project")) && !IdeJobStore.active(job)) {
                    assertEquals(jobs.log(job), "succeeded", job.getProperty("state"));
                    synced = true;
                    break;
                }
                SystemClock.sleep(200);
            }
            assertTrue("AGP test fixtures sync timed out", synced);
            String draft = "import test.fixture.*; class Probe { int a = FixtureApi.value(4); int b = VariantApi.id(); }";
            JSONObject overload = fixtureDefinition(app, project, caller, draft, "value(");
            assertEquals(shared.getCanonicalPath(), overload.getString("file"));
            assertTrue(fixture.substring(overload.getInt("start"), overload.getInt("end")).startsWith("public static int value(int arg)"));
            assertEquals(paid.getCanonicalPath(), fixtureDefinition(app, project, caller, draft, "id()").getString("file"));
            assertEquals(main.getCanonicalPath(), fixtureDefinition(app, project, shared, fixture, "answer()").getString("file"));
            assertFalse(caller.exists());
        } finally {
            Properties current = jobs.read();
            if (project.getName().equals(current.getProperty("project")) && IdeJobStore.active(current)) {
                IdeBuildService.start(app, "cancel", null);
                long deadline = SystemClock.uptimeMillis() + 15000;
                while (IdeJobStore.active(jobs.read()) && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(100);
                current = jobs.read();
            }
            if (!IdeJobStore.active(current)) {
                if (project.getName().equals(current.getProperty("project"))) jobs.write(previous);
                String key = sha(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8));
                for (String suffix : new String[]{".json", ".json.bak", ".json.new"})
                    Files.deleteIfExists(new File(app.getFilesDir(), "ide-project-models/" + key + suffix).toPath());
                workspace.deleteProject(project);
            }
        }
    }

    private static JSONObject fixtureDefinition(Context app, File project, File source, String draft, String token) throws Exception {
        int cursor = draft.indexOf(token);
        assertTrue(cursor >= 0);
        JSONArray locations = new IdeNativeLanguageClient().request(app, project, source, draft, 1, cursor + 1,
            new JSONArray(), "definition").getJSONArray("locations");
        assertEquals(locations.toString(), 1, locations.length());
        return locations.getJSONObject(0);
    }

    @Test(timeout = 360000) public void attachesLocalMavenAarSourcesMissingFromTheAgpModel() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean classified = "true".equals(InstrumentationRegistry.getArguments().getString("ideClassifiedAar"));
        String variant = classified ? "-paidDebug" : "";
        String dependency = classified ? "fixture:api:1.0:paidDebug@aar" : "fixture:api:1.0";
        IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
        IdeJobStore jobs = new IdeJobStore(app);
        Properties previous = jobs.read();
        assertFalse(IdeJobStore.active(previous));
        File project;
        try (InputStream wrapper = app.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
             InputStream license = app.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "ui-agp-source-" + UUID.randomUUID(), "test.agp.sources", wrapper, license);
        }
        IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
        String identity = new IdeToolchain(app).identity();
        try {
            File settings = new File(project, "settings.gradle");
            String settingsText = new String(Files.readAllBytes(settings.toPath()), StandardCharsets.UTF_8);
            workspace.write(settings, settingsText.replace("dependencyResolutionManagement { repositories {",
                "dependencyResolutionManagement { repositories { maven { url uri('repo') };"));
            File build = new File(project, "app/build.gradle");
            workspace.write(build, new String(Files.readAllBytes(build.toPath()), StandardCharsets.UTF_8)
                + "\ndependencies { implementation '" + dependency + "' }\n");
            workspace.write(new File(project, "gradle.properties"),
                "org.gradle.jvmargs=-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8\norg.gradle.workers.max=2\n");
            File repo = new File(project, "repo/fixture/api/1.0");
            assertTrue(repo.mkdirs());
            File aar = new File(repo, "api-1.0" + variant + ".aar");
            ByteArrayOutputStream sources = new ByteArrayOutputStream();
            try (ZipInputStream fixture = new ZipInputStream(
                    InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("ide/dependency-navigation.zip"))) {
                ZipEntry entry;
                while ((entry = fixture.getNextEntry()) != null) {
                    if (entry.getName().equals("api-1.0-sources.jar")) copy(fixture, sources);
                    if (entry.getName().equals("api-1.0.jar")) {
                        try (ZipOutputStream output = new ZipOutputStream(new FileOutputStream(aar))) {
                            output.putNextEntry(new ZipEntry("AndroidManifest.xml"));
                            output.write("<manifest package=\"fixture\"/>".getBytes(StandardCharsets.UTF_8));
                            output.closeEntry();
                            output.putNextEntry(new ZipEntry("classes.jar"));
                            copy(fixture, output);
                            output.closeEntry();
                        }
                    }
                }
            }
            assertTrue(aar.isFile() && sources.size() > 0);
            workspace.write(new File(repo, "api-1.0.pom"), "<project><modelVersion>4.0.0</modelVersion>"
                + "<groupId>fixture</groupId><artifactId>api</artifactId><version>1.0</version><packaging>aar</packaging></project>");
            IdeBuildService.start(app, "sync", project.getName());
            long deadline = SystemClock.uptimeMillis() + 280000;
            boolean synced = false;
            while (SystemClock.uptimeMillis() < deadline) {
                Properties job = jobs.read();
                if (project.getName().equals(job.getProperty("project")) && !IdeJobStore.active(job)) {
                    assertEquals(jobs.log(job), "succeeded", job.getProperty("state"));
                    synced = true;
                    break;
                }
                SystemClock.sleep(200);
            }
            assertTrue("AGP fixture sync timed out", synced);
            JSONObject model = models.readForLanguage(project, identity);
            File file = new File(project, "app/src/main/java/ApiProbe.java");
            IdeModuleContexts.Module module = new IdeModuleContexts(model).forFile(file);
            assertNotNull(module);
            assertTrue(module.sourceAttachments.isEmpty());
            String draft = "class ApiProbe { int run() {return new fixture.Api<Integer>(1).pick(42);} }";
            int cursor = draft.indexOf("pick") + 2;
            if (classified) {
                Files.write(new File(repo, "api-1.0-sources.jar").toPath(), sources.toByteArray());
                JSONArray unmatched = new IdeNativeLanguageClient().request(app, project, file, draft, 0, cursor,
                    new JSONArray(), "definition").getJSONArray("locations");
                assertEquals("Base sources must not claim a classified artifact", 0, unmatched.length());
            }
            File attached = new File(repo, "api-1.0" + variant + "-sources.jar");
            Files.write(attached.toPath(), sources.toByteArray());
            JSONObject resolved = new IdeNativeLanguageClient().request(app, project, file, draft, 1, cursor,
                new JSONArray(), "definition");
            JSONArray locations = resolved.getJSONArray("locations");
            assertEquals(resolved.toString(), 1, locations.length());
            JSONObject location = locations.getJSONObject(0);
            IdeDependencySource source = new IdeDependencySource(location.getJSONObject("source"));
            assertEquals(attached.getCanonicalPath(), source.archive);
            assertEquals("fixture/Api.java", source.entry);
            assertTrue(source.text.substring(location.getInt("start"), location.getInt("end"))
                .startsWith("public int pick(int value)"));
            assertFalse(file.exists());
        } finally {
            Properties current = jobs.read();
            if (project.getName().equals(current.getProperty("project")) && IdeJobStore.active(current)) {
                IdeBuildService.start(app, "cancel", null);
                long deadline = SystemClock.uptimeMillis() + 15000;
                while (IdeJobStore.active(jobs.read()) && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(100);
                current = jobs.read();
            }
            if (!IdeJobStore.active(current)) {
                if (project.getName().equals(current.getProperty("project"))) jobs.write(previous);
                String key = sha(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8));
                for (String suffix : new String[]{".json", ".json.bak", ".json.new"})
                    Files.deleteIfExists(new File(app.getFilesDir(), "ide-project-models/" + key + suffix).toPath());
                workspace.deleteProject(project);
            }
        }
    }

    @Test(timeout=900000) public void synchronizedDependencySourceIsReadonlyAndRetainsDraftHistory() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences preferences=context.getSharedPreferences("termux_ide_editor",Context.MODE_PRIVATE);
        Map<String,?> previous=new HashMap<>(preferences.getAll());
        preferences.edit().putBoolean("automaticJavaDiagnostics",false).putBoolean("automaticJavaCompletion",false).putBoolean("automaticJavaSignature",false).commit();
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        String reuse=InstrumentationRegistry.getArguments().getString("ideDependencyProject");File project;
        if(reuse!=null)project=workspace.project(reuse);
        else try(InputStream wrapper=context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");InputStream license=context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project=IdeTemplate.create(workspace,"ui-dependency-source-"+UUID.randomUUID(),"test.dependency.source",wrapper,license);
            workspace.deleteTree(new File(project,"app"));
            workspace.write(new File(project,"settings.gradle"),"rootProject.name='DependencySource'\n");
            workspace.write(new File(project,"build.gradle"),"plugins { id 'java'; id 'idea' }\nrepositories { maven { url uri('repo') } }\ndependencies { implementation 'fixture:api:1.0' }\njava { sourceCompatibility=JavaVersion.VERSION_1_8; targetCompatibility=JavaVersion.VERSION_1_8 }\nidea.module { downloadSources=true; downloadJavadoc=false }\n");
            workspace.write(new File(project,"gradle.properties"),"org.gradle.jvmargs=-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8\norg.gradle.workers.max=2\n");
            try(ZipInputStream zip=new ZipInputStream(InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("ide/dependency-navigation.zip"))) {
                ZipEntry entry;while((entry=zip.getNextEntry())!=null) {
                    assertTrue(Arrays.asList("api-1.0.jar","api-1.0-sources.jar","api-1.0.pom").contains(entry.getName()));
                    File target=workspace.checked(new File(project,"repo/fixture/api/1.0/"+entry.getName()));assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());
                    try(OutputStream output=new FileOutputStream(target)) {
                        if (entry.getName().equals("api-1.0-sources.jar")) {
                            ByteArrayOutputStream sourceJar = new ByteArrayOutputStream();
                            copy(zip, sourceJar);
                            try (ZipInputStream original = new ZipInputStream(new ByteArrayInputStream(sourceJar.toByteArray()));
                                 ZipOutputStream prefixed = new ZipOutputStream(output)) {
                                ZipEntry member;
                                while ((member = original.getNextEntry()) != null) {
                                    prefixed.putNextEntry(new ZipEntry(SOURCE_PREFIX + member.getName()));
                                    copy(original, prefixed);
                                    prefixed.closeEntry();
                                }
                            }
                        } else copy(zip, output);
                    }
                }
            }
        }
        File source=new File(project,"src/main/java/Demo.java");String disk="class Demo {}\n";
        workspace.write(source,disk);
        IdeJobStore jobs=new IdeJobStore(context);JSONObject metrics=new JSONObject().put("project",project.getName());
        File tasks=new File(context.getFilesDir(),"ide-language-tasks");Set<String> baseline=ids(tasks);
        boolean keep="true".equals(InstrumentationRegistry.getArguments().getString("ideDependencyKeep"));
        try {
            if(reuse==null||"true".equals(InstrumentationRegistry.getArguments().getString("ideDependencySync"))) {
                String before=jobs.read().getProperty("id");long start=SystemClock.uptimeMillis();phase("sync "+project.getName());
                IdeBuildService.start(context,"sync",project.getName());boolean synced=false;
                while(SystemClock.uptimeMillis()-start<600000) {
                    Properties job=jobs.read();if(job.getProperty("id")!=null&&!job.getProperty("id").equals(before)&&!IdeJobStore.active(job)) {
                        assertEquals(jobs.log(job),"succeeded",job.getProperty("state"));synced=true;break;
                    }SystemClock.sleep(200);
                }
                assertTrue("Real Gradle synchronization timed out",synced);metrics.put("sync_ms",SystemClock.uptimeMillis()-start);
            }
            JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());
            IdeModuleContexts.Module module=new IdeModuleContexts(model).forFile(source);assertNotNull(module);assertEquals("Java",module.type);
            assertEquals("Real IDEA model did not resolve the Maven source attachment",1,module.sourceAttachments.size());
            File attachment=module.sourceAttachments.values().iterator().next();assertTrue(attachment.isFile());String originalSha=sha(attachment);
            metrics.put("synced_at",model.getLong("syncedAt")).put("source_attachment",attachment.getPath());
            String draft="/* unsaved 😀 */\nclass Demo {int run(){return new fixture.Api<Integer>(1).pick(42);}}\n";
            int cursor=draft.indexOf("pick")+2;
            JSONObject resolved=new IdeNativeLanguageClient().request(context,project,source,draft,1,cursor,new JSONArray(),"definition");
            JSONArray locations=resolved.getJSONArray("locations");assertEquals(1,locations.length());JSONObject location=locations.getJSONObject(0);
            IdeDependencySource dependency=new IdeDependencySource(location.getJSONObject("source"));
            String expectedEntry = (reuse == null ? SOURCE_PREFIX : "") + "fixture/Api.java";
            assertEquals(expectedEntry,dependency.entry);assertEquals(attachment.getCanonicalPath(),dependency.archive);
            assertTrue(dependency.text.substring(location.getInt("start"),location.getInt("end")).startsWith("public int pick(int value)"));
            phase("native source location resolved");
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String name:new String[]{"src","main","java","Demo.java"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),name));
                await(scenario,a->editor(a)!=null&&editor(a).isEditable());
                scenario.onActivity(a->{IdeCodeEditor e=editor(a);e.getText().replace(0,e.length(),draft);e.setSelection(cursor);});
                menu(scenario,context,R.string.ide_java_definition);
                await(scenario,a->clickSourceResult(expectedEntry));
                await(scenario,a->editor(a)!=null&&!editor(a).isEditable()&&editor(a).getText().toString().equals(dependency.text));
                scenario.onActivity(a->assertEquals(location.optInt("start"),editor(a).getSelectionStart()));
                scenario.onActivity(a->{
                    try {
                        android.os.Bundle state=new android.os.Bundle();java.lang.reflect.Method save=IdeActivity.class.getDeclaredMethod("onSaveInstanceState",android.os.Bundle.class);save.setAccessible(true);save.invoke(a,state);
                        assertEquals(dependency.text,state.getString("dependencyText"));assertEquals(dependency.archive,state.getString("dependencyArchive"));
                        assertFalse(state.containsKey("text"));assertFalse(state.containsKey("saved"));
                    }catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
                });
                scenario.recreate();await(scenario,a->editor(a)!=null&&!editor(a).isEditable()&&editor(a).getText().toString().equals(dependency.text));
                menu(scenario,context,R.string.ide_find_replace);
                onView(withId(R.id.ide_search_query)).perform(replaceText("pick"));
                await(scenario,a->{View next=a.findViewById(R.id.ide_search_next);return next!=null&&next.isEnabled();});
                scenario.onActivity(a->{assertFalse(a.findViewById(R.id.ide_search_replace).isEnabled());assertFalse(a.findViewById(R.id.ide_search_replace_all).isEnabled());});
                onView(withId(R.id.ide_search_close)).perform(click());
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_editor_actions)));
                onData(new TypeSafeMatcher<Object>() {
                    public boolean matchesSafely(Object item) {
                        return item instanceof MenuItem && context.getString(R.string.ide_save).contentEquals(((MenuItem)item).getTitle())
                            && !((MenuItem)item).isEnabled();
                    }
                    public void describeTo(Description description) { description.appendText("disabled Save action"); }
                }).inRoot(isPlatformPopup()).check(matches(isDisplayed()));
                pressBack();
                menu(scenario,context,R.string.ide_navigation_back);
                await(scenario,a->editor(a)!=null&&editor(a).isEditable()&&editor(a).getText().toString().equals(draft));
                scenario.onActivity(a->assertEquals(cursor,editor(a).getSelectionStart()));
                menu(scenario,context,R.string.ide_close_other_files);
                menu(scenario,context,R.string.ide_navigation_forward);
                await(scenario,a->editor(a)!=null&&!editor(a).isEditable()&&editor(a).getText().toString().equals(dependency.text));
                menu(scenario,context,R.string.ide_navigation_back);
                await(scenario,a->editor(a)!=null&&editor(a).isEditable()&&editor(a).getText().toString().equals(draft));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a).getText().toString().equals(disk));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a).getText().toString().equals(draft));
            }
            assertEquals(disk,new String(Files.readAllBytes(source.toPath()),StandardCharsets.UTF_8));assertEquals(originalSha,sha(attachment));
            assertFalse("Dependency sources were extracted",dependency.virtualFile(context.getFilesDir()).exists());
            long end=SystemClock.uptimeMillis()+20000;while(!baseline.equals(ids(tasks))&&SystemClock.uptimeMillis()<end)SystemClock.sleep(100);assertEquals(baseline,ids(tasks));
            metrics.put("real_source_attachment_and_exact_overload",true).put("readonly_recreation_and_search",true).put("back_forward_after_tab_close",true)
                .put("draft_cursor_undo_redo_preserved",true).put("project_and_archive_unchanged",true).put("no_extraction",true).put("native_tasks_cleaned",true);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-dependency-source-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {
            SharedPreferences.Editor restore=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()) {
                Object value=item.getValue();if(value instanceof Boolean)restore.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof String)restore.putString(item.getKey(),(String)value);else if(value instanceof Integer)restore.putInt(item.getKey(),(Integer)value);else if(value instanceof Long)restore.putLong(item.getKey(),(Long)value);else if(value instanceof Float)restore.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)restore.putStringSet(item.getKey(),(Set<String>)value);
            }restore.commit();IdePreference.setEnabled(context,enabled);
            if(!keep) {
                String key=sha(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8));workspace.deleteProject(project);
                for(String suffix:new String[]{".json",".json.bak",".json.new"})new File(context.getFilesDir(),"ide-project-models/"+key+suffix).delete();
            }
        }
    }
    private static void copy(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
    }
    private static String sha(File file)throws Exception{return sha(Files.readAllBytes(file.toPath()));}
    private static String sha(byte[] bytes)throws Exception{StringBuilder value=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))value.append(String.format(Locale.ROOT,"%02x",b&255));return value.toString();}
    private static Set<String> ids(File file){return new HashSet<>(Arrays.asList(Optional.ofNullable(file.list()).orElse(new String[0])));}
    private static void phase(String text){android.os.Bundle status=new android.os.Bundle();status.putString("stream","\nDEPENDENCY_SOURCE_PHASE "+text+"\n");InstrumentationRegistry.getInstrumentation().sendStatus(2,status);}
    private interface Condition{boolean matches(IdeActivity activity);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+120000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Dependency source UI did not settle");}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static IdeCodeEditor editor(View view){if(view instanceof IdeCodeEditor)return(IdeCodeEditor)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)view).getChildAt(i));if(e!=null)return e;}return null;}
    private static boolean clickLabel(View view,String text){if(view.isShown()&&view instanceof TextView&&(text.contentEquals(((TextView)view).getText())||view.getContentDescription()!=null&&text.contentEquals(view.getContentDescription()))){View target=view;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(clickLabel(((ViewGroup)view).getChildAt(i),text))return true;return false;}
    static boolean clickSourceResult(String entry){for(View window:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickResult(window,entry))return true;return false;}
    private static boolean clickResult(View view,String entry){if(view instanceof ListView){ListView list=(ListView)view;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains("!/"+entry)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(clickResult(((ViewGroup)view).getChildAt(i),entry))return true;return false;}
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title){closeSoftKeyboard();await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_editor_actions)));onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent parent=view.getParent();while(parent instanceof View&&!(parent instanceof ListView))parent=parent.getParent();assertTrue(parent instanceof ListView);ListView list=(ListView)parent;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
}
