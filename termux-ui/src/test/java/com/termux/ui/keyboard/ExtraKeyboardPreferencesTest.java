package com.termux.ui.keyboard;

import android.content.*;
import com.termux.ui.ide.IdeEditorSettings;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.lang.reflect.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class ExtraKeyboardPreferencesTest {
    private Context context;
    @Before public void setup(){context=RuntimeEnvironment.getApplication();}
    private SharedPreferences legacy(){return context.getSharedPreferences("termux_ide_editor",0);}
    private SharedPreferences shared(){return ExtraKeyboardPreferences.preferences(context);}
    @Test public void upgradePreservesNamedSchemeVisibilityAndPages()throws Exception{
        ExtraKeyboardSchemes schemes=new ExtraKeyboardSchemes("[['TAB']]",null);
        schemes.saveAs("Custom","[[['a']],[['b']]]");
        legacy().edit().putBoolean("extraKeys",false).putString("extraKeysLayout",schemes.standardLayout())
            .putString("extraKeySchemes",schemes.encode()).putInt("keyboardPage",1).putString("keyboardPageScheme",schemes.activeId())
            .putInt("agentKeyboardPage",1).putString("agentKeyboardPageScheme",schemes.activeId()).putInt("fontSize",21).commit();
        ExtraKeyboardPreferences state=ExtraKeyboardPreferences.load(context);
        assertFalse(state.visible);
        assertEquals("[[['a']],[['b']]]",state.keySchemes().layout(context));
        for(String host:new String[]{ExtraKeyboardPreferences.EDITOR,ExtraKeyboardPreferences.GLOBAL_AGENT,ExtraKeyboardPreferences.IDE_AGENT})assertEquals(1,state.page(context,host,schemes.activeId(),2));
        assertEquals(21,IdeEditorSettings.load(context).fontSize);assertTrue(legacy().contains("extraKeysLayout"));
        legacy().edit().putBoolean("extraKeys",true).commit();assertFalse(ExtraKeyboardPreferences.load(context).visible);
        state.save(context,state.keySchemes(),true);assertTrue(ExtraKeyboardPreferences.load(context).visible);assertFalse(shared().contains("applied"));
    }
    @Test public void existingSharedValuesWinAndSavingStaleEditorSettingsNeverWritesKeyboard()throws Exception{
        IdeEditorSettings stale=IdeEditorSettings.load(context);
        legacy().edit().putString("extraKeysLayout","[['old']]").commit();
        shared().edit().putString("extraKeysLayout","[['new']]").putBoolean("extraKeys",false).commit();
        ExtraKeyboardPreferences state=ExtraKeyboardPreferences.load(context);assertEquals("[['new']]",state.layout);
        state.save(context,new ExtraKeyboardSchemes("[['latest']]",null),true);
        stale.fontSize=19;stale.save(context);
        assertEquals("[['latest']]",ExtraKeyboardPreferences.load(context).keySchemes().layout(context));
        assertTrue(ExtraKeyboardPreferences.load(context).visible);assertEquals(19,IdeEditorSettings.load(context).fontSize);
    }
    @Test public void hostPagesAreIsolatedClampedAndOnlyRestoredForTheirScheme(){
        ExtraKeyboardPreferences state=ExtraKeyboardPreferences.load(context);
        ExtraKeyboardPreferences.savePage(context,ExtraKeyboardPreferences.GLOBAL_AGENT,"custom",4);
        ExtraKeyboardPreferences.savePage(context,ExtraKeyboardPreferences.IDE_AGENT,"custom",1);
        assertEquals(2,state.page(context,ExtraKeyboardPreferences.GLOBAL_AGENT,"custom",3));
        assertEquals(1,state.page(context,ExtraKeyboardPreferences.IDE_AGENT,"custom",3));
        assertEquals(0,state.page(context,ExtraKeyboardPreferences.EDITOR,"custom",3));
        assertEquals(0,state.page(context,ExtraKeyboardPreferences.GLOBAL_AGENT,"other",3));
    }
    @Test public void corruptFieldsFallBackWithoutDiscardingValidFields()throws Exception{
        shared().edit().putString("extraKeys","bad type").putInt("extraKeysLayout",42)
            .putString("extraKeySchemes","{active:'custom:Saved',coding:'[[',custom:{Saved:\"[['s']]\"}}")
            .putBoolean("applied",true).commit();
        ExtraKeyboardPreferences state=ExtraKeyboardPreferences.load(context);
        assertTrue(state.visible);assertEquals("[['s']]",state.keySchemes().layout(context));
    }
    @Test public void failedMigrationDoesNotCompleteAndRetriesWithoutLosingLegacyConfiguration(){
        legacy().edit().putBoolean("extraKeys",false).putString("extraKeysLayout","[['x']]").commit();
        AtomicBoolean fail=new AtomicBoolean(true);
        SharedPreferences real=shared();
        SharedPreferences proxy=(SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.class},(p,m,args)->{
            if(!m.getName().equals("edit"))return m.invoke(real,args);
            SharedPreferences.Editor editor=real.edit();
            return Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.Editor.class},(ep,em,ea)->{
                if(em.getName().equals("commit")&&fail.getAndSet(false))return false;
                Object result=em.invoke(editor,ea);return result==editor?ep:result;
            });
        });
        Context wrapped=new ContextWrapper(context){@Override public SharedPreferences getSharedPreferences(String name,int mode){return ExtraKeyboardPreferences.PREFERENCES.equals(name)?proxy:super.getSharedPreferences(name,mode);}};
        ExtraKeyboardPreferences first=ExtraKeyboardPreferences.load(wrapped);assertFalse(first.visible);assertEquals("[['x']]",first.layout);
        assertFalse(real.contains("schemaVersion"));
        assertEquals("[['x']]",ExtraKeyboardPreferences.load(wrapped).layout);assertEquals(1,real.getInt("schemaVersion",0));
    }
    @Test public void failedSaveRestoresPreviousSharedSettings(){
        ExtraKeyboardPreferences.load(context);
        SharedPreferences real=shared();java.util.Map<String,?> before=real.getAll();
        AtomicBoolean fail=new AtomicBoolean(true);
        SharedPreferences proxy=(SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.class},(p,m,args)->{
            if(!m.getName().equals("edit"))return m.invoke(real,args);
            SharedPreferences.Editor editor=real.edit();
            return Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.Editor.class},(ep,em,ea)->{
                Object result=em.invoke(editor,ea);
                if(em.getName().equals("commit")&&fail.getAndSet(false))return false;
                return result==editor?ep:result;
            });
        });
        Context wrapped=new ContextWrapper(context){@Override public SharedPreferences getSharedPreferences(String name,int mode){return ExtraKeyboardPreferences.PREFERENCES.equals(name)?proxy:super.getSharedPreferences(name,mode);}};
        try{ExtraKeyboardPreferences.load(wrapped).save(wrapped,new ExtraKeyboardSchemes("[['changed']]",null),false);fail("Save failure was not reported");}
        catch(IllegalStateException expected){}
        assertEquals(before,real.getAll());assertFalse(real.contains("applied"));
    }
    @Test public void terminalActionsAndPopupsAreStructurallySupportedButExecutableFieldsAreRejected()throws Exception{
        assertEquals(2,ExtraKeyboardLayouts.pages("[[['DRAWER','FN',{key:'KEYBOARD',popup:'SCROLL'}]],[['CTRL','c']]]").size());
        for(String invalid:new String[]{"[[{key:'a',run:'shell'}]]","[[]]","[[{key:'a',popup:{key:'b',popup:'c'}}]]"}){
            try{ExtraKeyboardLayouts.pages(invalid);fail(invalid);}catch(org.json.JSONException expected){}
        }
    }
}
