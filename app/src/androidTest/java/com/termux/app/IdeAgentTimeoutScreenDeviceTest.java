package com.termux.app;

import android.content.*;
import android.os.*;
import android.view.WindowManager;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.*;
import com.termux.ui.platform.UiScreenOn;
import com.termux.ui.ide.agent.*;
import com.termux.shared.termux.settings.preferences.TermuxAppSharedPreferences;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

@RunWith(AndroidJUnit4.class)
public class IdeAgentTimeoutScreenDeviceTest {
    @Rule public final IdeAgentUiStateRule state=new IdeAgentUiStateRule();
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test(timeout=90000) public void realSdkUnlimitedResponseExplicitBudgetsAndManualStop()throws Exception {
        File base=Files.createTempDirectory(app.getFilesDir().toPath(),"agent-timeout-").toFile();
        try{
            turn(base,0,0,false);turn(base,0,1,false);turn(base,1,0,false);turn(base,0,0,true);
        }finally{IdeAgentMemoryDeviceTest.remove(base.toPath());}
    }
    private void turn(File base,int task,int api,boolean stop)throws Exception {
        IdeAgentClient client=null;
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.reply=request->{Thread.sleep(1800);return IdeAgentMemoryDeviceTest.answer("DELAYED_RESPONSE_OK");};
            IdeAgentSettings config=new IdeAgentSettings(model.url(),"fixture-model","fixture",0).withMode("plan").withChoices(Collections.singletonList("fixture-model"),Collections.emptyList()).withTimeouts(task,api);
            client=new IdeAgentClient(app,base,true,config,new File(base,UUID.randomUUID().toString()));client.prompt("WAIT_FOR_RESPONSE");
            Field f=IdeAgentClient.class.getDeclaredField("deadline");f.setAccessible(true);Runnable deadline=(Runnable)f.get(client);
            Field m=IdeAgentClient.class.getDeclaredField("main");m.setAccessible(true);
            if(android.os.Build.VERSION.SDK_INT>=29)assertEquals(task>0,((Handler)m.get(client)).hasCallbacks(deadline));
            if(stop){long until=SystemClock.uptimeMillis()+15000;while(model.requests.get()==0&&client.running&&SystemClock.uptimeMillis()<until)SystemClock.sleep(20);assertTrue(client.transcript(),model.requests.get()>0);client.close();assertTrue(client.awaitClosed(10000));}
            else{
                long until=SystemClock.uptimeMillis()+25000;while(client.running&&SystemClock.uptimeMillis()<until)SystemClock.sleep(30);assertFalse(client.transcript(),client.running);
                if(task==0&&api==0){model.check();assertTrue(client.transcript(),client.transcript().contains("DELAYED_RESPONSE_OK"));}
                else {assertFalse(client.transcript(),client.transcript().contains("DELAYED_RESPONSE_OK"));if(task>0)assertTrue(client.transcript(),client.transcript().contains("本轮超时"));if(api>0)assertTrue(client.transcript(),client.transcript().contains("模型 API 响应超时"));}
            }
        }finally{if(client!=null){client.close();assertTrue(client.awaitClosed(10000));}}
    }
    @Test(timeout=45000) public void settingsScreenOnSharesTerminalPreferenceAndSurvivesRecreation()throws Exception {
        boolean original=UiScreenOn.enabled(app);UiAgent.setEnabled(app,false);
        try(ActivityScenario<LocalGamesActivity> scenario=ActivityScenario.launch(new Intent(app,LocalGamesActivity.class).putExtra(UiNavigation.EXTRA_DESTINATION,R.id.local_games_navigation_settings))){
            scenario.onActivity(a->{
                a.findViewById(R.id.local_games_navigation_settings).performClick();
                try{java.lang.reflect.Method open=LocalGamesActivity.class.getDeclaredMethod("openSettingsPage",com.termux.ui.data.SettingsPage.class);open.setAccessible(true);open.invoke(a,com.termux.ui.data.SettingsPage.ADVANCED);}catch(Exception e){throw new RuntimeException(e);}
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            onView(withText(R.string.ui_keep_screen_on)).perform(click());onView(withText(R.string.settings_tab_on)).perform(click());InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertTrue(TermuxAppSharedPreferences.build(app,false).shouldKeepScreenOn());scenario.onActivity(a->assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0));
            scenario.recreate();scenario.onActivity(a->assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0));
            onView(withText(R.string.ui_keep_screen_on)).perform(click());onView(withText(R.string.settings_tab_off)).perform(click());InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            assertFalse(TermuxAppSharedPreferences.build(app,false).shouldKeepScreenOn());scenario.onActivity(a->assertEquals(0,a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
        }finally{UiScreenOn.setEnabled(app,original);InstrumentationRegistry.getInstrumentation().waitForIdleSync();}
    }
}
