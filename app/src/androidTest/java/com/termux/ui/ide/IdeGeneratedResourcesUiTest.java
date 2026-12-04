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
public class IdeGeneratedResourcesUiTest {
 @Test(timeout=1200000) public void actualResValuesKeepAgpPriorityAndRenderInDesignerAgainstBuiltApk()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));
  IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);IdePreference.setEnabled(app,true);
  IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);
  String reuse=InstrumentationRegistry.getArguments().getString("ideGeneratedProject");File project;if(reuse!=null){assertTrue(reuse.startsWith("ui-generated-"));project=workspace.project(reuse);}else try(InputStream wrapper=app.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");InputStream license=app.getAssets().open("ide/GRADLE-LICENSE.txt")){project=IdeTemplate.create(workspace,"ui-generated-"+UUID.randomUUID(),"test.generated.preview",wrapper,license);}
  List<String> jobIds=new ArrayList<>();JSONObject metrics=new JSONObject();long started=SystemClock.elapsedRealtime();
  try {
   File layout=new File(project,"app/src/main/res/layout/activity_main.xml");String xml="<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='240px' android:layout_height='100px' android:orientation='vertical'><TextView android:layout_width='240px' android:layout_height='50px' android:text='@string/generated_title' android:textColor='@color/generated_color' android:textSize='20sp'/><TextView android:layout_width='240px' android:layout_height='50px' android:text='@string/variant_title' android:textColor='@color/generated_color' android:textSize='20sp'/></LinearLayout>";
   if(reuse==null){
   workspace.write(new File(project,"build.gradle"),"plugins { id 'com.android.application' version '8.6.1' apply false }\n");
   File build=new File(project,"app/build.gradle");workspace.write(build,read(build)+"\nandroid { buildFeatures { resValues true }; flavorDimensions += 'tier'; productFlavors { free { dimension 'tier' } }; defaultConfig { resValue 'string','generated_title','generated-selected'; resValue 'string','variant_title','generated-must-lose'; resValue 'color','generated_color','#ff336699' } }\n");
   File properties=new File(project,"gradle.properties");workspace.write(properties,read(properties).replace("-Xmx1024m","-Xmx1024m -XX:TieredStopAtLevel=1"));
   workspace.write(layout,xml);
   workspace.write(new File(project,"app/src/main/res/values/base.xml"),"<resources><string name='generated_title'>main-loses</string></resources>");
   workspace.write(new File(project,"app/src/debug/res/values/debug.xml"),"<resources><string name='generated_title'>debug-loses</string></resources>");
   workspace.write(new File(project,"app/src/freeDebug/res/values/variant.xml"),"<resources><string name='variant_title'>dedicated-variant</string></resources>");
   String previous=jobs.read().getProperty("id");long syncStart=SystemClock.elapsedRealtime();IdeBuildService.start(app,"sync",project.getName());Properties synced=waitJob(jobs,previous);jobIds.add(synced.getProperty("id"));metrics.put("sync_ms",SystemClock.elapsedRealtime()-syncStart);cache(app,"ide-generated-sync.log",jobs.log(synced));
   }
   JSONObject model=new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity());cache(app,"ide-generated-model.json",model.toString(2));
   JSONObject module=null;org.json.JSONArray modules=model.getJSONArray("modules");for(int i=0;i<modules.length();i++)if(modules.getJSONObject(i).getString("type").equals("Android"))module=modules.getJSONObject(i);assertNotNull(module);assertEquals("freeDebug",module.getString("variant"));
   org.json.JSONArray providers=module.getJSONArray("selectedSourceSets");int generatedIndex=-1,variantIndex=-1;JSONObject generated=null;
   for(int i=0;i<providers.length();i++){JSONObject p=providers.getJSONObject(i);if(p.optBoolean("ideGeneratedResources")){assertEquals(-1,generatedIndex);generatedIndex=i;generated=p;}if(p.optString("name").equals("freeDebug"))variantIndex=i;}
   assertNotNull(providers.toString(),generated);assertEquals(generatedIndex+1,variantIndex);assertEquals(0,generated.getJSONArray("javaDirectories").length());
   File apk;
   if(reuse==null){
   IdeGradleTargets targets=new IdeGradleTargets(model);String previous=jobs.read().getProperty("id");long buildStart=SystemClock.elapsedRealtime();IdeBuildService.start(app,"build",project.getName(),":app:assembleFreeDebug",targets.selections().toString(),model.getLong("syncedAt"));Properties built=waitJob(jobs,previous);jobIds.add(built.getProperty("id"));metrics.put("build_ms",SystemClock.elapsedRealtime()-buildStart);cache(app,"ide-generated-build.log",jobs.log(built));
   apk=new File(built.getProperty("apk.0"));assertTrue(apk.isFile());assertEquals("succeeded",built.getProperty("state"));
   }else{
    JSONObject prior=new JSONObject(read(new File(app.getCacheDir(),"ide-generated-metrics.json")));assertEquals(project.getName(),prior.getString("project"));assertTrue(prior.getBoolean("real_resValue_generation_and_apk_build"));
    List<File> outputs=IdeJobStore.apks(project,workspace);assertEquals(1,outputs.size());apk=outputs.get(0);metrics.put("verified_prior_sync_ms",prior.getLong("sync_ms")).put("verified_prior_build_ms",prior.getLong("build_ms")).put("real_generation_reused",true);
   }
   IdeLayoutSourceSets sets=IdeLayoutSourceSets.detect(app,project,layout);assertNotNull(sets);assertTrue(sets.needed);org.json.JSONArray snapshots=sets.snapshot();
   IdeEditorSession session=new IdeEditorSession();session.documents.put(layout.getCanonicalPath(),new IdeEditorSession.Document(xml,xml));session.active=layout.getCanonicalPath();IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(project,layout,session);
   JSONObject merged=new IdeNativeLanguageClient().mergeResources(app,receipt,snapshots).getJSONObject("files");cache(app,"ide-generated-merged.json",merged.toString(2));assertEquals("generated-selected",string(merged,"generated_title"));assertEquals("dedicated-variant",string(merged,"variant_title"));
   android.content.pm.PackageInfo info=app.getPackageManager().getPackageArchiveInfo(apk.getPath(),0);assertNotNull(info);info.applicationInfo.sourceDir=apk.getPath();info.applicationInfo.publicSourceDir=apk.getPath();android.content.res.Resources expectedResources=app.getPackageManager().getResourcesForApplication(info.applicationInfo);
   assertEquals("generated-selected",expectedResources.getString(expectedResources.getIdentifier("generated_title","string","test.generated.preview")));assertEquals("dedicated-variant",expectedResources.getString(expectedResources.getIdentifier("variant_title","string","test.generated.preview")));
   AtomicReference<View> expected=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{Context expectedContext=new ExpectedContext(app,expectedResources);expected.set(LayoutInflater.from(expectedContext).inflate(expectedResources.getIdentifier("activity_main","layout","test.generated.preview"),null));});
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))) {
    openProject(scenario,project);for(String folder:new String[]{"app","src","main","res","layout"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),folder,false));open(scenario,layout,xml);menu(scenario,app,R.string.ide_layout_designer);scenario.recreate();SystemClock.sleep(200);
    onView(withText(app.getString(R.string.ide_designer_system_preview))).inRoot(isDialog()).perform(click());
    AtomicBoolean ready=new AtomicBoolean();long deadline=SystemClock.elapsedRealtime()+90000;
    while(!ready.get()&&SystemClock.elapsedRealtime()<deadline){onView(withTagValue(equalTo((Object)"ide-system-layout-preview"))).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;TextView a=sample(view,"generated-selected"),b=sample(view,"dedicated-variant");if(a==null||b==null)return;for(String label:new String[]{"generated-selected","dedicated-variant"}){TextView actual=sample(view,label),reference=sample(expected.get(),label);assertNotNull(reference);assertEquals(0xff336699,actual.getCurrentTextColor());measure(actual);measure(reference);assertArrayEquals(label,pixels(reference),pixels(actual));}ready.set(true);});if(!ready.get())SystemClock.sleep(100);}assertTrue("Actual generated resource preview missing",ready.get());
    onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
   }
   assertEquals(xml,read(layout));assertEquals(model.getLong("syncedAt"),new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity()).getLong("syncedAt"));
   metrics.put("elapsed_ms",SystemClock.elapsedRealtime()-started).put("project",project.getName()).put("variant","freeDebug").put("generated_provider_index",generatedIndex).put("dedicated_variant_index",variantIndex).put("real_resValue_generation_and_apk_build",true).put("original_merger_matches_actual_agp_overlay_order",true).put("strict_built_apk_pixel_comparisons",2).put("actual_designer_preview_after_recreation",true).put("layout_unchanged",true).put("apk_bytes",apk.length()).put("new_syncs",reuse==null?1:0);cache(app,"ide-generated-metrics.json",metrics.toString(2));
  } finally {
   try{if(!IdeJobStore.active(jobs.read())){jobs.write(before);for(String id:jobIds)deleteOwnedJob(jobs,id);StringBuilder key=new StringBuilder();for(byte value:java.security.MessageDigest.getInstance("SHA-256").digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8)))key.append(String.format(Locale.ROOT,"%02x",value&255));for(String suffix:new String[]{".json",".json.bak",".json.new"})Files.deleteIfExists(new File(app.getFilesDir(),"ide-project-models/"+key+suffix).toPath());workspace.deleteProject(project);}}finally{
   restore(prefs,old);restore(recent,oldRecent);recent.edit().remove(project.getPath()).commit();IdePreference.setEnabled(app,enabled);}
  }
 }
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
  ExpectedContext(Context app,android.content.res.Resources resources){super(app);this.resources=resources;theme=resources.newTheme();theme.applyStyle(android.R.style.Theme_Material_Light_NoActionBar,true);}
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
