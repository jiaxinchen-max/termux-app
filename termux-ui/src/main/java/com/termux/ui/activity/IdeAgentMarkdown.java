package com.termux.ui.activity;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Spanned;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import com.termux.ui.R;
import io.noties.markwon.AbstractMarkwonPlugin;
import io.noties.markwon.Markwon;
import io.noties.markwon.SoftBreakAddsNewLinePlugin;
import io.noties.markwon.core.MarkwonTheme;
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin;
import io.noties.markwon.ext.tables.TablePlugin;
import io.noties.markwon.ext.tables.TableTheme;
import io.noties.markwon.syntax.SyntaxHighlightPlugin;
import io.noties.markwon.syntax.Prism4jThemeDefault;
import io.noties.markwon.syntax.Prism4jThemeDarkula;
import io.noties.prism4j.Prism4j;
import io.noties.prism4j.annotations.PrismBundle;
import com.termux.ui.ide.agent.IdeAgentToolOutput;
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
    private final TextView output;
    private final Runnable rendered;
    private File historyDirectory;
    private List<IdeAgentToolOutput> history=Collections.emptyList();
    private final Map<TextView,State> states=new IdentityHashMap<>();
    private final LinkedHashMap<TextView,Snapshot> pending=new LinkedHashMap<>();
    private boolean working,closed;
    private static final class State {String source="";File directory;long generation;}
    private static final class Snapshot {
        final String text;final long generation;final File directory;final List<IdeAgentToolOutput> tools;
        final TextView target;final Runnable rendered;final State state;
        Snapshot(TextView target,Runnable rendered,String text,File directory,List<IdeAgentToolOutput> tools,State state){
            this.target=target;this.rendered=rendered;this.text=text;this.directory=directory;this.tools=tools;this.state=state;generation=state.generation;
        }
    }
    IdeAgentMarkdown(TextView output,Runnable rendered){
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
        markwon=Markwon.builder(context).usePlugin(SoftBreakAddsNewLinePlugin.create())
            .usePlugin(StrikethroughPlugin.create()).usePlugin(TablePlugin.create(table))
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
    synchronized void render(String text,File directory,List<IdeAgentToolOutput> tools){enqueue(output,rendered,text,directory,tools);}
    synchronized void renderInto(TextView target,String text,Runnable changed){enqueue(target,changed,text,null,Collections.emptyList());}
    private void enqueue(TextView target,Runnable changed,String text,File directory,List<IdeAgentToolOutput> tools){
        if(closed)return;State state=states.get(target);if(state==null){state=new State();states.put(target,state);}
        if(text.equals(state.source)&&Objects.equals(directory,state.directory))return;
        if(!text.startsWith(state.source)||!Objects.equals(directory,state.directory))state.generation++;
        state.source=text;state.directory=directory;pending.put(target,new Snapshot(target,changed,text,directory,tools,state));
        if(!working){working=true;worker.execute(this::drain);}
    }
    synchronized void forget(TextView target){states.remove(target);pending.remove(target);}
    private void drain(){
        for(;;){
            final Snapshot snapshot;
            synchronized(this){if(closed||pending.isEmpty()){working=false;return;}Iterator<Snapshot> iterator=pending.values().iterator();snapshot=iterator.next();iterator.remove();}
            if(!Objects.equals(historyDirectory,snapshot.directory)){history=IdeAgentToolOutput.history(snapshot.directory);historyDirectory=snapshot.directory;}
            String formatted=snapshot.text;
            for(IdeAgentToolOutput tool:history)formatted=tool.render(formatted);
            for(IdeAgentToolOutput tool:snapshot.tools)formatted=tool.render(formatted);
            Spanned styled=markwon.toMarkdown(formatted);
            synchronized(this){if(closed)return;
                main.post(()->{synchronized(this){if(closed||states.get(snapshot.target)!=snapshot.state||snapshot.generation!=snapshot.state.generation)return;}
                    markwon.setParsedMarkdown(snapshot.target,styled);snapshot.rendered.run();});
            }
        }
    }
    @Override public synchronized void close(){closed=true;pending.clear();states.clear();main.removeCallbacksAndMessages(null);worker.shutdownNow();}
}
