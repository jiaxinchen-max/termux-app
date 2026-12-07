package com.termux.ui.ide;

import android.content.Context;
import android.view.View;
import android.widget.*;
import androidx.appcompat.widget.TooltipCompat;
import com.termux.ui.R;
import java.io.File;
import java.util.*;
import java.util.function.*;

/** A view of the service-owned session. Detaching this view never stops the program. */
@androidx.annotation.RequiresApi(26)
@android.annotation.SuppressLint("ViewConstructor") // Built programmatically with its session callbacks.
public final class IdeDebugPanel extends LinearLayout {
    private final File project;
    private final Runnable launch,stop;
    private final BiConsumer<String,Integer> navigate;
    private final Consumer<IdeBreakpointStore.Point> breakpointMenu;
    private final TextView status;
    private final LinearLayout rows;
    private final Map<String,Boolean> expanded=new HashMap<>();
    private final Map<String,List<String>> children=new HashMap<>();
    private final List<Button> controls=new ArrayList<>();
    private final String[] actions={"start","pause","continue","step-over","step-into","step-out","stop"};
    private long revision=-1,epoch=-1;
    private String request="";
    private List<IdeBreakpointStore.Point> points=Collections.emptyList();
    public IdeDebugPanel(Context c,File project,Runnable launch,Runnable stop,BiConsumer<String,Integer> navigate,Consumer<IdeBreakpointStore.Point> breakpointMenu) {
        super(c);this.project=project;this.launch=launch;this.stop=stop;this.navigate=navigate;this.breakpointMenu=breakpointMenu;setOrientation(VERTICAL);
        HorizontalScrollView bar=new HorizontalScrollView(c);LinearLayout icons=new LinearLayout(c);bar.addView(icons);addView(bar,new LayoutParams(-1,-2));
        int[] labels={R.string.ide_debug_start,R.string.ide_debug_pause,R.string.ide_debug_continue,R.string.ide_debug_over,R.string.ide_debug_into,R.string.ide_debug_out,R.string.ide_debug_stop};
        int[] drawables={R.drawable.ide_ic_debug,R.drawable.ide_ic_pause,R.drawable.local_games_ic_play,R.drawable.ide_ic_step_over,R.drawable.ide_ic_step_into,R.drawable.ide_ic_step_out,R.drawable.ide_ic_close};
        for(int i=0;i<actions.length;i++) {
            final String action=actions[i];Button b=new Button(c);b.setText("");b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(dp(10),0,dp(10),0);
            android.graphics.drawable.Drawable d=androidx.appcompat.content.res.AppCompatResources.getDrawable(c,drawables[i]);
            if(d!=null){d=d.mutate();androidx.core.graphics.drawable.DrawableCompat.setTint(d,androidx.core.content.ContextCompat.getColor(c,R.color.local_games_primary_text));d.setBounds(0,0,dp(20),dp(20));b.setCompoundDrawables(d,null,null,null);}
            b.setContentDescription(c.getText(labels[i]));TooltipCompat.setTooltipText(b,c.getText(labels[i]));b.setOnClickListener(v->{if(action.equals("start"))launch.run();else if(action.equals("stop"))stop.run();else {IdeDebugSession s=session();if(s!=null)s.control(action);}});
            icons.addView(b,new LayoutParams(dp(40),dp(44)));controls.add(b);
        }
        status=label("");status.setTextIsSelectable(true);addView(status,new LayoutParams(-1,-2));
        ScrollView scroll=new ScrollView(c);rows=new LinearLayout(c);rows.setOrientation(VERTICAL);scroll.addView(rows);addView(scroll,new LayoutParams(-1,0,1));
        expanded.put("stack",true);expanded.put("variables",true);expanded.put("breakpoints",true);refresh();
    }
    private IdeDebugSession session(){IdeDebugSession s=IdeDebugSession.current();return s!=null&&s.belongsTo(project)?s:null;}
    public void breakpoints(List<IdeBreakpointStore.Point> value){points=value;revision=-1;refresh();}
    public void refresh() {
        IdeDebugSession s=session();IdeDebugSession.Snapshot v=s==null?null:s.snapshot();long next=v==null?0:v.revision;
        if(next==revision&&Objects.equals(request,v==null?"":v.request))return;revision=next;request=v==null?"":v.request;
        if(v==null||v.pause!=epoch||!v.paused){children.clear();epoch=v==null?-1:v.pause;}
        status.setText(v==null?getContext().getString(R.string.ide_debug_ready):v.phase+(v.message.isEmpty()?"":" · "+v.message));
        boolean active=v!=null&&v.active&&!v.stopping,paused=active&&v.ready&&v.paused;
        for(int i=0;i<actions.length;i++){String a=actions[i];boolean enable=a.equals("start")?!active:a.equals("stop")?active:a.equals("pause")?active&&v.ready&&v.phase.equals("running"):paused;controls.get(i).setEnabled(enable);controls.get(i).setAlpha(enable?1f:.35f);}
        rows.removeAllViews();
        section("threads",R.string.ide_debug_threads,()->{if(v!=null)for(int i=0;i+2<v.threads.size();i+=3){String id=v.threads.get(i);row((id.equals(v.thread)?"● ":"")+v.threads.get(i+1)+" · "+v.threads.get(i+2),()->s.thread(id));}});
        section("stack",R.string.ide_debug_stack,()->{if(v!=null)for(int i=0;i+3<v.frames.size();i+=4){String id=v.frames.get(i),path=v.frames.get(i+2);int line=integer(v.frames.get(i+3));row((id.equals(v.frame)?"● ":"")+v.frames.get(i+1)+"\n"+path+":"+line,()->{s.frame(id);navigate.accept(path,line);});}});
        section("variables",R.string.ide_debug_variables,()->{if(v!=null)variables(s,v.variables,0,new HashSet<>());});
        section("breakpoints",R.string.ide_debug_breakpoints,()->{for(IdeBreakpointStore.Point p:points){String binding=p.enabled?"pending":"disabled";if(s!=null)try{binding=v.bindings.getOrDefault(s.sources.key(p.path,s.java)+":"+p.line,binding);}catch(Exception ignored){}row(p.path+":"+p.line+" · "+binding,()->breakpointMenu.accept(p));}});
    }
    private void section(String key,int title,Runnable content){boolean open=expanded.getOrDefault(key,false);row((open?"▾ ":"▸ ")+getContext().getString(title),()->{expanded.put(key,!open);revision=-1;refresh();});if(open)content.run();}
    private void variables(IdeDebugSession session,List<String> data,int depth,Set<String> visited) {
        if(depth>8||rows.getChildCount()>500)return;
        for(int i=0;i+3<data.size();i+=4){String handle=data.get(i+3),key=handle+":0";boolean open=children.containsKey(key);String indent=new String(new char[depth]).replace("\0","  ");
            row(indent+(handle.isEmpty()?"":open?"▾ ":"▸ ")+data.get(i)+" = "+data.get(i+1)+"\n"+indent+data.get(i+2),()->{if(handle.isEmpty())return;if(open){children.remove(key);revision=-1;refresh();}else load(session,handle,0);});
            if(open&&visited.add(handle)){variables(session,children.get(key),depth+1,visited);List<String> page=children.get(key);int offset=50;while(page!=null&&page.size()==200&&offset<=1000){final int from=offset;page=children.get(handle+":"+offset);if(page==null){row(indent+"  …",()->load(session,handle,from));break;}variables(session,page,depth+1,visited);offset+=50;}visited.remove(handle);}
        }
    }
    private void load(IdeDebugSession session,String handle,int offset){long pause=epoch;session.children(handle,offset,result->post(()->{IdeDebugSession.Snapshot now=session.snapshot();if(isAttachedToWindow()&&now.paused&&now.pause==pause){children.put(handle+":"+offset,result);revision=-1;refresh();}}));}
    private TextView label(String text){TextView t=new TextView(getContext());t.setText(text);t.setTextSize(12);t.setTextColor(androidx.core.content.ContextCompat.getColor(getContext(),R.color.local_games_primary_text));t.setPadding(dp(8),dp(6),dp(8),dp(6));return t;}
    private void row(String text,Runnable click){TextView t=label(text);t.setOnClickListener(v->click.run());rows.addView(t,new LayoutParams(-1,-2));}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private static int integer(String v){try{return Integer.parseInt(v);}catch(NumberFormatException bad){return -1;}}
}
