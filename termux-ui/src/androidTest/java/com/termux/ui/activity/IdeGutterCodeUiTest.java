package com.termux.ui.activity;

import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.SystemClock;
import android.text.Spanned;
import android.view.*;
import android.widget.*;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import com.termux.ui.ide.agent.IdeAgentChat;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Runs candidate library views in the isolated library test application, never com.termux. */
@RunWith(AndroidJUnit4.class)
public class IdeGutterCodeUiTest {
    private IdeCodeEditor editor;private IdeAgentChatView chat;private int breakpointClicks;
    private final String source="class Demo {\n  void run() {\n    int value = 42;\n  }\n}\n";
    @Test public void compactGutterAndLiteralToolHighlightingInRealViews()throws Exception{
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertNotEquals("com.termux",context.getPackageName());IdePreference.setEnabled(context,true);
        IdeEditorSettings settings=new IdeEditorSettings();settings.collapseComments=false;settings.save(context);
        try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
            for(boolean dark:new boolean[]{false,true})for(boolean wide:new boolean[]{false,true}){
                scenario.onActivity(a->{
                    if(chat!=null)chat.close();if(editor!=null)editor.release();
                    Configuration config=new Configuration(a.getResources().getConfiguration());config.uiMode=(config.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|(dark?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);
                    Context themed=new ContextThemeWrapper(a.createConfigurationContext(config),R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
                    LinearLayout root=new LinearLayout(themed);root.setOrientation(wide?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
                    root.setBackgroundColor(androidx.core.content.ContextCompat.getColor(themed,R.color.local_games_background));
                    editor=new IdeCodeEditor(themed,"Demo.java");editor.setText(source);breakpointClicks=0;editor.debugGutter(line->breakpointClicks++);editor.debugLines(Collections.singletonMap(1,"verified"),3);
                    chat=new IdeAgentChatView(themed,()->{});
                    root.addView(editor,new LinearLayout.LayoutParams(wide?0:-1,wide?-1:0,1));root.addView(chat,new LinearLayout.LayoutParams(wide?0:-1,wide?-1:0,1));a.setContentView(root);
                    try{IdeAgentChat.Buffer buffer=new IdeAgentChat.Buffer();buffer.toolCode(new org.json.JSONObject().put("id","render").put("tool","edit").put("path","Demo.java").put("field","oldText").put("text",source));buffer.toolCode(new org.json.JSONObject().put("id","render").put("tool","edit").put("field","newText").put("text",source.replace("42","43")));chat.show(null,buffer.snapshot(true));}catch(Exception e){throw new AssertionError(e);}
                });
                await(scenario,()->editor.isLayoutReady()&&chat.findViewById(R.id.ide_agent_message_body)!=null&&((TextView)chat.findViewById(R.id.ide_agent_message_body)).getText().toString().contains("43"));
                scenario.onActivity(a->{try{
                    Class<?> regions=Class.forName("com.termux.ui.ide.IdeFoldRegions");Method scan=regions.getDeclaredMethod("scan",String.class,String.class);scan.setAccessible(true);Method apply=IdeCodeEditor.class.getDeclaredMethod("setFoldRegions",List.class);apply.setAccessible(true);apply.invoke(editor,scan.invoke(null,source,"Demo.java"));
                    Method start=IdeCodeEditor.class.getDeclaredMethod("foldingGutterStart");start.setAccessible(true);float fold=(Float)start.invoke(editor);
                    assertTrue(fold>12*editor.getDpUnit());assertEquals(fold+12*editor.getDpUnit(),editor.measureLineNumber(),.1f);
                    assertTrue("Gutter retained excess blank space",editor.measureLineNumber()<50*editor.getDpUnit());
                    TextView body=chat.findViewById(R.id.ide_agent_message_body);Spanned text=(Spanned)body.getText();
                    assertEquals(2,text.getSpans(0,text.length(),io.noties.markwon.core.spans.CodeBlockSpan.class).length);assertTrue(text.getSpans(0,text.length(),android.text.style.ForegroundColorSpan.class).length>0);
                    assertTrue(body.getHeight()>0);assertTrue(body.getLayout().getLineCount()>4);assertEquals(1,chat.getAdapter().getItemCount());
                    Bitmap bitmap=Bitmap.createBitmap(body.getWidth(),body.getHeight(),Bitmap.Config.ARGB_8888);body.draw(new Canvas(bitmap));
                    Set<Integer> colors=new HashSet<>();for(int y=0;y<bitmap.getHeight();y++)for(int x=0;x<bitmap.getWidth();x++){int color=bitmap.getPixel(x,y);if(Color.alpha(color)==255)colors.add(color);}bitmap.recycle();assertTrue("Code has no visible token colors",colors.size()>8);
                }catch(Exception e){throw new AssertionError(e);}});
                tap(scenario,false);scenario.onActivity(a->{assertEquals(1,breakpointClicks);assertFalse(editor.isLineFolded(1));});
                tap(scenario,true);scenario.onActivity(a->{assertEquals(1,breakpointClicks);assertTrue("Fold tap missed in "+(wide?"split":"stack"),editor.isLineFolded(1));assertTrue("Unfold failed",editor.toggleFold(0));});
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();SystemClock.sleep(100);
                screenshot(context,"code-"+(dark?"dark":"light")+(wide?"-split":"-stack")+".png");
            }
        }finally{InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{if(chat!=null)chat.close();if(editor!=null)editor.release();});}
    }
    private void tap(ActivityScenario<IdeActivity> scenario,boolean folding)throws Exception{
        SystemClock.sleep(ViewConfiguration.getDoubleTapTimeout()+100);
        float[] position=new float[2];scenario.onActivity(a->{try{int[] location=new int[2];editor.getLocationOnScreen(location);Method start=IdeCodeEditor.class.getDeclaredMethod("foldingGutterStart");start.setAccessible(true);position[0]=location[0]+(folding?(Float)start.invoke(editor):0)+6*editor.getDpUnit();position[1]=location[1]+editor.getCharOffsetY(0,0)-editor.getRowHeight()/2f;}catch(Exception e){throw new AssertionError(e);}});
        long time=SystemClock.uptimeMillis();for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){MotionEvent event=MotionEvent.obtain(time,SystemClock.uptimeMillis(),action,position[0],position[1],0);event.setSource(InputDevice.SOURCE_TOUCHSCREEN);InstrumentationRegistry.getInstrumentation().sendPointerSync(event);event.recycle();if(action==MotionEvent.ACTION_DOWN)SystemClock.sleep(100);}InstrumentationRegistry.getInstrumentation().waitForIdleSync();
    }
    private void await(ActivityScenario<IdeActivity> scenario,java.util.function.BooleanSupplier condition)throws Exception{
        long end=SystemClock.uptimeMillis()+15000;AtomicBoolean done=new AtomicBoolean();while(SystemClock.uptimeMillis()<end){scenario.onActivity(a->done.set(condition.getAsBoolean()));if(done.get())return;SystemClock.sleep(50);}fail("Candidate view did not settle");
    }
    private void screenshot(Context context,String name)throws Exception{
        Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();assertNotNull(bitmap);File directory=new File(context.getExternalFilesDir(null),"compact-code");assertTrue(directory.isDirectory()||directory.mkdirs());try(OutputStream out=new FileOutputStream(new File(directory,name))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}
    }
}
