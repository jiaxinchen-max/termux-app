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
import com.termux.ui.api.LocalGames;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.desktop.api.DesktopTasks;
import com.termux.ui.desktop.activity.DesktopActivity;
import com.termux.ui.desktop.activity.DesktopSessionActivity;
import com.termux.ui.desktop.data.FileDesktopDistroRepository;
import com.termux.ui.desktop.domain.DesktopDe;
import com.termux.ui.desktop.domain.DesktopDistro;
import com.termux.ui.desktop.domain.DesktopGlMode;
import com.termux.ui.desktop.domain.DesktopGuestGlMode;
import com.termux.ui.desktop.domain.DesktopRunMode;
import com.termux.ui.desktop.domain.DesktopUsbStorageMode;
import com.termux.ui.ide.agent.*;
import com.termux.ui.wine.activity.GameSessionActivity;
import com.termux.ui.wine.api.LaunchTasks;
import com.termux.ui.wine.data.FileGameContainerRepository;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.FileLaunchTaskRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.RuntimeProfilePreset;
import com.termux.ui.wine.domain.RuntimeProfilePresets;
import com.termux.ui.wine.runtime.GameContainerFactory;
import com.termux.terminal.TerminalSession;
import com.termux.ui.R;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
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

    @Test(timeout = 110000)
    public void wineAndDesktopRepairStillRequireApprovalInAutoMode() throws Exception {
        GameStoragePaths paths = new GameStoragePaths(app.getFilesDir());
        FileGameRepository games = new FileGameRepository(paths.getLibraryDirectory());
        FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
        FileGameContainerRepository containers = new FileGameContainerRepository(paths.getContainersDirectory());
        FileDesktopDistroRepository desktops = new FileDesktopDistroRepository(paths.getDesktopDistrosDirectory());
        String wineId = "repair-wine-" + UUID.randomUUID();
        String desktopId = "repair-desktop-" + UUID.randomUUID();
        try {
            games.save(new Game(wineId, "Wine approval fixture", "file:///fixture", "fixture.exe", ".", Collections.emptyList(), "", 0));
            com.termux.ui.wine.domain.RuntimeProfile profile = RuntimeProfilePresets.create(wineId, RuntimeProfilePreset.COMPATIBILITY)
                .withResolution("1280x720").withContainerId(wineId);
            profiles.save(profile);
            containers.save(GameContainerFactory.fromProfile(profile, paths));
            desktops.save(new DesktopDistro(desktopId, "Desktop approval fixture", DesktopRunMode.NATIVE, "",
                DesktopDe.XFCE4, DesktopGlMode.SYSTEM, DesktopGuestGlMode.NONE, "1280x720", 60, DesktopUsbStorageMode.OFF));
            com.termux.ui.platform.RootTabPreference.WINE.setEnabled(app, true);
            runtimeRepairThroughAgent(new Intent(app, LocalGamesActivity.class), wineId, "glibc_wine_10.0", false);
            assertEquals("1280x720", profiles.find(wineId).get().getResolution());
            runtimeRepairThroughAgent(new Intent(app, DesktopActivity.class), desktopId, "xfce4", false);
            assertEquals("1280x720", desktops.find(desktopId).get().getResolution());
        } finally {
            profiles.delete(wineId);
            games.delete(wineId);
            containers.delete(wineId);
            desktops.delete(desktopId);
        }
    }

    @Test(timeout = 360000)
    public void approvedWineRepairCanPrepareAndRelaunch() throws Exception {
        GameStoragePaths paths = new GameStoragePaths(app.getFilesDir());
        String id = "repair-verify-wine-" + UUID.randomUUID();
        FileGameRepository games = new FileGameRepository(paths.getLibraryDirectory());
        FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
        FileGameContainerRepository containers = new FileGameContainerRepository(paths.getContainersDirectory());
        FileLaunchTaskRepository launches = new FileLaunchTaskRepository(paths.getLaunchTasksDirectory());
        File root = Files.createTempDirectory(app.getFilesDir().toPath(), "wine-repair-program-").toFile();
        try {
            games.save(new Game(id, "Repair Wine verification", root.toURI().toASCIIString(), "notepad.exe", ".",
                Collections.emptyList(), "", 0));
            com.termux.ui.wine.domain.RuntimeProfile preset = RuntimeProfilePresets.create(id, RuntimeProfilePreset.COMPATIBILITY);
            Map<String,String> environment = new HashMap<>(preset.getEnvironment());
            environment.put(com.termux.ui.wine.domain.OpenGLComponents.HOST_KEY,
                com.termux.ui.wine.domain.OpenGLComponents.DEFAULT_HOST);
            com.termux.ui.wine.domain.RuntimeProfile profile = new com.termux.ui.wine.domain.RuntimeProfile(
                id, preset.getWinePackage(), preset.getGraphicsDriver(), preset.getDxWrapper(), preset.getAudioDriver(),
                "1280x720", preset.getBox64Preset(), environment, preset.getInputProfileId(), preset.getComponentVersions())
                .withContainerId(id);
            profiles.save(profile);
            containers.save(GameContainerFactory.fromProfile(profile, paths));
            com.termux.ui.platform.RootTabPreference.WINE.setEnabled(app, true);
            runtimeRepairThroughAgent(new Intent(app, LocalGamesActivity.class), id, "glibc_wine_10.0", true);
            File notepad = new File(paths.getNativePrefixDirectory(id, profile.getWinePackage()), "drive_c/windows/system32/notepad.exe");
            assertTrue("The prepared Wine prefix contains its built-in Notepad", notepad.isFile());
            Files.copy(notepad.toPath(), new File(root, "notepad.exe").toPath());
            assertFirstFrame(LocalGames.createGameLaunchIntent(app, id), GameSessionActivity.class);
            assertTrue("A new Wine launch is running", launches.findActiveForGame(id).isPresent());
        } finally {
            for (com.termux.ui.wine.domain.LaunchTask task : launches.list()) {
                if (id.equals(task.getGameId()) && !task.getState().isTerminal())
                    app.startService(LaunchTasks.command(app, LaunchTasks.ACTION_CANCEL, task.getTaskId()));
            }
            profiles.delete(id);
            games.delete(id);
            containers.delete(id);
            IdeAgentMemoryDeviceTest.remove(root.toPath());
        }
    }

    @Test(timeout = 360000)
    public void approvedDesktopRepairCanInstallAndRelaunch() throws Exception {
        GameStoragePaths paths = new GameStoragePaths(app.getFilesDir());
        String id = "repair-verify-desk-" + UUID.randomUUID();
        FileDesktopDistroRepository desktops = new FileDesktopDistroRepository(paths.getDesktopDistrosDirectory());
        DesktopDistro desktop = new DesktopDistro(id, "Repair desktop verification", DesktopRunMode.NATIVE, "",
            DesktopDe.XFCE4, DesktopGlMode.SYSTEM, DesktopGuestGlMode.NONE, "1280x720", 60, DesktopUsbStorageMode.OFF);
        desktops.save(desktop);
        try {
            runtimeRepairThroughAgent(new Intent(app, DesktopActivity.class), id, "xfce4", true);
            assertFirstFrame(DesktopSessionActivity.createIntent(app, id), DesktopSessionActivity.class);
            assertEquals(com.termux.ui.desktop.domain.DesktopSessionState.RUNNING, new DesktopTasks(app).sessionState(desktop));
        } finally {
            DesktopTasks tasks = new DesktopTasks(app);
            if (tasks.sessionState(desktop).isActive() && tasks.activeInstallTask(desktop) == null) tasks.stop(desktop);
            if (tasks.activeInstallTask(desktop) == null) desktops.delete(id);
        }
    }

    private void assertFirstFrame(Intent launch, Class<? extends Activity> sessionType) throws Exception {
        android.app.Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        android.app.Instrumentation.ActivityMonitor monitor = instrumentation.addMonitor(sessionType.getName(), null, false);
        Activity session = null;
        try {
            instrumentation.runOnMainSync(() -> app.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
            session = instrumentation.waitForMonitorWithTimeout(monitor, 25000);
            assertNotNull("The repaired environment must open its new X11 session", session);
            UiAgentTarget target = (UiAgentTarget) session;
            long deadline = SystemClock.uptimeMillis() + 30000;
            Exception last = null;
            while (SystemClock.uptimeMillis() < deadline) {
                AtomicReference<java.util.concurrent.CompletableFuture<android.graphics.Bitmap>> frame = new AtomicReference<>();
                instrumentation.runOnMainSync(() -> {
                    if (target.agentDisplay() != null) frame.set(target.agentDisplay().captureFrame(720));
                });
                if (frame.get() != null) {
                    try {
                        android.graphics.Bitmap bitmap = frame.get().get(3, TimeUnit.SECONDS);
                        try { assertTrue(bitmap.getWidth() > 1 && bitmap.getHeight() > 1); }
                        finally { bitmap.recycle(); }
                    } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException unavailable) {
                        last = unavailable;
                        SystemClock.sleep(150);
                        continue;
                    }
                    if (session instanceof GameSessionActivity)
                        waitUntil(() -> "RUNNING".equals(target.agentContext().optString("state")), 10000);
                    verifySessionInput(session, target);
                    return;
                }
                SystemClock.sleep(150);
            }
            throw new AssertionError("The new X11 session did not present a frame", last);
        } finally {
            instrumentation.removeMonitor(monitor);
            if (session != null) instrumentation.runOnMainSync(session::finish);
        }
    }

    private void verifySessionInput(Activity session, UiAgentTarget target) throws Exception {
        File prefix = new File(app.getFilesDir(), "usr");
        File source = new File(base, "ui-agent-input.c"), program = new File(base, "ui-agent-input");
        File events = new File(base, "input-events.txt"), compileLog = new File(base, "input-compile.txt");
        android.app.Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        try (InputStream asset = instrumentation.getContext().getAssets().open("ui-agent-input.c")) {
            Files.copy(asset, source.toPath());
        }
        ProcessBuilder compiler = fixtureProcess(prefix, new File(prefix, "bin/clang").getPath(),
            source.getPath(), "-Wall", "-Wextra", "-Werror", "-lX11", "-o", program.getPath());
        Process compile = compiler.redirectErrorStream(true).redirectOutput(compileLog).start();
        try {
            assertTrue("Timed out compiling the X11 fixture", compile.waitFor(45, TimeUnit.SECONDS));
            assertEquals(readText(compileLog), 0, compile.exitValue());
        } finally {
            if (compile.isAlive()) compile.destroyForcibly();
        }
        ProcessBuilder launch = fixtureProcess(prefix, program.getPath()).redirectErrorStream(true).redirectOutput(events);
        if (session instanceof DesktopSessionActivity) launch.environment().put("UI_AGENT_FIXTURE_WM", "1");
        Process fixture = launch.start();
        try (IdeAgentMemoryDeviceTest.Model model = new IdeAgentMemoryDeviceTest.Model()) {
            waitUntil(() -> !fixture.isAlive() || readText(events).contains("READY"), 10000);
            assertTrue(readText(events), fixture.isAlive());
            new IdeAgentSettings(model.url(), "fixture-model", "fixture", 0).save(app);
            instrumentation.runOnMainSync(() -> UiAgent.setEnabled(session, true));
            waitUntil(() -> session.findViewById(R.id.ui_agent_robot) != null, 5000);
            instrumentation.runOnMainSync(() -> session.findViewById(R.id.ui_agent_robot).performClick());
            waitUntil(() -> owner() != null && session.findViewById(R.id.ide_agent_prompt) != null, 5000);
            IdeAgentClient client = owner();
            IdeAgentSettings settings = client.settings();
            assertFalse(settings.tools.contains("ui_input"));
            client.saveSettings(settings.withChoices(settings.models, Arrays.asList("ui_context", "ui_screenshot", "ui_input")));
            IdeAgentClient.HostTools host = (IdeAgentClient.HostTools) field(client, IdeAgentClient.class, "hostTools");
            String id = host.execute("ui_context", new JSONObject(), () -> false).getString("target_id");
            JSONObject capture = new JSONObject().put("target_id", id);
            JSONObject initial = host.execute("ui_screenshot", capture, () -> false);
            String scope = initial.optString("scope");
            assertTrue(initial.optString("input_unavailable", initial.optString("reason")),
                "x11_root".equals(scope) || session instanceof DesktopSessionActivity && "desktop_compositor".equals(scope));
            JSONObject invalid = guiAction(id + "-other", initial, "click").put("x", 20).put("y", 20);
            assertEquals("wrong_target", host.execute("ui_input", invalid, () -> false).getString("error_code"));
            instrumentation.runOnMainSync(() -> target.agentDisplay().noteManualInput());
            invalid.put("target_id", id);
            assertEquals("input_epoch_changed", host.execute("ui_input", invalid, () -> false).getString("error_code"));

            // Desktop startup can stack another window after the first rendered frame.
            // Use the fixture's known pixels to wait until its window is visible before planning actions.
            waitUntil(() -> {
                JSONObject frame = host.execute("ui_screenshot", capture, () -> false);
                return frame.has("frame_id") && guiColorMatches(frame.getString("data"), 0x203050);
            }, 12000);
            AtomicReference<JSONObject> clickRequest = new AtomicReference<>(), clickPosition = new AtomicReference<>(),
                dragPosition = new AtomicReference<>();
            model.reply = request -> {
                int step = model.requests.get();
                if (step == 1) return call("ui_screenshot", capture);
                JSONObject image = result(request);
                int width = image.getInt("width"), height = image.getInt("height");
                switch (step) {
                    case 2:
                        assertGuiColor(request, 0x203050);
                        clickRequest.set(guiAction(id, image, "click").put("x", width / 4).put("y", height / 4));
                        return call("ui_input", clickRequest.get());
                    case 3:
                        assertGuiAction(request, image, 0x305030);
                        clickPosition.set(image.getJSONObject("mapped_coordinates"));
                        return call("ui_input", guiAction(id, image, "text").put("text", "agent42"));
                    case 4:
                        assertGuiAction(request, image, 0x205090);
                        return call("ui_input", guiAction(id, image, "key").put("key", "a")
                            .put("modifiers", new JSONArray().put("Shift")));
                    case 5:
                        assertGuiAction(request, image, 0x805080);
                        return call("ui_input", guiAction(id, image, "drag").put("x", width / 3).put("y", height / 3)
                            .put("to_x", width * 2 / 3).put("to_y", height * 2 / 3));
                    case 6:
                        assertGuiAction(request, image, 0x903010);
                        dragPosition.set(image.getJSONObject("mapped_coordinates"));
                        return IdeAgentMemoryDeviceTest.answer("SESSION_INPUT_OK");
                    default:
                        throw new AssertionError("Unexpected model turn " + step);
                }
            };
            client.prompt("Verify this X11 test window");
            for (String action : new String[]{"click", "text", "key", "drag"}) {
                waitUntil(() -> client.approval != null || !client.running || modelFailed(model), 35000);
                model.check();
                JSONObject approval = client.approval;
                assertNotNull(client.transcript(), approval);
                assertEquals("ui_input", approval.getString("tool"));
                assertEquals(action, approval.getJSONObject("input").getString("action"));
                client.approve(approval.getString("id"), true);
            }
            waitUntil(() -> !client.running, 15000);
            model.check();
            assertTrue(client.transcript(), client.transcript().contains("SESSION_INPUT_OK"));
            String eventLog = readText(events);
            assertEquals(eventLog, 2, Arrays.stream(eventLog.split("\n")).filter(line -> line.startsWith("BUTTON 1 ")).count());
            assertTrue(eventLog, eventLog.contains("TEXT a\nTEXT g\nTEXT e\nTEXT n\nTEXT t\nTEXT 4\nTEXT 2\nTEXT A\n"));
            JSONObject click = clickPosition.get(), drag = dragPosition.get();
            String point = click.getInt("x") + " " + click.getInt("y");
            assertTrue(eventLog, eventLog.contains("BUTTON 1 " + point + " " + point + "\n"));
            assertTrue(eventLog, eventLog.contains("BUTTON 1 " + drag.getInt("x") + " " + drag.getInt("y")
                + " " + drag.getInt("to_x") + " " + drag.getInt("to_y") + "\n"));
            assertEquals("stale_frame", host.execute("ui_input", clickRequest.get(), () -> false).getString("error_code"));
        } catch (AssertionError failure) {
            throw new AssertionError("X11 fixture received:\n" + readText(events), failure);
        } finally {
            fixture.destroy();
            if (!fixture.waitFor(3, TimeUnit.SECONDS)) fixture.destroyForcibly();
        }
    }

    private static boolean modelFailed(IdeAgentMemoryDeviceTest.Model model) {
        try {
            model.check();
            return false;
        } catch (AssertionError failure) {
            return true;
        }
    }

    private static JSONObject guiAction(String id, JSONObject image, String action) throws Exception {
        return new JSONObject().put("target_id", id).put("frame_id", image.getString("frame_id")).put("action", action);
    }

    private static void assertGuiAction(JSONObject request, JSONObject image, int color) throws Exception {
        assertTrue(image.toString(), image.getBoolean("completed"));
        assertNotEquals(image.getString("input_frame_id"), image.getString("frame_id"));
        assertGuiColor(request, color);
    }

    private static void assertGuiColor(JSONObject request, int color) throws Exception {
        String image = null;
        JSONArray messages = request.getJSONArray("messages");
        for (int i = 0; i < messages.length(); i++) {
            JSONArray content = messages.getJSONObject(i).optJSONArray("content");
            if (content == null) continue;
            for (int j = 0; j < content.length(); j++) {
                JSONObject block = content.getJSONObject(j);
                if ("image_url".equals(block.optString("type"))) image = block.getJSONObject("image_url").getString("url");
            }
        }
        assertNotNull("The model did not receive an X11 image", image);
        assertTrue("Fixture color missing from observation: " + Integer.toHexString(color),
            guiColorMatches(image.substring(image.indexOf(',') + 1), color));
    }

    private static boolean guiColorMatches(String image, int color) {
        byte[] jpeg = android.util.Base64.decode(image, android.util.Base64.DEFAULT);
        android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
        assertNotNull(bitmap);
        try {
            int matches = 0;
            for (int x : new int[]{1, 2, 3}) for (int y : new int[]{1, 2, 3}) {
                int pixel = bitmap.getPixel(bitmap.getWidth() * x / 4, bitmap.getHeight() * y / 4);
                if (Math.abs((color & 255) - (pixel & 255)) <= 8
                    && Math.abs(((color >> 8) & 255) - ((pixel >> 8) & 255)) <= 8
                    && Math.abs(((color >> 16) & 255) - ((pixel >> 16) & 255)) <= 8) matches++;
            }
            return matches >= 5;
        } finally {
            bitmap.recycle();
        }
    }

    private ProcessBuilder fixtureProcess(File prefix, String... command) {
        ProcessBuilder process = new ProcessBuilder(command).directory(base);
        process.environment().put("DISPLAY", ":0");
        process.environment().put("PREFIX", prefix.getPath());
        process.environment().put("LD_LIBRARY_PATH", new File(prefix, "lib").getPath());
        process.environment().put("TMPDIR", new File(prefix, "tmp").getPath());
        process.environment().put("PATH", new File(prefix, "bin").getPath() + ":/system/bin");
        return process;
    }

    private static String readText(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
    }

    private interface Condition { boolean met() throws Exception; }

    private static void waitUntil(Condition condition, long timeout) throws Exception {
        long end = SystemClock.uptimeMillis() + timeout;
        while (SystemClock.uptimeMillis() < end) {
            if (condition.met()) return;
            SystemClock.sleep(80);
        }
        assertTrue("Condition timed out", condition.met());
    }

    private <A extends Activity> void runtimeRepairThroughAgent(Intent intent, String entity, String expected, boolean approve) throws Exception {
        try (IdeAgentMemoryDeviceTest.Model model = new IdeAgentMemoryDeviceTest.Model()) {
            new IdeAgentSettings(model.url(), "fixture-model", "fixture", 0).withMode("auto").save(app);
            try (ActivityScenario<A> scenario = ActivityScenario.launch(intent)) {
                scenario.onActivity(activity -> UiAgent.setEnabled(activity, true));
                open(scenario);
                IdeAgentClient client = owner();
                client.saveSettings(client.settings().withMode("auto"));
                IdeAgentClient.HostTools host = (IdeAgentClient.HostTools) field(client, IdeAgentClient.class, "hostTools");
                String target = host.execute("ui_context", new JSONObject(), () -> false).getString("target_id");
                AtomicReference<String> task = new AtomicReference<>();
                model.reply = request -> {
                    JSONObject args = new JSONObject().put("target_id", target).put("entity_id", entity);
                    switch (model.requests.get()) {
                        case 1:
                            return call("ui_control", args.put("action", "runtime_plan").put("resolution", "960x540"));
                        case 2:
                            JSONObject plan = result(request);
                            assertTrue(plan.toString(), plan.getString("confirmation").contains(expected));
                            return call("ui_control", args.put("action", "runtime_apply")
                                .put("plan_id", plan.getString("plan_id")).put("confirmation", plan.getString("confirmation")));
                        case 3:
                            if (approve) {
                                JSONObject submitted = result(request);
                                assertEquals("submitted", submitted.getString("state"));
                                task.set(submitted.getString("task_id"));
                                return IdeAgentMemoryDeviceTest.answer("RUNTIME_REPAIR_SUBMITTED");
                            }
                            assertTrue(request.toString().contains("用户拒绝"));
                            return IdeAgentMemoryDeviceTest.answer("RUNTIME_REPAIR_DENIED");
                        default:
                            throw new AssertionError("Unexpected model turn");
                    }
                };
                client.prompt("预览修复这个运行环境并等待确认");
                await(scenario, activity -> client.approval != null, 20000);
                assertEquals("runtime_apply", client.approval.getJSONObject("input").getString("action"));
                assertTrue(client.approval.getJSONObject("input").getString("confirmation").contains("1280x720 → 960x540"));
                client.approve(client.approval.getString("id"), approve);
                await(scenario, activity -> !client.running, 25000);
                model.check();
                if (approve) {
                    assertNotNull("Approved repair should submit an actual task", task.get());
                    JSONObject args = new JSONObject().put("target_id", target).put("entity_id", entity)
                        .put("action", "runtime_status").put("task_id", task.get());
                    long deadline = SystemClock.uptimeMillis() + 280000;
                    JSONObject status;
                    do {
                        status = host.execute("ui_control", args, () -> false);
                        String value = status.getString("state");
                        if (value.equals("succeeded")) return;
                        if (value.equals("failed") || value.equals("cancelled")) break;
                        SystemClock.sleep(1500);
                    } while (SystemClock.uptimeMillis() < deadline);
                    fail(status.toString());
                } else {
                    assertTrue(client.transcript().contains("RUNTIME_REPAIR_DENIED"));
                }
            }
        }
    }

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
