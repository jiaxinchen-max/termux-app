package com.termux.ui.activity;

import android.content.Context;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.core.content.ContextCompat;
import com.termux.ui.R;
import com.termux.ui.ide.agent.*;
import java.util.*;
import java.util.concurrent.*;
import java.text.DateFormat;

/** Project conversation navigation. Stream deltas update rows without rescanning storage. */
final class IdeAgentHistoryPanel extends LinearLayout implements AutoCloseable {
    interface Host {void open(String id);void create();void deleted(String id);void renamed();}
    private final IdeAgentWorkspace workspace;
    private final Host host;
    private final LinearLayout entries;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Map<String,TextView> details=new HashMap<>();
    private final Map<String,String> times=new HashMap<>();
    private final Runnable load=this::load;
    private boolean closed,loading,again;
    private long generation;

    IdeAgentHistoryPanel(Context context,IdeAgentWorkspace workspace,Host host){
        super(context);this.workspace=workspace;this.host=host;setOrientation(VERTICAL);setId(R.id.ide_agent_history_list);
        LinearLayout bar=new LinearLayout(context);bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView title=new TextView(context);title.setText(R.string.ide_agent_history);title.setTextSize(12);title.setPadding(dp(8),0,0,0);bar.addView(title,new LayoutParams(0,dp(36),1));
        Button create=IdeWorkspaceToolbar.iconButton(context,R.string.ide_agent_new_chat,R.drawable.local_games_ic_add);create.setId(R.id.ide_agent_new_conversation);create.setOnClickListener(v->host.create());bar.addView(create,new LayoutParams(dp(36),dp(36)));addView(bar);
        ScrollView scroll=new ScrollView(context);entries=new LinearLayout(context);entries.setOrientation(VERTICAL);scroll.addView(entries);addView(scroll,new LayoutParams(-1,0,1));refresh();
    }
    void refresh(){if(closed)return;removeCallbacks(load);postDelayed(load,120);}
    void changed(IdeAgentClient client){
        if(closed)return;TextView row=details.get(client.conversationId);
        if(row==null){refresh();return;}row.setText(detail(client.conversationId,client));
    }
    private String detail(String id,IdeAgentClient client){return times.getOrDefault(id,"")+(client==null?"":" · "+state(client));}
    private String state(IdeAgentClient client){
        if(workspace.deleting(client.conversationId))return getContext().getString(R.string.ide_agent_deleting);
        if(client.approval!=null)return getContext().getString(R.string.ide_agent_waiting_approval);
        if(client.closed())return getContext().getString(R.string.ide_agent_stopped);
        return client.running?client.status:client.status.equals("就绪")?getContext().getString(R.string.ide_agent_completed):client.status;
    }
    private void load(){
        if(closed)return;if(loading){again=true;return;}loading=true;long epoch=++generation;
        String selected=workspace.selected();List<String> live=new ArrayList<>();for(IdeAgentClient client:workspace.clients())live.add(client.conversationId);
        worker.execute(()->{
            List<IdeAgentStore.Conversation> result=new ArrayList<>();Exception failure=null;
            try{
                result.addAll(workspace.store.list());Set<String> ids=new HashSet<>();for(IdeAgentStore.Conversation c:result)ids.add(c.id);
                live.add(selected);for(String id:live)if(ids.add(id))result.add(workspace.store.load(id));
                result.sort((a,b)->Long.compare(b.updated,a.updated));
            }catch(Exception error){failure=error;}
            List<IdeAgentStore.Conversation> values=result;Exception error=failure;
            post(()->{if(closed||epoch!=generation)return;loading=false;if(error!=null)error(error);else render(values);if(again){again=false;refresh();}});
        });
    }
    private void render(List<IdeAgentStore.Conversation> values){
        entries.removeAllViews();details.clear();times.clear();
        for(IdeAgentStore.Conversation value:values){
            LinearLayout row=new LinearLayout(getContext());row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(8),dp(5),dp(2),dp(5));
            boolean selected=value.id.equals(workspace.selected());row.setBackgroundResource(selected?R.color.local_games_selected_surface:R.drawable.ide_bg_sidebar_button);
            row.setContentDescription(value.title);row.setTag(value);row.setOnClickListener(v->{if(!workspace.deleting(value.id))host.open(value.id);});
            LinearLayout labels=new LinearLayout(getContext());labels.setOrientation(VERTICAL);
            TextView title=new TextView(getContext());title.setText(value.title);title.setTextSize(13);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);title.setTextColor(color(R.color.local_games_on_surface));labels.addView(title);
            TextView detail=new TextView(getContext());detail.setTextSize(10);detail.setMaxLines(2);detail.setEllipsize(TextUtils.TruncateAt.END);detail.setTextColor(color(R.color.local_games_on_surface_secondary));
            times.put(value.id,DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(value.updated)));
            IdeAgentClient live=workspace.peek(value.id);detail.setText(detail(value.id,live));details.put(value.id,detail);labels.addView(detail);
            row.addView(labels,new LayoutParams(0,-2,1));Button more=IdeWorkspaceToolbar.iconButton(getContext(),R.string.ide_more,R.drawable.browser_ic_more_vert);more.setOnClickListener(v->menu(more,value));row.addView(more,new LayoutParams(dp(32),dp(36)));
            row.setEnabled(!workspace.deleting(value.id));entries.addView(row,new LayoutParams(-1,-2));
        }
    }
    private void menu(View anchor,IdeAgentStore.Conversation value){
        if(workspace.deleting(value.id))return;
        androidx.appcompat.widget.PopupMenu menu=new androidx.appcompat.widget.PopupMenu(getContext(),anchor);
        IdeAgentClient live=workspace.peek(value.id);
        if(live!=null&&live.running)menu.getMenu().add(R.string.ide_agent_stop).setOnMenuItemClickListener(i->{workspace.stop(value.id);changed(live);return true;});
        menu.getMenu().add(R.string.ide_agent_rename).setOnMenuItemClickListener(i->{rename(value);return true;});
        menu.getMenu().add(R.string.ide_agent_delete_conversation).setOnMenuItemClickListener(i->{delete(value);return true;});menu.show();
    }
    private void rename(IdeAgentStore.Conversation value){
        EditText input=new EditText(getContext());input.setSingleLine();input.setText(value.title);
        new FrostedDialogBuilder(getContext()).setTitle(R.string.ide_agent_rename).setView(input).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
            try{workspace.store.rename(value.id,input.getText().toString());IdeAgentClient client=workspace.peek(value.id);if(client!=null)client.title=workspace.store.load(value.id).title;refresh();host.renamed();}catch(Exception error){error(error);}
        }).show();
    }
    private void delete(IdeAgentStore.Conversation value){
        IdeAgentClient client=workspace.peek(value.id);boolean running=client!=null&&client.running;
        new FrostedDialogBuilder(getContext()).setTitle(R.string.ide_agent_delete_conversation).setMessage(running?R.string.ide_agent_stop_delete_note:R.string.ide_agent_delete_note).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
            if(closed||workspace.deleting(value.id))return;
            workspace.delete(value.id).whenComplete((result,error)->{if(closed)return;if(error!=null)error(new Exception(error));else host.deleted(value.id);refresh();});refresh();
        }).show();
    }
    private void error(Exception error){Toast.makeText(getContext(),String.valueOf(error.getMessage()),Toast.LENGTH_LONG).show();}
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private int color(int id){return ContextCompat.getColor(getContext(),id);}
    @Override public void close(){closed=true;generation++;removeCallbacks(load);worker.shutdown();}
}
