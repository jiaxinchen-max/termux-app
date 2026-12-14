package com.termux.app;

import android.app.Activity;
import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.activity.*;
import com.termux.ui.agent.UiAgentTarget;
import com.termux.ui.ide.agent.*;
import com.termux.terminal.TerminalSession;
import com.termux.ui.R;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

/** Emulator-only normal activities; encrypted settings, sessions and stores are isolated/restored. */
@RunWith(AndroidJUnit4.class)
public class UiAgentDeviceTest {
    @Rule public final IdeAgentUiStateRule state=new IdeAgentUiStateRule();
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    private File base,oldStore;private Object manager;
    @Before public void isolate()throws Exception{
        UiAgent.setEnabled(app,false);InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        manager=field(null,UiAgent.class,"instance");assertNotNull(manager);oldStore=(File)field(manager,UiAgent.class,"storeRoot");base=Files.createTempDirectory(app.getCacheDir().toPath(),"ui-agent-test-").toFile();set(manager,UiAgent.class,"storeRoot",new File(base,"private"));
    }
    @After public void restore()throws Exception{UiAgent.setEnabled(app,false);InstrumentationRegistry.getInstrumentation().waitForIdleSync();if(manager!=null)set(manager,UiAgent.class,"storeRoot",oldStore);if(base!=null)IdeAgentMemoryDeviceTest.remove(base.toPath());}
    @Test(timeout=60000) public void globalKeyboardUsesSharedConfigurationAndKeepsItsOwnPage()throws Exception{
        com.termux.ui.keyboard.ExtraKeyboardSchemes schemes=new com.termux.ui.keyboard.ExtraKeyboardSchemes("[[['a']],[['b']],[['c']]]",null);
        com.termux.ui.keyboard.ExtraKeyboardPreferences.load(app).save(app,schemes,true);
        for(String host:new String[]{"editor","ide_agent","terminal"})com.termux.ui.keyboard.ExtraKeyboardPreferences.savePage(app,host,schemes.activeId(),2);
        com.termux.ui.keyboard.ExtraKeyboardPreferences.savePage(app,"global_agent",schemes.activeId(),0);
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.reply=request->{throw new AssertionError("Keyboard must not send a model request");};
            new IdeAgentSettings(model.url(),"fixture-model","fixture",0).save(app);
            try(ActivityScenario<LocalGamesActivity> scenario=ActivityScenario.launch(new Intent(app,LocalGamesActivity.class).putExtra(UiNavigation.EXTRA_DESTINATION,R.id.local_games_navigation_settings))){
                scenario.onActivity(a->UiAgent.setEnabled(a,true));open(scenario);
                scenario.onActivity(a->{EditText input=a.findViewById(R.id.ide_agent_prompt);input.requestFocus();});
                await(scenario,a->{View keys=a.findViewById(R.id.ide_agent_extra_keys);return keys!=null&&keys.isShown()&&keys.getHeight()>0;},10000);
                scenario.onActivity(a->{
                    com.termux.ui.keyboard.ExtraKeyboardView keys=(com.termux.ui.keyboard.ExtraKeyboardView)((ViewGroup)a.findViewById(R.id.ide_agent_extra_keys)).getChildAt(0);
                    assertEquals(3,keys.getAdapter().getCount());assertEquals(0,keys.getCurrentItem());
                    View conversation=a.findViewById(R.id.ide_agent_scroll),bar=a.findViewById(R.id.ide_agent_extra_keys);
                    int[] conversationAt=new int[2],barAt=new int[2];conversation.getLocationOnScreen(conversationAt);bar.getLocationOnScreen(barAt);
                    assertEquals("Keyboard left must match conversation",conversationAt[0],barAt[0]);
                    assertEquals("Keyboard right must match conversation",conversationAt[0]+conversation.getWidth(),barAt[0]+bar.getWidth());

                    View key=keys.keys().getChildAt(0);assertEquals("a",key.getContentDescription().toString());key.performClick();
                    assertEquals("a",((EditText)a.findViewById(R.id.ide_agent_prompt)).getText().toString());keys.setCurrentItem(1,false);
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(a->{
                    com.termux.ui.keyboard.ExtraKeyboardPreferences prefs=com.termux.ui.keyboard.ExtraKeyboardPreferences.load(a);
                    assertEquals(1,prefs.page(a,"global_agent",schemes.activeId(),3));
                    for(String host:new String[]{"editor","ide_agent","terminal"})assertEquals(host,2,prefs.page(a,host,schemes.activeId(),3));
                    com.termux.ui.keyboard.ExtraKeyboardPreferences.setVisible(a,false);
                });
                await(scenario,a->a.findViewById(R.id.ide_agent_extra_keys).getVisibility()!=View.VISIBLE,10000);
                scenario.onActivity(a->com.termux.ui.keyboard.ExtraKeyboardPreferences.setVisible(a,true));
                await(scenario,a->a.findViewById(R.id.ide_agent_extra_keys).isShown(),10000);
                scenario.recreate();open(scenario);
                scenario.onActivity(a->{
                    ((EditText)a.findViewById(R.id.ide_agent_prompt)).requestFocus();
                    com.termux.ui.keyboard.ExtraKeyboardView keys=(com.termux.ui.keyboard.ExtraKeyboardView)((ViewGroup)a.findViewById(R.id.ide_agent_extra_keys)).getChildAt(0);
                    assertEquals(1,keys.getCurrentItem());assertEquals(0,model.requests.get());
                });
            }
        }
    }
    @Test(timeout=60000) public void terminalPresetTypesPipeThroughSwipeInGlobalAgent() throws Exception {
        com.termux.ui.keyboard.ExtraKeyboardSchemes schemes=new com.termux.ui.keyboard.ExtraKeyboardSchemes(
            com.termux.ui.keyboard.ExtraKeyboardLayouts.DEFAULT,null);
        schemes.select(com.termux.ui.keyboard.ExtraKeyboardSchemes.TERMINAL);
        com.termux.ui.keyboard.ExtraKeyboardPreferences.load(app).save(app,schemes,true);
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()) {
            model.reply=request->{throw new AssertionError("Keyboard must not send a model request");};
            new IdeAgentSettings(model.url(),"fixture-model","fixture",0).save(app);
            try(ActivityScenario<LocalGamesActivity> scenario=ActivityScenario.launch(new Intent(app,LocalGamesActivity.class)
                .putExtra(UiNavigation.EXTRA_DESTINATION,R.id.local_games_navigation_settings))) {
                scenario.onActivity(a->UiAgent.setEnabled(a,true));open(scenario);
                scenario.onActivity(a->((EditText)a.findViewById(R.id.ide_agent_prompt)).requestFocus());
                await(scenario,a->{View keys=a.findViewById(R.id.ide_agent_extra_keys);return keys!=null&&keys.isShown()&&keys.getHeight()>0;},10000);
                scenario.onActivity(a->{
                    com.termux.ui.keyboard.ExtraKeyboardView pager=(com.termux.ui.keyboard.ExtraKeyboardView)
                        ((ViewGroup)a.findViewById(R.id.ide_agent_extra_keys)).getChildAt(0);
                    assertEquals(1,pager.getAdapter().getCount());assertEquals(2,pager.keys().getRowCount());
                    ((EditText)a.findViewById(R.id.ide_agent_prompt)).setText("");
                });
                androidx.test.espresso.Espresso.onView(androidx.test.espresso.matcher.ViewMatchers.withContentDescription("-"))
                    .perform(new androidx.test.espresso.action.GeneralSwipeAction(androidx.test.espresso.action.Swipe.FAST,
                        androidx.test.espresso.action.GeneralLocation.CENTER,view->{
                            int[] at=new int[2];view.getLocationOnScreen(at);
                            return new float[]{at[0]+view.getWidth()/2f,at[1]-view.getHeight()};
                        },androidx.test.espresso.action.Press.FINGER));
                scenario.onActivity(a->{
                    assertEquals("|",((EditText)a.findViewById(R.id.ide_agent_prompt)).getText().toString());
                    assertEquals(0,model.requests.get());
                });
            }
        }
    }
    @Test(timeout=90000) public void robotIsOptInAndTheRealSdkCanFindFilesFromTheBrowser()throws Exception{
        File folder=Files.createTempDirectory(new File(app.getFilesDir(),"home").toPath(),"UiAgentFiles-").toFile();Files.write(new File(folder,"verification-target.txt").toPath(),"fixture".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String id="files:"+folder.getCanonicalPath();
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.reply=request->{
                Set<String> tools=new HashSet<>();for(int i=0;i<request.getJSONArray("tools").length();i++)tools.add(request.getJSONArray("tools").getJSONObject(i).getJSONObject("function").getString("name"));assertTrue(tools.contains("ui_context"));assertFalse(tools.contains("ide_build"));assertFalse(tools.contains("ui_terminal"));assertFalse(tools.contains("ui_logs"));assertFalse(tools.contains("ui_screenshot"));
                if(model.requests.get()==1)return call("ui_context",new JSONObject());
                if(model.requests.get()==2){assertEquals(id,result(request).getString("target_id"));assertFalse(result(request).has("desktops"));assertFalse(result(request).has("wine_games"));return call("ui_files",new JSONObject().put("target_id",id).put("name","verification-target"));}
                assertTrue(result(request).toString().contains("verification-target.txt"));return IdeAgentMemoryDeviceTest.answer("GLOBAL_FILES_OK");
            };
            new IdeAgentSettings(model.url(),"fixture-model","fixture",0).withMode("plan").save(app);
            try(ActivityScenario<GameFileManagerActivity> scenario=ActivityScenario.launch(new Intent(app,GameFileManagerActivity.class))){
                scenario.onActivity(a->{assertNull(a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot));directory(a,folder);UiAgent.setEnabled(a,true);});
                await(scenario,a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot)!=null,5000);
                scenario.onActivity(a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot).performClick());
                await(scenario,a->a.getWindow().getDecorView().findViewById(R.id.ide_agent_prompt)!=null,5000);
                scenario.onActivity(a->{View root=a.getWindow().getDecorView();((EditText)root.findViewById(R.id.ide_agent_prompt)).setText("帮我查找 verification-target 文件");root.findViewById(R.id.ide_agent_send).performClick();});
                await(scenario,a->owner()!=null&&!owner().running&&owner().transcript().contains("GLOBAL_FILES_OK"),45000);model.check();
                IdeAgentClient first=owner();assertTrue(first.transcript(),first.transcript().contains("verification-target.txt"));
                scenario.onActivity(a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_minimize).performClick());assertFalse(first.closed());
                scenario.onActivity(a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot).performClick());assertSame(first,owner());
                scenario.onActivity(a->UiAgent.setEnabled(a,false));await(scenario,a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_overlay)==null,5000);assertTrue(first.closed());
            }
        }finally{IdeAgentMemoryDeviceTest.remove(folder.toPath());}
    }
    @Test(timeout=120000) public void pagesKeepSeparateHistoriesMemoriesOptionsAndProviderContext()throws Exception{
        AtomicReference<IdeAgentClient> settingOwner=new AtomicReference<>(),fileOwner=new AtomicReference<>();
        IdeAgentStore legacy=new IdeAgentStore(new File(base,"private"),new File(app.getFilesDir(),"home"));IdeAgentStore.Conversation old=legacy.current(true);legacy.snapshot(old.id,"LEGACY_SHARED_CHAT_ONLY","idle","",false,new JSONArray());legacy.memory(true,"LEGACY_SHARED_PREFS_ONLY");
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.reply=request->{String text=request.toString();String user=IdeAgentMemoryDeviceTest.lastUser(request);assertFalse(text,text.contains("LEGACY_SHARED_CHAT_ONLY"));assertFalse(text,text.contains("LEGACY_SHARED_PREFS_ONLY"));
                if(user.equals("SETTINGS_PAGE_ONLY")){assertFalse(text.contains("FILES_PAGE_ONLY"));assertFalse(text.contains("ui_terminal"));assertFalse(text.contains("ide_build"));return IdeAgentMemoryDeviceTest.answer("SETTINGS_REPLY_ONLY");}
                assertEquals("FILES_PAGE_ONLY",user);assertFalse(text,text.contains("SETTINGS_PAGE_ONLY"));assertFalse(text,text.contains("SETTINGS_MEMORY_ONLY"));assertFalse(text,text.contains("SETTINGS_LOCAL_ONLY"));return IdeAgentMemoryDeviceTest.answer("FILES_REPLY_ONLY");};
            new IdeAgentSettings(model.url(),"fixture-model","fixture",0).withMode("manual").save(app);
            byte[] connection=Files.readAllBytes(new File(app.getNoBackupFilesDir(),"ide-agent-settings.json").toPath());
            try(ActivityScenario<LocalGamesActivity> settings=ActivityScenario.launch(new Intent(app,LocalGamesActivity.class).putExtra(UiNavigation.EXTRA_DESTINATION,R.id.local_games_navigation_settings))){
                settings.onActivity(a->UiAgent.setEnabled(a,true));open(settings);
                settingOwner.set(owner());owner().prompt("SETTINGS_PAGE_ONLY");await(settings,a->!owner().running&&owner().transcript().contains("SETTINGS_REPLY_ONLY"),45000);
                owner().store.memory(true,"SETTINGS_MEMORY_ONLY");owner().store.memory(false,"SETTINGS_LOCAL_ONLY");owner().saveSettings(owner().settings().withMode("auto").withChoices(owner().settings().models,Collections.singletonList("ui_context")));
                assertEquals("auto",owner().settings().mode);
            }
            try(ActivityScenario<GameFileManagerActivity> browser=ActivityScenario.launch(new Intent(app,GameFileManagerActivity.class))){
                    open(browser);fileOwner.set(owner());assertTrue(settingOwner.get().closed());assertNotEquals(settingOwner.get().conversationId,owner().conversationId);assertNotEquals(settingOwner.get().store.projectDirectory,owner().store.projectDirectory);
                    assertEquals("manual",owner().settings().mode);assertTrue(owner().store.memory(true).isEmpty());assertTrue(owner().store.memory(false).isEmpty());assertFalse(owner().transcript().contains("SETTINGS_PAGE_ONLY"));
                    owner().prompt("FILES_PAGE_ONLY");await(browser,a->!owner().running&&owner().transcript().contains("FILES_REPLY_ONLY"),45000);owner().store.memory(true,"FILES_MEMORY_ONLY");owner().saveSettings(owner().settings().withMode("plan"));
                }
            try(ActivityScenario<LocalGamesActivity> settings=ActivityScenario.launch(new Intent(app,LocalGamesActivity.class).putExtra(UiNavigation.EXTRA_DESTINATION,R.id.local_games_navigation_settings))){
                open(settings);assertTrue(fileOwner.get().closed());assertEquals(settingOwner.get().conversationId,owner().conversationId);assertTrue(owner().transcript().contains("SETTINGS_PAGE_ONLY"));assertFalse(owner().transcript().contains("FILES_PAGE_ONLY"));assertEquals("SETTINGS_MEMORY_ONLY",owner().store.memory(true));assertEquals("SETTINGS_LOCAL_ONLY",owner().store.memory(false));assertEquals("auto",owner().settings().mode);assertEquals(Collections.singletonList("ui_context"),owner().settings().tools);
                assertArrayEquals("Page options changed shared provider credentials",connection,Files.readAllBytes(new File(app.getNoBackupFilesDir(),"ide-agent-settings.json").toPath()));assertEquals("LEGACY_SHARED_CHAT_ONLY",legacy.load(old.id).transcript);assertEquals("LEGACY_SHARED_PREFS_ONLY",legacy.memory(true));model.check();
            }
        }
    }
    private <A extends Activity>void open(ActivityScenario<A> scenario){await(scenario,a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot)!=null,5000);scenario.onActivity(a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot).performClick());await(scenario,a->a.getWindow().getDecorView().findViewById(R.id.ide_agent_prompt)!=null,5000);}
    @Test(timeout=45000) public void switchingTheBoundDirectoryRejectsStaleNativeRequests()throws Exception{
        File folder=Files.createTempDirectory(new File(app.getFilesDir(),"home").toPath(),"UiAgentBound-").toFile();File child=new File(folder,"child");assertTrue(child.mkdir());
        try(ActivityScenario<GameFileManagerActivity> scenario=ActivityScenario.launch(new Intent(app,GameFileManagerActivity.class))){
            scenario.onActivity(a->{directory(a,folder);UiAgent.setEnabled(a,true);});await(scenario,a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot)!=null,5000);
            scenario.onActivity(a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot).performClick());await(scenario,a->owner()!=null,5000);
            IdeAgentClient.HostTools host=(IdeAgentClient.HostTools)field(owner(),IdeAgentClient.class,"hostTools");JSONObject args=new JSONObject().put("target_id","files:"+folder.getCanonicalPath());assertNotNull(host.execute("ui_files",args,()->false));
            try{host.execute("ui_control",new JSONObject(args.toString()).put("action","desktop_start").put("entity_id","unrelated"),()->false);fail("Cross-page function accepted");}catch(Exception expected){assertTrue(expected.toString(),expected.toString().contains("其他页面"));}
            scenario.onActivity(a->directory(a,child));try{host.execute("ui_files",args,()->false);fail("Stale entity accepted");}catch(Exception expected){assertTrue(expected.toString(),expected.toString().contains("变化"));}
        }finally{IdeAgentMemoryDeviceTest.remove(folder.toPath());}
    }
    @Test(timeout=90000) public void terminalSendNeedsApprovalAndUsesTheBoundExistingSession()throws Exception{
        AtomicReference<TerminalSession> original=new AtomicReference<>(),created=new AtomicReference<>();AtomicReference<String> id=new AtomicReference<>();
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model();ActivityScenario<TermuxActivity> scenario=ActivityScenario.launch(new Intent(app,TermuxActivity.class).putExtra(TermuxActivity.EXTRA_SESSION_ONLY,true))){
            await(scenario,a->a.getTermuxService()!=null&&a.getCurrentSession()!=null,10000);
            scenario.onActivity(a->{original.set(a.getCurrentSession());a.getTermuxTerminalSessionClient().addNewSession(false,"Global Agent verification");created.set(a.getCurrentSession());assertNotSame(original.get(),created.get());id.set("terminal:"+created.get().mHandle);});
            try{
                model.reply=request->{
                    if(model.requests.get()==1)return call("ui_terminal",new JSONObject().put("action","send").put("target_id",id.get()).put("command","printf 'GLOBAL_''AGENT_TERMINAL_OK\\n'"));
                    if(model.requests.get()==2){assertTrue(result(request).getBoolean("command_submitted"));return call("ui_terminal",new JSONObject().put("action","read").put("target_id",id.get()));}
                    JSONObject read=result(request);assertTrue(read.toString(),read.getString("text").contains("GLOBAL_AGENT_TERMINAL_OK"));return IdeAgentMemoryDeviceTest.answer("GLOBAL_TERMINAL_OK");
                };
                new IdeAgentSettings(model.url(),"fixture-model","fixture",0).withMode("manual").save(app);scenario.onActivity(a->UiAgent.setEnabled(a,true));await(scenario,a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot)!=null,5000);
                scenario.onActivity(a->assertTrue(a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot).performClick()));await(scenario,a->a.getWindow().getDecorView().findViewById(R.id.ide_agent_prompt)!=null,5000);
                scenario.onActivity(a->{View root=a.getWindow().getDecorView();assertTrue("Hardware input must target Agent, not the background terminal",root.findViewById(R.id.ide_agent_prompt).hasFocus());((EditText)root.findViewById(R.id.ide_agent_prompt)).setText("在当前终端验证执行并检查结果");root.findViewById(R.id.ide_agent_send).performClick();});
                await(scenario,a->owner()!=null&&owner().approval!=null,40000);assertEquals("ui_terminal",owner().approval.getString("tool"));assertFalse(created.get().getEmulator().getScreen().getTranscriptText().contains("GLOBAL_AGENT_TERMINAL_OK"));
                scenario.onActivity(a->{try{Object overlay=field(manager,UiAgent.class,"overlay"),panel=field(overlay,overlay.getClass(),"panel");androidx.appcompat.app.AlertDialog dialog=(androidx.appcompat.app.AlertDialog)field(panel,panel.getClass(),"approval");assertNotNull(dialog);dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();}catch(Exception e){throw new RuntimeException(e);}});
                await(scenario,a->!owner().running&&owner().transcript().contains("GLOBAL_TERMINAL_OK"),30000);model.check();assertTrue(created.get().isRunning());assertTrue(original.get().isRunning());scenario.onActivity(a->{a.onBackPressed();assertNull(a.getWindow().getDecorView().findViewById(R.id.ui_agent_window));assertFalse(a.isFinishing());});
                IdeAgentClient terminalOwner=owner();String conversation=terminalOwner.conversationId;
                scenario.onActivity(a->a.getTermuxTerminalSessionClient().setCurrentSession(original.get()));open(scenario);assertTrue(terminalOwner.closed());assertNotEquals(conversation,owner().conversationId);assertFalse(owner().transcript().contains("GLOBAL_TERMINAL_OK"));IdeAgentClient otherOwner=owner();
                scenario.onActivity(a->a.getTermuxTerminalSessionClient().setCurrentSession(created.get()));open(scenario);assertTrue(otherOwner.closed());assertEquals(conversation,owner().conversationId);assertTrue(owner().transcript().contains("GLOBAL_TERMINAL_OK"));
            }finally{
                scenario.onActivity(a->{UiAgent.setEnabled(a,false);if(created.get()!=null&&created.get()!=original.get())created.get().finishIfRunning();if(original.get()!=null)a.getTermuxTerminalSessionClient().setCurrentSession(original.get());a.setIntent(new Intent(app,TermuxActivity.class).putExtra(TermuxActivity.EXTRA_SESSION_ONLY,true));});
                if(created.get()!=null){await(scenario,a->!created.get().isRunning(),5000);scenario.onActivity(a->a.getTermuxTerminalSessionClient().removeFinishedSession(created.get()));}
            }
        }
    }
    private IdeAgentClient owner(){try{return (IdeAgentClient)field(manager,UiAgent.class,"client");}catch(Exception e){throw new RuntimeException(e);}}
    private static JSONObject result(JSONObject request)throws Exception{JSONArray messages=request.getJSONArray("messages");for(int i=messages.length()-1;i>=0;i--){JSONObject m=messages.getJSONObject(i);if("tool".equals(m.optString("role")))return new JSONObject(m.getString("content"));}throw new AssertionError("No tool result");}
    private static JSONObject call(String tool,JSONObject args)throws Exception{return new JSONObject().put("tool_calls",new JSONArray().put(new JSONObject().put("id","call_"+UUID.randomUUID()).put("type","function").put("function",new JSONObject().put("name",tool).put("arguments",args.toString()))));}
    private static Object field(Object target,Class<?> type,String name)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(target);}
    private static void set(Object target,Class<?> type,String name,Object value)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);f.set(target,value);}
    private static void directory(GameFileManagerActivity a,File dir){try{Method method=GameFileManagerActivity.class.getDeclaredMethod("showLocal",File.class);method.setAccessible(true);method.invoke(a,dir);}catch(Exception e){throw new RuntimeException(e);}}
    private interface Check<A>{boolean get(A activity);}
    private static <A extends Activity>void await(ActivityScenario<A> scenario,Check<A> check,long timeout){long end=SystemClock.uptimeMillis()+timeout;AtomicBoolean done=new AtomicBoolean();while(!done.get()&&SystemClock.uptimeMillis()<end){scenario.onActivity(a->done.set(check.get(a)));if(!done.get())SystemClock.sleep(80);}assertTrue("UI condition timed out",done.get());}
}
