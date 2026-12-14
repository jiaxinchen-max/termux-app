package com.termux.ui.activity;

import java.io.*;
import java.nio.file.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class UiAgentToolsTest {
    @Rule public org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();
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
    @Test public void searchKeepsTheBoundDirectoryAndSkipsCredentialsAndSymlinks()throws Exception{
        File root=temp.newFolder("root");File nested=new File(root,"nested");assertTrue(nested.mkdir());Files.write(new File(nested,"Target.txt").toPath(),new byte[]{1});Files.write(new File(root,"private.key").toPath(),new byte[]{2});assertTrue(new File(root,".ssh").mkdir());Files.write(new File(root,".ssh/Target.secret").toPath(),new byte[]{3});Files.createSymbolicLink(new File(root,"escape").toPath(),temp.newFolder("outside").toPath());
        JSONObject all=UiAgentTools.files(root,new JSONObject().put("name","target").put("recursive",true),()->false);assertEquals(1,all.getJSONArray("entries").length());assertEquals(new File(nested,"Target.txt").getCanonicalPath(),all.getJSONArray("entries").getJSONObject(0).getString("path"));assertFalse(all.getBoolean("truncated"));
        assertThrows(IOException.class,()->UiAgentTools.checked(root,"../outside"));assertThrows(IOException.class,()->UiAgentTools.checked(root,"escape/secret"));assertThrows(IOException.class,()->UiAgentTools.checked(root,".ssh/Target.secret"));
    }
    @Test public void searchIsBoundedAndCancellable()throws Exception{
        File root=temp.newFolder();for(int i=0;i<220;i++)Files.write(new File(root,"file"+i).toPath(),new byte[0]);JSONObject result=UiAgentTools.files(root,new JSONObject(),()->false);assertEquals(200,result.getJSONArray("entries").length());assertTrue(result.getBoolean("truncated"));assertThrows(InterruptedException.class,()->UiAgentTools.files(root,new JSONObject(),()->true));
    }
}
