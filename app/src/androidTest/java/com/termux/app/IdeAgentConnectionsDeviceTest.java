package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.*;
import com.termux.ui.ide.agent.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;

@RunWith(AndroidJUnit4.class)
public class IdeAgentConnectionsDeviceTest {
    @Rule public final IdeAgentUiStateRule state=new IdeAgentUiStateRule();
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test public void legacyMigrationCrudEncryptionAndStaleSave()throws Exception {
        File base=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-connections-").toFile();
        Context isolated=new ContextWrapper(app){@Override public File getNoBackupFilesDir(){return base;}};
        try{
            String secretA="fixture-a-"+UUID.randomUUID(),secretB="fixture-b-"+UUID.randomUUID();
            new IdeAgentSettings("https://example.invalid/v1","a",secretA,123).withChoices(Arrays.asList("a","a2"),Collections.singletonList("read")).save(isolated);
            File config=new File(base,"ide-agent-settings.json");JSONObject old=new JSONObject(new String(Files.readAllBytes(config.toPath()),StandardCharsets.UTF_8));
            for(String name:Arrays.asList("connectionId","connectionName","connectionsVersion","connections"))old.remove(name);
            Files.write(config.toPath(),old.toString().getBytes(StandardCharsets.UTF_8));byte[] legacy=Files.readAllBytes(config.toPath());
            IdeAgentConnections migrated=IdeAgentConnections.load(isolated);assertEquals("legacy",migrated.activeId);assertEquals(secretA,migrated.active().apiKey);assertArrayEquals(legacy,Files.readAllBytes(config.toPath()));
            String id=IdeAgentConnections.put(isolated,null,"Second",new IdeAgentSettings("https://example.invalid/v1","b",secretB,0).withReasoning("high","qwen"));
            assertEquals(2,IdeAgentConnections.load(isolated).entries.size());assertEquals("a",IdeAgentSettings.load(isolated).model);
            IdeAgentSettings stale=IdeAgentSettings.load(isolated);IdeAgentConnections.select(isolated,id);
            IdeAgentSettings active=IdeAgentSettings.load(isolated);assertEquals(secretB,active.apiKey);assertEquals("b",active.model);assertEquals("qwen",active.reasoningFormat);assertEquals(0,active.maxTokens);
            try{stale.withModel("a2").save(isolated);fail("Stale profile overwrote active connection");}catch(IOException expected){}
            IdeAgentConnections.put(isolated,"legacy","Renamed",stale);assertEquals(id,IdeAgentConnections.load(isolated).activeId);
            String encrypted=new String(Files.readAllBytes(config.toPath()),StandardCharsets.UTF_8);assertFalse(encrypted.contains(secretA));assertFalse(encrypted.contains(secretB));
            IdeAgentConnections.remove(isolated,id);active=IdeAgentSettings.load(isolated);assertEquals("legacy",active.connectionId);assertEquals(secretA,active.apiKey);assertEquals(123,active.maxTokens);assertEquals("Renamed",IdeAgentConnections.load(isolated).find("legacy").name);
            IdeAgentConnections.remove(isolated,"legacy");assertFalse(IdeAgentSettings.load(isolated).configured());assertTrue(IdeAgentConnections.load(isolated).entries.isEmpty());
        }finally{IdeAgentMemoryDeviceTest.remove(base.toPath());}
    }
    @Test(timeout=90000) public void settingsIsTheConnectionEntryAndSwitchRoutesTheRealSdk()throws Exception {
        UiAgent.setEnabled(app,false);
        File base=Files.createTempDirectory(app.getFilesDir().toPath(),"agent-connection-route-").toFile();File config=new File(app.getNoBackupFilesDir(),"ide-agent-settings.json");Files.deleteIfExists(config.toPath());
        IdeAgentClient first=null,second=null;
        try(IdeAgentMemoryDeviceTest.Model a=new IdeAgentMemoryDeviceTest.Model();IdeAgentMemoryDeviceTest.Model b=new IdeAgentMemoryDeviceTest.Model()){
            a.reply=request->{assertEquals("route-a",request.getString("model"));return IdeAgentMemoryDeviceTest.answer("SERVICE_A_OK");};
            b.reply=request->{assertEquals("route-b",request.getString("model"));return IdeAgentMemoryDeviceTest.answer("SERVICE_B_OK");};
            String idA=IdeAgentConnections.put(app,null,"Service A",new IdeAgentSettings(a.url(),"route-a","fixture-a",0).withChoices(Collections.singletonList("route-a"),Collections.emptyList()).withMode("plan"));
            String idB=IdeAgentConnections.put(app,null,"Service B",new IdeAgentSettings(b.url(),"route-b","fixture-b",0).withChoices(Collections.singletonList("route-b"),Collections.emptyList()).withMode("plan"));
            first=new IdeAgentClient(app,base,false,null,new File(base,"private"));first.prompt("ROUTE_A");await(first,"SERVICE_A_OK");
            try(ActivityScenario<LocalGamesActivity> settings=ActivityScenario.launch(new Intent(app,LocalGamesActivity.class).putExtra(UiNavigation.EXTRA_DESTINATION,R.id.local_games_navigation_settings))){
                onView(withText(R.string.ide_agent)).perform(click());
                onView(withText(R.string.ui_agent_connections)).perform(click());
                onView(withContentDescription(app.getString(R.string.ui_agent_use_connection,"Service B"))).perform(click());
                onView(withText(android.R.string.ok)).perform(click());
                assertEquals(idB,IdeAgentConnections.load(app).activeId);assertTrue(first.closed());
                onView(withContentDescription(app.getString(R.string.ui_agent_use_connection,"Service B"))).check(matches(isChecked()));
                assertEquals(2,IdeAgentConnections.load(app).entries.size());assertNotEquals(idA,idB);
            }
            second=new IdeAgentClient(app,base,false,null,new File(base,"private"));second.prompt("ROUTE_B");await(second,"SERVICE_B_OK");
            assertEquals(1,a.requests.get());assertEquals(1,b.requests.get());assertTrue(second.transcript().contains("SERVICE_A_OK"));a.check();b.check();
        }finally{if(first!=null){first.close();assertTrue(first.awaitClosed(10000));}if(second!=null){second.close();assertTrue(second.awaitClosed(10000));}IdeAgentMemoryDeviceTest.remove(base.toPath());}
    }
    private void await(IdeAgentClient client,String marker)throws Exception{long end=SystemClock.uptimeMillis()+30000;while(client.running&&SystemClock.uptimeMillis()<end)SystemClock.sleep(50);assertFalse(client.status,client.running);assertTrue(client.transcript(),client.transcript().contains(marker));}
}
