package com.termux.floatingime;

import android.app.Activity;
import android.graphics.Rect;
import android.os.Build;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.lang.ref.WeakReference;

/** App-owned keyboard overlay; it never opens an IME window or resizes a floating host surface. */
public final class FloatingKeyboardController implements AutoCloseable {
    public interface Validity { boolean current(); }
    private static WeakReference<FloatingKeyboardController> active=new WeakReference<>(null);
    private final Activity activity;
    private final Window window;
    private final FrameLayout host;
    private final View dockContent;
    private final Runnable systemKeyboard;
    private final SharedPinyinEngine.Source engine;
    private final InputSession session=new InputSession();
    private final Overlay layer;
    private final KeyboardPanel panel;
    private final Rect safe=new Rect(),bars=new Rect();
    private KeyboardPreferences prefs;
    private FloatingGeometry.Box box;
    private View target;
    private InputConnection connection;
    private Validity validity;
    private boolean shown,closed,landscape,restoreSoftInput;
    private int appliedDock,engineStatus=R.string.fime_pinyin_loading;
    private final SharedPinyinEngine.Receiver receiver=decoder->{
        if(!shown || closed || active.get()!=this)return;
        session.decoder(decoder);engineStatus=decoder==null?R.string.fime_pinyin_unavailable:0;render();
    };
    private final ViewTreeObserver.OnGlobalFocusChangeListener focusListener;

    public FloatingKeyboardController(Activity activity,FrameLayout host,View dockContent,Runnable systemKeyboard) {
        this(activity,activity.getWindow(),host,dockContent,systemKeyboard,SharedPinyinEngine.INSTANCE);
    }
    FloatingKeyboardController(Activity activity,FrameLayout host,View dockContent,Runnable systemKeyboard,SharedPinyinEngine.Source engine) {
        this(activity,activity.getWindow(),host,dockContent,systemKeyboard,engine);
    }
    public FloatingKeyboardController(Activity activity,Window window,FrameLayout host,View dockContent,Runnable systemKeyboard) {
        this(activity,window,host,dockContent,systemKeyboard,SharedPinyinEngine.INSTANCE);
    }
    private FloatingKeyboardController(Activity activity,Window window,FrameLayout host,View dockContent,Runnable systemKeyboard,SharedPinyinEngine.Source engine) {
        this.activity=activity;this.window=window;this.host=host;this.dockContent=dockContent;this.systemKeyboard=systemKeyboard;this.engine=engine;
        landscape=activity.getResources().getConfiguration().orientation==2;
        prefs=new KeyboardPreferences(activity,landscape);
        layer=new Overlay();layer.setVisibility(View.GONE);layer.setFocusable(false);layer.setClickable(false);
        layer.setOnApplyWindowInsetsListener((view,insets)->{
            if(Build.VERSION.SDK_INT>=30){android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());bars.set(b.left,b.top,b.right,b.bottom);}
            else {
                bars.set(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
                if(Build.VERSION.SDK_INT>=28 && insets.getDisplayCutout()!=null){DisplayCutout c=insets.getDisplayCutout();bars.left=Math.max(bars.left,c.getSafeInsetLeft());bars.top=Math.max(bars.top,c.getSafeInsetTop());bars.right=Math.max(bars.right,c.getSafeInsetRight());bars.bottom=Math.max(bars.bottom,c.getSafeInsetBottom());}
            }
            layer.post(this::layout);return insets;
        });
        panel=new KeyboardPanel(activity,new Actions());layer.addView(panel,new FrameLayout.LayoutParams(-1,-2));
        session.onChange(this::render);
        host.addView(layer,new FrameLayout.LayoutParams(-1,-1));
        focusListener=(oldFocus,newFocus)->{
            if(shown && newFocus!=target && (newFocus==null || !descendant(newFocus,panel)))hide();
        };
        host.getViewTreeObserver().addOnGlobalFocusChangeListener(focusListener);
    }
    private Runnable hidden=()->{};
    public void onHidden(Runnable hidden){this.hidden=hidden;}
    public boolean isShowing(){return shown;}
    /** Reveal keys without detaching the input connection or the composing session. */
    public boolean expand(){
        if(!valid()){hide();return false;}
        if(prefs.collapsed){panel.cancelPresses();prefs.collapsed=false;prefs.save();render();}
        return true;
    }
    public boolean back(){if(!shown)return false;if(!panel.back())hide();return true;}
    public void showEditor(View view){
        if(view==null)return;
        hide();
        boolean soft=view instanceof EditText && ((EditText)view).getShowSoftInputOnFocus();
        if(view instanceof EditText)((EditText)view).setShowSoftInputOnFocus(false);
        view.requestFocus();
        EditorInfo info=new EditorInfo();InputConnection connection=view.onCreateInputConnection(info);
        show(view,connection,info,()->view.isAttachedToWindow());
        if(view instanceof EditText)restoreSoftInput=soft;
    }
    public void show(View view,InputConnection connection,EditorInfo info,Validity validity) {
        if(closed)throw new IllegalStateException("Keyboard controller closed");
        hide();
        FloatingKeyboardController previous=active.get();if(previous!=null && previous!=this)previous.hide();
        active=new WeakReference<>(this);this.target=view;this.validity=validity;
        if(view!=null){
            if(view instanceof EditText){restoreSoftInput=((EditText)view).getShowSoftInputOnFocus();((EditText)view).setShowSoftInputOnFocus(false);}
            view.requestFocus();
            InputMethodManager manager=(InputMethodManager)activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
            if(manager!=null)manager.hideSoftInputFromWindow(view.getWindowToken(),0);
        }
        landscape=activity.getResources().getConfiguration().orientation==2;prefs=new KeyboardPreferences(activity,landscape);
        this.connection=connection;
        session.attach(connection,info);session.language(prefs.chinese && session.policy().allowPinyin);
        session.layout(prefs.nineKey);
        panel.policy(session.policy());shown=true;layer.setVisibility(View.VISIBLE);layer.bringToFront();
        engineStatus=R.string.fime_pinyin_loading;render();engine.request(activity,receiver);
        layer.requestApplyInsets();layer.post(this::layout);
    }
    public void hide(){
        if(!shown)return;
        panel.cancelPresses();session.detach();session.decoder(null);engine.cancel(receiver);
        if(connection!=null && Build.VERSION.SDK_INT>=24){try{connection.closeConnection();}catch(RuntimeException ignored){}}
        connection=null;shown=false;layer.setVisibility(View.GONE);dock(0);
        if(target instanceof EditText)((EditText)target).setShowSoftInputOnFocus(restoreSoftInput);
        target=null;validity=null;if(active.get()==this)active.clear();hidden.run();
    }
    public void useSystemKeyboard(){hide();activity.startActivity(new android.content.Intent(activity,KeyboardSettingsActivity.class));}
    @Override public void close(){
        if(closed)return;hide();closed=true;engine.cancel(receiver);
        if(host.getViewTreeObserver().isAlive())host.getViewTreeObserver().removeOnGlobalFocusChangeListener(focusListener);
        host.removeView(layer);
    }
    private boolean valid(){return shown && !closed && (validity==null || validity.current());}
    private void render(){if(!shown)return;panel.update(session,prefs,engineStatus);layout();}
    private void layout(){
        if(!shown || layer.getWidth()==0 || layer.getHeight()==0)return;
        boolean orientation=activity.getResources().getConfiguration().orientation==2;
        if(orientation!=landscape){panel.cancelPresses();landscape=orientation;prefs=new KeyboardPreferences(activity,landscape);panel.update(session,prefs,engineStatus);}
        int[] location=new int[2];layer.getLocationInWindow(location);View decor=window.getDecorView();
        safe.set(Math.max(0,bars.left-location[0]),Math.max(0,bars.top-location[1]),
            Math.max(0,location[0]+layer.getWidth()-decor.getWidth()+bars.right),
            Math.max(0,location[1]+layer.getHeight()-decor.getHeight()+bars.bottom));
        int width=layer.getWidth()-safe.left-safe.right,height=layer.getHeight()-safe.top-safe.bottom;
        box=FloatingGeometry.place(safe.left,safe.top,width,height,activity.getResources().getDisplayMetrics().density,
            prefs.floating,prefs.collapsed,prefs.x,prefs.y,prefs.width,prefs.height,panel.preferredHeight(),panel.minimumHeight());
        FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)panel.getLayoutParams();
        if(lp.width!=box.width || lp.height!=box.height || lp.leftMargin!=box.x || lp.topMargin!=box.y){
            lp.width=box.width;lp.height=box.height;lp.leftMargin=box.x;lp.topMargin=box.y;lp.gravity=Gravity.TOP|Gravity.LEFT;panel.setLayoutParams(lp);
        }
        dock(prefs.floating?0:layer.getHeight()-box.y);
    }
    private void dock(int pixels){
        if(pixels==appliedDock)return;
        if(dockContent!=null && dockContent.getLayoutParams() instanceof ViewGroup.MarginLayoutParams){
            ViewGroup.MarginLayoutParams lp=(ViewGroup.MarginLayoutParams)dockContent.getLayoutParams();lp.bottomMargin+=pixels-appliedDock;dockContent.setLayoutParams(lp);
        }
        appliedDock=pixels;
    }
    private static boolean descendant(View child,View parent){for(View v=child;v!=null;){if(v==parent)return true;v=v.getParent() instanceof View?(View)v.getParent():null;}return false;}
    private final class Overlay extends FrameLayout {
        Overlay(){super(activity);setClipChildren(true);}
        @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){super.onSizeChanged(w,h,oldW,oldH);post(()->FloatingKeyboardController.this.layout());}
        @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(!focus)hide();}
        @Override protected void onDetachedFromWindow(){hide();super.onDetachedFromWindow();}
    }
    private final class Actions implements KeyboardPanel.Listener {
        public void press(String key){if(valid())session.press(key);else {hide();return;}render();}
        public void release(String key){session.release(key);}
        public void cancel(){session.releaseKeys();}
        public void layoutChanged(){render();}
        public void candidate(int index){if(valid())session.choose(index);render();}
        public void page(int delta){session.page(delta);render();}
        public void language(){if(!valid()){hide();return;}session.language(!session.chinese(),()->{prefs.chinese=session.chinese();prefs.save();render();});render();}
        public void keyboardLayout(){if(!valid()){hide();return;}session.layout(!session.nineKey(),()->{prefs.nineKey=session.nineKey();prefs.save();render();});render();}
        public void spelling(int index){if(valid())session.spelling(index);render();}
        public void retryText(){if(valid())session.retryText();else hide();render();}
        public void discardText(){session.discardText();render();}
        public void dock(){panel.cancelPresses();prefs.floating=!prefs.floating;prefs.save();render();}
        public void collapse(){panel.cancelPresses();prefs.collapsed=!prefs.collapsed;prefs.save();render();}
        public void move(float dx,float dy,boolean finished){
            if(box==null || !prefs.floating)return;
            prefs.x=FloatingGeometry.fraction(box.x+dx,safe.left,layer.getWidth()-safe.left-safe.right-box.width);
            prefs.y=FloatingGeometry.fraction(box.y+dy,safe.top,layer.getHeight()-safe.top-safe.bottom-box.height);
            if(finished)prefs.save();layout();
        }
        public void resize(float dx,float dy,boolean finished){
            if(box==null || prefs.collapsed)return;
            prefs.width=FloatingGeometry.clamp((box.width+dx)/Math.max(1,layer.getWidth()-safe.left-safe.right),.4f,1);
            prefs.height=FloatingGeometry.clamp((box.height+dy)/Math.max(1,layer.getHeight()-safe.top-safe.bottom),.1f,.95f);
            if(finished)prefs.save();render();
        }
        public void preference(int which,float value){panel.cancelPresses();if(which==0)prefs.width=value;else if(which==1)prefs.height=value;else prefs.opacity=value;prefs.save();render();}
        public void switchInputMethod(){useSystemKeyboard();}
    }
}
