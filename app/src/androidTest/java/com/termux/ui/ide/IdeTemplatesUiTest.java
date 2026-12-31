package com.termux.ui.ide;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.activity.IdeWorkspaceActivity;
import com.termux.ui.wine.importer.PeExecutableInspector;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;

@RunWith(AndroidJUnit4.class)
public class IdeTemplatesUiTest {
 @Test public void originalThumbnailsFollowSelectionAndRecreation() throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
  IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));
  List<File> projects=workspace.projects();
  boolean enabled=IdePreference.isEnabled(app);
  IdePreference.setEnabled(app,true);
  try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
   welcome(scenario,workspace);
   openWizard(scenario,app);
   onView(withId(R.id.ide_template_kind)).inRoot(isDialog()).check((view,error)->{
    Spinner selector=(Spinner)view;
    assertEquals(8,selector.getCount());
    for(int position=0;position<selector.getCount();position++) {
     TextView item=(TextView)selector.getAdapter().getDropDownView(position,null,new FrameLayout(selector.getContext()));
     assertNotNull(item.getText().toString(),item.getCompoundDrawablesRelative()[0]);
    }
   });
   select(app,R.id.ide_template_kind,R.string.ide_template_compose);
   scenario.recreate();
   onView(withId(R.id.ide_template_kind)).inRoot(isDialog()).check((view,error)->{
    Spinner selector=(Spinner)view;
    assertEquals(app.getString(R.string.ide_template_compose),selector.getSelectedItem());
    TextView selected=(TextView)selector.getSelectedView();
    assertNotNull(selected.getCompoundDrawablesRelative()[0]);
   });
   onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
  } finally { IdePreference.setEnabled(app,enabled); }
  assertEquals(projects,workspace.projects());
 }

 @Test(timeout=240000) public void originalEightTemplateWizardCreatesNativeJavaAndComposeKotlinProjects() throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));
  List<File> before=ws.projects();Properties jobs=new IdeJobStore(app).read();assertFalse(IdeJobStore.active(jobs));
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);
  String nonce=UUID.randomUUID().toString().replace("-","");File java=ws.project("TemplateJava"+nonce),compose=ws.project("TemplateCompose"+nonce);long started=SystemClock.elapsedRealtime();
  try {
   IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
    welcome(scenario,ws);openWizard(scenario,app);onView(withId(R.id.ide_template_kind)).inRoot(isDialog()).check((view,error)->assertEquals(8,((Spinner)view).getCount()));
    select(app,R.id.ide_template_kind,R.string.ide_template_platform);set(R.id.ide_template_name,java.getName());set(R.id.ide_template_package,"com.example.templatejava");
    onView(withId(R.id.ide_template_kts)).inRoot(isDialog()).perform(scrollTo()).check((view,error)->{if(((CheckBox)view).isChecked())view.performClick();});
    scenario.recreate();onView(withId(R.id.ide_template_name)).inRoot(isDialog()).check((view,error)->assertEquals(java.getName(),((EditText)view).getText().toString()));
    onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertFalse(java.exists());
    openWizard(scenario,app);select(app,R.id.ide_template_kind,R.string.ide_template_platform);set(R.id.ide_template_name,"../escape");onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());onView(withId(R.id.ide_template_error)).inRoot(isDialog()).check((view,error)->assertFalse(((TextView)view).getText().toString().isEmpty()));
    set(R.id.ide_template_name,java.getName());set(R.id.ide_template_package,"com.example.templatejava");onView(withId(R.id.ide_template_kts)).inRoot(isDialog()).perform(scrollTo()).check((view,error)->{if(((CheckBox)view).isChecked())view.performClick();});onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->new File(java,".termux-ide.properties").isFile());
    assertTrue(new File(java,"app/src/main/java/com/example/templatejava/MainActivity.java").isFile());String platform=IdeManifestSourcesUiTest.read(new File(java,"app/build.gradle"));assertFalse(platform.contains("androidx.appcompat"));assertTrue(IdeManifestSourcesUiTest.read(new File(java,"build.gradle")).contains("8.5.2"));
    onView(allOf(withContentDescription(R.string.ide_more),isDisplayed())).perform(click());
    onView(withText(R.string.ide_projects)).inRoot(isPlatformPopup()).perform(click());
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    openWizard(scenario,app);
    set(R.id.ide_template_name,java.getName());
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    onView(withId(R.id.ide_template_error)).inRoot(isDialog()).check((view,error)->assertEquals(app.getString(R.string.ide_template_exists),((TextView)view).getText().toString()));
    select(app,R.id.ide_template_kind,R.string.ide_template_compose);onView(withId(R.id.ide_template_language)).inRoot(isDialog()).check((view,error)->{Spinner language=(Spinner)view;assertEquals(1,language.getCount());assertEquals("Kotlin",language.getSelectedItem());});
    set(R.id.ide_template_name,compose.getName());set(R.id.ide_template_package,"com.example.templatecompose");onView(withId(R.id.ide_template_kts)).inRoot(isDialog()).perform(scrollTo()).check((view,error)->{if(!((CheckBox)view).isChecked())view.performClick();});scenario.recreate();onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());await(scenario,a->new File(compose,".termux-ide.properties").isFile());
    assertTrue(new File(compose,"app/src/main/java/com/example/templatecompose/MainActivity.kt").isFile());assertTrue(new File(compose,"app/src/main/java/com/example/templatecompose/ui/theme/Theme.kt").isFile());assertTrue(IdeManifestSourcesUiTest.read(new File(compose,"build.gradle.kts")).contains("1.9.24"));assertTrue(IdeManifestSourcesUiTest.read(new File(compose,"app/build.gradle.kts")).contains("1.5.14"));scenario.recreate();
   }
   for(File project:Arrays.asList(java,compose)){Properties wrapper=new Properties();try(InputStream input=new FileInputStream(new File(project,"gradle/wrapper/gradle-wrapper.properties"))){wrapper.load(input);}assertEquals(IdeTemplate.GRADLE_SHA256,wrapper.getProperty("distributionSha256Sum"));assertTrue(new File(project,"gradlew").canExecute());assertTrue(new File(project,"GRADLE-LICENSE.txt").length()>1000);}
   File fixtures=new File(app.getCacheDir(),"ide-template-fixtures");delete(fixtures);copy(java,new File(fixtures,"platform"));copy(compose,new File(fixtures,"compose"));
   assertEquals(jobs,new IdeJobStore(app).read());File[] tasks=new File(app.getFilesDir(),"ide-template-tasks").listFiles();assertTrue(tasks==null||tasks.length==0);
   IdeManifestSourcesUiTest.cache(app,"ide-templates-ui.json",new JSONObject().put("status","passed").put("eight_original_template_choices",true).put("cancel_and_invalid_name_and_existing_project_rejected",true).put("parameters_and_template_survive_recreation",true).put("original_java_platform_groovy_files",true).put("compose_kotlin_only_and_original_theme_kts_files",true).put("verified_gradle87_wrapper_and_license",true).put("native_tasks_reaped_and_removed",true).put("gradle_jobs",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
  } finally {
   for(File project:Arrays.asList(java,compose))if(project.exists())ws.deleteProject(project);
   restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);assertEquals(before,ws.projects());
  }
 }
 @Test(timeout=100000) public void windowsWizardBuildsAnX64PeThroughTheIde() throws Exception {
  Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
  Context app = instrumentation.getTargetContext();
  IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
  File project = workspace.project("Windows example " + UUID.randomUUID().toString().substring(0, 8));
  IdeJobStore jobs = new IdeJobStore(app);
  Properties before = jobs.read();
  assertFalse("Preserve any running user build", IdeJobStore.active(before));
  SharedPreferences recent = app.getSharedPreferences("termux_ide_recent_projects", 0);
  SharedPreferences options = app.getSharedPreferences("termux_ide", 0);
  String targetKey = "linux-target:" + project.getCanonicalPath();
  String previousShortcuts = options.getString("workspace_shortcuts", null);
  Map<String,?> oldRecent = recent.getAll();
  boolean enabled = IdePreference.isEnabled(app);
  Activity opened = null;
  Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(IdeWorkspaceActivity.class.getName(), null, false);
  try {
   IdePreference.setEnabled(app, true);
   assertTrue(options.edit().putString("workspace_shortcuts", "FILES,BUILD").commit());
   try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
    welcome(scenario, workspace);
    await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), app.getString(R.string.ide_new_project), false));
    onView(withText(R.string.ide_windows_project)).inRoot(isDialog()).perform(click());
    onView(isAssignableFrom(EditText.class)).inRoot(isDialog()).perform(replaceText(project.getName()), androidx.test.espresso.action.ViewActions.closeSoftKeyboard());
    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    opened = instrumentation.waitForMonitorWithTimeout(monitor, 15000);
    assertNotNull("The template must open as an IDE workspace", opened);
    assertEquals(IdeProjectCapabilities.WINDOWS_NATIVE, IdeProjectCapabilities.read(project));

    onView(allOf(withContentDescription(R.string.ide_build), isDisplayed())).perform(click());
    onView(withContentDescription(R.string.ide_build_project)).perform(scrollTo(), click());

    Properties task = new Properties();
    long deadline = SystemClock.uptimeMillis() + 50000;
    do {
     task = jobs.read();
     if (project.getName().equals(task.getProperty("project")) && !IdeJobStore.active(task)) break;
     SystemClock.sleep(150);
    } while (SystemClock.uptimeMillis() < deadline);
    assertEquals(project.getName(), task.getProperty("project"));
    assertEquals(jobs.log(task), "succeeded", task.getProperty("state"));
    assertEquals(IdeLinuxProfile.WINDOWS.type, task.getProperty("linuxProfile"));
    assertEquals("Win32App", task.getProperty("linuxTarget"));
    File executable = new File(project, "build/windows-x64/Win32App.exe");
    try (InputStream input = new FileInputStream(executable)) {
     assertTrue(new PeExecutableInspector().isWindowsX64Program(input));
    }
    assertTrue(new File(project, "build/windows-x64/compile_commands.json").isFile());
   }
  } finally {
   instrumentation.removeMonitor(monitor);
   if (opened != null) instrumentation.runOnMainSync(opened::finish);
   if (project.exists()) {
    IdeBuildService.finishWorkspace(app, project.getName());
    workspace.deleteProject(project);
   }
   assertTrue(options.edit().remove(targetKey).putString("workspace_shortcuts", previousShortcuts).commit());
   restore(recent, oldRecent);
   IdePreference.setEnabled(app, enabled);
  }
 }

 private static void openWizard(ActivityScenario<IdeActivity> scenario,Context app){
  await(scenario,a->clickLabel(a.findViewById(android.R.id.content),app.getString(R.string.ide_new_project),false));
  onView(withText(app.getString(R.string.ide_android_project))).inRoot(isDialog()).perform(click());
  await(scenario,a->a.getSupportFragmentManager().findFragmentByTag("ide-template-wizard")!=null,90000);
 }
 private static void welcome(ActivityScenario<IdeActivity> scenario,IdeWorkspace ws){scenario.onActivity(a->{try{java.lang.reflect.Field d=IdeActivity.class.getDeclaredField("directory");d.setAccessible(true);d.set(a,ws.root);java.lang.reflect.Method show=IdeActivity.class.getDeclaredMethod("showDirectory");show.setAccessible(true);show.invoke(a);}catch(Exception e){throw new AssertionError(e);}});}
 private static void set(int id,String value){onView(withId(id)).inRoot(isDialog()).perform(scrollTo(),replaceText(value),androidx.test.espresso.action.ViewActions.closeSoftKeyboard());}
 private static void select(Context app,int id,int label){onView(withId(id)).inRoot(isDialog()).perform(scrollTo(),click());onData(equalTo(app.getString(label))).inRoot(isPlatformPopup()).perform(click());}
 private static void copy(File from,File to)throws Exception {if(from.isDirectory()){assertTrue(to.mkdirs());for(File child:from.listFiles())copy(child,new File(to,child.getName()));}else Files.copy(from.toPath(),to.toPath());}
 private static void delete(File path)throws Exception{if(path.isDirectory())for(File child:path.listFiles())delete(child);Files.deleteIfExists(path.toPath());}
}
