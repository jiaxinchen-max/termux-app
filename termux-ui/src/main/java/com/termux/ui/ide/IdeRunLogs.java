package com.termux.ui.ide;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

/** Explicit in-memory sessions. A selected debug UID may supply only private pipe handles. */
public final class IdeRunLogs {
    public static final String TOKEN="com.termux.ide.logsender.v1";
    public static final int MAX_LINES=2000,MAX_CHARS=256*1024,MAX_LINE_BYTES=8192;
    private static final long MAX_BYTES=8L*1024*1024,DURATION=10*60*1000;
    private static final Object LOCK=new Object();
    private static final ArrayDeque<Line> LINES=new ArrayDeque<>();
    private static final Map<Integer,Reader> READERS=new HashMap<>();
    private static final Set<Reader> ALL_READERS=new HashSet<>();
    private static final ExecutorService IO=Executors.newFixedThreadPool(4);
    private static final Handler TIMER=new Handler(Looper.getMainLooper());
    private static String target="",session="";private static int uid=-1,chars,dropped;private static long bytes,started;
    private static boolean active;
    private static final Pattern PRIORITY=Pattern.compile("^\\d\\d-\\d\\d\\s+\\S+\\s+\\d+\\s+\\d+\\s+([VDIWEFAS])\\s");
    private static final class Line {final String text;final int level;Line(String text,int level){this.text=text;this.level=level;}}
    public static final class Snapshot {
        public final String applicationId,text,sessionId,filter;public final boolean active;public final int connections,dropped,minimum;
        public final long capturedAt;
        Snapshot(String applicationId,String text,boolean active,int connections,int dropped,String sessionId,String filter,int minimum,long capturedAt){this.applicationId=applicationId;this.text=text;this.active=active;this.connections=connections;this.dropped=dropped;this.sessionId=sessionId;this.filter=filter;this.minimum=minimum;this.capturedAt=capturedAt;}
    }
    public static void start(Context context,String applicationId)throws Exception {
        if(!IdeLaunchTargets.validApplicationId(applicationId)||applicationId.equals(context.getPackageName()))throw new IOException("Select a different debuggable application");
        ApplicationInfo info=context.getPackageManager().getApplicationInfo(applicationId,0);
        String[] packages=context.getPackageManager().getPackagesForUid(info.uid);
        if((info.flags&ApplicationInfo.FLAG_DEBUGGABLE)==0||packages==null||packages.length!=1||!applicationId.equals(packages[0]))throw new IOException("Runtime logs require an installed debuggable app with its own UID");
        String next=UUID.randomUUID().toString();
        synchronized(LOCK){stopLocked();target=applicationId;uid=info.uid;session=next;active=true;started=SystemClock.elapsedRealtime();LINES.clear();chars=dropped=0;bytes=0;}
        TIMER.postDelayed(()->{synchronized(LOCK){if(session.equals(next))stopLocked();}},DURATION);
    }
    public static void request(Context context,String applicationId){context.sendBroadcast(new android.content.Intent().setComponent(new android.content.ComponentName(applicationId,"com.termux.ide.logsender.LogSenderTrigger")));}
    public static void stop(){synchronized(LOCK){stopLocked();}}
    public static String sessionId() { synchronized (LOCK) { return session; } }
    public static IdeProjectClose.Cleanup closeSession(String expected) {
        List<Reader> pending;
        synchronized (LOCK) {
            pending = new ArrayList<>();
            for (Reader reader : ALL_READERS) if (reader.receipt.equals(expected)) pending.add(reader);
            if (expected != null && expected.equals(session)) stopLocked();
        }
        return deadline -> {
            for (Reader reader : pending)
                if (!reader.ended.await(IdeProjectClose.remaining(deadline), TimeUnit.NANOSECONDS))
                    throw new IOException("Log reader cleanup is pending");
        };
    }
    private static void stopLocked(){active=false;for(Reader reader:new ArrayList<>(READERS.values()))reader.close();READERS.clear();}
    public static void clear(){synchronized(LOCK){LINES.clear();chars=dropped=0;}}
    public static Snapshot snapshot(String filter,int minimum){synchronized(LOCK){String query=filter==null?"":filter.toLowerCase(Locale.ROOT);StringBuilder text=new StringBuilder();for(Line line:LINES)if(line.level>=minimum&&line.text.toLowerCase(Locale.ROOT).contains(query))text.append(line.text).append('\n');return new Snapshot(target,text.toString(),active,READERS.size(),dropped,session,filter==null?"":filter,minimum,System.currentTimeMillis());}}
    static int level(String line){Matcher m=PRIORITY.matcher(line);if(!m.find())return 0;return "VDIWEFAS".indexOf(m.group(1));}
    static void append(String line){synchronized(LOCK){if(line.length()>MAX_LINE_BYTES)line=line.substring(0,MAX_LINE_BYTES)+"…";while(!LINES.isEmpty()&&(LINES.size()>=MAX_LINES||chars+line.length()+1>MAX_CHARS)){chars-=LINES.removeFirst().text.length()+1;dropped++;}LINES.addLast(new Line(line,level(line)));chars+=line.length()+1;}}
    static Binder binder(Context context){Context app=context.getApplicationContext();return new Binder(){
        @Override protected boolean onTransact(int code,Parcel request,Parcel reply,int flags)throws RemoteException {
            if(code==INTERFACE_TRANSACTION){if(reply!=null)reply.writeString(TOKEN);return true;}
            if(code!=FIRST_CALL_TRANSACTION||reply==null)return super.onTransact(code,request,reply,flags);
            request.enforceInterface(TOKEN);if(request.dataSize()>2048)throw new SecurityException("Oversized log handshake");
            String name=request.readString();int pid=request.readInt();IBinder client=request.readStrongBinder();
            try(ParcelFileDescriptor descriptor=open(app,name,pid,Binder.getCallingUid(),Binder.getCallingPid(),client)){
                reply.writeNoException();reply.writeInt(1);descriptor.writeToParcel(reply,Parcelable.PARCELABLE_WRITE_RETURN_VALUE);
            }catch(SecurityException error){throw error;}catch(Exception error){reply.writeException(new IllegalStateException("Cannot attach runtime log reader"));}
            return true;
        }
    };}
    private static ParcelFileDescriptor open(Context context,String name,int pid,int callerUid,int callerPid,IBinder client)throws Exception {
        if(client==null||pid<=0||pid!=callerPid)throw new SecurityException("Invalid log sender process");
        ApplicationInfo info=context.getPackageManager().getApplicationInfo(name,0);
        String[] packages=context.getPackageManager().getPackagesForUid(callerUid);
        if(info.uid!=callerUid||(info.flags&ApplicationInfo.FLAG_DEBUGGABLE)==0||packages==null||packages.length!=1||!name.equals(packages[0]))throw new SecurityException("Log sender identity mismatch");
        synchronized(LOCK){
            if(!active||uid!=callerUid||!target.equals(name)||SystemClock.elapsedRealtime()-started>=DURATION)throw new SecurityException("No matching runtime log session");
            if(READERS.containsKey(pid))throw new SecurityException("Reader already attached");
            if(READERS.size()>=4)throw new SecurityException("Too many log readers");
            ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();Reader reader=new Reader(pid,session,pipe[0],client);
            try {client.linkToDeath(reader,0);READERS.put(pid,reader);ALL_READERS.add(reader);IO.execute(reader);return pipe[1];}
            catch(Exception error){ALL_READERS.remove(reader);reader.close();pipe[1].close();throw error;}
        }
    }
    /** Avoid BufferedReader.readLine: malicious/no-newline input must remain bounded. */
    static void readLines(InputStream input,java.util.function.Consumer<String> sink)throws IOException {
        byte[] line=new byte[MAX_LINE_BYTES],buffer=new byte[4096];int used=0,n;boolean truncated=false;
        while((n=input.read(buffer))!=-1)for(int i=0;i<n;i++){
            byte value=buffer[i];if(value=='\n'){sink.accept(new String(line,0,used,StandardCharsets.UTF_8)+(truncated?" …[truncated]":""));used=0;truncated=false;}
            else if(used<line.length)line[used++]=value;else truncated=true;
        }
        if(used>0||truncated)sink.accept(new String(line,0,used,StandardCharsets.UTF_8)+(truncated?" …[truncated]":""));
    }
    private static final class Reader implements Runnable,IBinder.DeathRecipient {
        final int pid;final String receipt;final ParcelFileDescriptor pipe;final IBinder callback;boolean closed;
        final CountDownLatch ended = new CountDownLatch(1);
        Reader(int pid,String receipt,ParcelFileDescriptor pipe,IBinder callback){this.pid=pid;this.receipt=receipt;this.pipe=pipe;this.callback=callback;}
        @Override public void run(){try {
            // poll bounds cancellation latency even when an uncooperative sender keeps
            // its write descriptor open without producing another complete line.
            readLines(new InputStream(){
                @Override public int read()throws IOException{byte[] one=new byte[1];int n=read(one,0,1);return n<0?-1:one[0]&255;}
                @Override public int read(byte[] buffer,int offset,int length)throws IOException{
                    while(true){
                        synchronized(LOCK){if(closed||!active||!receipt.equals(session))throw new IOException("Log session ended");}
                        android.system.StructPollfd poll=new android.system.StructPollfd();poll.fd=pipe.getFileDescriptor();poll.events=(short)(android.system.OsConstants.POLLIN|android.system.OsConstants.POLLHUP|android.system.OsConstants.POLLERR);
                        try {
                            if(android.system.Os.poll(new android.system.StructPollfd[]{poll},1000)==0)continue;
                            int count=android.system.Os.read(pipe.getFileDescriptor(),buffer,offset,length);
                            if(count==0)return -1;
                            synchronized(LOCK){bytes+=count;if(bytes>MAX_BYTES){stopLocked();throw new IOException("Runtime log input limit");}}
                            return count;
                        }catch(android.system.ErrnoException error){throw new IOException(error);}
                    }
                }
            },line->{synchronized(LOCK){if(!closed&&active&&receipt.equals(session))append(line);}});
        }catch(IOException ignored){}finally{close();synchronized(LOCK){ALL_READERS.remove(this);}ended.countDown();}}
        @Override public void binderDied(){close();}
        void close(){synchronized(LOCK){if(closed)return;closed=true;if(READERS.get(pid)==this)READERS.remove(pid);try{pipe.close();}catch(IOException ignored){}try{callback.unlinkToDeath(this,0);}catch(Exception ignored){}
            Parcel message=Parcel.obtain();try{message.writeInterfaceToken(TOKEN);callback.transact(IBinder.FIRST_CALL_TRANSACTION,message,null,IBinder.FLAG_ONEWAY);}catch(Exception ignored){}finally{message.recycle();}
        }}
    }
    private IdeRunLogs(){}
}
