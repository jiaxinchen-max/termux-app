package com.termux.ui.activity;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Spanned;
import android.text.SpannableStringBuilder;
import android.text.SpannedString;
import android.text.style.LeadingMarginSpan;
import android.text.style.ReplacementSpan;
import android.widget.TextView;
import android.widget.ImageView;
import android.text.style.ClickableSpan;
import android.text.method.LinkMovementMethod;
import android.text.TextPaint;
import android.view.View;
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
import com.termux.ui.ide.agent.IdeAgentTextBlocks;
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
    // Worker-confined rendered fragments, independent of recycled TextViews.
    private final LinkedHashMap<FragmentKey,Spanned> fragments=new LinkedHashMap<>(32,.75f,true);
    private static final class FragmentKey {
        final Object owner;final int offset;final String source;
        FragmentKey(Object owner,int offset,String source){this.owner=owner;this.offset=offset;this.source=source;}
        @Override public boolean equals(Object other){if(!(other instanceof FragmentKey))return false;FragmentKey key=(FragmentKey)other;return owner==key.owner&&offset==key.offset&&source.equals(key.source);}
        @Override public int hashCode(){return 31*(31*System.identityHashCode(owner)+offset)+source.hashCode();}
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
                // Retained image spans keep their in-flight loader; only removed spans are cancelled.
                @Override public void afterSetText(@NonNull TextView view){imagePlugin.afterSetText(view);}
            })
            .usePlugin(SyntaxHighlightPlugin.create(new Prism4j(new IdeAgentGrammarLocator()),
                dark?Prism4jThemeDarkula.create():Prism4jThemeDefault.create()))
            .usePlugin(new AbstractMarkwonPlugin(){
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
                    markwon.setParsedMarkdown(snapshot.target,clickableImages(snapshot.target,retainImages(snapshot.target,styled)));snapshot.target.setMovementMethod(LinkMovementMethod.getInstance());snapshot.rendered.run();});
            }
        }
    }
    private Spanned clickableImages(TextView target,Spanned text){
        SpannableStringBuilder result=new SpannableStringBuilder(text);
        for(AsyncDrawableSpan span:text.getSpans(0,text.length(),AsyncDrawableSpan.class))result.setSpan(new ClickableSpan(){
            @Override public void onClick(@NonNull View view){AsyncDrawable drawable=span.getDrawable();if(!drawable.hasResult())return;
                android.graphics.drawable.Drawable image=drawable.getResult();if(image.getConstantState()!=null)image=image.getConstantState().newDrawable(target.getResources()).mutate();
                ImageView preview=new ImageView(target.getContext());preview.setId(R.id.ide_agent_image_viewer);preview.setContentDescription(target.getContext().getString(R.string.ide_agent_image));preview.setImageDrawable(image);preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
                preview.setMinimumHeight(Math.round(target.getResources().getDisplayMetrics().heightPixels*.72f));
                if(viewer!=null)viewer.dismiss();viewer=new FrostedDialogBuilder(target.getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).opaque().setView(preview).setPositiveButton(android.R.string.ok,null).show();
            }
            @Override public void updateDrawState(@NonNull TextPaint paint){paint.setUnderlineText(false);}
        },text.getSpanStart(span),text.getSpanEnd(span),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return result;
    }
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

    /** Called only by the chat's document worker; legacy renderInto keeps its own worker. */
    List<Spanned> blocks(String source,boolean streaming,boolean literal) {
        return blocks(source,streaming,literal,null);
    }
    List<Spanned> blocks(String source,boolean streaming,boolean literal,IdeAgentTextBlocks.Cursor cursor) {
        String visible=literal?source:IdeStreamingMarkdown.visible(source,streaming);
        List<Spanned> result=new ArrayList<>();
        List<IdeAgentTextBlocks.Part> parts=literal?Collections.emptyList():cursor==null?IdeAgentTextBlocks.split(visible):cursor.split(visible);
        if(literal){slice(new SpannedString(source),result);return result;}
        for(int i=0;i<parts.size();i++){
            IdeAgentTextBlocks.Part part=parts.get(i);
            FragmentKey key=new FragmentKey(cursor==null?null:cursor.cacheIdentity(),part.start,part.text);
            Spanned styled;
            synchronized(this){if(closed)return Collections.emptyList();styled=fragments.get(key);if(styled!=null)cacheHits++;}
            if(styled==null){styled=markwon.toMarkdown(part.text);
                synchronized(this){parsedCharacters+=part.text.length();if(!closed&&part.text.length()<=160000){fragments.put(key,styled);fragmentCharacters+=part.text.length();}}
            }
            CharSequence text=styled;
            if(styled.length()>0&&part.paragraph&&i<parts.size()-1)text=new SpannableStringBuilder(styled).append("\n\n");
            slice((Spanned)text,result);
        }
        trimFragments(fragmentBudget);
        if(result.isEmpty())result.add(new SpannedString(""));
        return result;
    }

    private static void slice(Spanned styled,List<Spanned> out){
        for(int start=0;start<styled.length();){
            int end=IdeAgentTextBlocks.unicodeBoundary(styled,Math.min(styled.length(),start+IdeAgentTextBlocks.TARGET));
            if(end<styled.length()){
                int line=android.text.TextUtils.lastIndexOf(styled,'\n',start+IdeAgentTextBlocks.TARGET/2,end-1);
                if(line>=0)end=line+1;
                for(ReplacementSpan span:styled.getSpans(end,end,ReplacementSpan.class)){
                    int from=styled.getSpanStart(span),to=styled.getSpanEnd(span);
                    if(from<end&&to>end)end=from>start?from:to;
                }
            }
            SpannableStringBuilder piece=new SpannableStringBuilder(styled,start,end);
            // A list item spanning two visual rows keeps indentation, without repeating its bullet.
            for(LeadingMarginSpan span:piece.getSpans(0,piece.length(),LeadingMarginSpan.class)){
                String type=span.getClass().getSimpleName();
                if(styled.getSpanStart(span)<start&&(type.equals("BulletListItemSpan")||type.equals("OrderedListItemSpan"))){
                    int to=piece.getSpanEnd(span),flags=piece.getSpanFlags(span);piece.removeSpan(span);
                    piece.setSpan(new LeadingMarginSpan.Standard(span.getLeadingMargin(false)),0,to,flags);
                }
            }
            out.add(new SpannedString(piece));start=end;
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
    void bind(TextView target,Spanned text){
        // Cached spans never acquire a View callback: each bound image owns its drawable.
        SpannableStringBuilder fresh=new SpannableStringBuilder(text);
        for(AsyncDrawableSpan span:text.getSpans(0,text.length(),AsyncDrawableSpan.class)){
            AsyncDrawable old=span.getDrawable();
            AsyncDrawable drawable=new AsyncDrawable(old.getDestination(),markwon.configuration().asyncDrawableLoader(),old.getImageSizeResolver(),old.getImageSize());
            fresh.removeSpan(span);fresh.setSpan(new AsyncDrawableSpan(markwon.configuration().theme(),drawable,AsyncDrawableSpan.ALIGN_BOTTOM,false),text.getSpanStart(span),text.getSpanEnd(span),text.getSpanFlags(span));
        }
        markwon.setParsedMarkdown(target,clickableImages(target,fresh));
        target.setMovementMethod(LinkMovementMethod.getInstance());
    }
    void unbind(TextView target){AsyncDrawableScheduler.unschedule(target);markwon.setParsedMarkdown(target,new SpannedString(""));}
    @Override public synchronized void close(){closed=true;if(viewer!=null){viewer.dismiss();viewer=null;}for(TextView target:states.keySet())AsyncDrawableScheduler.unschedule(target);pending.clear();states.clear();fragments.clear();fragmentCharacters=0;main.removeCallbacksAndMessages(null);worker.shutdownNow();images.shutdownNow();}
}
