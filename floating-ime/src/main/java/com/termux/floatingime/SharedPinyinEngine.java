package com.termux.floatingime;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

/** One decoder per application process. Only the visible keyboard owns its mutable search state. */
final class SharedPinyinEngine {
    interface Receiver { void ready(PinyinDecoder decoder); }
    interface Source {
        void request(Context context,Receiver receiver);
        void cancel(Receiver receiver);
    }
    static final Source INSTANCE=new Source() {
        private final Handler main=new Handler(Looper.getMainLooper());
        private final Set<Receiver> waiting=new LinkedHashSet<>();
        private NativePinyinDecoder decoder;
        private boolean loading;
        public void request(Context context,Receiver receiver) {
            if(decoder!=null){receiver.ready(decoder);return;}
            waiting.add(receiver);
            if(loading)return;
            loading=true;
            Context application=context.getApplicationContext();
            new Thread(()->{
                NativePinyinDecoder loaded=null;
                try{loaded=new NativePinyinDecoder(NativePinyinDecoder.dictionary(application));}
                catch(IOException | RuntimeException unavailable){ }
                NativePinyinDecoder result=loaded;
                main.post(()->{
                    decoder=result;loading=false;
                    ArrayList<Receiver> receivers=new ArrayList<>(waiting);waiting.clear();
                    for(Receiver next:receivers)next.ready(result);
                });
            },"floating-pinyin-init").start();
        }
        public void cancel(Receiver receiver){waiting.remove(receiver);}
    };
    private SharedPinyinEngine(){ }
}
