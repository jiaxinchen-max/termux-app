package com.termux.ui.activity;

import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.*;
import com.termux.ui.R;
import com.termux.ui.ide.agent.IdeAgentChat;
import com.termux.ui.ide.agent.IdeAgentTextBlocks;
import java.util.*;
import java.util.concurrent.*;

/** Virtualized message fragments; the document worker owns parsing, history and diffs. */
final class IdeAgentChatView extends RecyclerView implements AutoCloseable {
    private final Runnable changed;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService documents=Executors.newSingleThreadExecutor(r->new Thread(r,"ide-agent-chat-document"));
    private final ChatAdapter adapter=new ChatAdapter();
    private final Set<String> expanded=new HashSet<>(),collapsedThinking=new HashSet<>();
    private final Map<String,Long> stableIds=new HashMap<>();
    private final Map<String,IdeAgentChat.Message> currentMessages=new HashMap<>();
    private long nextId;
    private IdeAgentMarkdown markdown;
    private Document document;
    private Request pending;
    private boolean working,closed,constrained;
    private String introduction;
    private final String waiting;
    private List<IdeAgentChat.Message> live=Collections.emptyList();
    private final ComponentCallbacks2 memory=new ComponentCallbacks2(){
        @Override public void onTrimMemory(int level){if(level>=TRIM_MEMORY_RUNNING_LOW)trimMemory();}
        @Override public void onLowMemory(){trimMemory();}
        @Override public void onConfigurationChanged(Configuration configuration){}
    };
    private final class WarmLayout extends LinearLayoutManager {
        WarmLayout(Context context){super(context);}
        @Override protected void calculateExtraLayoutSpace(State state,int[] space){
            int height=Math.max(0,getHeight()-getPaddingTop()-getPaddingBottom());
            space[0]=space[1]=constrained?0:height*2;
        }
    }
    private static final class Document {
        final IdeAgentChat.Source source;final IdeAgentMarkdown markdown;
        List<IdeAgentChat.Message> history;boolean contentPrepared;
        List<Item> rows=Collections.emptyList();
        final Map<String,IdeAgentTextBlocks.Cursor> cursors=new HashMap<>();
        final Map<String,Prepared> prepared=new HashMap<>();
        Document(IdeAgentChat.Source source,IdeAgentMarkdown markdown){this.source=source;this.markdown=markdown;}
    }
    private static final class Prepared {
        final IdeAgentChat.Message message;final boolean open;final List<Item> rows;
        Prepared(IdeAgentChat.Message message,boolean open,List<Item> rows){this.message=message;this.open=open;this.rows=rows;}
        boolean matches(IdeAgentChat.Message value,boolean expanded){return open==expanded&&message.streaming==value.streaming
            &&message.role.equals(value.role)&&message.title.equals(value.title)&&message.text.equals(value.text)&&message.images.equals(value.images);}
    }
    private static final class Request {
        final Document document;final List<IdeAgentChat.Message> live;final Set<String> expanded,collapsed;
        final String intro;final boolean fromEnd;final int firstPaintCharacters;
        Request(Document document,List<IdeAgentChat.Message> live,Set<String> expanded,Set<String> collapsed,String intro,boolean fromEnd,int firstPaintCharacters){
            this.document=document;this.live=live;this.expanded=new HashSet<>(expanded);this.collapsed=new HashSet<>(collapsed);this.intro=intro;this.fromEnd=fromEnd;this.firstPaintCharacters=firstPaintCharacters;
        }
    }
    private static final class Item {
        final String id;final IdeAgentChat.Message message;final Spanned text;final boolean first,preview,expanded;
        Item(String id,IdeAgentChat.Message message,Spanned text,boolean first,boolean preview,boolean expanded){
            this.id=id;this.message=message;this.text=text;this.first=first;this.preview=preview;this.expanded=expanded;
        }
        boolean same(Item other){return first==other.first&&preview==other.preview&&expanded==other.expanded&&Objects.equals(text,other.text)
            &&message.role.equals(other.message.role)&&message.title.equals(other.message.title);}
    }
    IdeAgentChatView(Context context,Runnable changed){
        super(context);this.changed=changed;setId(R.id.ide_agent_transcript);setPadding(dp(3),dp(4),dp(3),dp(8));
        setLayoutManager(new WarmLayout(context));setItemAnimator(null);setItemViewCacheSize(12);
        setPreserveFocusAfterLayout(false);adapter.setHasStableIds(true);setAdapter(adapter);
        introduction=context.getString(R.string.ide_agent_intro);
        waiting=context.getString(R.string.ide_agent_thinking);
        getContext().getApplicationContext().registerComponentCallbacks(memory);
        show(null,Collections.emptyList());
    }
    void introduction(CharSequence value){introduction=value.toString();request();}
    void show(IdeAgentChat.Source source,List<IdeAgentChat.Message> messages){
        if(closed)return;live=messages;
        if(document==null||document.source!=source){
            Document old=document;
            markdown=new IdeAgentMarkdown(new TextView(getContext()),changed,source==null?null:source.project,source==null?null:source.conversation);
            document=new Document(source,markdown);expanded.clear();collapsedThinking.clear();stableIds.clear();currentMessages.clear();
            releaseChildren();setAdapter(null);getRecycledViewPool().clear();adapter.items=Collections.emptyList();setAdapter(adapter);
            if(old!=null)old.markdown.close();
        }
        request();
    }
    private synchronized void request(){
        if(closed||document==null)return;
        int height=getHeight()>0?getHeight():getResources().getDisplayMetrics().heightPixels;
        int width=getWidth()>0?getWidth():getResources().getDisplayMetrics().widthPixels;
        int firstPaintCharacters=Math.max(4096,Math.min(16384,2*(height/Math.max(1,dp(20)))*(width/Math.max(1,dp(7)))));
        pending=new Request(document,new ArrayList<>(live),expanded,collapsedThinking,introduction,((LinearLayoutManager)getLayoutManager()).getStackFromEnd(),firstPaintCharacters);
        if(!working){working=true;documents.execute(this::drain);}
    }
    private void drain(){
        for(;;){
            final Request request;
            synchronized(this){if(closed||pending==null){working=false;return;}request=pending;pending=null;}
            try {
            Document doc=request.document;
            if(doc.history==null)doc.history=doc.source==null?Collections.emptyList():doc.source.read();
            List<IdeAgentChat.Message> all=new ArrayList<>(doc.history);all.addAll(request.live);
            int first=all.size(),characters=0;
            while(first>0&&all.size()-first<IdeAgentChat.MAX_MESSAGES){int length=all.get(first-1).text.length();if(characters+length>IdeAgentChat.LIMIT&&first<all.size())break;characters+=length;first--;}
            List<IdeAgentChat.Message> window=all.subList(first,all.size());
            if(!doc.contentPrepared&&!window.isEmpty()){
                int from=request.fromEnd?window.size():0,to=from,budget=0;
                while((request.fromEnd?from>0:to<window.size())&&budget<request.firstPaintCharacters){
                    if(request.fromEnd)budget+=window.get(--from).text.length();else budget+=window.get(to++).text.length();
                }
                if(to-from<window.size())publish(doc,prepare(doc,request,window.subList(from,to)));
                doc.contentPrepared=true;
            }
            List<Item> rows=prepare(doc,request,window);
            Set<String> retainedMessages=new HashSet<>();for(IdeAgentChat.Message message:window)retainedMessages.add(message.id);
            doc.cursors.keySet().retainAll(retainedMessages);doc.prepared.keySet().retainAll(retainedMessages);
            publish(doc,rows);
            } catch(CancellationException cancelled) {
                synchronized(this){working=false;}return;
            } catch(RuntimeException failure) {
                // A malformed/restored message must not permanently stop subsequent snapshots.
                android.util.Log.e("IdeAgentChat", "Unable to prepare chat snapshot", failure);
            }
        }
    }
    private List<Item> prepare(Document doc,Request request,List<IdeAgentChat.Message> messages){
            List<Item> rows=new ArrayList<>();
            if(messages.isEmpty()){
                IdeAgentChat.Message intro=new IdeAgentChat.Message("introduction",IdeAgentChat.SYSTEM,"",request.intro,false);
                rows.add(new Item("introduction",intro,new SpannedString(request.intro),true,false,true));
            }
            for(IdeAgentChat.Message message:messages){
                if(Thread.currentThread().isInterrupted())throw new CancellationException();
                boolean thinking=message.role.equals(IdeAgentChat.THINKING),tool=message.role.equals(IdeAgentChat.TOOL);
                boolean open=(!thinking&&!tool)||request.expanded.contains(message.id)||(thinking&&message.streaming&&!request.collapsed.contains(message.id));
                Prepared cached=doc.prepared.get(message.id);
                if(cached!=null&&cached.matches(message,open)){rows.addAll(cached.rows);continue;}
                int rowStart=rows.size();
                IdeAgentTextBlocks.Cursor cursor=doc.cursors.computeIfAbsent(message.id,key->new IdeAgentTextBlocks.Cursor());
                List<Spanned> blocks=open?doc.markdown.blocks(message.text,message.streaming,tool||message.role.equals(IdeAgentChat.USER),cursor):Collections.emptyList();
                if(open&&!tool&&!message.role.equals(IdeAgentChat.USER)&&message.text.isEmpty()&&message.images.isEmpty())blocks=Collections.singletonList(new SpannedString(waiting));
                if(blocks.isEmpty())blocks=Collections.singletonList(new SpannedString(""));
                for(int i=0;i<blocks.size();i++)rows.add(new Item(message.id+":"+i,message,blocks.get(i),i==0,false,open));
                if(!message.images.isEmpty()){
                    StringBuilder images=new StringBuilder();for(String uri:message.images)images.append("![image](<").append(uri).append(">)\n\n");
                    List<Spanned> previews=doc.markdown.blocks(images.toString(),false,false);
                    for(int i=0;i<previews.size();i++)rows.add(new Item(message.id+":image:"+i,message,previews.get(i),false,true,open));
                }
                doc.prepared.put(message.id,new Prepared(message,open,new ArrayList<>(rows.subList(rowStart,rows.size()))));
            }
            return rows;
    }
    private void publish(Document doc,List<Item> rows){
            List<Item> previous=doc.rows;
            DiffUtil.DiffResult diff=DiffUtil.calculateDiff(new DiffUtil.Callback(){
                public int getOldListSize(){return previous.size();}public int getNewListSize(){return rows.size();}
                public boolean areItemsTheSame(int a,int b){return previous.get(a).id.equals(rows.get(b).id);}
                public boolean areContentsTheSame(int a,int b){return previous.get(a).same(rows.get(b));}
            },false);
            doc.rows=rows;
            main.post(()->{
                if(closed||document!=doc)return;
                for(Item row:rows)if(!stableIds.containsKey(row.id))stableIds.put(row.id,++nextId);
                Set<String> retained=new HashSet<>();for(Item row:rows)retained.add(row.id);stableIds.keySet().retainAll(retained);
                currentMessages.clear();for(Item row:rows)currentMessages.put(row.message.id,row.message);
                adapter.items=rows;diff.dispatchUpdatesTo(adapter);changed.run();
            });
    }
    private final class ChatAdapter extends Adapter<Holder>{
        List<Item> items=Collections.emptyList();
        @Override public int getItemCount(){return items.size();}
        @Override public long getItemId(int position){Long id=stableIds.get(items.get(position).id);return id==null?NO_ID:id;}
        @Override public Holder onCreateViewHolder(ViewGroup parent,int type){return new Holder();}
        @Override public void onBindViewHolder(Holder holder,int position){holder.bind(items.get(position));}
        @Override public void onViewRecycled(Holder holder){holder.release();}
    }
    private final class Holder extends ViewHolder {
        final FrameLayout frame;final LinearLayout bubble;final TextView label,body;Item item;
        IdeAgentMarkdown owner;
        Holder(){
            super(new FrameLayout(getContext()));frame=(FrameLayout)itemView;
            frame.setId(R.id.ide_agent_message);frame.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
            bubble=new LinearLayout(getContext());bubble.setOrientation(LinearLayout.VERTICAL);
            frame.addView(bubble,new FrameLayout.LayoutParams(-2,-2,Gravity.LEFT));
            label=new TextView(getContext());label.setTextSize(10);label.setSingleLine();label.setEllipsize(TextUtils.TruncateAt.END);bubble.addView(label);
            body=new TextView(getContext());body.setTextSize(12);body.setTextIsSelectable(true);body.setLineSpacing(dp(2),1);bubble.addView(body,new LinearLayout.LayoutParams(-2,-2));
            bubble.setOnClickListener(v->{
                if(item==null)return;String id=item.message.id;
                if(item.message.role.equals(IdeAgentChat.TOOL)||item.message.role.equals(IdeAgentChat.THINKING)){
                    if(item.expanded){expanded.remove(id);collapsedThinking.add(id);}else{expanded.add(id);collapsedThinking.remove(id);}request();
                }
            });
            body.setCustomSelectionActionModeCallback(new ActionMode.Callback(){
                public boolean onCreateActionMode(ActionMode mode,Menu menu){menu.add(0,0x6167656e,0,R.string.ide_agent_copy_message);return true;}
                public boolean onPrepareActionMode(ActionMode mode,Menu menu){return false;}
                public boolean onActionItemClicked(ActionMode mode,MenuItem action){
                    if(action.getItemId()!=0x6167656e||item==null)return false;
                    IdeAgentChat.Message message=currentMessages.get(item.message.id);
                    if(message==null)return false;
                    ((android.content.ClipboardManager)getContext().getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Agent",message.text));mode.finish();return true;
                }
                public void onDestroyActionMode(ActionMode mode){}
            });
        }
        void bind(Item value){
            release();item=value;owner=markdown;
            boolean user=value.message.role.equals(IdeAgentChat.USER),tool=value.message.role.equals(IdeAgentChat.TOOL),thinking=value.message.role.equals(IdeAgentChat.THINKING);
            frame.setTag(R.id.ide_agent_message_role,value.message.role);
            frame.setPadding(0,value.first?dp(4):0,0,0);bubble.setPadding(dp(10),value.first?dp(7):0,dp(10),dp(2));
            FrameLayout.LayoutParams placement=(FrameLayout.LayoutParams)bubble.getLayoutParams();placement.gravity=user?Gravity.RIGHT:Gravity.LEFT;bubble.setLayoutParams(placement);
            GradientDrawable background=new GradientDrawable();background.setCornerRadius(dp(12));background.setColor(tool?Color.TRANSPARENT:color(user?R.color.ide_agent_send_surface:R.color.local_games_surface_high));if(!user&&!tool)background.setStroke(dp(1),color(R.color.local_games_outline));bubble.setBackground(background);
            String caption=user?getContext().getString(R.string.ide_agent_you):thinking?"思考":tool?(value.message.title.startsWith("工具")?value.message.title:"工具 · "+value.message.title):value.message.role.equals(IdeAgentChat.ASSISTANT)?"Agent":value.message.title;
            label.setText((tool||thinking?(value.expanded?"▾ ":"▸ "):"")+caption);label.setVisibility(!value.first||user||caption.isEmpty()?GONE:VISIBLE);
            label.setTextColor(color(R.color.local_games_on_surface_secondary));frame.setContentDescription(caption);
            body.setId(value.preview?R.id.ide_agent_message_images:R.id.ide_agent_message_body);
            body.setTextColor(color(user?R.color.ide_agent_send_foreground:thinking?R.color.local_games_on_surface_secondary:R.color.local_games_on_surface));
            int width=Math.max(dp(80),(int)((getWidth()>0?getWidth():getResources().getDisplayMetrics().widthPixels)*.88f)-dp(26));
            body.setMaxWidth(width);label.setMaxWidth(width);body.setMinWidth(0);body.setVisibility(value.text.length()==0?GONE:VISIBLE);
            body.setTypeface(tool?android.graphics.Typeface.MONOSPACE:android.graphics.Typeface.DEFAULT);
            if((user||tool)&&!value.preview)body.setText(value.text);else owner.bind(body,value.text);
            if(value.text.getSpans(0,value.text.length(),io.noties.markwon.ext.tables.TableSpan.class).length>0)body.setMinWidth(width);
        }
        void release(){if(owner!=null)owner.unbind(body);else body.setText("");owner=null;item=null;}
    }
    private void releaseChildren(){for(int i=0;i<getChildCount();i++){ViewHolder holder=getChildViewHolder(getChildAt(i));if(holder instanceof Holder)((Holder)holder).release();}}
    private void trimMemory(){
        if(closed)return;constrained=true;setItemViewCacheSize(2);getRecycledViewPool().clear();requestLayout();
        Document doc=document;if(doc!=null)documents.execute(()->doc.markdown.trimFragments(64000));
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);if(w!=oldw&&oldw>0)adapter.notifyItemRangeChanged(0,adapter.getItemCount());}
    @Override public void close(){
        synchronized(this){if(closed)return;closed=true;pending=null;}
        getContext().getApplicationContext().unregisterComponentCallbacks(memory);releaseChildren();setAdapter(null);getRecycledViewPool().clear();
        currentMessages.clear();stableIds.clear();live=Collections.emptyList();
        main.removeCallbacksAndMessages(null);documents.shutdownNow();
        IdeAgentMarkdown renderer=markdown;if(renderer!=null)renderer.close();
    }
    private int color(int resource){return ContextCompat.getColor(getContext(),resource);}
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
