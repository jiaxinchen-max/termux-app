package com.termux.app;
import android.app.Activity;
import android.app.Service;
import android.content.Intent;
import android.os.*;
import android.widget.TextView;
/** Separate UID, consuming the same precompiled client injected into user debug builds. */
public final class IdeRunLogProbeActivity extends Activity {
    private final Handler handler=new Handler(Looper.getMainLooper());private String nonce="";
    private final Runnable emit=new Runnable(){public void run(){android.util.Log.i("IdeRunLogProbe","runtime-info "+nonce+" 😀");android.util.Log.w("IdeRunLogProbe","runtime-warning "+nonce);handler.postDelayed(this,300);}};
    @Override public void onCreate(Bundle state){super.onCreate(state);if(getIntent().getBooleanExtra("finish",false)){finish();return;}nonce=getIntent().getStringExtra("nonce");TextView text=new TextView(this);text.setText("Runtime log probe");setContentView(text);handler.post(emit);}
    @Override public void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);if(intent.getBooleanExtra("finish",false))finish();else nonce=intent.getStringExtra("nonce");}
    @Override public void onResume() {
        super.onResume();
        String worker = getIntent().getStringExtra("worker");
        if (!isFinishing() && worker != null) {
            getIntent().removeExtra("worker");
            startService(new Intent(this, Worker.class).putExtra("nonce", worker));
        }
    }
    @Override public void onDestroy(){handler.removeCallbacksAndMessages(null);stopService(new Intent(this, Worker.class));super.onDestroy();}

    public static final class Worker extends Service {
        private final Handler handler = new Handler(Looper.getMainLooper());
        private String nonce;
        private final Runnable emit = new Runnable() {
            @Override public void run() {
                android.util.Log.w("IdeRunLogProbe", "runtime-warning " + nonce);
                handler.postDelayed(this, 300);
            }
        };

        @Override public int onStartCommand(Intent intent, int flags, int startId) {
            nonce = intent.getStringExtra("nonce");
            handler.removeCallbacks(emit);
            handler.post(emit);
            return START_NOT_STICKY;
        }

        @Override public IBinder onBind(Intent intent) { return null; }

        @Override public void onDestroy() {
            handler.removeCallbacksAndMessages(null);
            super.onDestroy();
        }
    }
}
