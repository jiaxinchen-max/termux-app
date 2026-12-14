package com.termux.app;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.ide.agent.IdeAgentChat;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

/** Same-device offscreen layout/draw comparison; does not claim window frame/jank measurements. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentChatPerformanceDeviceTest {
    @Test(timeout=180000) public void comparesThreeRoundsOfBaselineAndVirtualizedHistory()throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();List<IdeAgentChat.Message> messages=new ArrayList<>();
        for(int i=0;i<200;i++)messages.add(new IdeAgentChat.Message("probe-"+i,IdeAgentChat.ASSISTANT,"",String.format(Locale.ROOT,"MSG%03d ",i)+"Plain benchmark paragraph for chat layout. ".repeat(18),false));
        JSONArray rounds=new JSONArray();
        for(int round=0;round<3;round++)for(String type:Arrays.asList("AgentChatBaseline","IdeAgentChatView"))rounds.put(measure(app,type,messages).put("round",round));
        JSONObject proof=new JSONObject().put("kind","offscreen-layout-not-window-frames").put("width",1080).put("height",1800).put("sourceCharacters",messages.stream().mapToInt(m->m.text.length()).sum()).put("rounds",rounds);
        Files.write(new File(app.getExternalFilesDir(null),"ide-agent-chat-performance.json").toPath(),proof.toString(2).getBytes(StandardCharsets.UTF_8));
    }
    private static JSONObject measure(Context app,String name,List<IdeAgentChat.Message> messages)throws Exception {
        AtomicReference<ViewGroup> chat=new AtomicReference<>(),viewport=new AtomicReference<>();AtomicLong showNanos=new AtomicLong();long started=System.nanoTime();
        main(()->{try{Context context=new ContextThemeWrapper(app,R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            Class<?> type=Class.forName("com.termux.ui.activity."+name);Constructor<?> constructor=type.getDeclaredConstructor(Context.class,Runnable.class);constructor.setAccessible(true);
            ViewGroup view=(ViewGroup)constructor.newInstance(context,(Runnable)()->{});chat.set(view);
            if(view instanceof LinearLayout){ScrollView scroll=new ScrollView(context);scroll.addView(view,new ScrollView.LayoutParams(-1,-2));viewport.set(scroll);}else viewport.set(view);
            Method show=type.getDeclaredMethod("show",IdeAgentChat.Source.class,List.class);show.setAccessible(true);long before=System.nanoTime();show.invoke(view,null,messages);showNanos.set(System.nanoTime()-before);
        }catch(Exception error){throw new RuntimeException(error);}});
        try{
            AtomicBoolean ready=new AtomicBoolean();AtomicLong firstPaint=new AtomicLong();long deadline=SystemClock.uptimeMillis()+30000;
            while(!ready.get()&&SystemClock.uptimeMillis()<deadline){main(()->{layout(viewport.get());if(hasFixtureBody(chat.get())&&firstPaint.get()==0)firstPaint.set(System.nanoTime()-started);ready.set(name.equals("AgentChatBaseline")?bodies(chat.get())==200:((RecyclerView)chat.get()).getAdapter().getItemCount()==200);});if(!ready.get())SystemClock.sleep(16);}
            assertTrue("Layout never ready: "+name,ready.get());long readyNanos=System.nanoTime()-started;
            AtomicReference<JSONObject> result=new AtomicReference<>();
            main(()->{Bitmap bitmap=Bitmap.createBitmap(1080,1800,Bitmap.Config.ARGB_8888);try{
                List<Long> durations=new ArrayList<>();for(int i=0;i<15;i++){long before=System.nanoTime();viewport.get().forceLayout();chat.get().forceLayout();layout(viewport.get());viewport.get().draw(new Canvas(bitmap));durations.add(System.nanoTime()-before);}Collections.sort(durations);
                Runtime runtime=Runtime.getRuntime();result.set(new JSONObject().put("implementation",name).put("showMs",showNanos.get()/1e6).put("firstPaintMs",firstPaint.get()/1e6).put("fullPreparationMs",readyNanos/1e6).put("rowsAttached",chat.get().getChildCount()).put("bodyViews",bodies(chat.get())).put("layoutDrawMedianMs",durations.get(7)/1e6).put("layoutDrawMaxMs",durations.get(14)/1e6).put("heapUsedBytes",runtime.totalMemory()-runtime.freeMemory()));
            }catch(Exception error){throw new RuntimeException(error);}finally{bitmap.recycle();}});
            if(!name.equals("AgentChatBaseline"))assertTrue("Entire history inflated",chat.get().getChildCount()<60);
            return result.get();
        }finally{main(()->{try{((AutoCloseable)chat.get()).close();}catch(Exception error){throw new RuntimeException(error);}});}
    }
    private static void main(Runnable task){InstrumentationRegistry.getInstrumentation().runOnMainSync(task);}
    private static void layout(View view){view.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1800,View.MeasureSpec.EXACTLY));view.layout(0,0,1080,1800);}
    private static int bodies(View view){int count=view instanceof TextView&&view.getId()==R.id.ide_agent_message_body&&((TextView)view).length()>0?1:0;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)count+=bodies(((ViewGroup)view).getChildAt(i));return count;}
    private static boolean hasFixtureBody(View view){if(view instanceof TextView&&((TextView)view).getText().toString().contains("MSG"))return true;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(hasFixtureBody(((ViewGroup)view).getChildAt(i)))return true;return false;}
}
