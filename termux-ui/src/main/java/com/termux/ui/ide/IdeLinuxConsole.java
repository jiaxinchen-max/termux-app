package com.termux.ui.ide;

import android.os.Looper;
import android.content.Context;
import android.content.ClipboardManager;
import android.content.ClipData;
import com.termux.terminal.TerminalSession;
import com.termux.shared.termux.terminal.TermuxTerminalSessionClientBase;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Main-thread PTY owner. Views attach listeners; only the foreground task starts/stops the program. */
@androidx.annotation.RequiresApi(26)
public final class IdeLinuxConsole {
    public static final String OUTPUT = "console.txt";
    public static final int SNAPSHOT_LIMIT = 256 * 1024;
    private static Session latest;
    private IdeLinuxConsole() { }
    public static final class Result {
        public final int exit;
        public final String output;
        Result(int exit, String output) { this.exit=exit; this.output=output; }
    }
    public static final class Session {
        public final String request;
        public TerminalSession terminal;
        public Result result;
        public final CompletableFuture<Result> completion=new CompletableFuture<>();
        private Runnable listener;
        private Session(Context context, String request, File shell, File directory, String[] arguments, String[] environment) {
            this.request=request;
            terminal=new TerminalSession(shell.getPath(),directory.getPath(),arguments,environment,2000,
                new TermuxTerminalSessionClientBase() {
                    @Override public void onTextChanged(TerminalSession changed) { notifyView(); }
                    @Override public void onColorsChanged(TerminalSession changed) { notifyView(); }
                    @Override public void onCopyTextToClipboard(TerminalSession changed,String text) {
                        context.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Console",text));
                    }
                    @Override public void onPasteTextFromClipboard(TerminalSession changed) {
                        ClipData clip=context.getSystemService(ClipboardManager.class).getPrimaryClip();
                        if(clip!=null&&clip.getItemCount()>0&&changed.getEmulator()!=null)
                            changed.getEmulator().paste(clip.getItemAt(0).coerceToText(context).toString());
                    }
                    @Override public void onSessionFinished(TerminalSession changed) {
                        String text=changed.getEmulator().getScreen().getTranscriptText();
                        result=new Result(changed.getExitStatus(),tail(text));
                        terminal=null; // Native wait/FD cleanup has already run before this callback.
                        changed.updateTerminalSessionClient(new TermuxTerminalSessionClientBase());
                        completion.complete(result);
                        try {notifyView();}
                        finally {listener=null;if(latest==Session.this)latest=null;}
                    }
                });
        }
        public void attach(Runnable view) { checkThread(); listener=view; notifyView(); }
        public void detach(Runnable view) { checkThread(); if(listener==view)listener=null; }
        private void notifyView() { if(listener!=null)listener.run(); }
    }
    public static Session find(String request) { checkThread(); return latest!=null&&latest.request.equals(request)?latest:null; }
    public static Session start(Context context,String request,File shell,File directory,String[] arguments,Map<String,String> environment) throws IOException {
        checkThread();
        if(request==null||!request.matches("[0-9a-f-]{36}"))throw new IOException("Invalid console run request.");
        if(latest!=null&&!latest.completion.isDone())throw new IOException("A console program is already running.");
        String[] env=environment.entrySet().stream().map(e->e.getKey()+"="+e.getValue()).toArray(String[]::new);
        Session next=new Session(context.getApplicationContext(),request,shell,directory,arguments,env);
        next.terminal.updateSize(80,24); // Start even if the floating window has already been hidden.
        latest=next;
        return next;
    }
    static String tail(String output) {
        int start=Math.max(0,output.length()-SNAPSHOT_LIMIT);
        if(start>0&&Character.isLowSurrogate(output.charAt(start)))start++;
        return output.substring(start);
    }
    public static void save(File directory,String output) throws IOException {
        try(Writer writer=new OutputStreamWriter(new FileOutputStream(new File(directory,OUTPUT)),StandardCharsets.UTF_8)) {writer.write(tail(output));}
    }
    public static String read(File directory) throws IOException {
        File file=new File(directory,OUTPUT);
        return file.isFile()?IdeLinuxProject.read(file,SNAPSHOT_LIMIT*4):"";
    }
    private static void checkThread() {
        if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("Console sessions require the main thread.");
    }
}
