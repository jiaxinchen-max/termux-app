package com.termux.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.text.Spanned;
import android.view.*;
import android.widget.TextView;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.ide.agent.*;
import com.termux.ui.platform.UiThemePreference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.json.JSONObject;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

/** Standalone real-device UI views; no ActivityScenario, user service configuration or live prompts. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentChatDeviceTest {
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test public void guideRefreshPreservesCustomInstructions()throws Exception {
        File project=Files.createTempDirectory(app.getCacheDir().toPath(),"agent-guide-chat-").toFile();File guide=new File(project,"AGENTS.md");
        try {
            try(InputStream in=InstrumentationRegistry.getInstrumentation().getContext().getAssets().open("ide-agent-guide-v1.md")){Files.copy(in,guide.toPath());}
            IdeAgentEnvironment.ensureProjectInstructions(app,project);String current=IdeAgentEnvironment.guideText(app);
            assertEquals(current,new String(Files.readAllBytes(guide.toPath()),StandardCharsets.UTF_8));assertTrue(current.contains("IDE 底部的「程序」面板"));
            byte[] custom=(current+"\nUSER_CUSTOM_RULE\n").getBytes(StandardCharsets.UTF_8);Files.write(guide.toPath(),custom);IdeAgentEnvironment.ensureProjectInstructions(app,project);assertArrayEquals(custom,Files.readAllBytes(guide.toPath()));
        }finally{IdeAgentMemoryDeviceTest.remove(project.toPath());}
    }
    @Test(timeout=30000) public void chatSeparatesQuestionsRepliesAndCollapsibleTools()throws Exception {
        AtomicReference<ViewGroup> root=new AtomicReference<>();List<IdeAgentChat.Message> messages=new ArrayList<>();
        messages.add(new IdeAgentChat.Message("q",IdeAgentChat.USER,"","请检查这个程序，并说明修改方案。",false));
        messages.add(new IdeAgentChat.Message("a",IdeAgentChat.ASSISTANT,"","## 修改建议\n\n**回复在左侧**，用户问题在右侧。\n\n| 项目 | 状态 |\n| --- | --- |\n| 显示 | 内置程序面板 |",false));
        messages.add(new IdeAgentChat.Message("t",IdeAgentChat.TOOL,"read","int main(void) { return 0; }",false));
        messages.add(new IdeAgentChat.Message("b",IdeAgentChat.ASSISTANT,"","```java\nint answer() { return 42; }\n```",false));
        try {
            main(()->{try{Context context=new ContextThemeWrapper(app,R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);UiThemePreference.applyPalette(context);Class<?> type=Class.forName("com.termux.ui.activity.IdeAgentChatView");Constructor<?> constructor=type.getDeclaredConstructor(Context.class,Runnable.class);constructor.setAccessible(true);ViewGroup view=(ViewGroup)constructor.newInstance(context,(Runnable)()->{});root.set(view);show(view,messages);}catch(Exception e){throw new RuntimeException(e);}});
            await(()->{TextView body=body(row(root.get(),IdeAgentChat.ASSISTANT,0));return body!=null&&body.getText() instanceof Spanned&&contains(root.get(),"回复在左侧");});
            AtomicReference<View> question=new AtomicReference<>(),answer=new AtomicReference<>();
            main(()->{ViewGroup view=root.get();layout(view);ViewGroup q=row(view,IdeAgentChat.USER,0),a=row(view,IdeAgentChat.ASSISTANT,0),tool=row(view,IdeAgentChat.TOOL,0);question.set(q);answer.set(a);
                assertTrue("Question is not on the right",q.getChildAt(0).getLeft()>a.getChildAt(0).getLeft());assertEquals(View.GONE,body(tool).getVisibility());
                assertTrue(body(a).getText() instanceof Spanned);assertTrue("Missing table",hasSpan(view,"TableSpan"));
                tool.getChildAt(0).performClick();
            });
            await(()->body(row(root.get(),IdeAgentChat.TOOL,0)).getText().toString().contains("int main"));
            messages.set(1,new IdeAgentChat.Message("a",IdeAgentChat.ASSISTANT,"",messages.get(1).text+"\n\n流式内容继续追加。",false));main(()->show(root.get(),messages));
            await(()->{layout(root.get());return contains(root.get(),"流式内容继续追加");});
            main(()->{assertSame(question.get(),row(root.get(),IdeAgentChat.USER,0));assertSame(answer.get(),row(root.get(),IdeAgentChat.ASSISTANT,0));layout(root.get());
                // Standalone views have no attach queue: perform the second layout that TableRowsScheduler normally posts after its first draw.
                Bitmap measure=Bitmap.createBitmap(root.get().getMeasuredWidth(),root.get().getMeasuredHeight(),Bitmap.Config.ARGB_8888);root.get().draw(new Canvas(measure));measure.recycle();
                for(int i=0;i<root.get().getChildCount();i++){TextView body=root.get().getChildAt(i).findViewById(R.id.ide_agent_message_body);if(body!=null)body.setText(body.getText());}layout(root.get());
                Bitmap image=Bitmap.createBitmap(root.get().getMeasuredWidth(),root.get().getMeasuredHeight(),Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(image);canvas.drawColor(Color.rgb(250,247,241));root.get().draw(canvas);
                try(OutputStream out=new FileOutputStream(new File(app.getExternalFilesDir(null),"ide-agent-chat.png"))){image.compress(Bitmap.CompressFormat.PNG,100,out);}catch(Exception e){throw new RuntimeException(e);}finally{image.recycle();}
            });
        }finally{main(()->{if(root.get()!=null)try{((AutoCloseable)root.get()).close();}catch(Exception e){throw new RuntimeException(e);}});}
    }
    @Test(timeout=45000) public void streamingMessagesUseNaturalRowsAndShowCodeAndTablesBeforeCompletion()throws Exception {
        AtomicReference<ViewGroup> root=new AtomicReference<>();
        try{
            main(()->{try{Context context=new ContextThemeWrapper(app,R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);Class<?> type=Class.forName("com.termux.ui.activity.IdeAgentChatView");Constructor<?> constructor=type.getDeclaredConstructor(Context.class,Runnable.class);constructor.setAccessible(true);root.set((ViewGroup)constructor.newInstance(context,(Runnable)()->{}));}catch(Exception e){throw new RuntimeException(e);}});
            for(String source:Arrays.asList("First paragraph\n\nSecond paragraph\n\nThird paragraph", "```python\nprint('RECEIVED_CODE')\n", "| Name | Value |\n| --- | --- |\n| RECEIVED_TABLE | yes |\n")){
                main(()->show(root.get(),Collections.singletonList(new IdeAgentChat.Message("reply",IdeAgentChat.ASSISTANT,"",source,false,true))));
                String marker=source.contains("RECEIVED_CODE")?"RECEIVED_CODE":source.contains("RECEIVED_TABLE")?"RECEIVED_TABLE":"Third paragraph";
                await(()->{layout(root.get());return contains(root.get(),marker);});
                main(()->assertEquals(1,((androidx.recyclerview.widget.RecyclerView)root.get()).getAdapter().getItemCount()));
            }
            String longText="正文。".repeat(12000)+"LONG_MESSAGE_END";
            long start=android.os.SystemClock.uptimeMillis();
            main(()->show(root.get(),Arrays.asList(new IdeAgentChat.Message("reply",IdeAgentChat.ASSISTANT,"",longText,false),new IdeAgentChat.Message("tool",IdeAgentChat.TOOL,"read","tool content",false),new IdeAgentChat.Message("after",IdeAgentChat.ASSISTANT,"","After natural tool boundary",false))));
            await(()->{layout(root.get());androidx.recyclerview.widget.RecyclerView view=(androidx.recyclerview.widget.RecyclerView)root.get();return view.getAdapter().getItemCount()==3&&contains(view,"LONG_MESSAGE_END");});
            long ready=android.os.SystemClock.uptimeMillis()-start;
            AtomicLong layoutDraw=new AtomicLong();main(()->{Bitmap bitmap=Bitmap.createBitmap(root.get().getMeasuredWidth(),root.get().getMeasuredHeight(),Bitmap.Config.ARGB_8888);try{long at=System.nanoTime();root.get().forceLayout();layout(root.get());root.get().draw(new Canvas(bitmap));layoutDraw.set(System.nanoTime()-at);}finally{bitmap.recycle();}});
            Files.write(new File(app.getExternalFilesDir(null),"ide-agent-natural-message-proof.json").toPath(),new JSONObject().put("kind","offscreen-fixture-not-live-model").put("longMessageCharacters",longText.length()).put("readyMs",ready).put("layoutDrawMs",layoutDraw.get()/1e6).put("messageRows",3).put("streamingCodeAndTableVisible",true).toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{main(()->{if(root.get()!=null)try{((AutoCloseable)root.get()).close();}catch(Exception e){throw new RuntimeException(e);}});}
    }
    @Test public void existingPhoneHistoryHasRealUserAndAssistantRoles()throws Exception {
        File directory=new File(app.getNoBackupFilesDir(),"ide-agent/projects");File latest=null;
        if(directory.isDirectory())try(java.util.stream.Stream<java.nio.file.Path> paths=Files.walk(directory.toPath())){latest=paths.filter(p->p.getFileName().toString().equals("transcript.txt")).map(java.nio.file.Path::toFile).max(Comparator.comparingLong(File::lastModified)).orElse(null);}
        org.junit.Assume.assumeTrue("No saved history on this device",latest!=null);
        List<IdeAgentChat.Message> messages=new IdeAgentChat.Source(latest.getParentFile(),new String(Files.readAllBytes(latest.toPath()),StandardCharsets.UTF_8),null).read();
        long users=messages.stream().filter(m->m.role.equals(IdeAgentChat.USER)).count(),answers=messages.stream().filter(m->m.role.equals(IdeAgentChat.ASSISTANT)).count(),tools=messages.stream().filter(m->m.role.equals(IdeAgentChat.TOOL)).count();
        assertTrue("History questions were lost",users>0);assertTrue("History answers were lost",answers>0);assertTrue("Tool output merged into answers",tools>0);
        Files.write(new File(app.getExternalFilesDir(null),"ide-agent-chat-proof.json").toPath(),new JSONObject().put("users",users).put("answers",answers).put("tools",tools).put("historyRewritten",false).toString().getBytes(StandardCharsets.UTF_8));
    }
    private interface Check{boolean get();}
    private static void await(Check check){long end=android.os.SystemClock.uptimeMillis()+7000;AtomicBoolean ready=new AtomicBoolean();while(!ready.get()&&android.os.SystemClock.uptimeMillis()<end){main(()->ready.set(check.get()));if(!ready.get())android.os.SystemClock.sleep(40);}assertTrue("Chat UI condition not reached",ready.get());}
    private static void main(Runnable task){InstrumentationRegistry.getInstrumentation().runOnMainSync(task);}
    private static void show(ViewGroup view,List<IdeAgentChat.Message> messages){try{Method method=view.getClass().getDeclaredMethod("show",IdeAgentChat.Source.class,List.class);method.setAccessible(true);method.invoke(view,null,messages);}catch(Exception e){throw new RuntimeException(e);}}
    private static ViewGroup row(ViewGroup root,String role,int index){layout(root);for(int i=0;i<root.getChildCount();i++){View child=root.getChildAt(i);if(role.equals(child.getTag(R.id.ide_agent_message_role))&&index--==0)return (ViewGroup)child;}return null;}
    private static boolean contains(View view,String text){
        if(view instanceof TextView){
            CharSequence value=((TextView)view).getText();if(value.toString().contains(text))return true;
            // Table text lives in replacement-span cells, rather than the TextView string.
            if(value instanceof Spanned)try{
                for(Object span:((Spanned)value).getSpans(0,value.length(),Object.class)){
                    if(!span.getClass().getName().equals("io.noties.markwon.ext.tables.TableRowSpan"))continue;
                    Field cells=span.getClass().getDeclaredField("cells");cells.setAccessible(true);
                    for(Object cell:(List<?>)cells.get(span))if(cell.getClass().getMethod("text").invoke(cell).toString().contains(text))return true;
                }
            }catch(Exception error){throw new RuntimeException(error);}
        }
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(contains(((ViewGroup)view).getChildAt(i),text))return true;
        return false;
    }
    private static boolean hasSpan(View view,String type){if(view instanceof TextView&&((TextView)view).getText() instanceof Spanned){Spanned text=(Spanned)((TextView)view).getText();for(Object span:text.getSpans(0,text.length(),Object.class))if(type.equals(span.getClass().getSimpleName()))return true;}if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(hasSpan(((ViewGroup)view).getChildAt(i),type))return true;return false;}
    private static TextView body(ViewGroup row){return row==null?null:row.findViewById(R.id.ide_agent_message_body);}
    private static void layout(ViewGroup view){int width=view.getResources().getDisplayMetrics().widthPixels;view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1800,View.MeasureSpec.EXACTLY));view.layout(0,0,width,view.getMeasuredHeight());}
}
