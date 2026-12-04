package com.termux.ui.ide;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
/** Binding is public; each pipe request is authorized against an explicit selected UID session. */
public final class IdeLogReceiverService extends Service {
    @Override public IBinder onBind(Intent intent){return IdeRunLogs.binder(this);}
}
