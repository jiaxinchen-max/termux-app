package com.termux.ui.activity;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Spanned;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import com.termux.ui.R;
import io.noties.markwon.AbstractMarkwonPlugin;
import io.noties.markwon.Markwon;
import io.noties.markwon.SoftBreakAddsNewLinePlugin;
import io.noties.markwon.core.MarkwonTheme;
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Uses the existing Markwon engine off the UI thread, with one coalesced pending snapshot. */
final class IdeAgentMarkdown implements AutoCloseable {
    private final Markwon markwon;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"ide-agent-markdown");t.setDaemon(true);return t;});
    private final TextView output;
    private final Runnable rendered;
    private String source="";
    private Snapshot pending;
    private long generation;
    private boolean working,closed;
    private static final class Snapshot {
        final String text;final long generation;
        Snapshot(String text,long generation){this.text=text;this.generation=generation;}
    }
    IdeAgentMarkdown(TextView output,Runnable rendered){
        this.output=output;this.rendered=rendered;Context context=output.getContext();
        int foreground=ContextCompat.getColor(context,R.color.local_games_on_surface);
        int background=ContextCompat.getColor(context,R.color.local_games_surface_pressed);
        int link=ContextCompat.getColor(context,R.color.local_games_primary_text);
        markwon=Markwon.builder(context).usePlugin(SoftBreakAddsNewLinePlugin.create())
            .usePlugin(StrikethroughPlugin.create()).usePlugin(new AbstractMarkwonPlugin(){
                @Override public void configureTheme(@NonNull MarkwonTheme.Builder theme){
                    theme.codeTextColor(foreground).codeBlockTextColor(foreground)
                        .codeBackgroundColor(background).codeBlockBackgroundColor(background).linkColor(link);
                }
            }).build();
    }
    synchronized void render(String text){
        if(closed||text.equals(source))return;
        if(!text.startsWith(source))generation++;
        source=text;pending=new Snapshot(text,generation);
        if(!working){working=true;worker.execute(this::drain);}
    }
    private void drain(){
        for(;;){
            final Snapshot snapshot;
            synchronized(this){if(closed||pending==null){working=false;return;}snapshot=pending;pending=null;}
            Spanned styled=markwon.toMarkdown(snapshot.text);
            synchronized(this){if(closed)return;
                // Apply completed streaming snapshots even when newer tokens are queued.
                // Only a replaced conversation invalidates an older render.
                main.post(()->{synchronized(this){if(closed||snapshot.generation!=generation)return;}
                    markwon.setParsedMarkdown(output,styled);rendered.run();});
            }
        }
    }
    @Override public synchronized void close(){closed=true;pending=null;main.removeCallbacksAndMessages(null);worker.shutdownNow();}
}
