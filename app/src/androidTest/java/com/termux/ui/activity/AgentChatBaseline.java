package com.termux.ui.activity;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Spanned;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.core.content.ContextCompat;
import com.termux.shared.markdown.MarkdownUtils;
import com.termux.ui.R;
import com.termux.ui.ide.agent.IdeAgentChat;
import java.util.*;

/** Benchmark-only snapshot from aa4b047b; never shipped in the production APK. Chat rows share one Markdown worker; user questions and tool output never merge with answers. */
final class AgentChatBaseline extends LinearLayout implements AutoCloseable {
    private final Runnable changed;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final TextView intro;
    private IdeAgentMarkdown markdown;
    private final LinkedHashMap<String,Row> rows=new LinkedHashMap<>();
    private IdeAgentChat.Source source;
    private List<IdeAgentChat.Message> history=Collections.emptyList(),live=Collections.emptyList();
    private Thread loader;private boolean loaded,closed;private long generation;
    AgentChatBaseline(Context context,Runnable changed){
        super(context);this.changed=changed;setOrientation(VERTICAL);setId(R.id.ide_agent_transcript);setPadding(dp(3),dp(4),dp(3),dp(8));
        intro=new TextView(context);intro.setText(R.string.ide_agent_intro);intro.setTextSize(12);intro.setGravity(Gravity.CENTER);intro.setTextColor(color(R.color.local_games_on_surface_secondary));
        markdown=new IdeAgentMarkdown(intro,changed);addView(intro,new LayoutParams(-1,-2));
    }
    void introduction(CharSequence value){intro.setText(value);}
    void show(IdeAgentChat.Source value,List<IdeAgentChat.Message> messages){
        if(closed)return;live=messages;
        if(source!=value){
            source=value;loaded=value==null;history=Collections.emptyList();long token=++generation;
            if(loader!=null)loader.interrupt();markdown.close();markdown=new IdeAgentMarkdown(intro,changed,value==null?null:value.project,value==null?null:value.conversation);rows.clear();removeAllViews();addView(intro);
            if(value!=null){loader=new Thread(()->{List<IdeAgentChat.Message> result=value.read();main.post(()->{if(closed||generation!=token)return;history=result;loaded=true;updateRows();});},"ide-agent-chat-history");loader.setDaemon(true);loader.start();}
        }
        if(value==null)loaded=true;
        if(loaded)updateRows();
    }
    private void updateRows(){
        List<IdeAgentChat.Message> messages=new ArrayList<>(history);messages.addAll(live);int length=0,first=messages.size();
        while(first>0&&messages.size()-first<IdeAgentChat.MAX_MESSAGES){int next=messages.get(first-1).text.length();if(length+next>IdeAgentChat.LIMIT&&first<messages.size())break;length+=next;first--;}
        messages=messages.subList(first,messages.size());Set<String> ids=new HashSet<>();for(IdeAgentChat.Message message:messages)ids.add(message.id);
        Iterator<Row> iterator=rows.values().iterator();while(iterator.hasNext()){Row row=iterator.next();if(!ids.contains(row.id)){markdown.forget(row.body);markdown.forget(row.previews);removeView(row);iterator.remove();}}
        intro.setVisibility(messages.isEmpty()?VISIBLE:GONE);
        for(IdeAgentChat.Message message:messages){Row row=rows.get(message.id);if(row==null){row=new Row(message);rows.put(message.id,row);addView(row,new LayoutParams(-1,-2));}row.update(message);}
        changed.run();
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);for(Row row:rows.values())row.width(w);}
    private final class Row extends FrameLayout {
        final String id;final LinearLayout bubble;final TextView label,body,previews;final boolean user,tool,thinking;
        IdeAgentChat.Message message;String shown;List<String> shownImages=Collections.emptyList();boolean expanded,shownStreaming;
        Row(IdeAgentChat.Message message){
            super(AgentChatBaseline.this.getContext());id=message.id;user=IdeAgentChat.USER.equals(message.role);tool=IdeAgentChat.TOOL.equals(message.role);thinking=IdeAgentChat.THINKING.equals(message.role);expanded=thinking&&message.streaming;
            setId(R.id.ide_agent_message);setTag(R.id.ide_agent_message_role,message.role);setPadding(0,dp(4),0,dp(4));
            bubble=new LinearLayout(getContext());bubble.setOrientation(VERTICAL);bubble.setPadding(dp(10),dp(7),dp(10),dp(7));
            GradientDrawable card=new GradientDrawable();card.setCornerRadius(dp(12));card.setColor(tool?Color.TRANSPARENT:color(user?R.color.ide_agent_send_surface:R.color.local_games_surface_high));
            if(!user&&!tool)card.setStroke(dp(1),color(R.color.local_games_outline));bubble.setBackground(card);
            FrameLayout.LayoutParams placement=new FrameLayout.LayoutParams(-2,-2,user?Gravity.RIGHT:Gravity.LEFT);addView(bubble,placement);
            label=new TextView(getContext());label.setTextSize(10);label.setGravity(user?Gravity.RIGHT:Gravity.LEFT);label.setSingleLine();label.setEllipsize(TextUtils.TruncateAt.END);
            label.setTextColor(color(user?R.color.ide_agent_send_foreground:R.color.local_games_on_surface_secondary));label.setPadding(0,0,0,dp(3));label.setVisibility(user?GONE:VISIBLE);bubble.addView(label);
            body=new TextView(getContext());body.setId(R.id.ide_agent_message_body);body.setTextSize(12);body.setTextIsSelectable(true);body.setLineSpacing(dp(2),1);
            body.setTextColor(color(user?R.color.ide_agent_send_foreground:R.color.local_games_on_surface));bubble.addView(body,new LayoutParams(-2,-2));
            previews=new TextView(getContext());previews.setId(R.id.ide_agent_message_images);previews.setContentDescription(getContext().getString(R.string.ide_agent_image));previews.setVisibility(GONE);bubble.addView(previews,new LayoutParams(-2,-2));
            if(thinking)body.setTextColor(color(R.color.local_games_on_surface_secondary));
            if(tool||thinking){body.setVisibility(expanded?VISIBLE:GONE);label.setPadding(0,0,0,0);bubble.setOnClickListener(v->{expanded=!expanded;update(this.message);changed.run();});}
            width(AgentChatBaseline.this.getWidth());
        }
        void width(int width){int limit=Math.max(dp(80),(int)((width>0?width:getResources().getDisplayMetrics().widthPixels)*.88f)-dp(26));body.setMaxWidth(limit);previews.setMaxWidth(limit);previews.setWidth(limit);label.setMaxWidth(limit);if(hasTable())body.setMinWidth(limit);}
        boolean hasTable(){CharSequence text=body.getText();return text instanceof Spanned&&Arrays.stream(((Spanned)text).getSpans(0,text.length(),Object.class)).anyMatch(span->span.getClass().getSimpleName().equals("TableSpan"));}
        void update(IdeAgentChat.Message value){
            message=value;String caption=user?getContext().getString(R.string.ide_agent_you):thinking?"思考":tool?(value.title.startsWith("工具")?value.title:"工具 · "+value.title):IdeAgentChat.ASSISTANT.equals(value.role)?"Agent":value.title;
            String title=(tool||thinking?(expanded?"▾ ":"▸ "):"")+caption;if(!TextUtils.equals(label.getText(),title))label.setText(title);setContentDescription(caption);body.setVisibility((tool||thinking)&&!expanded?GONE:VISIBLE);
            if(!shownImages.equals(value.images)){
                shownImages=value.images;previews.setVisibility(shownImages.isEmpty()?GONE:VISIBLE);StringBuilder imageText=new StringBuilder();
                for(String uri:shownImages)imageText.append("![").append(getContext().getString(R.string.ide_agent_image)).append("](<").append(uri).append(">)\n\n");
                markdown.renderInto(previews,imageText.toString(),false,()->{width(AgentChatBaseline.this.getWidth());changed.run();});
            }
            if(value.text.isEmpty()&&!value.images.isEmpty())body.setVisibility(GONE);
            if((tool||thinking)&&!expanded)return;
            if(Objects.equals(shown,value.text)&&shownStreaming==value.streaming)return;shown=value.text;shownStreaming=value.streaming;
            if(user){body.setText(value.text);return;}
            String text=tool?MarkdownUtils.getMarkdownCodeForString(value.text,true):value.text;
            if(text.isEmpty()){body.setText(R.string.ide_agent_thinking);return;}
            markdown.renderInto(body,text,value.streaming,()->{width(AgentChatBaseline.this.getWidth());changed.run();});
        }
    }
    @Override public void close(){closed=true;generation++;if(loader!=null)loader.interrupt();main.removeCallbacksAndMessages(null);markdown.close();}
    private int color(int resource){return ContextCompat.getColor(getContext(),resource);}
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
