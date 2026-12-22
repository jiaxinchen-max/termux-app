package com.termux.floatingime;

import android.app.*;
import android.content.*;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.*;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;

/** Window-scoped routing. Targets own their session validity; this library knows no terminal or X11. */
public final class AppKeyboard {
    public interface Provider {
        InputConnection connect(EditorInfo info);
        default boolean current() { return true; }
        default boolean automatic() { return false; }
        default void systemInput(boolean enabled) { }
    }
    private static final Map<Window,Host> hosts=new IdentityHashMap<>();
    private static boolean installed;
    private AppKeyboard() { }
    public static void install(Application application) {
        if(installed)return;installed=true;
        final Set<Activity> resumed=Collections.newSetFromMap(new IdentityHashMap<Activity,Boolean>());
        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            public void onActivityCreated(Activity a,Bundle state) { }
            public void onActivityStarted(Activity a) { }
            public void onActivityResumed(Activity a) { resumed.add(a);a.getWindow().getDecorView().post(()->{if(resumed.contains(a)&&!a.isFinishing()&&!a.isDestroyed())register(a,a.getWindow());}); }
            public void onActivityPaused(Activity a) { resumed.remove(a);for(Host h:new ArrayList<>(hosts.values()))if(h.activity==a)h.suspend(); }
            public void onActivityStopped(Activity a) { }
            public void onActivitySaveInstanceState(Activity a,Bundle state) { }
            public void onActivityDestroyed(Activity a) { resumed.remove(a);for(Host h:new ArrayList<>(hosts.values()))if(h.activity==a)unregister(h.window); }
        });
    }
    public static void bind(View target,Provider provider) { target.setTag(R.id.fime_input_provider,provider); }
    public static Provider provider(View target) { Object p=target.getTag(R.id.fime_input_provider);return p instanceof Provider?(Provider)p:null; }
    /** Register on attachment so an unused dialog does not retain its Activity. */
    public static void bindDialog(Dialog dialog) {
        Activity owner=activity(dialog.getContext());Window window=dialog.getWindow();
        if(owner==null||window==null)return;
        View decor=window.getDecorView();
        decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view){register(owner,window);}
            public void onViewDetachedFromWindow(View view){unregister(window);}
        });
        if(decor.isAttachedToWindow())register(owner,window);
    }
    public static void register(Activity activity,Window window) {
        if(window==null)return;
        if(hosts.containsKey(window)){hosts.get(window).resume();return;}
        hosts.put(window,new Host(activity,window));
    }
    public static void unregister(Window window) { Host host=hosts.remove(window);if(host!=null)host.close(); }
    public static boolean show(View target) {
        if(target==null)return false;
        for(Host h:new ArrayList<>(hosts.values()))if(target.getRootView()==h.window.getDecorView().getRootView())return h.show(target,null,false);
        Activity activity=activity(target.getContext());
        if(activity==null)return false;
        register(activity,activity.getWindow());
        // Never mount a Dialog target in the Activity behind it.
        Host h=hosts.get(activity.getWindow());
        return target.getRootView()==h.window.getDecorView().getRootView() && h.show(target,null,false);
    }
    public static boolean toggle(Activity activity,View fallback,Runnable system) {
        register(activity,activity.getWindow());Host h=hosts.get(activity.getWindow());
        View focus=h.focused();
        View target=focus!=null && editable(focus) && focus.isShown()?focus:fallback;
        return h.show(target,target==fallback?system:null,true);
    }
    public static boolean showing(Activity activity) { Host h=hosts.get(activity.getWindow());return h!=null&&h.keyboard!=null&&h.keyboard.isShowing(); }
    public static void hide(Activity activity) { for(Host h:new ArrayList<>(hosts.values()))if(h.activity==activity)h.suspend(); }
    public static void invalidate(View target) { for(Host h:new ArrayList<>(hosts.values()))if(h.target==target)h.hide(); }
    public static void hideAll() { for(Host h:new ArrayList<>(hosts.values()))h.suspend(); }
    private static Activity activity(Context context) {
        while(context instanceof ContextWrapper){if(context instanceof Activity)return (Activity)context;Context next=((ContextWrapper)context).getBaseContext();if(next==context)break;context=next;}return null;
    }
    private static boolean editable(View view) { return provider(view)!=null || view.onCheckIsTextEditor(); }
    private static final class Host implements AutoCloseable {
        final Activity activity;Window window;final View decor;final Window.Callback previous;final Callback callback;
        final Map<EditText,Boolean> suppressed=new IdentityHashMap<>();
        final Map<View,Provider> controlled=new IdentityHashMap<>();
        FloatingKeyboardController keyboard;View target;boolean systemShown,closed,expanded,active=true;int originalWidth,originalHeight;
        final ViewTreeObserver.OnGlobalFocusChangeListener focus=(old,v)->{
            if(target!=null&&v!=target && (v==null||editable(v)))hide();
            prepare(v);
            if(v!=null)tap(v,false);
        };
        final ViewTreeObserver.OnGlobalLayoutListener layout=()->{
            if(target!=null && (!target.isAttachedToWindow() || !target.isShown() || provider(target)!=null&&!provider(target).current()))hide();
            prune();prepare(focused());
        };
        Host(Activity activity,Window window) {
            this.activity=activity;this.window=window;decor=window.getDecorView();previous=window.getCallback();callback=new Callback(this,previous);window.setCallback(callback);
            decor.getViewTreeObserver().addOnGlobalFocusChangeListener(focus);decor.getViewTreeObserver().addOnGlobalLayoutListener(layout);prepare(focused());
            decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                public void onViewAttachedToWindow(View v) { }
                public void onViewDetachedFromWindow(View v) { unregister(window); }
            });
        }
        View focused() { View focus=window.getCurrentFocus();return focus!=null?focus:decor.findFocus(); }
        void prepare(View view) {
            if(!active || view==null || !KeyboardMode.builtIn(activity))return;
            if(view instanceof EditText) {
                EditText edit=(EditText)view;
                if(!suppressed.containsKey(edit))suppressed.put(edit,edit.getShowSoftInputOnFocus());
                edit.setShowSoftInputOnFocus(false);
            }
            Provider p=provider(view);if(p!=null){controlled.put(view,p);p.systemInput(false);}
        }
        boolean automatic(View v) { Provider p=provider(v);return p!=null?p.automatic():v instanceof EditText && (suppressed.containsKey((EditText)v)?suppressed.get((EditText)v):((EditText)v).getShowSoftInputOnFocus()); }
        boolean show(View view,Runnable system,boolean toggle) { return show(view,system,toggle,true); }
        boolean show(View view,Runnable system,boolean toggle,boolean explicit) {
            if(closed||view==null||!view.isAttachedToWindow()||!view.isShown()||activity.isFinishing())return false;
            if(toggle && (keyboard!=null&&keyboard.isShowing() || systemVisible())) { hide();return true; }
            Provider p=provider(view);if(p!=null&&!p.current())return false;
            if(p==null&&!view.onCheckIsTextEditor())return false;
            if(KeyboardMode.builtIn(activity)&&keyboard!=null&&keyboard.isShowing()&&target==view) {
                if(explicit)return keyboard.expand();
                return true;
            }
            hide();active=true;prepare(view);view.requestFocus();target=view;
            if(!KeyboardMode.builtIn(activity)) {
                restore();if(p!=null)p.systemInput(true);
                if(system!=null)system.run();else {
                    InputMethodManager imm=(InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
                    if(imm!=null){imm.restartInput(view);imm.showSoftInput(view,InputMethodManager.SHOW_IMPLICIT);}
                }
                systemShown=true;return true;
            }
            prepare(view);
            EditorInfo info=new EditorInfo();InputConnection connection=p==null?view.onCreateInputConnection(info):p.connect(info);
            if(connection==null){target=null;return false;}
            if(keyboard==null) {
                View content=window.findViewById(android.R.id.content);
                // Decor is a FrameLayout on platform/AppCompat windows; use it so small Dialogs
                // have the full available keyboard area without changing their content measurement.
                FrameLayout host=decor instanceof FrameLayout?(FrameLayout)decor:content instanceof FrameLayout?(FrameLayout)content:null;
                if(host==null)return false;
                keyboard=new FloatingKeyboardController(activity,window,host,null,null);
                keyboard.onHidden(this::restoreWindow);
            }
            expandWindow();
            keyboard.show(view,connection,info,()->target==view&&view.isAttachedToWindow()&&view.isShown()&&view.hasFocus()&&(p==null||p.current()));
            if(explicit)keyboard.expand();
            return true;
        }
        boolean systemVisible() {
            if(!systemShown)return false;
            if(android.os.Build.VERSION.SDK_INT>=30 && decor.getRootWindowInsets()!=null)
                return decor.getRootWindowInsets().isVisible(WindowInsets.Type.ime());
            return systemShown;
        }
        void expandWindow() {
            if(window==activity.getWindow()||expanded)return;
            originalWidth=window.getAttributes().width;originalHeight=window.getAttributes().height;expanded=true;
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,WindowManager.LayoutParams.MATCH_PARENT);
        }
        void restoreWindow() { if(expanded){expanded=false;window.setLayout(originalWidth,originalHeight);} }
        void hide() {
            if(keyboard!=null)keyboard.hide();
            if(systemShown && target!=null) {
                InputMethodManager imm=(InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
                if(imm!=null)imm.hideSoftInputFromWindow(target.getWindowToken(),0);
            }
            if(target!=null){Provider p=provider(target);if(p!=null)p.systemInput(true);}
            target=null;systemShown=false;restoreWindow();
        }
        void restore() {
            for(Map.Entry<EditText,Boolean> e:suppressed.entrySet())e.getKey().setShowSoftInputOnFocus(e.getValue());suppressed.clear();
            for(Map.Entry<View,Provider> e:controlled.entrySet())if(provider(e.getKey())==e.getValue())e.getValue().systemInput(true);controlled.clear();
        }
        void prune() {
            for(EditText view:new ArrayList<>(suppressed.keySet()))if(!view.isAttachedToWindow())view.setShowSoftInputOnFocus(suppressed.remove(view));
            for(View view:new ArrayList<>(controlled.keySet()))if(!view.isAttachedToWindow())controlled.remove(view).systemInput(true);
        }
        void resume(){active=true;prepare(focused());}
        void suspend() { active=false;hide();restore(); }
        public void close() {
            if(closed)return;suspend();closed=true;if(keyboard!=null)keyboard.close();
            if(decor.getViewTreeObserver().isAlive()){decor.getViewTreeObserver().removeOnGlobalFocusChangeListener(focus);decor.getViewTreeObserver().removeOnGlobalLayoutListener(layout);}
            if(window.getCallback()==callback)window.setCallback(previous);
        }
        View hit(View view,float x,float y) {
            if(!view.isShown())return null;
            Rect rect=new Rect();if(!view.getGlobalVisibleRect(rect)||!rect.contains((int)x,(int)y))return null;
            if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=group.getChildCount()-1;i>=0;i--){View found=hit(group.getChildAt(i),x,y);if(found!=null)return found;}}
            return editable(view)?view:null;
        }
        void tap(View view,boolean explicit) {
            if(view==null||!KeyboardMode.builtIn(activity)||!automatic(view))return;
            android.content.res.Configuration config=activity.getResources().getConfiguration();
            if(config.keyboard!=android.content.res.Configuration.KEYBOARD_NOKEYS
                && config.hardKeyboardHidden==android.content.res.Configuration.HARDKEYBOARDHIDDEN_NO
                && android.provider.Settings.Secure.getInt(activity.getContentResolver(),"show_ime_with_hard_keyboard",0)==0)return;
            view.post(()->{if(!closed&&active&&view.isAttachedToWindow()&&view.isShown()&&view.hasFocus()&&view.hasWindowFocus()&&KeyboardMode.builtIn(activity))show(view,null,false,explicit);});
        }
    }
    /** Preserve the owning Activity/Dialog callback, including menu, action mode and accessibility. */
    private static final class Callback implements Window.Callback {
        final Host host;final Window.Callback next;
        Callback(Host host,Window.Callback next){this.host=host;this.next=next;}
        public boolean dispatchTouchEvent(MotionEvent e){
            View hit=null;
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN||e.getActionMasked()==MotionEvent.ACTION_UP){hit=host.hit(host.decor,e.getRawX(),e.getRawY());if(hit!=null&&e.getActionMasked()==MotionEvent.ACTION_DOWN)host.resume();host.prepare(hit);}
            boolean result=next.dispatchTouchEvent(e);
            if(e.getActionMasked()==MotionEvent.ACTION_UP)host.tap(hit,true);
            return result;
        }
        public boolean dispatchKeyEvent(KeyEvent e){if(e.getKeyCode()==KeyEvent.KEYCODE_BACK&&host.keyboard!=null&&host.keyboard.isShowing()){if(e.getAction()==KeyEvent.ACTION_UP)host.keyboard.back();return true;}return next.dispatchKeyEvent(e);}
        public boolean dispatchKeyShortcutEvent(KeyEvent e){return next.dispatchKeyShortcutEvent(e);}
        public boolean dispatchTrackballEvent(MotionEvent e){return next.dispatchTrackballEvent(e);}
        public boolean dispatchGenericMotionEvent(MotionEvent e){return next.dispatchGenericMotionEvent(e);}
        public boolean dispatchPopulateAccessibilityEvent(AccessibilityEvent e){return next.dispatchPopulateAccessibilityEvent(e);}
        public View onCreatePanelView(int f){return next.onCreatePanelView(f);}
        public boolean onCreatePanelMenu(int f,Menu m){return next.onCreatePanelMenu(f,m);}
        public boolean onPreparePanel(int f,View v,Menu m){return next.onPreparePanel(f,v,m);}
        public boolean onMenuOpened(int f,Menu m){return next.onMenuOpened(f,m);}
        public boolean onMenuItemSelected(int f,MenuItem m){return next.onMenuItemSelected(f,m);}
        public void onWindowAttributesChanged(WindowManager.LayoutParams p){next.onWindowAttributesChanged(p);}
        public void onContentChanged(){next.onContentChanged();}
        public void onWindowFocusChanged(boolean f){if(!f)host.suspend();else host.resume();next.onWindowFocusChanged(f);}
        public void onAttachedToWindow(){next.onAttachedToWindow();}
        public void onDetachedFromWindow(){host.suspend();next.onDetachedFromWindow();}
        public void onPanelClosed(int f,Menu m){next.onPanelClosed(f,m);}
        public boolean onSearchRequested(){return next.onSearchRequested();}
        public boolean onSearchRequested(SearchEvent e){return android.os.Build.VERSION.SDK_INT>=23?next.onSearchRequested(e):next.onSearchRequested();}
        public ActionMode onWindowStartingActionMode(ActionMode.Callback c){return next.onWindowStartingActionMode(c);}
        public ActionMode onWindowStartingActionMode(ActionMode.Callback c,int type){return android.os.Build.VERSION.SDK_INT>=23?next.onWindowStartingActionMode(c,type):next.onWindowStartingActionMode(c);}
        public void onActionModeStarted(ActionMode m){next.onActionModeStarted(m);}
        public void onActionModeFinished(ActionMode m){next.onActionModeFinished(m);}
        public void onProvideKeyboardShortcuts(List<KeyboardShortcutGroup> groups,Menu menu,int device){if(android.os.Build.VERSION.SDK_INT>=24)next.onProvideKeyboardShortcuts(groups,menu,device);}
        public void onPointerCaptureChanged(boolean captured){if(android.os.Build.VERSION.SDK_INT>=26)next.onPointerCaptureChanged(captured);}
    }
}
