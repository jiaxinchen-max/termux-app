package com.termux.ui.activity;

import android.app.Activity;
import android.view.View;
import android.widget.*;
import com.termux.ui.R;
import com.termux.ui.ide.agent.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import java.lang.reflect.*;
import java.util.function.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeAgentMetricsUiTest {
    @Rule public org.junit.rules.TemporaryFolder temporary=new org.junit.rules.TemporaryFolder();
    private static void event(IdeAgentClient client,JSONObject value)throws Exception {Method m=IdeAgentClient.class.getDeclaredMethod("event",JSONObject.class);m.setAccessible(true);m.invoke(client,value);}
    private static TextView status(IdeAgentPanel panel)throws Exception {Field f=IdeAgentPanel.class.getDeclaredField("status");f.setAccessible(true);return (TextView)f.get(panel);}
    private static void layout(View root){root.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1000,View.MeasureSpec.EXACTLY));root.layout(0,0,600,1000);}
    @Test public void tooltipAndAccessibilityRetainMetricsAcrossPanelRecreationWithoutExtraHeight()throws Exception {
        try(ActivityController<Activity> lifecycle=Robolectric.buildActivity(Activity.class).setup().visible()){
            Activity activity=lifecycle.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            FrameLayout root=new FrameLayout(activity);activity.setContentView(root);
            IdeAgentClient client=new IdeAgentClient(activity,temporary.newFolder("project"),true,new IdeAgentSettings("http://127.0.0.1:1/v1","fixture","fixture",0),temporary.newFolder("state"));client.running=true;
            try(IdeImeController controller=new IdeImeController(activity,root,focus->null)){
                IdeAgentPanel.Host host=new IdeAgentPanel.Host(){
                    public IdeAgentClient client(boolean fresh){return client;}public IdeAgentClient resume(String id){return client;}
                    public void beforeSend(Runnable send){send.run();}
                    public IdeAgentKeysBar keyboard(EditText input,BooleanSupplier visible,Predicate<String> navigate){return new IdeAgentKeysBar(activity,root,input,visible,controller,navigate);}
                    public void runningChanged(){}public void finished(){}public String selection(){return "";}
                };
                IdeAgentPanel panel=new IdeAgentPanel(activity,host,()->{});root.addView(panel,new FrameLayout.LayoutParams(-1,-1));layout(root);
                int children=panel.getChildCount(),height=status(panel).getHeight();String visible=status(panel).getText().toString();
                event(client,new JSONObject().put("type","context_usage").put("tokens",44298).put("localTokens",44298).put("source","estimated")
                    .put("breakdown",new JSONObject().put("summary",1225).put("rules",19488).put("recent",15884).put("fixed",7701)));
                event(client,new JSONObject().put("type","request_state").put("phase","attempt").put("request_id","ui").put("attempt",0));
                event(client,new JSONObject().put("type","request_metrics").put("request_id","ui").put("attempt",0).put("purpose","main").put("status","stop")
                    .put("input_tokens",100).put("output_tokens",20).put("cache_read_tokens",50).put("elapsed_ms",400).put("first_response_ms",100));
                panel.changed();layout(root);
                assertEquals(children,panel.getChildCount());assertEquals(height,status(panel).getHeight());assertEquals(visible,status(panel).getText().toString());
                assertTrue(status(panel).getTooltipText().toString().contains("命中 50.0%"));assertTrue(status(panel).getContentDescription().toString().contains("首字 未产生正文"));
                assertTrue(status(panel).getTooltipText().toString().contains("本地预估输入 44298"));assertTrue(status(panel).getTooltipText().toString().contains("摘要 1225"));
                assertTrue(status(panel).getContentDescription().toString().contains("上次主请求实际输入 100"));
                String tooltip=status(panel).getTooltipText().toString();panel.detach();root.removeAllViews();
                IdeAgentPanel restored=new IdeAgentPanel(activity,host,()->{});root.addView(restored);layout(root);
                assertEquals(tooltip,status(restored).getTooltipText().toString());restored.detach();
            }finally{client.close();}
        }
    }
}
