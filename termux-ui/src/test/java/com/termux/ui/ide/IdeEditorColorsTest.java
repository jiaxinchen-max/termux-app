package com.termux.ui.ide;

import android.content.Context;
import android.os.Looper;
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=26)
public class IdeEditorColorsTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();private File root;private Context context;
    @Before public void setup()throws Exception{root=temporary.getRoot().getCanonicalFile();context=RuntimeEnvironment.getApplication();context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().clear().commit();}
    private File scheme(File root,String key,boolean dark,String json)throws Exception{File dir=new File(root,key);assertTrue(dir.mkdirs());write(new File(dir,"scheme.prop"),"scheme.name=示例\nscheme.version=1\nscheme.isDark="+dark+"\nscheme.file=scheme.json\n");write(new File(dir,"scheme.json"),json);return dir;}
    private static void write(File file,String text)throws IOException{Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private void rejects(String json)throws Exception{File dir=scheme(root,"p"+UUID.randomUUID(),false,json);try{IdeEditorColors.load(root,dir.getName(),false);fail(json);}catch(Exception expected){}}
    @Test public void languageSnapshotsAreOptInBoundedAndStayInsideScheme()throws Exception {
        File dir=scheme(root,"language",false,"{\"definitions\":{\"fg\":\"#abc\"},\"editor\":{\"bg\":\"#fff\"},\"languages\":[\"@java.json\",{\"types\":[\"xml\"],\"styles\":{}}]}");
        write(new File(dir,"java.json"),"{\"types\":[\"java\"],\"styles\":{\"keyword\":\"@fg\"}}");
        assertTrue(IdeEditorColors.load(root,"language",false).languageSources.isEmpty());
        IdeEditorColors.Palette palette=IdeEditorColors.load(root,"language",false,true);assertEquals(2,palette.languageSources.size());assertEquals(Integer.valueOf(0xffaabbcc),palette.definitions.get("fg"));
        write(new File(dir,"scheme.json"),"{\"editor\":{\"bg\":\"#fff\"},\"languages\":[\"@../outside.json\"]}");write(new File(root,"outside.json"),"{}");
        try{IdeEditorColors.load(root,"language",false,true);fail();}catch(IOException expected){}
    }
    @Test public void inlineAndReferencedEditorPalettesKeepHexAlphaAndDefinitions()throws Exception {
        File dir=scheme(root,"probe",false,"{\"editor\":\"@editor.json\",\"definitions\":{\"fg\":\"#abc\"},\"languages\":[\"@not-loaded.json\"]}");
        write(new File(dir,"editor.json"),"{\"text.normal\":\"@fg\",\"bg\":\"#80112233\",\"text.cursor\":\"#123456\",\"completion.window.text.label\":\"#fff\"}");
        EditorColorScheme colors=IdeEditorColors.load(root,"probe",false).create();assertEquals(0xffaabbcc,colors.getColor(EditorColorScheme.TEXT_NORMAL));assertEquals(0x80112233,colors.getColor(EditorColorScheme.WHOLE_BACKGROUND));assertEquals(0xff123456,colors.getColor(EditorColorScheme.SELECTION_INSERT));assertEquals(0xffffffff,colors.getColor(EditorColorScheme.COMPLETION_WND_TEXT_PRIMARY));
    }
    @Test public void listHidesDarkVariantsAndSelectionUsesSystemModeOrBaseFallback()throws Exception {
        scheme(root,"probe",false,"{\"editor\":{\"bg\":\"#112233\"}}");scheme(root,"probe-dark",true,"{\"editor\":{\"bg\":\"#445566\"}}");
        assertEquals(1,IdeEditorColors.list(root).size());assertEquals("示例",IdeEditorColors.list(root).get(0).name);
        assertEquals("probe",IdeEditorColors.load(root,"probe",false).key);IdeEditorColors.Palette dark=IdeEditorColors.load(root,"probe",true);assertEquals("probe-dark",dark.key);assertTrue(dark.dark);assertEquals(0xff445566,dark.create().getColor(EditorColorScheme.WHOLE_BACKGROUND));
        scheme(root,"single",true,"{\"editor\":{\"bg\":\"#123456\"}}");assertEquals("single",IdeEditorColors.load(root,"single",true).key);
    }
    @Test public void badKeysColorsAndReferencesRejectWholePalette()throws Exception {
        for(String json:new String[]{"{}","{\"editor\":{\"bg\":\"red\"}}","{\"editor\":{\"unknown\":\"#fff\"}}","{\"editor\":{\"bg\":\"@missing\"}}","{\"editor\":{\"bg\":\"#1234\"}}","{\"definitions\":{\"alias\":\"@x\"},\"editor\":{\"bg\":\"#fff\"}}","{\"editor\":{\"bg\":\"#fff\"}} trailing"})rejects(json);
    }
    @Test public void outsideReferencesOversizeAndExcessiveDepthAreBounded()throws Exception {
        File dir=scheme(root,"probe",false,"{\"editor\":\"@../outside.json\"}");write(new File(root,"outside.json"),"{\"bg\":\"#fff\"}");
        try{IdeEditorColors.load(root,"probe",false);fail();}catch(IOException expected){}
        write(new File(dir,"scheme.json"),"{\"editor\":\"@link.json\"}");Files.createSymbolicLink(new File(dir,"link.json").toPath(),new File(root,"outside.json").toPath());try{IdeEditorColors.load(root,"probe",false);fail();}catch(IOException expected){}
        try(RandomAccessFile large=new RandomAccessFile(new File(dir,"scheme.json"),"rw")){large.setLength(65537);}try{IdeEditorColors.load(root,"probe",false);fail();}catch(IOException expected){}
        String nested="0";for(int i=0;i<40;i++)nested="["+nested+"]";write(new File(dir,"scheme.json"),"{\"ignored\":"+nested+",\"editor\":{\"bg\":\"#fff\"}}");try{IdeEditorColors.load(root,"probe",false);fail();}catch(IOException expected){}
    }
    @Test public void preferenceDefaultsAndMalformedKeysAreNormalized()throws Exception {
        assertEquals("",IdeEditorSettings.load(context).colorScheme);IdeEditorSettings settings=new IdeEditorSettings();settings.colorScheme="probe";settings.save(context);assertEquals("probe",IdeEditorSettings.load(context).colorScheme);
        context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().putString("colorScheme","../outside").commit();assertEquals("",IdeEditorSettings.load(context).colorScheme);
        context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().putInt("colorScheme",7).commit();assertEquals("",IdeEditorSettings.load(context).colorScheme);
    }
    @Test public void editorReloadReadsSamePathChangesAndFallbackPreservesBufferUndoAndSelection()throws Exception {
        File actual=IdeEditorColors.directory(context);assertTrue(actual.mkdirs());File dir=scheme(actual,"probe",false,"{\"editor\":{\"bg\":\"#112233\"}}");
        IdeCodeEditor editor=new IdeCodeEditor(context);try{
            editor.setText("saved😀");await(()->editor.isEditable());editor.getText().insert(0,0,"draft ");editor.restoreSelection(2,8);io.github.rosemoe.sora.text.Content buffer=editor.getText();
            IdeEditorSettings settings=IdeEditorSettings.load(context);settings.colorScheme="probe";settings.save(context);editor.reloadColorScheme();await(()->editor.appliedColorScheme().equals("probe"));assertEquals(0xff112233,editor.getColorScheme().getColor(EditorColorScheme.WHOLE_BACKGROUND));
            write(new File(dir,"scheme.json"),"{\"editor\":{\"bg\":\"#445566\"}}");editor.reloadColorScheme();await(()->editor.getColorScheme().getColor(EditorColorScheme.WHOLE_BACKGROUND)==0xff445566);
            write(new File(dir,"scheme.json"),"{");editor.reloadColorScheme();await(()->!editor.isColorSchemeLoading()&&editor.appliedColorScheme().isEmpty());assertEquals(IdeEditorColors.defaults(context).getColor(EditorColorScheme.WHOLE_BACKGROUND),editor.getColorScheme().getColor(EditorColorScheme.WHOLE_BACKGROUND));
            assertSame(buffer,editor.getText());assertEquals(2,editor.getSelectionStart());assertEquals(8,editor.getCursor().getRight());editor.undo();assertEquals("saved😀",editor.getText().toString());
        }finally{editor.release();}
    }
    @Test public void cancelledQueuedPaletteCannotOverrideNewerDefaultOrReleasedEditor()throws Exception {
        File actual=IdeEditorColors.directory(context);assertTrue(actual.mkdirs());scheme(actual,"probe",false,"{\"editor\":{\"bg\":\"#112233\"}}");
        java.lang.reflect.Field field=IdeEditorColors.class.getDeclaredField("IO");field.setAccessible(true);ExecutorService io=(ExecutorService)field.get(null);CountDownLatch release=new CountDownLatch(1),started=new CountDownLatch(1);
        io.submit(()->{started.countDown();try{release.await();}catch(InterruptedException ignored){}});assertTrue(started.await(5,TimeUnit.SECONDS));
        IdeCodeEditor editor=new IdeCodeEditor(context);try{IdeEditorSettings settings=IdeEditorSettings.load(context);settings.colorScheme="probe";settings.save(context);editor.reloadColorScheme();settings.colorScheme="";settings.save(context);editor.reloadColorScheme();release.countDown();io.submit(()->{}).get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();assertEquals("",editor.appliedColorScheme());assertEquals(IdeEditorColors.defaults(context).getColor(EditorColorScheme.WHOLE_BACKGROUND),editor.getColorScheme().getColor(EditorColorScheme.WHOLE_BACKGROUND));}
        finally{release.countDown();editor.release();}
    }
    private interface Condition{boolean ready();}
    private static void await(Condition condition)throws Exception{for(int i=0;i<300;i++){Shadows.shadowOf(Looper.getMainLooper()).idle();if(condition.ready())return;Thread.sleep(10);}fail("Palette did not settle");}
}
