package com.termux.ui.ide;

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
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.json.JSONObject;
import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;


@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeMergedManifestUiTest {
 @Test(timeout=1200000) public void selectedMergedManifestResolvesVariantDependencyPlaceholdersAndThemes()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);
  IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);
  String reuse=InstrumentationRegistry.getArguments().getString("ideMergedProject");boolean reuseBuilt=InstrumentationRegistry.getArguments().getString("ideMergedReuseBuilt")!=null;File project;if(reuse!=null){assertTrue(reuse.startsWith("ui-merged-manifest-"));project=workspace.project(reuse);}else try(InputStream wrapper=app.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");InputStream license=app.getAssets().open("ide/GRADLE-LICENSE.txt")){project=IdeTemplate.create(workspace,"ui-merged-manifest-"+UUID.randomUUID(),"test.merged.preview",wrapper,license);}
  List<String> jobIds=new ArrayList<>();JSONObject metrics=new JSONObject();long started=SystemClock.elapsedRealtime();boolean passed=false;
  try{
   cache(app,"ide-merged-active.txt",project.getName());File layout=new File(project,"app/src/main/res/layout/activity_main.xml");String xml="<TextView xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='240px' android:layout_height='50px' android:text='merged-theme' android:textColor='?android:attr/textColorPrimary' android:textSize='20sp'/>";
   if(!reuseBuilt){
    workspace.write(new File(project,"build.gradle"),"plugins { id 'com.android.application' version '8.6.1' apply false; id 'com.android.library' version '8.6.1' apply false }\n");
    File settingsFile=new File(project,"settings.gradle");if(reuse==null)workspace.write(settingsFile,read(settingsFile)+"\ninclude ':library'\n");
    File build=new File(project,"app/build.gradle");if(reuse==null)workspace.write(build,read(build)+"\nandroid { flavorDimensions += 'tier'; productFlavors { free { dimension 'tier' }; paid { dimension 'tier' } }; defaultConfig { manifestPlaceholders = [dependencyTheme:'@style/LibraryTheme'] } }\ndependencies { implementation project(':library') }\n");
    File properties=new File(project,"gradle.properties");if(!read(properties).contains("TieredStopAtLevel"))workspace.write(properties,read(properties).replace("-Xmx1024m","-Xmx1024m -XX:TieredStopAtLevel=1"));
    File mainManifest=new File(project,"app/src/main/AndroidManifest.xml");workspace.write(mainManifest,read(mainManifest).replace("@android:style/Theme.Material.Light.NoActionBar","@style/MainTheme"));assertTrue(read(mainManifest).contains("@style/MainTheme"));
    workspace.write(new File(project,"app/src/freeDebug/AndroidManifest.xml"),"<manifest xmlns:android='http://schemas.android.com/apk/res/android' xmlns:tools='http://schemas.android.com/tools'><application android:theme='@style/VariantTheme' tools:replace='android:theme'/></manifest>");
    workspace.write(new File(project,"app/src/main/res/values/themes.xml"),"<resources><style name='MainTheme' parent='android:style/Theme.Material.Light.NoActionBar'><item name='android:textColorPrimary'>#ffcc3300</item></style><style name='VariantTheme' parent='android:style/Theme.Material.Light.NoActionBar'><item name='android:textColorPrimary'>#ff007744</item></style></resources>");
    workspace.write(new File(project,"library/build.gradle"),"plugins { id 'com.android.library' }\nandroid { namespace 'test.merged.library'; compileSdk 34; buildToolsVersion '34.0.0'; defaultConfig { minSdk 21 } }\n");
    workspace.write(new File(project,"library/src/main/AndroidManifest.xml"),"<manifest xmlns:android='http://schemas.android.com/apk/res/android'><application><activity android:name='test.merged.library.DependentActivity' android:theme='${dependencyTheme}'/></application></manifest>");
    workspace.write(new File(project,"library/src/main/res/values/theme.xml"),"<resources><style name='LibraryTheme' parent='android:style/Theme.Material.Light.NoActionBar'><item name='android:textColorPrimary'>#ff4422aa</item></style></resources>");workspace.write(layout,xml);
    String previous=jobs.read().getProperty("id");long syncStart=SystemClock.elapsedRealtime();IdeBuildService.start(app,"sync",project.getName());Properties synced=waitJob(jobs,previous);jobIds.add(synced.getProperty("id"));metrics.put("sync_ms",SystemClock.elapsedRealtime()-syncStart);cache(app,"ide-merged-sync.log",jobs.log(synced));
   }else{metrics=new JSONObject(read(new File(app.getCacheDir(),"ide-merged-built.json")));assertEquals(project.getName(),metrics.getString("project"));}
   JSONObject model=new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity());cache(app,"ide-merged-model.json",model.toString(2));JSONObject module=null;JSONArray modules=model.getJSONArray("modules");for(int i=0;i<modules.length();i++)if(modules.getJSONObject(i).getJSONObject("metadata").getString("projectPath").equals(":app"))module=modules.getJSONObject(i);assertNotNull(module);assertEquals("freeDebug",module.getString("variant"));JSONObject manifestInput=module.getJSONObject("gradleResourceInputs").getJSONObject("manifestInput");assertEquals(manifestInput.toString(),"ok",manifestInput.getString("status"));assertEquals("freeDebug",manifestInput.getString("variant"));assertTrue(manifestInput.getString("path").contains("/freeDebug/"));File apk;
   if(!reuseBuilt){
    File output=new File(manifestInput.getString("path"));if(!output.exists()){IdeLayoutManifest missing=IdeMergedManifest.fromModel(project,layout,model);assertEquals("",missing.applicationTheme);assertFalse(missing.warnings.isEmpty());metrics.put("missing_output_did_not_use_main_theme",true);}
    IdeGradleTargets targets=new IdeGradleTargets(model);String previous=jobs.read().getProperty("id");long buildStart=SystemClock.elapsedRealtime();IdeBuildService.start(app,"build",project.getName(),":app:assembleFreeDebug",targets.selections().toString(),model.getLong("syncedAt"));Properties built=waitJob(jobs,previous);jobIds.add(built.getProperty("id"));metrics.put("build_ms",SystemClock.elapsedRealtime()-buildStart);cache(app,"ide-merged-build.log",jobs.log(built));apk=new File(built.getProperty("apk.0"));assertTrue(apk.isFile());metrics.put("project",project.getName()).put("real_device_apk_build",true).put("syncedAt",model.getLong("syncedAt"));cache(app,"ide-merged-built.json",metrics.toString(2));
   }else{assertTrue(metrics.getBoolean("real_device_apk_build"));assertEquals(metrics.getLong("syncedAt"),model.getLong("syncedAt"));List<File> outputs=IdeJobStore.apks(project,workspace);assertEquals(1,outputs.size());apk=outputs.get(0);}
   IdeLayoutManifest selected=IdeMergedManifest.fromModel(project,layout,model);assertTrue(selected.warnings.toString(),selected.warnings.isEmpty());assertEquals("@style/VariantTheme",selected.applicationTheme);assertEquals("@style/LibraryTheme",selected.activityThemes.get("test.merged.library.DependentActivity"));String mergedXml=read(new File(manifestInput.getString("path")));assertFalse(mergedXml.contains("${dependencyTheme}"));cache(app,"ide-merged-manifest.xml",mergedXml);
   IdeEditorSession session=new IdeEditorSession();session.documents.put(layout.getCanonicalPath(),new IdeEditorSession.Document(xml,xml));session.active=layout.getCanonicalPath();IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(project,layout,session);IdeLayoutDesigner.Pending pending=IdeLayoutDesigner.prepare(app,receipt);assertEquals("@style/VariantTheme",pending.previewTheme);assertEquals("application",pending.previewThemeSource);
   android.content.pm.PackageInfo info=app.getPackageManager().getPackageArchiveInfo(apk.getPath(),android.content.pm.PackageManager.GET_ACTIVITIES);assertNotNull(info);info.applicationInfo.sourceDir=apk.getPath();info.applicationInfo.publicSourceDir=apk.getPath();android.content.res.Resources expectedResources=app.getPackageManager().getResourcesForApplication(info.applicationInfo);int applicationTheme=info.applicationInfo.theme,libraryTheme=0;for(android.content.pm.ActivityInfo activity:info.activities)if(activity.name.equals("test.merged.library.DependentActivity"))libraryTheme=activity.theme;assertEquals(expectedResources.getIdentifier("VariantTheme","style","test.merged.preview"),applicationTheme);assertEquals(expectedResources.getIdentifier("LibraryTheme","style","test.merged.preview"),libraryTheme);assertTrue(libraryTheme!=0);int[] expectedThemes={applicationTheme,libraryTheme};AtomicReference<View[]> expected=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{View[] views=new View[2];for(int i=0;i<2;i++){Context reference=new ExpectedContext(app,expectedResources,expectedThemes[i]);views[i]=LayoutInflater.from(reference).inflate(expectedResources.getIdentifier("activity_main","layout","test.merged.preview"),null);}expected.set(views);});
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String folder:new String[]{"app","src","main","res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);scenario.recreate();SystemClock.sleep(200);
    onView(withText(app.getString(R.string.ide_designer_system_preview))).inRoot(isDialog()).perform(click());verifyPreview(expected.get()[0],0xff007744);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
    onView(withText(app.getString(R.string.ide_designer_theme))).inRoot(isDialog()).perform(click());String activityLabel=app.getString(R.string.ide_designer_theme_activity,"test.merged.library.DependentActivity","@style/LibraryTheme");onData(equalTo(activityLabel)).inRoot(isDialog()).perform(click());scenario.recreate();SystemClock.sleep(200);
    onView(withId(R.id.ide_designer_theme_source)).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;assertEquals(activityLabel,((TextView)view).getText().toString());});onView(withText(app.getString(R.string.ide_designer_system_preview))).inRoot(isDialog()).perform(click());verifyPreview(expected.get()[1],0xff4422aa);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
   }
   assertEquals(xml,read(layout));assertEquals(model.getLong("syncedAt"),new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity()).getLong("syncedAt"));metrics.put("elapsed_ms",SystemClock.elapsedRealtime()-started).put("variant","freeDebug").put("variant_overrides_main",true).put("dependency_activity_and_placeholder",true).put("strict_built_apk_theme_pixel_comparisons",2).put("theme_selection_survives_recreation",true).put("new_syncs",reuseBuilt?0:1).put("apk_bytes",apk.length());cache(app,"ide-merged-metrics.json",metrics.toString(2));passed=true;
  }finally{try{if(!IdeJobStore.active(jobs.read())){jobs.write(before);if(passed){for(String id:jobIds)deleteOwnedJob(jobs,id);StringBuilder key=new StringBuilder();for(byte value:java.security.MessageDigest.getInstance("SHA-256").digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8)))key.append(String.format(Locale.ROOT,"%02x",value&255));for(String suffix:new String[]{".json",".json.bak",".json.new"})Files.deleteIfExists(new File(app.getFilesDir(),"ide-project-models/"+key+suffix).toPath());workspace.deleteProject(project);}}}finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);}}
 }
 private static void verifyPreview(View expected,int color){AtomicBoolean ready=new AtomicBoolean();long deadline=SystemClock.elapsedRealtime()+90000;while(!ready.get()&&SystemClock.elapsedRealtime()<deadline){onView(withTagValue(equalTo((Object)"ide-system-layout-preview"))).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;TextView actual=sample(view,"merged-theme"),reference=sample(expected,"merged-theme");if(actual==null)return;assertNotNull(reference);assertEquals(color,actual.getCurrentTextColor());measure(actual);measure(reference);assertArrayEquals(pixels(reference),pixels(actual));ready.set(true);});if(!ready.get())SystemClock.sleep(100);}assertTrue("Merged theme preview missing",ready.get());}
 private static void deleteOwnedJob(IdeJobStore jobs,String id)throws IOException{File file=jobs.directory(id);assertEquals(jobs.root().getCanonicalFile(),file.getCanonicalFile().getParentFile());deleteOwnTree(file);}
 private static void deleteOwnTree(File file)throws IOException{if(file.isDirectory()&&!Files.isSymbolicLink(file.toPath()))for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))deleteOwnTree(child);Files.deleteIfExists(file.toPath());}
 private static String string(JSONObject files,String name)throws Exception{for(Iterator<String> keys=files.keys();keys.hasNext();){String path=keys.next();if(!path.startsWith("values/")||!path.endsWith(".xml"))continue;org.w3c.dom.Element root=IdeLayoutDocument.parse(files.getString(path)).getDocumentElement();for(org.w3c.dom.Element child:IdeLayoutDocument.children(root))if(child.getAttribute("name").equals(name))return child.getTextContent();}throw new AssertionError(name);}
 private static void cache(Context app,String path,String text)throws IOException{Files.write(new File(app.getCacheDir(),path).toPath(),text.getBytes(StandardCharsets.UTF_8));}
 private static Properties waitJob(IdeJobStore jobs,String previous)throws Exception{long end=SystemClock.uptimeMillis()+600000;while(SystemClock.uptimeMillis()<end){Properties value=jobs.read();if(value.getProperty("id")!=null&&!value.getProperty("id").equals(previous)&&!IdeJobStore.active(value)){assertEquals(value+"\n"+jobs.log(value),"succeeded",value.getProperty("state"));return value;}SystemClock.sleep(300);}fail("Task timed out: "+jobs.read()+"\n"+jobs.log(jobs.read()));return null;}
 private static TextView sample(View view,String text){if(view instanceof TextView&&text.contentEquals(((TextView)view).getText()))return(TextView)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){TextView found=sample(((ViewGroup)view).getChildAt(i),text);if(found!=null)return found;}return null;}
 private static void measure(View view){view.measure(View.MeasureSpec.makeMeasureSpec(240,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(50,View.MeasureSpec.EXACTLY));view.layout(0,0,240,50);}
 private static int[] pixels(View view){android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(240,50,android.graphics.Bitmap.Config.ARGB_8888);view.draw(new android.graphics.Canvas(bitmap));int[] pixels=new int[12000];bitmap.getPixels(pixels,0,240,0,0,240,50);bitmap.recycle();return pixels;}
 private static void restore(SharedPreferences prefs,Map<String,?> old){SharedPreferences.Editor restore=prefs.edit().clear();for(Map.Entry<String,?> entry:old.entrySet()){String k=entry.getKey();Object v=entry.getValue();if(v instanceof Boolean)restore.putBoolean(k,(Boolean)v);else if(v instanceof String)restore.putString(k,(String)v);else if(v instanceof Integer)restore.putInt(k,(Integer)v);else if(v instanceof Float)restore.putFloat(k,(Float)v);else if(v instanceof Long)restore.putLong(k,(Long)v);else if(v instanceof Set)restore.putStringSet(k,new HashSet<>((Set<String>)v));}assertTrue(restore.commit());}
 private static final class ExpectedContext extends android.content.ContextWrapper {
  private final android.content.res.Resources resources;private final android.content.res.Resources.Theme theme;
  ExpectedContext(Context app,android.content.res.Resources resources,int style){super(app);this.resources=resources;theme=resources.newTheme();theme.applyStyle(style,true);}
  @Override public android.content.res.Resources getResources(){return resources;}
  @Override public android.content.res.AssetManager getAssets(){return resources.getAssets();}
  @Override public android.content.res.Resources.Theme getTheme(){return theme;}
  @Override public ClassLoader getClassLoader(){return View.class.getClassLoader();}
  @Override public Object getSystemService(String name){return Context.LAYOUT_INFLATER_SERVICE.equals(name)?LayoutInflater.from(getBaseContext()).cloneInContext(this):super.getSystemService(name);}
 }
 private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private static void openProject(ActivityScenario<IdeActivity> scenario, File project) {
        await(scenario, a -> {
            java.util.ArrayList<View> loading = new java.util.ArrayList<>();
            a.findViewById(android.R.id.content).findViewsWithText(loading, a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
            return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project), false);
        });
        onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
    }
    private static void open(ActivityScenario<IdeActivity> scenario, File file, String text) {
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), file.getName(), false));
        await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
            && editor(a.findViewById(android.R.id.content)).getText().toString().equals(text));
    }
    private static void menu(ActivityScenario<IdeActivity> scenario, Context context, int action) {
        closeSoftKeyboard();
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_editor_actions), false));
        choosePopup(context.getString(action));
    }
    private static void choosePopup(String title) {
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object value) { return value instanceof MenuItem && title.contentEquals(((MenuItem)value).getTitle()); }
            @Override public void describeTo(Description description) { description.appendText(title); }
        }).inRoot(isPlatformPopup()).onChildView(withText(title)).perform(click());
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(a -> result.set(condition.matches(a)));
            if (result.get()) return; SystemClock.sleep(100);
        }
        fail("Completion UI did not reach expected state");
    }
    private static boolean clickLabel(View view, String label, boolean held) {
        if (view.isShown() && view instanceof TextView && (label.contentEquals(((TextView)view).getText())
            || view.getContentDescription() != null && label.contentEquals(view.getContentDescription()))) {
            if (held) { if (view.isLongClickable()) return view.performLongClick(); }
            else {
                View target = view;
                while (!target.isClickable() && target.getParent() instanceof View) target = (View)target.getParent();
                return target.performClick();
            }
        }
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++)
            if (clickLabel(((ViewGroup)view).getChildAt(i), label, held)) return true;
        return false;
    }
    private static IdeCodeEditor editor(View view) {
        if (view instanceof IdeCodeEditor) return (IdeCodeEditor)view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            IdeCodeEditor found = editor(((ViewGroup)view).getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
}
