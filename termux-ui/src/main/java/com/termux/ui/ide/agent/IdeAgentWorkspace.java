package com.termux.ui.ide.agent;

import android.content.Context;
import android.os.Parcelable;
import org.json.JSONObject;
import java.io.File;
import java.util.*;

/** Retained project owner: changing the displayed conversation never closes its task. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentWorkspace implements AutoCloseable {
    public interface Listener {
        void changed(IdeAgentClient client);
        void finished(IdeAgentClient client);
        default void selectionChanged(){}
    }
    public static final class ViewState {
        public Parcelable scroll;
        public boolean following = true;
    }
    private final Context context;
    public final File project;
    public final IdeAgentStore store;
    private final Map<String,IdeAgentClient> clients = new LinkedHashMap<>();
    private final Map<String,ViewState> states = new HashMap<>();
    private final Map<String,IdeAgentClient.Listener> observers = new HashMap<>();
    private final Set<String> deleting=new HashSet<>();
    private Listener listener;
    private String selected;
    private boolean closed;

    public IdeAgentWorkspace(Context context,File project)throws Exception {
        this.context=context.getApplicationContext();this.project=project.getCanonicalFile();
        store=new IdeAgentStore(new File(context.getNoBackupFilesDir(),"ide-agent"),this.project);
        selected=store.current(false).id;
    }
    public String selected(){return selected;}
    public void listen(Listener value){listener=value;}
    public ViewState state(String id){return states.computeIfAbsent(id,key->new ViewState());}
    public Collection<IdeAgentClient> clients(){return new ArrayList<>(clients.values());}
    public IdeAgentClient peek(String id){return clients.get(id);}
    public IdeAgentClient current()throws Exception{return client(selected);}
    public IdeAgentClient create()throws Exception {
        requireOpen();String id=store.current(true).id;selected=id;return client(id);
    }
    public IdeAgentClient select(String id)throws Exception {
        requireOpen();store.load(id);IdeAgentClient result=client(id);store.activate(id);selected=id;return result;
    }
    public IdeAgentClient client(String id)throws Exception {
        if(deleting.contains(id))throw new java.io.IOException("会话正在删除");
        requireOpen();IdeAgentClient existing=clients.get(id);
        if(existing!=null&&!existing.closed())return existing;
        IdeAgentClient next=new IdeAgentClient(context,project,id);
        track(next);return next;
    }
    @androidx.annotation.VisibleForTesting
    public void attach(IdeAgentClient client)throws Exception {
        requireOpen();if(!project.equals(client.project))throw new java.io.IOException("会话不属于当前工程");
        selected=client.conversationId;store.activate(selected);track(client);
    }
    private void track(IdeAgentClient next){
        String id=next.conversationId;
        clients.put(id,next);
        next.listen(new IdeAgentClient.Listener(){
            private boolean current(){return clients.get(id)==next;}
            @Override public void changed(){
                if(!current())return;
                if(listener!=null)listener.changed(next);
                IdeAgentClient.Listener view=observers.get(id);if(view!=null)view.changed();
            }
            @Override public void approval(JSONObject request){
                if(!current())return;
                if(listener!=null)listener.changed(next);
                IdeAgentClient.Listener view=observers.get(id);if(view!=null)view.approval(request);
            }
            @Override public void finished(){
                if(!current())return;
                if(listener!=null)listener.finished(next);
                IdeAgentClient.Listener view=observers.get(id);if(view!=null)view.finished();
            }
        });
    }
    public void observe(IdeAgentClient client,IdeAgentClient.Listener value){
        if(value==null)observers.remove(client.conversationId);
        else {observers.put(client.conversationId,value);value.changed();if(client.approval!=null)value.approval(client.approval);}
    }
    public void stop(String id){IdeAgentClient client=clients.get(id);if(client!=null)client.close();}
    public boolean deleting(String id){return deleting.contains(id);}
    public java.util.concurrent.CompletableFuture<Void> delete(String id){
        java.util.concurrent.CompletableFuture<Void> result=new java.util.concurrent.CompletableFuture<>();
        if(!deleting.add(id)){result.completeExceptionally(new java.io.IOException("会话正在删除"));return result;}
        final IdeAgentAttachments.Draft draft;
        try{
            draft=IdeAgentAttachments.draft(store.directory(id));
            if(draft.busy||draft.returning||draft.pdf!=null)throw new java.io.IOException("附件仍在导入或选择，请完成后重试删除");
            draft.deleted=true;
        }catch(Exception error){deleting.remove(id);result.completeExceptionally(error);return result;}
        IdeAgentClient client=clients.get(id);stop(id);
        if(listener!=null&&client!=null)listener.changed(client);
        new Thread(()->{
            Exception failure=null;
            try{
                if(client!=null&&!client.awaitClosed(12000))throw new java.io.IOException("会话仍在停止，请稍后重试");
                store.delete(id);
            }catch(Exception error){failure=error;}
            Exception error=failure;
            new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{
                deleting.remove(id);
                if(error!=null){draft.deleted=false;result.completeExceptionally(error);if(listener!=null&&client!=null)listener.changed(client);return;}
                forget(id);
                try{if(!closed&&id.equals(selected))selected=store.current(true).id;result.complete(null);if(listener!=null)listener.selectionChanged();}
                catch(Exception next){result.completeExceptionally(next);}
            });
        },"agent-conversation-delete").start();return result;
    }
    /** Call after the target client has stopped and its durable lease was released. */
    public void forget(String id){clients.remove(id);states.remove(id);observers.remove(id);}
    public boolean running(){for(IdeAgentClient client:clients.values())if(client.running)return true;return false;}
    public void detach(){listener=null;observers.clear();for(IdeAgentClient client:clients.values())client.ideUi(null);}
    private void requireOpen(){if(closed)throw new IllegalStateException("Agent workspace is closed");}
    @Override public void close(){if(closed)return;closed=true;detach();for(IdeAgentClient client:clients.values())client.close();}
}
