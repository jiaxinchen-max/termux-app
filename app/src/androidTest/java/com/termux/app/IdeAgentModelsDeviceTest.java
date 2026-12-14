package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.*;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.ide.agent.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.isPlatformPopup;
import static androidx.test.espresso.action.ViewActions.*;

@RunWith(AndroidJUnit4.class)
public class IdeAgentModelsDeviceTest {
    @org.junit.Rule public final IdeAgentUiStateRule uiState=new IdeAgentUiStateRule();
    static final String KEY="model-discovery-fixture-only";
    final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test(timeout=90000) public void nativeHttpModelsHandleAuthErrorsRedirectAndCancellation()throws Exception {
        try(Server server=new Server()){
            assertEquals(Arrays.asList("fixture/chat-a","fixture/chat-b"),new IdeAgentModelDiscovery(app,server.url(),KEY).fetch());
            server.check();assertEquals("GET /v1/models HTTP/1.1",server.requestLine);assertEquals("Bearer "+KEY,server.auth);
            server.status=401;server.body="{\"error\":\""+KEY+"\"}";
            try{new IdeAgentModelDiscovery(app,server.url(),KEY).fetch();fail();}catch(IOException failure){assertTrue(failure.getMessage().contains("401"));assertFalse(failure.getMessage().contains(KEY));}
            server.status=302;server.body="";
            try(Server other=new Server()){
                server.location=other.url()+"/models";int before=server.requests.get();
                try{new IdeAgentModelDiscovery(app,server.url(),KEY).fetch();fail();}catch(IOException failure){assertTrue(failure.getMessage().contains("302"));}
                assertEquals(before+1,server.requests.get());assertEquals(0,other.requests.get());
            }
            server.status=200;server.location=null;server.body="not json";
            try{new IdeAgentModelDiscovery(app,server.url(),KEY).fetch();fail();}catch(IOException expected){assertFalse(expected.getMessage().contains(KEY));}
            server.delay=true;int before=server.requests.get();IdeAgentModelDiscovery request=new IdeAgentModelDiscovery(app,server.url(),KEY);
            ExecutorService worker=Executors.newSingleThreadExecutor();Future<?> result=worker.submit(()->{try{request.fetch();throw new AssertionError("Cancellation returned models");}catch(InterruptedException expected){}catch(Exception failure){throw new RuntimeException(failure);}});
            try{long end=SystemClock.uptimeMillis()+5000;while(server.requests.get()==before&&SystemClock.uptimeMillis()<end)SystemClock.sleep(20);assertTrue(server.requests.get()>before);request.close();result.get(10,TimeUnit.SECONDS);}
            finally{request.close();worker.shutdownNow();assertTrue(worker.awaitTermination(10,TimeUnit.SECONDS));}
            server.check();
        }
    }
    @Test(timeout=120000) public void settingsAutomaticallyFetchAndSelectWithoutPreexistingModel()throws Exception {
        File config=new File(app.getNoBackupFilesDir(),"ide-agent-settings.json");Files.deleteIfExists(config.toPath());UiAgent.setEnabled(app,false);
        try(Server server=new Server();Server changed=new Server();ActivityScenario<LocalGamesActivity> scenario=ActivityScenario.launch(new Intent(app,LocalGamesActivity.class).putExtra(UiNavigation.EXTRA_DESTINATION,R.id.local_games_navigation_settings))){
            scenario.onActivity(a->{a.findViewById(R.id.local_games_navigation_settings).performClick();try{Method open=LocalGamesActivity.class.getDeclaredMethod("openSettingsPage",com.termux.ui.data.SettingsPage.class);open.setAccessible(true);open.invoke(a,com.termux.ui.data.SettingsPage.ROOT);}catch(Exception e){throw new RuntimeException(e);}});
            onView(withText(R.string.ide_agent)).perform(click());
            onView(withText(R.string.ui_agent_connections)).perform(click());
            onView(withText(R.string.ui_agent_add_connection)).perform(click());
            onView(withId(R.id.ui_agent_connection_name)).check((view,error)->{if(error!=null)throw error;assertEquals(255,android.graphics.Color.alpha(((android.graphics.drawable.GradientDrawable)view.getRootView().getBackground()).getColor().getDefaultColor()));});
            onView(withId(R.id.ui_agent_connection_name)).perform(replaceText("Fixture"));
            onView(withId(R.id.ide_agent_url_input)).perform(replaceText(server.url()));
            onView(withId(R.id.ide_agent_key_input)).perform(replaceText(KEY));
            onView(withId(R.id.ide_agent_model_input)).perform(click());
            long deadline=SystemClock.uptimeMillis()+15000;boolean found=false;
            while(SystemClock.uptimeMillis()<deadline){try{onView(withId(R.id.ide_agent_models_status)).check(matches(withText(app.getString(R.string.ide_agent_models_found,2))));found=true;break;}catch(AssertionError waiting){SystemClock.sleep(100);}}
            assertTrue("Auto-discovery did not return fixture models",found);assertFalse("Lookup must not save config",config.exists());assertEquals(1,server.requests.get());server.check();
            onView(withId(R.id.ide_agent_model_input)).perform(click());
            onView(withText("fixture/chat-b")).inRoot(isPlatformPopup()).perform(click());
            onView(withId(R.id.ui_agent_connection_name)).check(matches(withText("Fixture")));
            onView(withId(R.id.ide_agent_model_input)).check(matches(withText("fixture/chat-b")));
            onView(withId(R.id.ide_agent_model_input)).perform(closeSoftKeyboard());
            onView(withId(android.R.id.button1)).perform(click());
            if(!IdeAgentSettings.load(app).configured())onView(withId(R.id.ide_agent_models_status)).check((view,error)->{if(error!=null)throw error;fail("Save failed: "+((TextView)view).getText());});
            IdeAgentSettings selected=IdeAgentSettings.load(app);assertEquals("fixture/chat-b",selected.model);assertEquals(KEY,selected.apiKey);assertTrue(selected.models.contains("fixture/chat-a"));
            onView(withContentDescription(R.string.ui_agent_edit_connection)).perform(click());
            onView(withId(R.id.ide_agent_url_input)).perform(replaceText(changed.url()));
            onView(withId(R.id.ide_agent_url_input)).perform(closeSoftKeyboard());
            onView(withId(R.id.ide_agent_fetch_models)).perform(click());
            onView(withId(R.id.ide_agent_models_status)).check(matches(withText(R.string.ide_agent_models_key_required)));
            onView(withText(android.R.string.ok)).perform(click());
            SystemClock.sleep(500);assertEquals("Saved credential leaked to new service",0,changed.requests.get());assertEquals(server.url(),IdeAgentSettings.load(app).baseUrl);
            onView(withText(android.R.string.cancel)).perform(click());
        }
    }
    static final class Server implements AutoCloseable {
        final ServerSocket socket=new ServerSocket(0,8,InetAddress.getByName("127.0.0.1"));final Set<Socket> active=Collections.synchronizedSet(new HashSet<>());
        final AtomicInteger requests=new AtomicInteger();volatile boolean closed,delay;volatile Throwable failure;volatile int status=200;volatile String location,auth,requestLine;
        volatile String body="{\"data\":[{\"id\":\"fixture/chat-a\"},{\"id\":\"fixture/chat-b\"},{\"id\":\"fixture/chat-a\"}]}";
        Server()throws Exception{Thread thread=new Thread(()->{while(!closed)try{Socket client=socket.accept();active.add(client);Thread t=new Thread(()->respond(client),"fixture-model-list-client");t.setDaemon(true);t.start();}catch(Exception e){if(!closed)failure=e;}},"fixture-model-list");thread.setDaemon(true);thread.start();}
        String url(){return "http://127.0.0.1:"+socket.getLocalPort()+"/v1";}
        void respond(Socket client){try(Socket c=client){c.setSoTimeout(10000);BufferedReader in=new BufferedReader(new InputStreamReader(c.getInputStream(),StandardCharsets.UTF_8));requestLine=in.readLine();for(String line;(line=in.readLine())!=null&&!line.isEmpty();)if(line.toLowerCase(Locale.ROOT).startsWith("authorization:"))auth=line.substring(14).trim();requests.incrementAndGet();
            if(delay){while(!closed&&c.getInputStream().read()!=-1){}return;}
            byte[] data=body.getBytes(StandardCharsets.UTF_8);String headers="HTTP/1.1 "+status+" Fixture\r\nContent-Type: application/json\r\nContent-Length: "+data.length+"\r\nConnection: close\r\n"+(location==null?"":"Location: "+location+"\r\n")+"\r\n";
            c.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));c.getOutputStream().write(data);c.getOutputStream().flush();
        }catch(Exception e){if(!closed&&!(e instanceof SocketException))failure=e;}finally{active.remove(client);}}
        void check(){if(failure!=null)throw new AssertionError("Model-list fixture failed",failure);}
        @Override public void close()throws Exception{closed=true;socket.close();for(Socket client:new ArrayList<>(active))client.close();}
    }
}
