package com.termux.app;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.rules.ExternalResource;
import java.io.File;
import java.nio.file.Files;
import java.util.*;

/** Runs outside JUnit's timed test thread, so ActivityScenario timeouts cannot skip recovery. */
public final class IdeAgentUiStateRule extends ExternalResource {
    public static void attach(android.app.Activity activity,com.termux.ui.ide.agent.IdeAgentClient client)throws Exception {
        java.lang.reflect.Field field=com.termux.ui.activity.IdeActivity.class.getDeclaredField("session");field.setAccessible(true);
        com.termux.ui.ide.IdeEditorSession session=(com.termux.ui.ide.IdeEditorSession)field.get(activity);
        if(session.agents!=null)session.agents.close();
        session.agents=new com.termux.ui.ide.agent.IdeAgentWorkspace(activity,client.project);session.agents.attach(client);
    }
    private Context app;
    private File config,backup;
    private boolean existed;
    private final Set<String> absentPreferences=new HashSet<>();
    private final Map<String,Map<String,?>> preferences=new LinkedHashMap<>();
    public IdeAgentUiStateRule(){}
    IdeAgentUiStateRule(Context context){app=context;}
    @Override protected void before()throws Throwable {
        if(app==null)app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        config=new File(app.getNoBackupFilesDir(),"ide-agent-settings.json");existed=config.exists();
        // Only encrypted settings are copied. A process-level failure leaves a durable recovery file.
        backup=new File(app.getNoBackupFilesDir(),"ide-agent-ui-recovery-"+UUID.randomUUID()+".json");
        Files.write(backup.toPath(),existed?Files.readAllBytes(config.toPath()):new byte[0]);
        for(String name:Arrays.asList("termux_ide","termux_ide_recent_projects","local_games_settings","termux_ide_editor","games_x11_session_preferences","termux_ui_agent","termux_extra_keyboard","com.termux_preferences","termux_app_experience")){
            if(!new File(app.getApplicationInfo().dataDir,"shared_prefs/"+name+".xml").isFile())absentPreferences.add(name);
            preferences.put(name,new HashMap<>(app.getSharedPreferences(name,0).getAll()));
        }
    }
    @Override protected void after(){
        try {
            if(existed)Files.write(config.toPath(),Files.readAllBytes(backup.toPath()));else Files.deleteIfExists(config.toPath());
            for(Map.Entry<String,Map<String,?>> group:preferences.entrySet()){
                SharedPreferences.Editor edit=app.getSharedPreferences(group.getKey(),0).edit().clear();
                for(Map.Entry<String,?> entry:group.getValue().entrySet()){
                    String key=entry.getKey();Object value=entry.getValue();
                    if(value instanceof String)edit.putString(key,(String)value);else if(value instanceof Boolean)edit.putBoolean(key,(Boolean)value);
                    else if(value instanceof Integer)edit.putInt(key,(Integer)value);else if(value instanceof Long)edit.putLong(key,(Long)value);
                    else if(value instanceof Float)edit.putFloat(key,(Float)value);else if(value instanceof Set)edit.putStringSet(key,(Set<String>)value);
                }
                if(!edit.commit())throw new java.io.IOException("Could not restore Agent UI preferences");
            }
            if(android.os.Build.VERSION.SDK_INT>=24)for(String name:absentPreferences)app.deleteSharedPreferences(name);
            Files.delete(backup.toPath());
        }catch(Exception error){throw new AssertionError("Agent UI state recovery failed; encrypted recovery file retained",error);}
    }
}
