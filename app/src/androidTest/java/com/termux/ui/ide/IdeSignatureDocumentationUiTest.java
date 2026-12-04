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
import org.json.*;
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
public class IdeSignatureDocumentationUiTest {
 @Test(timeout=300000) public void sourceAndAttachedSummariesReachManualAndAutomaticWindowsWithoutEditing()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext(),test=InstrumentationRegistry.getInstrumentation().getContext();
  File project=new File(app.getFilesDir(),"home/projects/RainbowVulkanSnake").getCanonicalFile();JSONObject model=new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity());
  IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  String id=UUID.randomUUID().toString().replace("-",""),name="SignatureDocProbe"+id,helperName="SignatureDocHelper"+id;
  File folder=new File(project,"app/src/main/java"),file=new File(folder,name+".java"),helper=new File(folder,helperName+".java");assertFalse(file.exists());assertFalse(helper.exists());
  String disk="class "+name+" {}\n",helperDisk="class "+helperName+" { static void call(int oldCount,String... oldNames){} }\n";
  String helperDraft="class "+helperName+" { /** Live {@code names} summary. Second sentence. */ static void call(int liveCount,String... liveNames){} }\n";
  String draft="class "+name+" {void run(){"+helperName+".call(1,\"x\");}}\n";
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);
  File fixture=new File(app.getCacheDir(),"ide-signature-doc-fixture-"+id);long started=SystemClock.elapsedRealtime();JSONObject metrics=new JSONObject();
  try{
   IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticXmlCompletion=false;settings.automaticJavaSignature=true;settings.save(app);
   Files.write(file.toPath(),disk.getBytes(StandardCharsets.UTF_8));Files.write(helper.toPath(),helperDisk.getBytes(StandardCharsets.UTF_8));assertTrue(fixture.mkdir());
   try(java.util.zip.ZipInputStream zip=new java.util.zip.ZipInputStream(test.getAssets().open("ide/signature-doc-fixture.zip"))){java.util.zip.ZipEntry entry;while((entry=zip.getNextEntry())!=null){assertTrue(Arrays.asList("api.jar","api-sources.jar","fixture.json").contains(entry.getName()));try(OutputStream out=new FileOutputStream(new File(fixture,entry.getName()))){byte[] bytes=new byte[4096];int n;while((n=zip.read(bytes))!=-1)out.write(bytes,0,n);}}}
   verifyAttachedEngine(app,project,file,model,fixture,metrics);
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);for(String path:new String[]{"app","src","main","java"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),path,false));open(scenario,helper,helperDisk);
    scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).getText().replace(0,editor(a.findViewById(android.R.id.content)).length(),helperDraft));open(scenario,file,disk);
    scenario.onActivity(a->{IdeCodeEditor editor=editor(a.findViewById(android.R.id.content));editor.getText().replace(0,editor.length(),draft);editor.setSelection(draft.indexOf("\"x\"")+1);});
    menu(scenario,app,R.string.ide_java_signature);awaitManual(scenario,"liveCount","liveNames","Live","`names`");onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
    scenario.onActivity(a->assertEquals(draft,editor(a.findViewById(android.R.id.content)).getText().toString()));
    String missingComma=draft.replace("1,\"x\"","1\"x\"");
    scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.getText().replace(0,e.length(),missingComma);e.requestFocus();e.setSelection(missingComma.indexOf("1\"x\"")+1);e.commitText(",",false);});
    awaitAutomatic(scenario,"java.lang.String... liveNames","Live","`names`");
    scenario.onActivity(a->{TextView view=signatureView();assertNotNull(view);assertTrue(view.getText() instanceof android.text.Spanned);android.text.Spanned value=(android.text.Spanned)view.getText();boolean found=false;for(android.text.style.StyleSpan span:value.getSpans(0,value.length(),android.text.style.StyleSpan.class))if("java.lang.String... liveNames".contentEquals(value.subSequence(value.getSpanStart(span),value.getSpanEnd(span))))found=true;assertTrue(found);assertFalse(view.getText().toString().contains("oldNames"));});
    scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).isEditable());scenario.onActivity(a->assertFalse(editor(a.findViewById(android.R.id.content)).isSignatureShowing()));
    menu(scenario,app,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(missingComma));
   }
   assertEquals(disk,read(file));assertEquals(helperDisk,read(helper));assertEquals(before,jobs.read());assertEquals(model.getLong("syncedAt"),new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity()).getLong("syncedAt"));
   metrics.put("elapsed_ms",SystemClock.elapsedRealtime()-started).put("project",project.getName()).put("synced_at",model.getLong("syncedAt")).put("new_syncs",0).put("other_unsaved_source_names_and_summary",true).put("manual_and_automatic_windows",true).put("vararg_name_and_type_highlight",true).put("recreation_closes_popup_single_undo",true).put("disk_unchanged",true);
   Files.write(new File(app.getCacheDir(),"ide-signature-doc-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
  }finally{try{Files.deleteIfExists(file.toPath());Files.deleteIfExists(helper.toPath());delete(fixture);}finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);}}
 }
 private static void verifyAttachedEngine(Context app,File project,File file,JSONObject model,File fixture,JSONObject metrics)throws Exception{
  IdeToolchain tools=new IdeToolchain(app);File jar=IdeToolingRuntime.prepareJava(app,com.termux.ui.components.DownloadControl.CONTINUE,(a,b)->{});JSONObject module=new IdeModuleContexts(model).forFile(file).toJson();
  module.getJSONArray("classpaths").put(new File(fixture,"api.jar").getCanonicalPath());module.getJSONArray("sourceAttachments").put(new JSONObject().put("binary",new File(fixture,"api.jar").getCanonicalPath()).put("sources",new File(fixture,"api-sources.jar").getCanonicalPath()));
  ProcessBuilder builder=new ProcessBuilder(new File(tools.javaHome,"bin/java").getPath(),"-Xmx512m","-XX:TieredStopAtLevel=1","-Dfile.encoding=UTF-8","-jar",jar.getPath());builder.directory(project);builder.environment().clear();builder.environment().putAll(tools.environment(app));builder.redirectError(new File(fixture,"stderr.log"));java.lang.Process process=builder.start();
  try(IdeToolingRpc rpc=new IdeToolingRpc(process.getInputStream(),process.getOutputStream(),new IdeToolingRpc.Client(){public Object request(String method,Object params)throws IOException{throw new IOException(method);}public void notification(String method,Object params){}})){
   JSONObject metadata=(JSONObject)rpc.call("language/metadata",null,20);assertEquals("attached-first-sentence-v1",metadata.getString("signatureDocumentation"));
   String text="class BinaryDocProbe {void run(){new fixture.signature.Api<Integer>().pick(1);}}";
   JSONObject params=new JSONObject().put("module",module).put("file",file.getCanonicalPath()).put("text",text).put("version",1).put("offset",text.indexOf("pick(1")+6).put("projectIdentity","device-signature-doc-test-input").put("documents",new JSONArray());
   JSONArray values=((JSONObject)rpc.call("language/signature",params,90)).getJSONArray("signatures");assertEquals(2,values.length());
   for(int i=0;i<values.length();i++){JSONObject value=values.getJSONObject(i);boolean integer=value.getString("label").contains("(int)");assertEquals(integer?"count":"text",value.getJSONArray("parameterNames").getString(0));assertTrue(value.toString(),value.getString("documentation").contains(integer?"Integer":"String"));}
   text="class BinaryDocProbe {void run(){new fixture.signature.Api<Integer>().generic(1);}}";params.put("text",text).put("version",2).put("offset",text.indexOf("generic(1")+9);JSONObject generic=((JSONObject)rpc.call("language/signature",params,90)).getJSONArray("signatures").getJSONObject(0);assertEquals("java.lang.Integer",generic.getJSONArray("parameters").getString(0));assertEquals("value",generic.getJSONArray("parameterNames").getString(0));
   rpc.call("language/shutdown",null,10);assertTrue(process.waitFor(10,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,process.exitValue());
   metrics.put("real_termux_jvm_attached_binary_docs_and_names",true).put("binary_owner_overloads_generic_substitution",true).put("engine_inputs","actual Snake module plus explicit test-only binary/source attachment; stored Gradle model unchanged").put("native_process_exited",true);
  }finally{process.destroyForcibly();}
 }
 private static void awaitManual(ActivityScenario<IdeActivity> scenario,String... required){long end=SystemClock.elapsedRealtime()+120000;while(SystemClock.elapsedRealtime()<end){AtomicBoolean found=new AtomicBoolean();scenario.onActivity(a->{for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(dialogMatches(root,required))found.set(true);});if(found.get())return;SystemClock.sleep(100);}fail("Manual source signature documentation missing");}
 private static boolean dialogMatches(View view,String... required){if(view instanceof ListView){ListView list=(ListView)view;for(int i=0;i<list.getCount();i++){String text=String.valueOf(list.getItemAtPosition(i));boolean all=true;for(String value:required)all&=text.contains(value);if(all)return true;}}if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(dialogMatches(((ViewGroup)view).getChildAt(i),required))return true;return false;}
 private static void awaitAutomatic(ActivityScenario<IdeActivity> scenario,String... required){long end=SystemClock.elapsedRealtime()+120000;while(SystemClock.elapsedRealtime()<end){AtomicBoolean found=new AtomicBoolean();scenario.onActivity(a->{TextView text=signatureView();if(text==null||!text.isShown())return;boolean all=true;for(String value:required)all&=text.getText().toString().contains(value);found.set(all);});if(found.get())return;SystemClock.sleep(100);}fail("Automatic source signature documentation missing");}
 private static TextView signatureView(){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){TextView text=root.findViewById(R.id.ide_signature_text);if(text!=null&&text.isShown())return text;}return null;}
 private static void restore(SharedPreferences prefs,Map<String,?> old){SharedPreferences.Editor edit=prefs.edit().clear();for(Map.Entry<String,?> e:old.entrySet()){Object v=e.getValue();if(v instanceof Boolean)edit.putBoolean(e.getKey(),(Boolean)v);else if(v instanceof String)edit.putString(e.getKey(),(String)v);else if(v instanceof Integer)edit.putInt(e.getKey(),(Integer)v);else if(v instanceof Long)edit.putLong(e.getKey(),(Long)v);else if(v instanceof Float)edit.putFloat(e.getKey(),(Float)v);else if(v instanceof Set)edit.putStringSet(e.getKey(),new HashSet<>((Set<String>)v));}assertTrue(edit.commit());}
 private static void delete(File file)throws IOException{if(file.isDirectory()&&!Files.isSymbolicLink(file.toPath()))for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))delete(child);Files.deleteIfExists(file.toPath());}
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
