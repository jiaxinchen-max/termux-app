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
import java.util.*;
import java.util.concurrent.*;

/** Virtualized natural messages; the document worker owns parsing, history and diffs. */
final class IdeAgentChatView extends RecyclerView implements AutoCloseable {
    private final Runnable changed;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService documents=Executors.newSingleThreadExecutor(r->new Thread(r,"ide-agent-chat-document"));
    private final ChatAdapter adapter=new ChatAdapter();
    private final Set<String> expanded=new HashSet<>(),collapsedThinking=new HashSet<>();
    private final Map<String,Long> stableIds=new HashMap<>();
    private final Map<String,IdeAgentChat.Message> currentMessages=new HashMap<>();
    private java.util.function.Consumer<IdeAgentChat.ForkPoint> fork;
    private java.util.function.BooleanSupplier canFork=()->false;
    private static final int COPY_MESSAGE=0x6167656e,FORK_MESSAGE=0x6167656f;
    private IdeAgentMarkdown markdown;
    private Document document;
    private Request pending;
    private boolean working,closed,constrained;
    private String introduction;
    private final String waiting;
    private List<IdeAgentChat.Message> live=Collections.emptyList();
    private boolean paging,latestWindow=true,follow=true;
    private int windowStart,windowEnd,requestedMove;
    private float touchY;
    private static final Object CONTENT=new Object();
    private final ComponentCallbacks2 memory=new ComponentCallbacks2(){
        @Override public void onTrimMemory(int level){if(level>=TRIM_MEMORY_RUNNING_LOW)trimMemory();}
        @Override public void onLowMemory(){trimMemory();}
        @Override public void onConfigurationChanged(Configuration configuration){}
    };
    private final class WarmLayout extends LinearLayoutManager {
        WarmLayout(Context context){super(context);}
        // The panel supplies the viewport. Auto-measure lays out against temporary parent
        // heights and carries those offsets into the final viewport on streaming updates.
        @Override public boolean isAutoMeasureEnabled(){return false;}
        @Override protected void calculateExtraLayoutSpace(State state,int[] space){
            int height=Math.max(0,getHeight()-getPaddingTop()-getPaddingBottom());
            space[0]=space[1]=constrained?0:height*2;
        }
    }
    private static final class Document {
        final IdeAgentChat.Source source;final IdeAgentMarkdown markdown;
        List<IdeAgentChat.Message> history;boolean contentPrepared,initialized,refreshed,latest=true;int first,end;
        List<Item> rows=Collections.emptyList();
        final Map<String,Prepared> prepared=new HashMap<>();
        Document(IdeAgentChat.Source source,IdeAgentMarkdown markdown){this.source=source;this.markdown=markdown;}
    }
    private static final class Prepared {
        final IdeAgentChat.Message message;final boolean open;final List<Item> rows;
        Prepared(IdeAgentChat.Message message,boolean open,List<Item> rows){this.message=message;this.open=open;this.rows=rows;}
        boolean matches(IdeAgentChat.Message value,boolean expanded){return open==expanded&&message.streaming==value.streaming
            &&message.role.equals(value.role)&&message.title.equals(value.title)&&message.text.equals(value.text)&&message.images.equals(value.images)&&Objects.equals(message.code,value.code)&&Objects.equals(message.forkPoint,value.forkPoint);}
    }
    private static final class Request {
        final Document document;final List<IdeAgentChat.Message> live;final Set<String> expanded,collapsed;
        final String intro;final boolean fromEnd;final int firstPaintCharacters;
        final int move,visibleFirst,visibleLast;final boolean follow;
        Request(Document document,List<IdeAgentChat.Message> live,Set<String> expanded,Set<String> collapsed,String intro,boolean fromEnd,int firstPaintCharacters,int move,int visibleFirst,int visibleLast,boolean follow){
            this.document=document;this.live=live;this.expanded=new HashSet<>(expanded);this.collapsed=new HashSet<>(collapsed);this.intro=intro;this.fromEnd=fromEnd;this.firstPaintCharacters=firstPaintCharacters;
            this.move=move;this.visibleFirst=visibleFirst;this.visibleLast=visibleLast;
            this.follow=follow;
        }
    }
    private static final class Item {
        final String id;final IdeAgentChat.Message message;final Spanned text,images;final boolean expanded;
        Item(IdeAgentChat.Message message,Spanned text,Spanned images,boolean expanded){
            id=message.id;this.message=message;this.text=text;this.images=images;this.expanded=expanded;
        }
        boolean same(Item other){return expanded==other.expanded&&message.text.equals(other.message.text)&&message.images.equals(other.message.images)&&message.streaming==other.message.streaming
            &&message.role.equals(other.message.role)&&message.title.equals(other.message.title)&&Objects.equals(message.code,other.message.code)&&Objects.equals(message.forkPoint,other.message.forkPoint);}
    }
    IdeAgentChatView(Context context,Runnable changed){
        super(context);this.changed=changed;setId(R.id.ide_agent_transcript);setPadding(dp(3),dp(4),dp(3),dp(8));
        WarmLayout layout=new WarmLayout(context);layout.setStackFromEnd(true);setLayoutManager(layout);setItemAnimator(null);setItemViewCacheSize(12);
        setPreserveFocusAfterLayout(false);adapter.setHasStableIds(true);setAdapter(adapter);
        introduction=context.getString(R.string.ide_agent_intro);
        waiting=context.getString(R.string.ide_agent_thinking);
        getContext().getApplicationContext().registerComponentCallbacks(memory);
        addOnScrollListener(new OnScrollListener(){@Override public void onScrolled(RecyclerView view,int dx,int dy){if(dy!=0)edge(dy<0?-1:1);}});
        addOnItemTouchListener(new SimpleOnItemTouchListener(){@Override public boolean onInterceptTouchEvent(RecyclerView view,MotionEvent event){
            if(event.getActionMasked()==MotionEvent.ACTION_DOWN)touchY=event.getY();
            if(event.getActionMasked()==MotionEvent.ACTION_MOVE&&Math.abs(event.getY()-touchY)>ViewConfiguration.get(getContext()).getScaledTouchSlop())edge(event.getY()>touchY?-1:1);
            return false;
        }});
        show(null,Collections.emptyList());
    }
    void introduction(CharSequence value){introduction=value.toString();request();}
    void forks(java.util.function.BooleanSupplier enabled,java.util.function.Consumer<IdeAgentChat.ForkPoint> action){canFork=enabled;fork=action;}
    void show(IdeAgentChat.Source source,List<IdeAgentChat.Message> messages){
        if(closed)return;live=messages;
        if(document==null||document.source!=source){
            Document old=document;
            if(old!=null&&source!=null&&old.source!=null&&source.conversation.equals(old.source.conversation)){
                Document next=new Document(source,markdown);next.rows=adapter.items;next.first=windowStart;next.end=windowEnd;next.latest=latestWindow;next.initialized=true;next.contentPrepared=true;next.refreshed=true;document=next;
                request();return;
            }
            markdown=new IdeAgentMarkdown(new TextView(getContext()),changed,source==null?null:source.project,source==null?null:source.conversation);
            document=new Document(source,markdown);expanded.clear();collapsedThinking.clear();stableIds.clear();currentMessages.clear();
            paging=false;latestWindow=true;windowStart=windowEnd=requestedMove=0;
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
        LinearLayoutManager layout=(LinearLayoutManager)getLayoutManager();
        int first=layout.findFirstVisibleItemPosition(),last=layout.findLastVisibleItemPosition();
        int move=requestedMove!=0?requestedMove:pending!=null&&pending.document==document?pending.move:0;requestedMove=0;
        pending=new Request(document,new ArrayList<>(live),expanded,collapsedThinking,introduction,true,firstPaintCharacters,move,windowStart+Math.max(0,first),windowStart+Math.max(0,last),follow);
        if(!working){working=true;documents.execute(this::drain);}
    }
    private void drain(){
        for(;;){
            final Request request;
            synchronized(this){if(closed||pending==null){working=false;return;}request=pending;pending=null;}
            try {
            Document doc=request.document;
            if(doc.history==null)doc.history=doc.source==null?Collections.emptyList():doc.source.indexed();
            List<IdeAgentChat.Message> all=new AbstractList<IdeAgentChat.Message>(){
                @Override public int size(){return doc.history.size()+request.live.size();}
                @Override public IdeAgentChat.Message get(int i){return i<doc.history.size()?doc.history.get(i):request.live.get(i-doc.history.size());}
            };
            int end=Math.min(doc.end,all.size()),first=Math.min(doc.first,end);
            if(!doc.initialized||request.move==2||(doc.latest&&request.move==0&&request.follow)){end=all.size();first=backward(all,end,IdeAgentChat.MAX_MESSAGES,IdeAgentChat.LIMIT);}
            else if(request.move<0){first=backward(all,first,50,40000);end=forward(all,first,IdeAgentChat.MAX_MESSAGES,IdeAgentChat.LIMIT);end=Math.min(all.size(),Math.max(end,request.visibleLast+1));}
            else if(request.move>0){end=forward(all,end,50,40000);first=backward(all,end,IdeAgentChat.MAX_MESSAGES,IdeAgentChat.LIMIT);first=Math.min(first,request.visibleFirst);}
            doc.first=Math.max(0,first);doc.end=end;doc.latest=end==all.size();doc.initialized=true;
            List<IdeAgentChat.Message> window=all.subList(doc.first,end);
            if(!doc.contentPrepared&&!window.isEmpty()){
                int from=request.fromEnd?window.size():0,to=from,budget=0;
                while((request.fromEnd?from>0:to<window.size())&&budget<request.firstPaintCharacters){
                    if(request.fromEnd)budget+=window.get(--from).text.length();else budget+=window.get(to++).text.length();
                }
                // Initial paint is always the tail; publish matching window coordinates.
                if(to-from<window.size())publish(doc,prepare(doc,request,window.subList(from,to)),doc.first+from,doc.first+to,doc.latest);
                doc.contentPrepared=true;
            }
            List<Item> rows=prepare(doc,request,window);
            Set<String> retainedMessages=new HashSet<>();for(IdeAgentChat.Message message:window)retainedMessages.add(message.id);
            doc.prepared.keySet().retainAll(retainedMessages);
            publish(doc,rows,doc.first,doc.end,doc.latest);
            } catch(CancellationException cancelled) {
                synchronized(this){working=false;}return;
            } catch(RuntimeException failure) {
                // A malformed/restored message must not permanently stop subsequent snapshots.
                android.util.Log.e("IdeAgentChat", "Unable to prepare chat snapshot", failure);
            }
        }
    }
    private static int backward(List<IdeAgentChat.Message> all,int end,int count,int budget){int first=end,characters=0;while(first>0&&end-first<count){int n=all.get(first-1).text.length();if(first<end&&characters+n>budget)break;characters+=n;first--;}return first;}
    private static int forward(List<IdeAgentChat.Message> all,int first,int count,int budget){int end=first,characters=0;while(end<all.size()&&end-first<count){int n=all.get(end).text.length();if(end>first&&characters+n>budget)break;characters+=n;end++;}return end;}
    private void edge(int direction){
        if(closed||paging||adapter.items.isEmpty())return;
        LinearLayoutManager layout=(LinearLayoutManager)getLayoutManager();
        boolean near=direction<0?windowStart>0&&layout.findFirstVisibleItemPosition()<=6:!latestWindow&&layout.findLastVisibleItemPosition()>=adapter.items.size()-7;
        if(near){paging=true;requestedMove=direction;request();}
    }
    boolean atLatestWindow(){return latestWindow;}
    void following(boolean value){follow=value;}
    void latest(){if(!latestWindow||paging){paging=true;requestedMove=2;request();}}
    private List<Item> prepare(Document doc,Request request,List<IdeAgentChat.Message> messages){
            List<Item> rows=new ArrayList<>();
            if(messages.isEmpty()){
                IdeAgentChat.Message intro=new IdeAgentChat.Message("introduction",IdeAgentChat.SYSTEM,"",request.intro,false);
                rows.add(new Item(intro,new SpannedString(request.intro),new SpannedString(""),true));
            }
            for(IdeAgentChat.Message message:messages){
                if(Thread.currentThread().isInterrupted())throw new CancellationException();
                boolean thinking=message.role.equals(IdeAgentChat.THINKING),code=message.role.equals(IdeAgentChat.TOOL_CODE),tool=message.role.equals(IdeAgentChat.TOOL)||code;
                boolean open=(!thinking&&!tool)||request.expanded.contains(message.id)||((thinking||code)&&message.streaming&&!request.collapsed.contains(message.id));
                Prepared cached=doc.prepared.get(message.id);
                if(cached!=null&&cached.matches(message,open)){rows.addAll(cached.rows);continue;}
                int rowStart=rows.size();
                Spanned text=new SpannedString(""),preview=new SpannedString("");
                if(open){
                    List<Spanned> rendered=code?doc.markdown.toolBlocks(message):doc.markdown.blocks(message.text,message.streaming,tool||message.role.equals(IdeAgentChat.USER),message.id);
                    if(!rendered.isEmpty())text=rendered.get(0);
                    if(!tool&&!message.role.equals(IdeAgentChat.USER)&&message.text.isEmpty()&&message.images.isEmpty())text=new SpannedString(waiting);
                }
                if(!message.images.isEmpty()){
                    StringBuilder images=new StringBuilder();for(String uri:message.images)images.append("![image](<").append(uri).append(">)\n\n");
                    List<Spanned> previews=doc.markdown.blocks(images.toString(),false,false,message.id+":images");
                    if(!previews.isEmpty())preview=previews.get(0);
                }
                rows.add(new Item(message,text,preview,open));
                doc.prepared.put(message.id,new Prepared(message,open,new ArrayList<>(rows.subList(rowStart,rows.size()))));
            }
            return rows;
    }
    private void publish(Document doc,List<Item> rows,int first,int end,boolean latest){
            List<Item> previous=doc.rows;
            DiffUtil.DiffResult diff=DiffUtil.calculateDiff(new DiffUtil.Callback(){
                public int getOldListSize(){return previous.size();}public int getNewListSize(){return rows.size();}
                public boolean areItemsTheSame(int a,int b){return previous.get(a).id.equals(rows.get(b).id);}
                public boolean areContentsTheSame(int a,int b){return previous.get(a).same(rows.get(b));}
                @Override public Object getChangePayload(int a,int b){return CONTENT;}
            },false);
            doc.rows=rows;
            main.post(()->{
                if(closed||document!=doc)return;
                LinearLayoutManager layout=(LinearLayoutManager)getLayoutManager();int visible=layout.findFirstVisibleItemPosition();
                View anchor=visible<0?null:layout.findViewByPosition(visible);String anchorId=visible>=0&&visible<adapter.items.size()?adapter.items.get(visible).id:null;
                int offset=anchor==null?0:anchor.getTop()-getPaddingTop();boolean moved=first!=windowStart;
                for(Item row:rows)if(!stableIds.containsKey(row.id)){long hash=0xcbf29ce484222325L;for(int i=0;i<row.id.length();i++)hash=(hash^row.id.charAt(i))*0x100000001b3L;stableIds.put(row.id,hash==NO_ID?0:hash);}
                Set<String> retained=new HashSet<>();for(Item row:rows)retained.add(row.id);stableIds.keySet().retainAll(retained);
                currentMessages.clear();for(Item row:rows)currentMessages.put(row.message.id,row.message);
                windowStart=first;windowEnd=end;latestWindow=latest;paging=false;
                adapter.items=rows;diff.dispatchUpdatesTo(adapter);
                boolean restored=false;
                if(anchorId!=null)for(int i=0;i<rows.size();i++)if(anchorId.equals(rows.get(i).id)){if(moved||doc.refreshed)layout.scrollToPositionWithOffset(i,offset);restored=true;break;}
                if(!follow&&!restored&&visible>=0&&!rows.isEmpty())layout.scrollToPositionWithOffset(Math.min(visible,rows.size()-1),offset);
                doc.refreshed=false;
                changed.run();
            });
    }
    private final class ChatAdapter extends Adapter<Holder>{
        List<Item> items=Collections.emptyList();
        @Override public int getItemCount(){return items.size();}
        @Override public long getItemId(int position){Long id=stableIds.get(items.get(position).id);return id==null?NO_ID:id;}
        @Override public Holder onCreateViewHolder(ViewGroup parent,int type){return new Holder();}
        @Override public void onBindViewHolder(Holder holder,int position){holder.bind(items.get(position));}
        @Override public void onBindViewHolder(Holder holder,int position,List<Object> payloads){holder.bind(items.get(position));}
        @Override public void onViewRecycled(Holder holder){holder.release();}
    }
    private final class Holder extends ViewHolder {
        final FrameLayout frame;final LinearLayout bubble;final TextView label,body,previews;Item item;
        IdeAgentMarkdown owner;
        Holder(){
            super(new FrameLayout(getContext()));frame=(FrameLayout)itemView;
            frame.setId(R.id.ide_agent_message);frame.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
            bubble=new LinearLayout(getContext());bubble.setOrientation(LinearLayout.VERTICAL);
            frame.addView(bubble,new FrameLayout.LayoutParams(-2,-2,Gravity.LEFT));
            label=new TextView(getContext());label.setTextSize(10);label.setSingleLine();label.setEllipsize(TextUtils.TruncateAt.END);bubble.addView(label);
            body=new TextView(getContext());body.setTextSize(12);body.setTextIsSelectable(true);body.setLineSpacing(dp(2),1);bubble.addView(body,new LinearLayout.LayoutParams(-2,-2));
            previews=new TextView(getContext());previews.setId(R.id.ide_agent_message_images);previews.setContentDescription(getContext().getString(R.string.ide_agent_image));bubble.addView(previews,new LinearLayout.LayoutParams(-2,-2));
            bubble.setOnClickListener(v->{
                if(item==null)return;String id=item.message.id;
                if(item.message.role.equals(IdeAgentChat.TOOL)||item.message.role.equals(IdeAgentChat.TOOL_CODE)||item.message.role.equals(IdeAgentChat.THINKING)){
                    if(item.expanded){expanded.remove(id);collapsedThinking.add(id);}else{expanded.add(id);collapsedThinking.remove(id);}request();
                }
            });
            bubble.setOnLongClickListener(this::messageMenu);label.setOnLongClickListener(this::messageMenu);previews.setOnLongClickListener(this::messageMenu);
            body.setCustomSelectionActionModeCallback(new ActionMode.Callback(){
                public boolean onCreateActionMode(ActionMode mode,Menu menu){menu.add(0,COPY_MESSAGE,0,R.string.ide_agent_copy_message);updateFork(menu);return true;}
                public boolean onPrepareActionMode(ActionMode mode,Menu menu){updateFork(menu);return true;}
                private void updateFork(Menu menu){menu.removeItem(FORK_MESSAGE);if(forkable())menu.add(0,FORK_MESSAGE,1,R.string.ide_agent_fork_message);}
                public boolean onActionItemClicked(ActionMode mode,MenuItem action){
                    if(item==null)return false;
                    IdeAgentChat.Message message=currentMessages.get(item.message.id);
                    if(message==null)return false;
                    if(action.getItemId()==FORK_MESSAGE){if(forkable())fork.accept(message.forkPoint);mode.finish();return true;}
                    if(action.getItemId()!=COPY_MESSAGE)return false;
                    ((android.content.ClipboardManager)getContext().getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("Agent",message.text));mode.finish();return true;
                }
                public void onDestroyActionMode(ActionMode mode){}
            });
        }
        boolean forkable(){IdeAgentChat.Message message=item==null?null:currentMessages.get(item.message.id);return fork!=null&&canFork.getAsBoolean()&&message!=null&&message.forkPoint!=null&&!message.streaming&&!message.error;}
        boolean messageMenu(View anchor){
            if(!forkable())return false;
            androidx.appcompat.widget.PopupMenu menu=new androidx.appcompat.widget.PopupMenu(new androidx.appcompat.view.ContextThemeWrapper(getContext(),R.style.ThemeOverlay_TermuxLocalGames_IdePopup),anchor);
            menu.getMenu().add(0,FORK_MESSAGE,0,R.string.ide_agent_fork_message).setOnMenuItemClickListener(action->{if(forkable())fork.accept(currentMessages.get(item.message.id).forkPoint);return true;});
            menu.show();return true;
        }
        void bind(Item value){
            Item before=item;boolean reuse=before!=null&&before.id.equals(value.id)&&owner==markdown;
            if(!reuse)release();item=value;owner=markdown;
            boolean user=value.message.role.equals(IdeAgentChat.USER),tool=value.message.role.equals(IdeAgentChat.TOOL)||value.message.role.equals(IdeAgentChat.TOOL_CODE),thinking=value.message.role.equals(IdeAgentChat.THINKING);
            frame.setTag(R.id.ide_agent_message_role,value.message.role);
            frame.setPadding(0,dp(4),0,0);bubble.setPadding(dp(10),dp(7),dp(10),dp(2));
            FrameLayout.LayoutParams placement=(FrameLayout.LayoutParams)bubble.getLayoutParams();placement.gravity=user?Gravity.RIGHT:Gravity.LEFT;bubble.setLayoutParams(placement);
            GradientDrawable background=new GradientDrawable();background.setCornerRadius(getResources().getDimension(R.dimen.ui_corner_radius_bubble));background.setColor(tool?Color.TRANSPARENT:color(user?R.color.ide_agent_send_surface:R.color.local_games_surface_high));if(!user&&!tool)background.setStroke(dp(1),color(R.color.local_games_outline));bubble.setBackground(background);
            String caption=user?getContext().getString(R.string.ide_agent_you):thinking?"思考":tool?(value.message.title.startsWith("工具")?value.message.title:"工具 · "+value.message.title):value.message.role.equals(IdeAgentChat.ASSISTANT)?"Agent":value.message.title;
            label.setText((tool||thinking?(value.expanded?"▾ ":"▸ "):"")+caption);label.setVisibility(user||caption.isEmpty()?GONE:VISIBLE);
            label.setTextColor(color(R.color.local_games_on_surface_secondary));frame.setContentDescription(caption);
            body.setId(R.id.ide_agent_message_body);
            body.setTextColor(color(user?R.color.ide_agent_send_foreground:thinking?R.color.local_games_on_surface_secondary:R.color.local_games_on_surface));
            int width=Math.max(dp(80),(int)((getWidth()>0?getWidth():getResources().getDisplayMetrics().widthPixels)*.88f)-dp(26));
            body.setMaxWidth(width);label.setMaxWidth(width);previews.setMaxWidth(width);
            boolean table=value.text.getSpans(0,value.text.length(),io.noties.markwon.ext.tables.TableSpan.class).length>0;
            body.setMinWidth(table?width:0);body.setVisibility(value.text.length()==0?GONE:VISIBLE);
            boolean code=value.message.role.equals(IdeAgentChat.TOOL_CODE)&&value.message.code!=null;
            body.setTypeface(tool&&!code?android.graphics.Typeface.MONOSPACE:android.graphics.Typeface.DEFAULT);
            if(!reuse||before.expanded!=value.expanded||!before.message.text.equals(value.message.text)||before.message.streaming!=value.message.streaming||!Objects.equals(before.message.code,value.message.code)){if(user||tool&&!code)body.setText(value.text);else owner.bind(body,value.text);}
            previews.setVisibility(value.images.length()==0?GONE:VISIBLE);
            if(!reuse||!before.message.images.equals(value.message.images)){if(value.images.length()>0)owner.bind(previews,value.images);else owner.unbind(previews);}
        }
        void release(){if(owner!=null){owner.unbind(body);owner.unbind(previews);}else{body.setText("");previews.setText("");}owner=null;item=null;}
    }
    private void releaseChildren(){for(int i=0;i<getChildCount();i++){ViewHolder holder=getChildViewHolder(getChildAt(i));if(holder instanceof Holder)((Holder)holder).release();}}
    private void trimMemory(){
        if(closed)return;constrained=true;setItemViewCacheSize(2);getRecycledViewPool().clear();requestLayout();
        Document doc=document;if(doc!=null)documents.execute(()->doc.markdown.trimFragments(64000));
    }
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){super.onLayout(changed,left,top,right,bottom);if(!closed)this.changed.run();}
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
