package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.activity.IdeWorkspaceActivity;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.ide.agent.*;
import com.termux.ui.platform.IdePreference;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.action.ViewActions.swipeDown;

/** Real installed pi SDK, streamed loopback HTTP and the actual IDE window. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentInteractionDeviceTest {
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private static String longAnswer(){StringBuilder s=new StringBuilder("# Markdown 标题\n\n**粗体** 和 `inline()`\n\n- 项目一\n- 项目二\n\n> 引用\n\n```java\nint sum(int a, int b) {\n    return a + b;\n}\n```\n\n[链接](https://example.com)\n\n~~删除线~~\n\n");for(int i=0;i<100;i++)s.append(String.format(Locale.ROOT,"line %03d\n",i));return s.toString();}

    @Test(timeout=90000) public void startupSteeringAndContinuousTokensReachTheModel()throws Exception {
        File base=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-steer-").toFile(),project=new File(base,"project");assertTrue(project.mkdir());
        IdeAgentClient client=null;
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.tokenDelayMillis=10;AtomicBoolean early=new AtomicBoolean(),late=new AtomicBoolean();
            model.reply=request->{
                String user=IdeAgentMemoryDeviceTest.lastUser(request);if(user.equals("EARLY"))early.set(true);if(user.equals("LATE"))late.set(true);
                if(model.requests.get()==1)return IdeAgentMemoryDeviceTest.answer(longAnswer());
                model.tokenDelayMillis=0;return IdeAgentMemoryDeviceTest.answer(user.equals("LATE")?"FINAL_OK":"EARLY_OK");
            };
            client=new IdeAgentClient(app,project,false,new IdeAgentSettings(model.url(),"fixture-model","fixture",1024),new File(base,"private"));
            IdeAgentClient owner=client;CountDownLatch streamed=new CountDownLatch(1),done=new CountDownLatch(1);
            client.listen(new IdeAgentClient.Listener(){public void changed(){if(model.streaming&&owner.running&&owner.transcript().contains("line 005")&&!owner.transcript().contains("line 099"))streamed.countDown();}public void approval(org.json.JSONObject r){fail("No tools expected");}public void finished(){done.countDown();}});
            client.prompt("FIRST");client.steer("EARLY");
            boolean seen=streamed.await(45,TimeUnit.SECONDS);model.check();assertTrue("status="+client.status+", requests="+model.requests.get()+", running="+client.running+", closed="+client.closed()+"\n"+client.transcript(),seen);client.steer("LATE");
            boolean ended=done.await(30,TimeUnit.SECONDS);model.check();assertTrue(client.status+"\n"+client.transcript(),ended);
            assertFalse(client.transcript(),client.closed());assertFalse(client.running);assertEquals(0,client.pendingMessages());
            assertTrue(early.get());assertTrue(late.get());assertTrue(client.transcript(),client.transcript().contains("FINAL_OK"));
            assertEquals(1,client.transcript().split("你 · 追加指令\nEARLY",-1).length-1);
            assertEquals(1,client.transcript().split("你 · 追加指令\nLATE",-1).length-1);
        }finally{if(client!=null){client.close();assertTrue(client.awaitClosed(12000));}IdeAgentMemoryDeviceTest.remove(base.toPath());}
    }

    @Test(timeout=120000) public void panelStreamsFollowsSteersAndPansWithoutResizing()throws Exception {
        File config=new File(app.getNoBackupFilesDir(),"ide-agent-settings.json");byte[] saved=config.exists()?Files.readAllBytes(config.toPath()):null;
        SharedPreferences prefs=app.getSharedPreferences("termux_ide",0);Map<String,?> before=new HashMap<>(prefs.getAll());boolean enabled=IdePreference.isEnabled(app);
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentInteraction-"+UUID.randomUUID());assertTrue(project.mkdirs());workspace.markCreated(project);
        IdeAgentClient client=null;
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.tokenDelayMillis=10;AtomicBoolean appended=new AtomicBoolean();
            model.reply=request->{
                if(model.requests.get()==1)return IdeAgentMemoryDeviceTest.answer(longAnswer());
                assertEquals("CHANGE",IdeAgentMemoryDeviceTest.lastUser(request));appended.set(true);model.tokenDelayMillis=0;return IdeAgentMemoryDeviceTest.answer("CHANGED_OK");
            };
            IdeAgentSettings cfg=new IdeAgentSettings(model.url(),"fixture-model","fixture",1024);cfg.save(app);
            client=new IdeAgentClient(app,project,false,cfg,null);IdeAgentClient owner=client;
            IdePreference.setEnabled(app,true);prefs.edit().putString("workspace_shortcuts","FILES,AGENT").apply();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,10000);
                scenario.onActivity(a->{try{
                    Object session=field(a,IdeActivity.class,"session");Field f=session.getClass().getDeclaredField("agent");f.setAccessible(true);IdeAgentClient old=(IdeAgentClient)f.get(session);if(old!=null)old.close();f.set(session,owner);
                    description(a.getWindow().getDecorView(),"Agent").performClick();
                }catch(Exception e){throw new RuntimeException(e);}});
                await(scenario,a->a.findViewById(R.id.ide_agent_prompt)!=null,10000);
                int[] dimensions=new int[2];
                scenario.onActivity(a->{View layer=layer(a);dimensions[0]=layer.getWidth();dimensions[1]=layer.getHeight();EditText input=a.findViewById(R.id.ide_agent_prompt);input.requestFocus();((InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);});
                await(scenario,a->{WindowInsetsCompat insets=ViewCompat.getRootWindowInsets(a.findViewById(R.id.ide_agent_prompt));return insets!=null&&insets.isVisible(WindowInsetsCompat.Type.ime())&&layer(a).getTranslationY()<0;},10000);
                scenario.onActivity(a->{
                    View layer=layer(a);assertEquals(dimensions[0],layer.getWidth());assertEquals(dimensions[1],layer.getHeight());
                    View composer=a.findViewById(R.id.ide_agent_composer);int[] at=new int[2],origin=new int[2];composer.getLocationOnScreen(at);View root=layer.getRootView();root.getLocationOnScreen(origin);
                    int ime=ViewCompat.getRootWindowInsets(composer).getInsets(WindowInsetsCompat.Type.ime()).bottom;assertTrue("Composer covered by IME",at[1]+composer.getHeight()<=origin[1]+root.getHeight()-ime);
                    ((InputMethodManager)a.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(composer.getWindowToken(),0);
                });
                await(scenario,a->layer(a).getTranslationY()==0,10000);
                scenario.onActivity(a->{((EditText)a.findViewById(R.id.ide_agent_prompt)).setText("FIRST");a.findViewById(R.id.ide_agent_send).performClick();});
                await(scenario,a->((TextView)a.findViewById(R.id.ide_agent_transcript)).getText().toString().contains("line 015")&&owner.running,20000);
                scenario.onActivity(a->{
                    assertTrue(model.streaming);
                    CharSequence text=((TextView)a.findViewById(R.id.ide_agent_transcript)).getText();assertTrue(text instanceof android.text.Spanned);
                    assertFalse(text.toString(),text.toString().contains("**粗体**"));assertFalse(text.toString().contains("```java"));
                    assertTrue(text.toString().contains("int sum(int a, int b)"));
                    java.util.Set<String> spans=new java.util.HashSet<>();for(Object span:((android.text.Spanned)text).getSpans(0,text.length(),Object.class))spans.add(span.getClass().getSimpleName());
                    for(String expected:Arrays.asList("HeadingSpan","StrongEmphasisSpan","CodeSpan","CodeBlockSpan","BulletListItemSpan","BlockQuoteSpan","LinkSpan","StrikethroughSpan"))assertTrue(expected+": "+spans,spans.contains(expected));
                    assertEquals(View.VISIBLE,a.findViewById(R.id.ide_agent_stop_button).getVisibility());
                    EditText input=a.findViewById(R.id.ide_agent_prompt);assertTrue(input.hasFocus());input.setText("CHANGE");
                    assertEquals(0,owner.pendingMessages()); // Drafts do not enter model context.
                    a.findViewById(R.id.ide_agent_send).performClick();assertEquals("",input.getText().toString());assertTrue(owner.running);assertEquals(1,owner.pendingMessages());
                });
                await(scenario,a->((TextView)a.findViewById(R.id.ide_agent_transcript)).getText().toString().contains("line 050"),10000);
                scenario.onActivity(a->{ScrollView scroll=a.findViewById(R.id.ide_agent_scroll);assertTrue("Stream did not follow bottom",bottom(scroll)<60);});
                onView(withId(R.id.ide_agent_scroll)).perform(swipeDown());SystemClock.sleep(600); // Wait for the ScrollView edge spring, not stream completion.
                AtomicInteger paused=new AtomicInteger();scenario.onActivity(a->paused.set(((ScrollView)a.findViewById(R.id.ide_agent_scroll)).getScrollY()));SystemClock.sleep(400);
                scenario.onActivity(a->{ScrollView scroll=a.findViewById(R.id.ide_agent_scroll);assertEquals("Reading history must not jump",paused.get(),scroll.getScrollY());scroll.scrollTo(0,scroll.getChildAt(0).getHeight());});
                await(scenario,a->!owner.running,20000);model.check();assertTrue(appended.get());assertTrue(owner.transcript(),owner.transcript().contains("CHANGED_OK"));
                await(scenario,a->bottom((ScrollView)a.findViewById(R.id.ide_agent_scroll))<10,5000);
                SystemClock.sleep(200);scenario.onActivity(a->((ScrollView)a.findViewById(R.id.ide_agent_scroll)).scrollTo(0,0));SystemClock.sleep(100);
                android.graphics.Bitmap shot=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
                try(OutputStream out=new FileOutputStream(new File(app.getExternalFilesDir(null),"ide-agent-markdown.png"))){shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{shot.recycle();}
            }
        }finally{
            if(client!=null){client.close();assertTrue(client.awaitClosed(12000));}
            if(saved!=null)Files.write(config.toPath(),saved);else Files.deleteIfExists(config.toPath());IdePreference.setEnabled(app,enabled);restore(prefs,before);
            workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());
        }
    }
    private static int bottom(ScrollView scroll){return scroll.getChildAt(0).getHeight()-scroll.getHeight()-scroll.getScrollY();}
    private interface Check{boolean get(IdeWorkspaceActivity activity);}
    private static void await(ActivityScenario<IdeWorkspaceActivity> scenario,Check check,long timeout){AtomicBoolean done=new AtomicBoolean();long end=SystemClock.uptimeMillis()+timeout;while(!done.get()&&SystemClock.uptimeMillis()<end){scenario.onActivity(a->done.set(check.get(a)));if(!done.get())SystemClock.sleep(80);}assertTrue("UI condition timed out",done.get());}
    private static Object field(Object instance,Class<?> type,String name){try{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(instance);}catch(Exception e){throw new RuntimeException(e);}}
    private static View layer(IdeActivity a){Object ime=field(a,IdeActivity.class,"imeController");return (View)field(ime,ime.getClass(),"layer");}
    private static View description(View view,String value){if(view.getContentDescription()!=null&&value.contentEquals(view.getContentDescription()))return view;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){View found=description(group.getChildAt(i),value);if(found!=null)return found;}}return null;}
    private static void restore(SharedPreferences prefs,Map<String,?> before){SharedPreferences.Editor edit=prefs.edit().clear();for(Map.Entry<String,?> e:before.entrySet()){Object v=e.getValue();String k=e.getKey();if(v instanceof String)edit.putString(k,(String)v);else if(v instanceof Boolean)edit.putBoolean(k,(Boolean)v);else if(v instanceof Integer)edit.putInt(k,(Integer)v);else if(v instanceof Long)edit.putLong(k,(Long)v);else if(v instanceof Float)edit.putFloat(k,(Float)v);else if(v instanceof Set)edit.putStringSet(k,(Set<String>)v);}edit.commit();}
}
