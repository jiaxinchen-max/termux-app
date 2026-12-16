package com.termux.ui.activity;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Spanned;
import android.text.SpannableStringBuilder;
import android.text.SpannedString;
import android.widget.TextView;
import android.widget.ImageView;
import android.text.style.ClickableSpan;
import android.text.method.LinkMovementMethod;
import android.text.TextPaint;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.graphics.Rect;
import org.commonmark.node.*;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import com.termux.ui.R;
import io.noties.markwon.AbstractMarkwonPlugin;
import io.noties.markwon.Markwon;
import io.noties.markwon.MarkwonConfiguration;
import io.noties.markwon.MarkwonSpansFactory;
import io.noties.markwon.SoftBreakAddsNewLinePlugin;
import io.noties.markwon.core.MarkwonTheme;
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin;
import io.noties.markwon.ext.tables.TablePlugin;
import io.noties.markwon.ext.tables.TableTheme;
import io.noties.markwon.ext.tables.TableRowSpan;
import io.noties.markwon.syntax.SyntaxHighlightPlugin;
import io.noties.markwon.syntax.Prism4jThemeDefault;
import io.noties.markwon.syntax.Prism4jThemeDarkula;
import io.noties.markwon.image.*;
import io.noties.markwon.image.data.DataUriSchemeHandler;
import io.noties.markwon.image.AsyncDrawableScheduler;
import io.noties.prism4j.Prism4j;
import io.noties.prism4j.annotations.PrismBundle;
import com.termux.ui.ide.agent.IdeAgentToolOutput;
import com.termux.ui.ide.agent.IdeStreamingMarkdown;
import com.termux.ui.ide.agent.IdeAgentChat;
import java.io.File;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Uses the existing Markwon engine off the UI thread, with one coalesced pending snapshot. */
@PrismBundle(include={"java","kotlin","groovy","c","cpp","json","markup","python","javascript"},
    grammarLocatorClassName=".IdeAgentGrammarLocator")
final class IdeAgentMarkdown implements AutoCloseable {
    private final Markwon markwon;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"ide-agent-markdown");t.setDaemon(true);return t;});
    private final ExecutorService images=Executors.newFixedThreadPool(2,r->{Thread t=new Thread(r,"ide-agent-images");t.setDaemon(true);return t;});
    private final TextView output;
    private final Runnable rendered;
    private File historyDirectory;
    private List<IdeAgentToolOutput> history=Collections.emptyList();
    private final Map<TextView,State> states=new IdentityHashMap<>();
    private final LinkedHashMap<TextView,Snapshot> pending=new LinkedHashMap<>();
    private boolean working,closed;
    private androidx.appcompat.app.AlertDialog viewer;
    // Worker-confined completed messages; table spans are isolated by message identity.
    private final LinkedHashMap<FragmentKey,Spanned> fragments=new LinkedHashMap<>(32,.75f,true);
    private static final class FragmentKey {
        final Object owner;final String source;
        FragmentKey(Object owner,String source){this.owner=owner;this.source=source;}
        @Override public boolean equals(Object other){if(!(other instanceof FragmentKey))return false;FragmentKey key=(FragmentKey)other;return Objects.equals(owner,key.owner)&&source.equals(key.source);}
        @Override public int hashCode(){return Objects.hash(owner,source);}
    }
    private int fragmentCharacters;
    private int fragmentBudget=480000;
    private long parsedCharacters, cacheHits;
    private static final class State {String source="";File directory;long generation;boolean streaming;}
    private static final class Snapshot {
        final String text;final long generation;final File directory;final List<IdeAgentToolOutput> tools;
        final TextView target;final Runnable rendered;final State state;final boolean streaming;
        Snapshot(TextView target,Runnable rendered,String text,File directory,List<IdeAgentToolOutput> tools,State state){
            this.target=target;this.rendered=rendered;this.text=text;this.directory=directory;this.tools=tools;this.state=state;generation=state.generation;streaming=state.streaming;
        }
    }
    IdeAgentMarkdown(TextView output,Runnable rendered){this(output,rendered,null,null);}
    IdeAgentMarkdown(TextView output,Runnable rendered,File project,File conversation){
        this.output=output;this.rendered=rendered;Context context=output.getContext();
        int foreground=ContextCompat.getColor(context,R.color.local_games_on_surface);
        int background=ColorUtils.compositeColors(ContextCompat.getColor(context,R.color.local_games_surface_pressed),
            ContextCompat.getColor(context,R.color.local_games_background));
        int link=ContextCompat.getColor(context,R.color.local_games_primary_text);
        TableTheme table=TableTheme.buildWithDefaults(context)
            .tableBorderColor(ContextCompat.getColor(context,R.color.local_games_outline))
            .tableHeaderRowBackgroundColor(background).tableOddRowBackgroundColor(background)
            .tableEvenRowBackgroundColor(android.graphics.Color.TRANSPARENT).build();
        boolean dark=ColorUtils.calculateLuminance(ContextCompat.getColor(context,R.color.local_games_background))<.5;
        IdeAgentLocalImages localImages=new IdeAgentLocalImages(project,conversation);
        ImagesPlugin imagePlugin=ImagesPlugin.create(plugin->plugin.executorService(images).addSchemeHandler(DataUriSchemeHandler.create())
            .addSchemeHandler(new IdeAgentImageHandler()).addSchemeHandler(localImages).defaultMediaDecoder(DefaultDownScalingMediaDecoder.create(context.getResources(),1024,1024)));
        markwon=Markwon.builder(context).usePlugin(SoftBreakAddsNewLinePlugin.create())
            .usePlugin(StrikethroughPlugin.create()).usePlugin(TablePlugin.create(table))
            .usePlugin(new AbstractMarkwonPlugin(){
                @Override public void configureConfiguration(@NonNull MarkwonConfiguration.Builder builder){imagePlugin.configureConfiguration(builder);builder.imageSizeResolver(new ImageSizeResolverDef(){@Override public Rect resolveImageSize(@NonNull AsyncDrawable drawable){Rect size=super.resolveImageSize(drawable);int max=Math.round(240*context.getResources().getDisplayMetrics().density);if(size.height()>max){float scale=(float)max/size.height();return new Rect(0,0,Math.max(1,Math.round(size.width()*scale)),max);}return size;}});}
                @Override public void beforeRender(@NonNull Node node){node.accept(new AbstractVisitor(){@Override public void visit(org.commonmark.node.Image image){String raw=image.getDestination();String scheme=android.net.Uri.parse(raw).getScheme();if(scheme==null||scheme.equals("file"))try{image.setDestination(localImages.destination(raw));}catch(java.io.IOException blocked){image.setDestination("agent-image-unavailable:");}}});}
                @Override public void configureSpansFactory(@NonNull MarkwonSpansFactory.Builder builder){imagePlugin.configureSpansFactory(builder);}
                @Override public void beforeSetText(@NonNull TextView view,@NonNull Spanned text){prepareTables(view,text);}
                // Retained image spans keep their in-flight loader; only removed spans are cancelled.
                @Override public void afterSetText(@NonNull TextView view){imagePlugin.afterSetText(view);}
            })
            .usePlugin(SyntaxHighlightPlugin.create(new Prism4j(new IdeAgentGrammarLocator()),
                dark?Prism4jThemeDarkula.create():Prism4jThemeDefault.create()))
            .usePlugin(new AbstractMarkwonPlugin(){
                @Override public void beforeRender(@NonNull Node node){node.accept(new AbstractVisitor(){@Override public void visit(FencedCodeBlock code){code.setInfo(language(code.getInfo()));}});}
                @Override public void configureTheme(@NonNull MarkwonTheme.Builder theme){
                    theme.codeTypeface(android.graphics.Typeface.MONOSPACE).codeBlockTypeface(android.graphics.Typeface.MONOSPACE)
                        .codeTextColor(foreground).codeBlockTextColor(foreground)
                        .codeBackgroundColor(background).codeBlockBackgroundColor(background).linkColor(link);
                }
            }).build();
    }
    synchronized void render(String text){render(text,null,Collections.emptyList());}
    synchronized void render(String text,File directory,List<IdeAgentToolOutput> tools){enqueue(output,rendered,text,directory,tools,false);}
    synchronized void renderInto(TextView target,String text,Runnable changed){renderInto(target,text,false,changed);}
    synchronized void renderInto(TextView target,String text,boolean streaming,Runnable changed){enqueue(target,changed,text,null,Collections.emptyList(),streaming);}
    private void enqueue(TextView target,Runnable changed,String text,File directory,List<IdeAgentToolOutput> tools,boolean streaming){
        if(closed)return;State state=states.get(target);if(state==null){state=new State();states.put(target,state);}
        if(text.equals(state.source)&&Objects.equals(directory,state.directory)&&state.streaming==streaming)return;
        if(!text.startsWith(state.source)||!Objects.equals(directory,state.directory)||state.streaming!=streaming)state.generation++;
        state.source=text;state.directory=directory;state.streaming=streaming;pending.put(target,new Snapshot(target,changed,text,directory,tools,state));
        if(!working){working=true;worker.execute(this::drain);}
    }
    synchronized void forget(TextView target){AsyncDrawableScheduler.unschedule(target);states.remove(target);pending.remove(target);}
    private void drain(){
        for(;;){
            final Snapshot snapshot;
            synchronized(this){if(closed||pending.isEmpty()){working=false;return;}Iterator<Snapshot> iterator=pending.values().iterator();snapshot=iterator.next();iterator.remove();}
            if(!Objects.equals(historyDirectory,snapshot.directory)){history=IdeAgentToolOutput.history(snapshot.directory);historyDirectory=snapshot.directory;}
            String formatted=IdeStreamingMarkdown.visible(snapshot.text,snapshot.streaming);
            for(IdeAgentToolOutput tool:history)formatted=tool.render(formatted);
            for(IdeAgentToolOutput tool:snapshot.tools)formatted=tool.render(formatted);
            Spanned styled=markwon.toMarkdown(formatted);
            synchronized(this){if(closed)return;
                main.post(()->{synchronized(this){if(closed||states.get(snapshot.target)!=snapshot.state||snapshot.generation!=snapshot.state.generation)return;}
                    markwon.setParsedMarkdown(snapshot.target,clickableImages(snapshot.target,retainImages(snapshot.target,styled)));snapshot.target.setMovementMethod(LinkMovementMethod.getInstance());imageTouch(snapshot.target);snapshot.rendered.run();});
            }
        }
    }
    private Spanned clickableImages(TextView target,Spanned text){
        SpannableStringBuilder result=new SpannableStringBuilder(text);
        for(AsyncDrawableSpan span:text.getSpans(0,text.length(),AsyncDrawableSpan.class))result.setSpan(new ClickableSpan(){
            @Override public void onClick(@NonNull View view){AsyncDrawable drawable=span.getDrawable();if(!drawable.hasResult()){android.widget.Toast.makeText(target.getContext(),"图片尚未加载或加载失败，请稍后重试",android.widget.Toast.LENGTH_SHORT).show();return;}
                android.graphics.drawable.Drawable image=previewDrawable(target,drawable.getResult());
                ImageView preview=new ImageView(target.getContext());preview.setId(R.id.ide_agent_image_viewer);preview.setContentDescription(target.getContext().getString(R.string.ide_agent_image));preview.setImageDrawable(image);preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                preview.setMinimumHeight(Math.round(target.getResources().getDisplayMetrics().heightPixels*.72f));
                if(viewer!=null)viewer.dismiss();viewer=new FrostedDialogBuilder(target.getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).opaque().setView(preview).setPositiveButton(android.R.string.ok,null).show();
            }
            @Override public void updateDrawState(@NonNull TextPaint paint){paint.setUnderlineText(false);}
        },text.getSpanStart(span),text.getSpanEnd(span),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return result;
    }
    private static android.graphics.drawable.Drawable previewDrawable(TextView target,android.graphics.drawable.Drawable image){
        if(image instanceof android.graphics.drawable.BitmapDrawable)return new android.graphics.drawable.BitmapDrawable(target.getResources(),((android.graphics.drawable.BitmapDrawable)image).getBitmap());
        if(image.getConstantState()!=null)return image.getConstantState().newDrawable(target.getResources()).mutate();
        // Rare custom drawables have no ConstantState: copy pixels, then restore their bounds.
        Rect bounds=new Rect(image.getBounds());int w=Math.max(1,image.getIntrinsicWidth()),h=Math.max(1,image.getIntrinsicHeight());float scale=Math.min(1f,2048f/Math.max(w,h));w=Math.max(1,Math.round(w*scale));h=Math.max(1,Math.round(h*scale));
        android.graphics.Bitmap copy=android.graphics.Bitmap.createBitmap(w,h,android.graphics.Bitmap.Config.ARGB_8888);
        try{image.setBounds(0,0,w,h);image.draw(new android.graphics.Canvas(copy));}finally{image.setBounds(bounds);}
        return new android.graphics.drawable.BitmapDrawable(target.getResources(),copy);
    }
    /** Consume image taps before selectable TextView moves its cursor and scrolls its parent. */
    private static final class ImageTouch implements View.OnTouchListener {
        ClickableSpan pressed;int pressedStart;float downX,downY;
        @Override public boolean onTouch(View view,MotionEvent event){
            TextView text=(TextView)view;int action=event.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){pressed=hit(text,event);pressedStart=pressed==null?-1:((Spanned)text.getText()).getSpanStart(pressed);downX=event.getX();downY=event.getY();return pressed!=null;}
            if(pressed==null)return false;
            if(action==MotionEvent.ACTION_UP){ClickableSpan clicked=hit(text,event);pressed=null;float slop=ViewConfiguration.get(view.getContext()).getScaledTouchSlop();if(clicked!=null&&Math.abs(event.getX()-downX)<=slop&&Math.abs(event.getY()-downY)<=slop&&((Spanned)text.getText()).getSpanStart(clicked)==pressedStart)clicked.onClick(view);return true;}
            if(action==MotionEvent.ACTION_CANCEL){pressed=null;return true;}
            return true;
        }
        private static ClickableSpan hit(TextView view,MotionEvent event){
            if(!(view.getText() instanceof Spanned)||view.getLayout()==null)return null;
            android.text.Layout layout=view.getLayout();float x=event.getX()-view.getTotalPaddingLeft()+view.getScrollX(),y=event.getY()-view.getTotalPaddingTop()+view.getScrollY();
            if(y<0||y>=layout.getHeight())return null;int line=layout.getLineForVertical((int)y);
            if(x<layout.getLineLeft(line)||x>layout.getLineRight(line))return null;
            int offset=layout.getOffsetForHorizontal(line,x);Spanned text=(Spanned)view.getText();
            for(AsyncDrawableSpan image:text.getSpans(offset,Math.min(text.length(),offset+1),AsyncDrawableSpan.class)){
                int start=text.getSpanStart(image),end=text.getSpanEnd(image);
                for(ClickableSpan click:text.getSpans(start,end,ClickableSpan.class))if(text.getSpanStart(click)==start&&text.getSpanEnd(click)==end)return click;
            }
            return null;
        }
    }
    private static void imageTouch(TextView target){if(!(target.getTag(R.id.ide_agent_image_viewer) instanceof ImageTouch)){ImageTouch touch=new ImageTouch();target.setTag(R.id.ide_agent_image_viewer,touch);target.setOnTouchListener(touch);}}
    private static Spanned retainImages(TextView target,Spanned styled){
        CharSequence previous=target.getText();if(!(previous instanceof Spanned))return styled;
        Map<String,ArrayDeque<AsyncDrawableSpan>> retained=new HashMap<>();
        for(AsyncDrawableSpan span:((Spanned)previous).getSpans(0,previous.length(),AsyncDrawableSpan.class))
            retained.computeIfAbsent(span.getDrawable().getDestination(),key->new ArrayDeque<>()).add(span);
        if(retained.isEmpty())return styled;
        SpannableStringBuilder result=new SpannableStringBuilder(styled);
        for(AsyncDrawableSpan span:styled.getSpans(0,styled.length(),AsyncDrawableSpan.class)){
            ArrayDeque<AsyncDrawableSpan> matches=retained.get(span.getDrawable().getDestination());
            if(matches!=null&&!matches.isEmpty()){
                result.removeSpan(span);result.setSpan(matches.remove(),styled.getSpanStart(span),styled.getSpanEnd(span),styled.getSpanFlags(span));
            }
        }
        for(ArrayDeque<AsyncDrawableSpan> removed:retained.values())for(AsyncDrawableSpan span:removed)span.getDrawable().setCallback2(null);
        return result;
    }

    /** One complete message per result. Parsing stays on the document worker. */
    List<Spanned> blocks(String source,boolean streaming,boolean literal) {
        return blocks(source,streaming,literal,null);
    }
    List<Spanned> blocks(String source,boolean streaming,boolean literal,Object identity) {
        if(literal)return Collections.singletonList(new SpannedString(source));
        String visible=IdeStreamingMarkdown.visible(source,streaming);
        FragmentKey key=new FragmentKey(identity,visible);
        Spanned styled;
        synchronized(this){if(closed)return Collections.emptyList();styled=fragments.get(key);if(styled!=null)cacheHits++;}
        if(styled==null){
            styled=markwon.toMarkdown(visible);
            synchronized(this){
                parsedCharacters+=visible.length();
                // Streaming snapshots are transient: cache only completed messages.
                if(!closed&&!streaming&&visible.length()<=fragmentBudget){fragments.put(key,styled);fragmentCharacters+=visible.length();}
            }
        }
        trimFragments(fragmentBudget);
        return Collections.singletonList(styled);
    }

    /** Literal nodes keep embedded fences, image syntax and headings inside the source. */
    List<Spanned> toolBlocks(IdeAgentChat.Message message){
        IdeAgentChat.CodePreview code=message.code;
        if(code==null)return Collections.singletonList(new SpannedString(message.text));
        FragmentKey key=new FragmentKey(Arrays.asList(message.id,code),message.text);
        Spanned styled;
        synchronized(this){if(closed)return Collections.emptyList();styled=fragments.get(key);if(styled!=null)cacheHits++;}
        if(styled==null){
            Document document=new Document();paragraph(document,code.path);
            String language=fileLanguage(code.path);
            if("write".equals(code.tool))codeNode(document,language,code.content,message.streaming);
            else if(code.edits.isEmpty())paragraph(document,message.streaming?"正在接收修改内容…":"未收到可显示的修改内容");
            else for(int i=0;i<code.edits.size();i++){
                if(code.edits.size()>1)paragraph(document,"修改 "+(i+1));
                IdeAgentChat.Edit edit=code.edits.get(i);
                paragraph(document,"修改前");codeNode(document,language,edit.before,message.streaming);
                paragraph(document,"修改后");codeNode(document,language,edit.after,message.streaming);
            }
            styled=markwon.render(document);
            synchronized(this){parsedCharacters+=message.text.length();if(!closed&&!message.streaming&&message.text.length()<=fragmentBudget){fragments.put(key,styled);fragmentCharacters+=message.text.length();}}
        }
        trimFragments(fragmentBudget);return Collections.singletonList(styled);
    }
    private static void paragraph(Document document,String text){if(text.isEmpty())return;Paragraph node=new Paragraph();node.appendChild(new Text(text));document.appendChild(node);}
    private static void codeNode(Document document,String language,String value,boolean streaming){
        if(value==null||value.isEmpty()){paragraph(document,value==null?(streaming?"（正在接收）":"（未收到内容）"):"（空内容）");return;}
        FencedCodeBlock node=new FencedCodeBlock();node.setInfo(language);node.setLiteral(value);document.appendChild(node);
    }
    private static String fileLanguage(String path){int dot=path.lastIndexOf('.');return dot<0?"":language(path.substring(dot+1));}
    private static String language(String info){
        if(info==null)return "";String value=info.trim().toLowerCase(Locale.ROOT).split("\\s+",2)[0];
        switch(value){
            case "js":case "mjs":case "cjs":case "jsx":return "javascript";
            case "kt":case "kts":return "kotlin";
            case "py":return "python";
            case "cc":case "cxx":case "hxx":case "hpp":case "c++":return "cpp";
            case "h":return "c";
            case "xml":case "html":case "htm":case "svg":return "markup";
            case "gradle":return "groovy";
            default:return value;
        }
    }

    synchronized long[] statistics(){return new long[]{parsedCharacters,cacheHits,fragmentCharacters};}
    synchronized void trimFragments(int budget){
        fragmentBudget=budget;
        Iterator<Map.Entry<FragmentKey,Spanned>> iterator=fragments.entrySet().iterator();
        while(iterator.hasNext()&&(fragmentCharacters>budget||fragments.size()>512)){
            Map.Entry<FragmentKey,Spanned> item=iterator.next();fragmentCharacters-=item.getKey().source.length();iterator.remove();
        }
    }
    /** Markwon rows learn their height in draw(); do that before the first visible measure. */
    private static void prepareTables(TextView target,Spanned text){
        TableRowSpan[] rows=text.getSpans(0,text.length(),TableRowSpan.class);if(rows.length==0)return;
        int width=target.getMinWidth()>0&&target.getMinWidth()==target.getMaxWidth()?target.getMinWidth():target.getWidth();
        width-=target.getPaddingLeft()+target.getPaddingRight();if(width<=0)return;
        SpannableStringBuilder measuring=new SpannableStringBuilder(text);
        // Cached render output must not borrow the old holder/layout width during a rebind.
        for(Object span:measuring.getSpans(0,measuring.length(),io.noties.markwon.core.spans.TextViewSpan.class))measuring.removeSpan(span);
        for(Object span:measuring.getSpans(0,measuring.length(),io.noties.markwon.core.spans.TextLayoutSpan.class))measuring.removeSpan(span);
        android.graphics.Bitmap strip=android.graphics.Bitmap.createBitmap(width,1,android.graphics.Bitmap.Config.ARGB_8888);
        try{
            android.graphics.Canvas canvas=new android.graphics.Canvas(strip);
            for(TableRowSpan row:rows)row.draw(canvas,measuring,text.getSpanStart(row),text.getSpanEnd(row),0,0,0,1,target.getPaint());
        }finally{strip.recycle();}
    }
    void bind(TextView target,Spanned text){
        // Cached spans never acquire a View callback: each bound image owns its drawable.
        SpannableStringBuilder fresh=new SpannableStringBuilder(text);
        for(AsyncDrawableSpan span:text.getSpans(0,text.length(),AsyncDrawableSpan.class)){
            AsyncDrawable old=span.getDrawable();
            AsyncDrawable drawable=new AsyncDrawable(old.getDestination(),markwon.configuration().asyncDrawableLoader(),old.getImageSizeResolver(),old.getImageSize());
            fresh.removeSpan(span);fresh.setSpan(new AsyncDrawableSpan(markwon.configuration().theme(),drawable,AsyncDrawableSpan.ALIGN_BOTTOM,false),text.getSpanStart(span),text.getSpanEnd(span),text.getSpanFlags(span));
        }
        markwon.setParsedMarkdown(target,clickableImages(target,retainImages(target,fresh)));
        target.setMovementMethod(LinkMovementMethod.getInstance());
        imageTouch(target);
    }
    void unbind(TextView target){target.setTag(R.id.ide_agent_image_viewer,null);target.setOnTouchListener(null);AsyncDrawableScheduler.unschedule(target);markwon.setParsedMarkdown(target,new SpannedString(""));}
    @Override public synchronized void close(){closed=true;if(viewer!=null){viewer.dismiss();viewer=null;}for(TextView target:states.keySet())AsyncDrawableScheduler.unschedule(target);pending.clear();states.clear();fragments.clear();fragmentCharacters=0;main.removeCallbacksAndMessages(null);worker.shutdownNow();images.shutdownNow();}
}
