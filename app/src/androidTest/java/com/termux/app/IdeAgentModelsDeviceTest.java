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
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static androidx.test.espresso.matcher.RootMatchers.isPlatformPopup;
import static androidx.test.espresso.action.ViewActions.click;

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
        File config=new File(app.getNoBackupFilesDir(),"ide-agent-settings.json");byte[] saved=config.exists()?Files.readAllBytes(config.toPath()):null;
        SharedPreferences prefs=app.getSharedPreferences("termux_ide",0);Map<String,?> previous=new HashMap<>(prefs.getAll());boolean enabled=IdePreference.isEnabled(app);
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentModels-"+UUID.randomUUID());assertTrue(project.mkdirs());workspace.markCreated(project);
        IdeAgentStore store=new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project);
        try(Server server=new Server();Server changed=new Server()){
            Files.deleteIfExists(config.toPath());IdePreference.setEnabled(app,true);prefs.edit().putString("workspace_shortcuts","FILES,AGENT").apply();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                AtomicBoolean opened=new AtomicBoolean();long deadline=SystemClock.uptimeMillis()+10000;
                while(!opened.get()&&SystemClock.uptimeMillis()<deadline){scenario.onActivity(a->{View v=description(a.getWindow().getDecorView(),"Agent");if(v!=null){v.performClick();opened.set(true);}});SystemClock.sleep(100);}assertTrue(opened.get());
                scenario.onActivity(a->{a.findViewById(R.id.ide_agent_model).performClick();AlertDialog d=dialog(a);
                    ((EditText)d.findViewById(R.id.ide_agent_url_input)).setText(server.url());((EditText)d.findViewById(R.id.ide_agent_key_input)).setText(KEY);
                    d.findViewById(R.id.ide_agent_model_input).requestFocus();});
                AtomicBoolean found=new AtomicBoolean();deadline=SystemClock.uptimeMillis()+15000;
                while(!found.get()&&SystemClock.uptimeMillis()<deadline){scenario.onActivity(a->{AlertDialog d=dialog(a);TextView state=d.findViewById(R.id.ide_agent_models_status);if(app.getString(R.string.ide_agent_models_found,2).contentEquals(state.getText()))found.set(true);});SystemClock.sleep(100);}assertTrue("Auto-discovery did not return fixture models",found.get());
                assertFalse("Lookup must not save config",config.exists());assertEquals(1,server.requests.get());server.check();
                scenario.onActivity(a->{View input=dialog(a).findViewById(R.id.ide_agent_model_input);input.requestFocus();input.performClick();});SystemClock.sleep(600);
                android.graphics.Bitmap shot=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();try(OutputStream output=new FileOutputStream(new File(app.getExternalFilesDir(null),"ide-agent-model-dropdown.png"))){shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output);}finally{shot.recycle();}
                scenario.onActivity(a->assertTrue("Model dropdown must be visible with an empty model field",((AutoCompleteTextView)dialog(a).findViewById(R.id.ide_agent_model_input)).isPopupShowing()));
                onView(withText("fixture/chat-b")).inRoot(isPlatformPopup()).perform(click());
                scenario.onActivity(a->dialog(a).getButton(AlertDialog.BUTTON_POSITIVE).performClick());
                IdeAgentSettings selected=IdeAgentSettings.load(app);assertEquals("fixture/chat-b",selected.model);assertEquals(KEY,selected.apiKey);assertTrue(selected.models.contains("fixture/chat-a"));
                scenario.onActivity(a->{openSettings(a);AlertDialog d=dialog(a);((EditText)d.findViewById(R.id.ide_agent_url_input)).setText(changed.url());d.findViewById(R.id.ide_agent_fetch_models).performClick();
                    assertEquals(app.getString(R.string.ide_agent_models_key_required),((TextView)d.findViewById(R.id.ide_agent_models_status)).getText().toString());
                    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();});
                SystemClock.sleep(500);assertEquals("Saved credential leaked to new service",0,changed.requests.get());assertEquals(server.url(),IdeAgentSettings.load(app).baseUrl);
                scenario.onActivity(a->dialog(a).getButton(AlertDialog.BUTTON_NEGATIVE).performClick());
            }
        }finally{
            if(saved==null)Files.deleteIfExists(config.toPath());else Files.write(config.toPath(),saved);
            IdePreference.setEnabled(app,enabled);SharedPreferences.Editor edit=prefs.edit().clear();for(Map.Entry<String,?> e:previous.entrySet()){Object v=e.getValue();String k=e.getKey();if(v instanceof String)edit.putString(k,(String)v);else if(v instanceof Boolean)edit.putBoolean(k,(Boolean)v);else if(v instanceof Integer)edit.putInt(k,(Integer)v);else if(v instanceof Long)edit.putLong(k,(Long)v);else if(v instanceof Float)edit.putFloat(k,(Float)v);else if(v instanceof Set)edit.putStringSet(k,(Set<String>)v);}edit.commit();
            workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(store.projectDirectory.toPath());
        }
    }
    static AlertDialog dialog(Object a){try{Field f=IdeActivity.class.getDeclaredField("settingsDialog");f.setAccessible(true);return (AlertDialog)f.get(a);}catch(Exception e){throw new RuntimeException(e);}}
    static void openSettings(Object a){try{Method m=IdeActivity.class.getDeclaredMethod("showAgentSettings");m.setAccessible(true);m.invoke(a);}catch(Exception e){throw new RuntimeException(e);}}
    static View description(View view,String value){if(view.getContentDescription()!=null&&value.contentEquals(view.getContentDescription()))return view;if(view instanceof ViewGroup){ViewGroup g=(ViewGroup)view;for(int i=0;i<g.getChildCount();i++){View v=description(g.getChildAt(i),value);if(v!=null)return v;}}return null;}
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
