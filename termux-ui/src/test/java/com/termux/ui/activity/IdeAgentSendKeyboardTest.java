package com.termux.ui.activity;

import android.app.Activity;
import android.content.Context;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import com.termux.ui.R;
import com.termux.ui.ide.agent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import java.io.*;
import java.lang.reflect.Field;
import java.util.function.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeAgentSendKeyboardTest {
    @Rule public org.junit.rules.TemporaryFolder temporary=new org.junit.rules.TemporaryFolder();
    @Test public void followingAnAlreadyVisibleTailDoesNotRequestAnotherLayout()throws Exception {
        try(ActivityController<Activity> lifecycle=Robolectric.buildActivity(Activity.class).setup().visible()){
            Activity activity=lifecycle.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            FrameLayout root=new FrameLayout(activity);activity.setContentView(root);
            IdeAgentClient client=new IdeAgentClient(activity,temporary.newFolder("idle-project"),false,new IdeAgentSettings("http://127.0.0.1:1/v1","fixture","fixture",0),temporary.newFolder("idle-state"));
            IdeAgentPanel panel=null;
            try(IdeImeController controller=new IdeImeController(activity,root,focus->null)){
                panel=new IdeAgentPanel(activity,new IdeAgentPanel.Host(){
                    public IdeAgentClient client(boolean fresh){return client;}public IdeAgentClient resume(String id){return client;}
                    public void beforeSend(Runnable send){send.run();}
                    public IdeAgentKeysBar keyboard(EditText input,BooleanSupplier visible,Predicate<String> navigate){return new IdeAgentKeysBar(activity,root,input,visible,controller,navigate);}
                    public void runningChanged(){}public void finished(){}public String selection(){return "";}
                },()->{});
                root.addView(panel,new FrameLayout.LayoutParams(-1,-1));
                IdeAgentChatView chat=panel.findViewById(R.id.ide_agent_transcript);
                long deadline=System.nanoTime()+10_000_000_000L;
                while(chat.getAdapter().getItemCount()==0&&System.nanoTime()<deadline){Shadows.shadowOf(android.os.Looper.getMainLooper()).runOneTask();Thread.sleep(10);}
                assertTrue("Wait for actual conversation content",chat.getAdapter().getItemCount()>0);
                ((androidx.recyclerview.widget.LinearLayoutManager)chat.getLayoutManager()).setStackFromEnd(true);
                root.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY));root.layout(0,0,600,1000);
                assertFalse(chat.canScrollVertically(1));assertFalse(chat.isLayoutRequested());
                java.lang.reflect.Method follow=IdeAgentPanel.class.getDeclaredMethod("scrollToBottom");follow.setAccessible(true);follow.invoke(panel);
                assertFalse("Following a visible tail must let the window become idle",chat.isLayoutRequested());
                chat.show(null,java.util.Collections.singletonList(new IdeAgentChat.Message("long-tail",IdeAgentChat.ASSISTANT,"","history line\n".repeat(1200),false)));
                deadline=System.nanoTime()+10_000_000_000L;
                while((chat.getChildCount()==0||!((TextView)chat.getChildAt(0).findViewById(R.id.ide_agent_message_body)).getText().toString().startsWith("history line"))&&System.nanoTime()<deadline){Shadows.shadowOf(android.os.Looper.getMainLooper()).runOneTask();Thread.sleep(10);}
                assertEquals("A long natural message remains one bubble",1,chat.getAdapter().getItemCount());
                assertTrue(((TextView)chat.getChildAt(0).findViewById(R.id.ide_agent_message_body)).length()>4096);
                root.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY));root.layout(0,0,600,1000);
                follow.invoke(panel);
                root.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY));root.layout(0,0,600,1000);
                assertFalse("Following must reveal the end of a row taller than the viewport",chat.canScrollVertically(1));
                follow.invoke(panel);assertFalse(chat.isLayoutRequested());
            }finally{if(panel!=null)panel.detach();client.close();}
        }
    }
    @Test public void successfulPromptAndSteerHideImeWhileRejectedOrCancelledDraftStays()throws Exception {
        try(ActivityController<Activity> lifecycle=Robolectric.buildActivity(Activity.class).setup().visible()){
            Activity activity=lifecycle.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);lifecycle.windowFocusChanged(true);
            FrameLayout root=new FrameLayout(activity);activity.setContentView(root);
            IdeAgentClient client=new IdeAgentClient(activity,temporary.newFolder("project"),false,new IdeAgentSettings("http://127.0.0.1:1/v1","fixture","fixture",0).withMode("plan"),temporary.newFolder("state"));
            // An in-memory SDK wire accepts local prompt/steer; no runtime or network is started.
            set(client,"ready",true);set(client,"input",new BufferedWriter(new StringWriter()));
            boolean[] allowed={true};IdeAgentPanel panel=null;
            try(IdeImeController controller=new IdeImeController(activity,root,focus->null)){
                panel=new IdeAgentPanel(activity,new IdeAgentPanel.Host(){
                    public IdeAgentClient client(boolean fresh){return client;}public IdeAgentClient resume(String id){return client;}
                    public void beforeSend(Runnable send){if(allowed[0])send.run();}
                    public IdeAgentKeysBar keyboard(EditText input,BooleanSupplier visible,Predicate<String> navigate){return new IdeAgentKeysBar(activity,root,input,visible,controller,navigate);}
                    public void runningChanged(){}public void finished(){}public String selection(){return "";}
                },()->{});
                root.addView(panel,new FrameLayout.LayoutParams(-1,-1));root.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY));root.layout(0,0,600,1000);
                EditText input=panel.findViewById(R.id.ide_agent_prompt);View send=panel.findViewById(R.id.ide_agent_send);
                InputMethodManager ime=(InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
                focus(input,ime,"first");send.performClick();assertTrue(client.running);assertEquals("",input.getText().toString());assertFalse(input.hasFocus());assertFalse(Shadows.shadowOf(ime).isSoftInputVisible());
                focus(input,ime,"steer");send.performClick();assertEquals(1,client.pendingMessages());assertFalse(input.hasFocus());assertFalse(Shadows.shadowOf(ime).isSoftInputVisible());
                for(int i=1;i<8;i++)client.steer("queued "+i);
                focus(input,ime,"keep rejected");send.performClick();assertEquals("keep rejected",input.getText().toString());assertTrue(input.hasFocus());assertTrue(Shadows.shadowOf(ime).isSoftInputVisible());
                allowed[0]=false;focus(input,ime,"keep cancelled");send.performClick();assertEquals("keep cancelled",input.getText().toString());assertTrue(input.hasFocus());assertTrue(Shadows.shadowOf(ime).isSoftInputVisible());
                allowed[0]=true;focus(input,ime,"");send.performClick();assertTrue(input.hasFocus());assertTrue(Shadows.shadowOf(ime).isSoftInputVisible());
            }finally{if(panel!=null)panel.detach();client.close();}
        }
    }
    private static void focus(EditText input,InputMethodManager ime,String text){input.requestFocus();input.setText(text);ime.showSoftInput(input,InputMethodManager.SHOW_IMPLICIT);assertTrue(Shadows.shadowOf(ime).isSoftInputVisible());}
    private static void set(Object value,String name,Object fieldValue)throws Exception{Field field=value.getClass().getDeclaredField(name);field.setAccessible(true);field.set(value,fieldValue);}
}
