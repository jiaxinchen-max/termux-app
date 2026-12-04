package com.termux.app;

import android.app.Activity;
import android.content.*;
import android.os.*;
import android.net.Uri;
import android.widget.TextView;

/** Test-only document-picker stand-in: real cross-UID result delivery while the caller rotates. */
public final class IdeRunLogPickerProbeActivity extends Activity {
    public static final String ACTION="com.termux.test.RETURN_RUNTIME_LOG_DESTINATION";
    private BroadcastReceiver receiver;
    @Override public void onCreate(Bundle state){
        super.onCreate(state); TextView text=new TextView(this);text.setText("Runtime log export picker probe");setContentView(text);
        receiver=new BroadcastReceiver(){@Override public void onReceive(Context context,Intent intent){
            if(!getIntent().getStringExtra("pickerId").equals(intent.getStringExtra("pickerId")))return;
            Uri uri=intent.getParcelableExtra("destination");IdeRunLogPickerProbeActivity.this.setResult(uri==null?RESULT_CANCELED:RESULT_OK,uri==null?null:new Intent().setData(uri));finish();
        }};
        IntentFilter filter=new IntentFilter(ACTION);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,filter,"com.termux.permission.REQUEST_IDE_LOGS",null,Context.RECEIVER_EXPORTED);
        else registerReceiver(receiver,filter,"com.termux.permission.REQUEST_IDE_LOGS",null);
    }
    @Override public void onDestroy(){if(receiver!=null)unregisterReceiver(receiver);super.onDestroy();}
}
