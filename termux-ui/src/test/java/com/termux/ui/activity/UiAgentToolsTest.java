package com.termux.ui.activity;

import android.content.Context;
import android.content.res.Configuration;
import com.termux.ui.ide.agent.IdeAgentSettings;
import java.io.*;
import java.nio.file.*;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class UiAgentToolsTest {
    @Rule public org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();
    @Test public void eachToolHasItsOwnEnglishAndChineseMenuLabel() {
        Context app = RuntimeEnvironment.getApplication();
        Set<Integer> labels = new HashSet<>();
        for (String tool : IdeAgentSettings.TOOL_NAMES) {
            assertTrue(tool, labels.add(IdeAgentPanel.toolLabel(tool)));
        }

        Configuration configuration = new Configuration(app.getResources().getConfiguration());
        configuration.setLocale(Locale.US);
        Context english = app.createConfigurationContext(configuration);
        configuration.setLocale(Locale.SIMPLIFIED_CHINESE);
        Context chinese = app.createConfigurationContext(configuration);
        for (int label : labels) {
            assertFalse(english.getString(label).isEmpty());
            assertFalse(chinese.getString(label).isEmpty());
        }
        assertEquals("Operate running graphics", english.getString(IdeAgentPanel.toolLabel("ide_input")));
        assertEquals("操作运行画面", chinese.getString(IdeAgentPanel.toolLabel("ide_input")));
        assertEquals("UI context", english.getString(IdeAgentPanel.toolLabel("ui_context")));
        assertEquals("当前界面与实体", chinese.getString(IdeAgentPanel.toolLabel("ui_context")));
        assertEquals("Wine/desktop screenshot", english.getString(IdeAgentPanel.toolLabel("ui_screenshot")));
        assertEquals("Wine/桌面截图", chinese.getString(IdeAgentPanel.toolLabel("ui_screenshot")));
    }

    @Test public void scopesSeparatePagesEntitiesAndNativeCapabilities()throws Exception{
        UiAgentScope settings=UiAgentScope.of(new JSONObject().put("page","LocalGamesActivity").put("kind","settings"));
        UiAgentScope wine=UiAgentScope.of(new JSONObject().put("page","LocalGamesActivity").put("kind","wine"));
        UiAgentScope files=UiAgentScope.of(new JSONObject().put("page","GameFileManagerActivity").put("directory","/one"));
        UiAgentScope moved=UiAgentScope.of(new JSONObject().put("page","GameFileManagerActivity").put("directory","/two"));
        UiAgentScope terminal=UiAgentScope.of(new JSONObject().put("page","TermuxActivity").put("target_id","terminal:one"));
        UiAgentScope other=UiAgentScope.of(new JSONObject().put("page","TermuxActivity").put("target_id","terminal:two"));
        assertNotEquals(settings.storageKey(),wine.storageKey());assertNotEquals(files.storageKey(),terminal.storageKey());assertNotEquals(terminal.storageKey(),other.storageKey());assertEquals(files.storageKey(),moved.storageKey());
        assertFalse(settings.tools.contains("bash"));assertFalse(files.tools.contains("ui_terminal"));assertFalse(terminal.tools.contains("ui_control"));assertFalse(wine.tools.contains("ui_files"));
        assertTrue(files.control("open_directory"));assertFalse(files.control("wine_start"));assertTrue(wine.control("wine_stop"));assertFalse(wine.control("desktop_stop"));
    }
    @Test public void pageOptionsDoNotMutateProviderOrOtherPageDefaults()throws Exception{
        android.content.Context app=org.robolectric.RuntimeEnvironment.getApplication();
        UiAgentScope settings=UiAgentScope.of(new JSONObject().put("page","LocalGamesActivity").put("kind","settings"));
        UiAgentScope files=UiAgentScope.of(new JSONObject().put("page","GameFileManagerActivity"));
        UiAgentTools first=new UiAgentTools(app,settings,temp.newFolder("settings")),second=new UiAgentTools(app,files,temp.newFolder("files"));
        com.termux.ui.ide.agent.IdeAgentSettings base=new com.termux.ui.ide.agent.IdeAgentSettings("https://example.com/v1","fixture","fixture",0).withMode("auto");
        assertEquals("manual",first.settings(base).mode);assertEquals("manual",second.settings(base).mode);
        first.saveSettings(first.settings(base).withMode("plan").withChoices(base.models,java.util.Collections.singletonList("ui_context")));
        assertEquals("plan",first.settings(base).mode);assertEquals("manual",second.settings(base).mode);assertEquals("auto",base.mode);
        assertTrue(second.settings(base).tools.contains("ui_files"));assertFalse(second.settings(base).tools.contains("ui_terminal"));assertEquals("fixture",first.settings(base).apiKey);
    }
    @Test public void guiInputIsOptInAndOnlyAvailableOnRunningSessionPages()throws Exception {
        Context app=RuntimeEnvironment.getApplication();
        IdeAgentSettings base=new IdeAgentSettings("https://example.com/v1","fixture","fixture",0).withMode("auto");
        for(String page:new String[]{"GameSessionActivity","DesktopSessionActivity"}){
            UiAgentScope session=UiAgentScope.of(new JSONObject().put("page",page));
            UiAgentTools adapter=new UiAgentTools(app,session,temp.newFolder(page));
            assertTrue(adapter.tools().contains("ui_input"));
            IdeAgentSettings defaults=adapter.settings(base);
            assertEquals("manual",defaults.mode);
            assertTrue(defaults.tools.contains("ui_screenshot"));
            assertFalse(defaults.tools.contains("ui_input"));
            adapter.saveSettings(defaults.withChoices(base.models,java.util.Arrays.asList("ui_screenshot","ui_input")));
            assertTrue(adapter.settings(base).tools.contains("ui_input"));
        }
        for(String page:new String[]{"LocalGamesActivity","DesktopActivity","TermuxActivity","GameFileManagerActivity"})
            assertFalse(UiAgentScope.of(new JSONObject().put("page",page)).tools.contains("ui_input"));
    }
    @Test public void searchKeepsTheBoundDirectoryAndSkipsCredentialsAndSymlinks()throws Exception{
        File root=temp.newFolder("root");File nested=new File(root,"nested");assertTrue(nested.mkdir());Files.write(new File(nested,"Target.txt").toPath(),new byte[]{1});Files.write(new File(root,"private.key").toPath(),new byte[]{2});assertTrue(new File(root,".ssh").mkdir());Files.write(new File(root,".ssh/Target.secret").toPath(),new byte[]{3});Files.createSymbolicLink(new File(root,"escape").toPath(),temp.newFolder("outside").toPath());
        JSONObject all=UiAgentTools.files(root,new JSONObject().put("name","target").put("recursive",true),()->false);assertEquals(1,all.getJSONArray("entries").length());assertEquals(new File(nested,"Target.txt").getCanonicalPath(),all.getJSONArray("entries").getJSONObject(0).getString("path"));assertFalse(all.getBoolean("truncated"));
        assertThrows(IOException.class,()->UiAgentTools.checked(root,"../outside"));assertThrows(IOException.class,()->UiAgentTools.checked(root,"escape/secret"));assertThrows(IOException.class,()->UiAgentTools.checked(root,".ssh/Target.secret"));
    }
    @Test public void searchIsBoundedAndCancellable()throws Exception{
        File root=temp.newFolder();for(int i=0;i<220;i++)Files.write(new File(root,"file"+i).toPath(),new byte[0]);JSONObject result=UiAgentTools.files(root,new JSONObject(),()->false);assertEquals(200,result.getJSONArray("entries").length());assertTrue(result.getBoolean("truncated"));assertThrows(InterruptedException.class,()->UiAgentTools.files(root,new JSONObject(),()->true));
    }
}
