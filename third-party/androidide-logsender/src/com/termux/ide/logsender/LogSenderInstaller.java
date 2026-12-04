/* AndroidIDE LogSender adaptation. GPL-3.0-or-later; see LICENSE and NOTICE.txt. */
package com.termux.ide.logsender;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Installed only in explicitly instrumented debuggable APKs. Never crashes the app. */
public final class LogSenderInstaller extends ContentProvider {
    private static Sender current;
    @Override public boolean onCreate(){install(getContext());return true;}
    static synchronized void install(Context context){
        if(Build.VERSION.SDK_INT<26||context==null||"com.termux".equals(context.getPackageName())||
                (context.getApplicationInfo().flags&android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)==0)return;
        try {if(current==null||current.isStopped()){current=new Sender(context.getApplicationContext());current.bind();}}catch(Exception ignored){}
    }
    @Override public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order){return null;}
    @Override public String getType(Uri uri){return null;}
    @Override public Uri insert(Uri uri,ContentValues values){return null;}
    @Override public int delete(Uri uri,String selection,String[] args){return 0;}
    @Override public int update(Uri uri,ContentValues values,String selection,String[] args){return 0;}

    private static final class Sender implements ServiceConnection,IBinder.DeathRecipient {
        private static final String TOKEN="com.termux.ide.logsender.v1";
        private final Context context;
        private final Binder callback=new Binder(){@Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags){if(code!=FIRST_CALL_TRANSACTION)return false;data.enforceInterface(TOKEN);stop();return true;}};
        private boolean stopped,bound;
        private java.lang.Process logcat;
        private ParcelFileDescriptor pipe;
        private IBinder receiver;
        Sender(Context context){this.context=context;}
        synchronized boolean isStopped(){return stopped;}
        void bind(){Intent intent=new Intent().setComponent(new ComponentName("com.termux","com.termux.ui.ide.IdeLogReceiverService"));bound=context.bindService(intent,this,Context.BIND_AUTO_CREATE);if(!bound)stop();}
        @Override public void onServiceConnected(ComponentName name,IBinder service){
            synchronized(this){if(stopped)return;receiver=service;}
            new Thread(()->read(service),"Termux-IDE-LogSender").start();
        }
        private void read(IBinder service){
            Parcel request=Parcel.obtain(),response=Parcel.obtain();
            try {
                service.linkToDeath(this,0);request.writeInterfaceToken(TOKEN);request.writeString(context.getPackageName());request.writeInt(android.os.Process.myPid());request.writeStrongBinder(callback);
                if(!service.transact(IBinder.FIRST_CALL_TRANSACTION,request,response,0))return;
                response.readException();if(response.readInt()!=1)return;
                ParcelFileDescriptor fd=ParcelFileDescriptor.CREATOR.createFromParcel(response);
                synchronized(this){if(stopped){fd.close();return;}pipe=fd;}
                // The upstream reader receives all logs visible to the application.
                // Keep the scope explicit even if the target has broader log permissions.
                String filter = Build.VERSION.SDK_INT >= 31
                    ? "--uid=" + android.os.Process.myUid()
                    : "--pid=" + android.os.Process.myPid();
                java.lang.Process process = new ProcessBuilder(
                    "/system/bin/logcat", filter, "-v", "threadtime", "-T", "1")
                    .redirectErrorStream(true).start();
                synchronized(this){if(stopped){process.destroy();return;}logcat=process;}
                try(InputStream input=process.getInputStream();OutputStream output=new ParcelFileDescriptor.AutoCloseOutputStream(fd)){
                    byte[] buffer=new byte[4096];int n;while((n=input.read(buffer))!=-1){output.write(buffer,0,n);output.flush();}
                }
            }catch(Exception ignored){ }finally{request.recycle();response.recycle();stop();}
        }
        private void stop(){
            synchronized(this){if(stopped)return;stopped=true;if(logcat!=null)logcat.destroy();if(pipe!=null)try{pipe.close();}catch(IOException ignored){}if(receiver!=null)try{receiver.unlinkToDeath(this,0);}catch(Exception ignored){}}
            new Handler(Looper.getMainLooper()).post(()->{if(bound){bound=false;try{context.unbindService(this);}catch(Exception ignored){}}});
        }
        @Override public void binderDied(){stop();}
        @Override public void onServiceDisconnected(ComponentName name){stop();}
        @Override public void onNullBinding(ComponentName name){stop();}
        @Override public void onBindingDied(ComponentName name){stop();}
    }
}
