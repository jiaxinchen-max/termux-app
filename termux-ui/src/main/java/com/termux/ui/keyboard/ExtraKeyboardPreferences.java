package com.termux.ui.keyboard;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;
import org.json.JSONException;

/** App-wide extra keyboard state shared by every input host. */
public final class ExtraKeyboardPreferences {
    public static final String PREFERENCES = "termux_extra_keyboard";
    public static final String EDITOR="editor", GLOBAL_AGENT="global_agent", IDE_AGENT="ide_agent", TERMINAL="terminal";
    private static final String LEGACY="termux_ide_editor";
    public final boolean visible;
    public final String layout;
    private final String schemes;

    private ExtraKeyboardPreferences(Map<String,?> values) {
        visible=bool(values,"extraKeys",true);
        Object candidate=values.get("extraKeysLayout");
        String text=candidate instanceof String?(String)candidate:ExtraKeyboardLayouts.DEFAULT;
        if(ExtraKeyboardLayouts.LEGACY_DEFAULT.equals(text))text=ExtraKeyboardLayouts.DEFAULT;
        try{ExtraKeyboardLayouts.pages(text);}catch(JSONException invalid){text=ExtraKeyboardLayouts.DEFAULT;}
        layout=text;
        Object encoded=values.get("extraKeySchemes");schemes=encoded instanceof String?(String)encoded:null;
    }
    public static ExtraKeyboardPreferences load(Context context) {
        SharedPreferences target=preferences(context);
        synchronized(ExtraKeyboardPreferences.class){
            Map<String,?> current=target.getAll();
            if(!Integer.valueOf(1).equals(current.get("schemaVersion"))){
                Map<String,?> legacy=context.getSharedPreferences(LEGACY,0).getAll();
                SharedPreferences.Editor edit=target.edit();
                for(String key:new String[]{"extraKeys","extraKeysLayout","extraKeySchemes"}){
                    Object value=current.containsKey(key)?current.get(key):legacy.get(key);
                    if(!current.containsKey(key)){
                        if(value instanceof Boolean&&key.equals("extraKeys"))edit.putBoolean(key,(Boolean)value);
                        else if(value instanceof String&&!key.equals("extraKeys"))edit.putString(key,(String)value);
                    }
                }
                migratePage(edit,current,legacy,EDITOR,"keyboardPage","keyboardPageScheme");
                migratePage(edit,current,legacy,GLOBAL_AGENT,"agentKeyboardPage","agentKeyboardPageScheme");
                migratePage(edit,current,legacy,IDE_AGENT,"agentKeyboardPage","agentKeyboardPageScheme");
                // commit failure leaves migration retryable. The old file remains intact for rollback.
                if(!edit.putInt("schemaVersion",1).commit()){
                    target.edit().remove("schemaVersion").commit();
                    java.util.Map<String,Object> fallback=new java.util.HashMap<>(legacy);fallback.putAll(current);
                    return new ExtraKeyboardPreferences(fallback);
                }
            }
            return new ExtraKeyboardPreferences(target.getAll());
        }
    }
    private static void migratePage(SharedPreferences.Editor edit,Map<String,?> current,Map<String,?> old,String host,String page,String scheme){
        if(!current.containsKey(host+".page")&&old.get(page) instanceof Integer)edit.putInt(host+".page",(Integer)old.get(page));
        if(!current.containsKey(host+".scheme")&&old.get(scheme) instanceof String)edit.putString(host+".scheme",(String)old.get(scheme));
    }
    public static SharedPreferences preferences(Context context){return context.getSharedPreferences(PREFERENCES,Context.MODE_PRIVATE);}
    public ExtraKeyboardSchemes keySchemes(){return new ExtraKeyboardSchemes(layout,schemes);}
    public void save(Context context,ExtraKeyboardSchemes value,boolean visible){
        SharedPreferences preferences=preferences(context);
        Map<String,?> before=preferences.getAll();
        if(!preferences.edit().putString("extraKeysLayout",value.standardLayout()).putString("extraKeySchemes",value.encode())
            .putBoolean("extraKeys",visible).commit()){
            // Android may update memory even when disk commit fails. Restore the affected keys too.
            SharedPreferences.Editor rollback=preferences.edit();
            for(String key:new String[]{"extraKeysLayout","extraKeySchemes","extraKeys"}){
                Object old=before.get(key);
                if(old instanceof String)rollback.putString(key,(String)old);
                else if(old instanceof Boolean)rollback.putBoolean(key,(Boolean)old);
                else rollback.remove(key);
            }
            rollback.commit();
            throw new IllegalStateException("Could not save extra keyboard settings");
        }
    }
    public static void setVisible(Context context,boolean visible){
        preferences(context).edit().putBoolean("extraKeys",visible).apply();
    }
    public int page(Context context,String host,String scheme,int count){
        Map<String,?> values=preferences(context).getAll();Object page=values.get(host+".page");
        return scheme.equals(values.get(host+".scheme"))&&page instanceof Integer?Math.max(0,Math.min(Math.max(0,count-1),(Integer)page)):0;
    }
    public static void savePage(Context context,String host,String scheme,int page){
        preferences(context).edit().putString(host+".scheme",scheme).putInt(host+".page",Math.max(0,page)).apply();
    }
    public static boolean isConfigurationKey(String key){return key==null||key.equals("extraKeys")||key.equals("extraKeysLayout")||key.equals("extraKeySchemes");}
    public String configurationKey(){return visible+":"+layout+":"+schemes;}
    private static boolean bool(Map<String,?> values,String key,boolean fallback){Object v=values.get(key);return v instanceof Boolean?(Boolean)v:fallback;}
}
