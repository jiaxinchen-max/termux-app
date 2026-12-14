package com.termux.app.terminal.io;

import android.app.Application;
import android.view.*;
import android.widget.*;
import androidx.viewpager.widget.ViewPager;
import com.termux.app.TermuxActivity;
import com.termux.shared.termux.settings.properties.TermuxAppSharedProperties;
import com.termux.ui.keyboard.*;
import com.termux.view.TerminalView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28,application=Application.class,shadows=TerminalToolbarSharedKeyboardTest.TerminalShadow.class)
public class TerminalToolbarSharedKeyboardTest {
    @org.robolectric.annotation.Implements(TerminalView.class)
    public static class TerminalShadow extends org.robolectric.shadows.ShadowView {
        final StringBuilder input=new StringBuilder();
        @org.robolectric.annotation.Implementation protected void inputCodePoint(int source,int point,boolean ctrl,boolean alt){input.appendCodePoint(point);}
    }
    public static class Host extends TermuxActivity {
        TermuxTerminalExtraKeys keys;
        ViewPager pager;
        TerminalView terminal;
        int propertiesReads;
        String input(){return ((TerminalShadow)org.robolectric.shadow.api.Shadow.extract(terminal)).input.toString();}
        @Override public TermuxAppSharedProperties getProperties(){propertiesReads++;return TermuxAppSharedProperties.init(this);}
        @Override public TermuxTerminalExtraKeys getTermuxTerminalExtraKeys(){
            if(keys==null){terminal=new TerminalView(this,null);keys=new TermuxTerminalExtraKeys(this,terminal,null,null);}
            return keys;
        }
        @Override public TerminalView getTerminalView(){if(terminal==null)getTermuxTerminalExtraKeys();return terminal;}
        @Override public ViewPager getTerminalToolbarViewPager(){if(pager==null)pager=new ViewPager(this);return pager;}
        @Override public float getTerminalToolbarDefaultHeight(){return 36;}
    }
    @Test public void sharedPagesAreAvailableBeforeConfirmationAndKeepTheTextInputDraft()throws Exception{
        Host host=Robolectric.buildActivity(Host.class).get();host.setTheme(com.termux.ui.R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        ExtraKeyboardPreferences.preferences(host).edit().putString("extraKeysLayout","[[['a']],[['b']]]").commit();
        TerminalToolbarViewPager.PageAdapter shared=new TerminalToolbarViewPager.PageAdapter(host,"draft");
        assertEquals(3,shared.getCount());assertEquals(2,shared.keyPageCount());
        assertEquals("Terminal must not read the legacy properties layout",0,host.propertiesReads);
        FrameLayout parent=new FrameLayout(host);View text=(View)shared.instantiateItem(parent,shared.keyPageCount());
        assertEquals("draft",((EditText)text.findViewById(com.termux.R.id.terminal_toolbar_text_input)).getText().toString());
        ((EditText)text.findViewById(com.termux.R.id.terminal_toolbar_text_input)).setText("changed draft");
        shared.destroyItem(parent,shared.keyPageCount(),text);
        View restored=(View)shared.instantiateItem(parent,shared.keyPageCount());
        assertEquals("changed draft",((EditText)restored.findViewById(com.termux.R.id.terminal_toolbar_text_input)).getText().toString());
        shared.close();
    }
    @Test public void obsoleteConfirmationMarkersNeverChangeTheSharedLayoutSource()throws Exception{
        Host host=Robolectric.buildActivity(Host.class).get();
        host.getSharedPreferences("termux_ide_editor",0).edit().putString("extraKeysLayout","[['old']]").commit();
        android.content.SharedPreferences preferences=ExtraKeyboardPreferences.preferences(host);
        preferences.edit().putString("extraKeysLayout","[[['shared']],[['second']]]").commit();
        for(Boolean marker:new Boolean[]{null,false,true}){
            if(marker==null)preferences.edit().remove("applied").commit();else preferences.edit().putBoolean("applied",marker).commit();
            assertEquals(2,host.getTermuxTerminalExtraKeys().sharedPages().size());
            assertEquals("shared",host.getTermuxTerminalExtraKeys().getExtraKeysInfo().getMatrix()[0][0].getKey());
        }
        assertEquals(0,host.propertiesReads);
    }
    @Test public void absentOrCorruptSharedLayoutUsesCommonDefaultsWithoutReadingTerminalProperties()throws Exception{
        Host host=Robolectric.buildActivity(Host.class).get();
        int defaults=ExtraKeyboardLayouts.pages(ExtraKeyboardPreferences.load(host).keySchemes().layout(host)).size();
        assertEquals(defaults,host.getTermuxTerminalExtraKeys().sharedPages().size());
        ExtraKeyboardPreferences.preferences(host).edit().putString("extraKeysLayout","[bad").putString("extraKeySchemes","bad").commit();
        assertEquals(defaults,host.getTermuxTerminalExtraKeys().sharedPages().size());
        assertEquals(0,host.propertiesReads);
    }
    @Test public void terminalVisibilityAndToggleUseSharedStateInsteadOfLegacyPreferences()throws Exception{
        Host host=Robolectric.buildActivity(Host.class).get();
        java.lang.reflect.Field keys=TermuxActivity.class.getDeclaredField("mTermuxTerminalExtraKeys");keys.setAccessible(true);keys.set(host,host.getTermuxTerminalExtraKeys());
        android.content.SharedPreferences legacy=host.getSharedPreferences("com.termux_preferences",0);
        legacy.edit().putBoolean("show_extra_keys",true).commit();java.util.Map<String,?> before=legacy.getAll();
        ExtraKeyboardPreferences.setVisible(host,false);
        java.lang.reflect.Method refresh=TermuxActivity.class.getDeclaredMethod("updateTerminalToolbarVisibilityForSurface");refresh.setAccessible(true);refresh.invoke(host);
        assertEquals(View.GONE,host.getTerminalToolbarViewPager().getVisibility());
        host.toggleTerminalToolbar();assertTrue(ExtraKeyboardPreferences.load(host).visible);assertEquals(View.VISIBLE,host.getTerminalToolbarViewPager().getVisibility());
        host.toggleTerminalToolbar();assertFalse(ExtraKeyboardPreferences.load(host).visible);assertEquals(View.GONE,host.getTerminalToolbarViewPager().getVisibility());
        assertEquals(before,legacy.getAll());
    }
    @Test public void restoringAnAdapterDoesNotOverwriteTheSavedTerminalPage()throws Exception{
        Host host=Robolectric.buildActivity(Host.class).get();
        ExtraKeyboardPreferences state=ExtraKeyboardPreferences.load(host);
        state.save(host,new ExtraKeyboardSchemes("[[['a']],[['b']]]",null),true);
        String scheme=ExtraKeyboardPreferences.load(host).keySchemes().activeId();
        ExtraKeyboardPreferences.savePage(host,ExtraKeyboardPreferences.TERMINAL,scheme,1);
        TerminalToolbarViewPager.PageAdapter adapter=new TerminalToolbarViewPager.PageAdapter(host,null);
        ViewPager pager=host.getTerminalToolbarViewPager();pager.setAdapter(adapter);
        TerminalToolbarViewPager.OnPageChangeListener listener=new TerminalToolbarViewPager.OnPageChangeListener(host,pager);
        listener.onPageSelected(0);assertEquals(1,state.page(host,ExtraKeyboardPreferences.TERMINAL,scheme,2));
        adapter.restored();listener.onPageSelected(0);assertEquals(0,state.page(host,ExtraKeyboardPreferences.TERMINAL,scheme,2));
        adapter.close();
    }
    @Test public void editorOnlyActionsAreNotSentAsTerminalTextWhileOrdinaryCharactersRemainUsable()throws Exception{
        Host host=Robolectric.buildActivity(Host.class).get();
        ExtraKeyboardPreferences.preferences(host).edit().putString("extraKeysLayout","[['SAVE','x']]").putBoolean("applied",false).commit();
        TermuxTerminalExtraKeys keys=host.getTermuxTerminalExtraKeys();
        for(String key:new String[]{"SAVE","UNDO","REDO","COPY","CUT","SELECT_ALL"})keys.onTerminalExtraKeyButtonClick(null,key,false,false,false,false);
        assertEquals("",host.input());keys.onTerminalExtraKeyButtonClick(null,"x",false,false,false,false);assertEquals("x",host.input());
    }
}
