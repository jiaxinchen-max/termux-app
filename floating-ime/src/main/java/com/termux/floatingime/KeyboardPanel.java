package com.termux.floatingime;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;

/** Only this bounded panel is touchable; there is no full-screen touch interceptor. */
final class KeyboardPanel extends LinearLayout {
    interface Listener {
        void press(String key);
        void release(String key);
        void cancel();
        void layoutChanged();
        void candidate(int index);
        void page(int delta);
        void language();
        void dock();
        void collapse();
        void move(float dx,float dy,boolean finished);
        void resize(float dx,float dy,boolean finished);
        void preference(int which,float value);
        void switchInputMethod();
        default void keyboardLayout() { }
        default void spelling(int index) { }
        default void retryText() { }
        default void discardText() { }
    }
    private final Listener listener;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final List<KeyTouch> touches=new ArrayList<>();
    private final List<TextView> keyViews=new ArrayList<>();
    private final LinearLayout keys,candidates,pages,normal;
    private final LinearLayout delivery;
    private final HorizontalScrollView spellingStrip;
    private final TextView preedit;
    private TextView language;
    private final TextView collapse;
    private TextView keyboardLayout;
    private final TextView resize;
    private boolean collapsed,nineKey;
    private int page=0;

    KeyboardPanel(Context context,Listener listener) {
        super(context);this.listener=listener;setOrientation(VERTICAL);setPadding(dp(4),dp(3),dp(4),dp(4));
        setFocusable(false);setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        setClickable(true);
        LinearLayout header=new LinearLayout(context);
        TextView grip=button("⠿");
        grip.setTextSize(12);grip.setTypeface(null,Typeface.BOLD);grip.setContentDescription(context.getText(R.string.fime_drag_keyboard));
        grip.setOnTouchListener(new Drag(false));
        if(android.os.Build.VERSION.SDK_INT>=26)grip.setTooltipText(context.getText(R.string.fime_floating_help));
        collapse=action("−",()->listener.collapse());
        TextView more=action("⚙",()->{
            cancelPresses();
            android.content.Intent intent=new android.content.Intent(context,KeyboardSettingsActivity.class);
            intent.putExtra(KeyboardSettingsActivity.EXTRA_LAYOUT_ONLY,true);
            if(!(context instanceof android.app.Activity))intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        });
        more.setContentDescription(context.getText(R.string.fime_keyboard_options));header.addView(more,new LayoutParams(dp(40),-1));
        header.addView(grip,new LayoutParams(0,-1,1));
        resize=new TextView(context);resize.setText("◢");resize.setTextColor(0xffbecaff);resize.setGravity(Gravity.CENTER);
        resize.setContentDescription(context.getText(R.string.fime_resize_keyboard));resize.setOnTouchListener(new Drag(true));
        header.addView(resize,new LayoutParams(dp(32),-1));
        header.addView(collapse,new LayoutParams(dp(40),-1));
        addView(header,new LayoutParams(-1,dp(32)));
        normal=new LinearLayout(context);normal.setOrientation(VERTICAL);addView(normal,new LayoutParams(-1,0,1));
        preedit=new TextView(context);preedit.setTextColor(0xffe4e9ff);preedit.setTextSize(13);preedit.setGravity(Gravity.CENTER_VERTICAL);
        preedit.setSingleLine(true);preedit.setPadding(dp(5),0,dp(5),0);preedit.setVisibility(GONE);normal.addView(preedit,new LayoutParams(-1,dp(24)));
        delivery=new LinearLayout(context);delivery.setVisibility(GONE);normal.addView(delivery,new LayoutParams(-1,dp(30)));
        spellingStrip=new HorizontalScrollView(context);spellingStrip.setHorizontalScrollBarEnabled(false);
        spellingStrip.setVisibility(GONE);normal.addView(spellingStrip,new LayoutParams(-1,dp(28)));
        candidates=new LinearLayout(context);candidates.setVisibility(GONE);normal.addView(candidates,new LayoutParams(-1,dp(34)));
        LinearLayout body=new LinearLayout(context);normal.addView(body,new LayoutParams(-1,0,1));
        pages=new LinearLayout(context);pages.setOrientation(VERTICAL);body.addView(pages,new LayoutParams(dp(40),-1));
        String[] names={"ABC","123","#+=","Fn"};
        for(int i=0;i<names.length;i++) {
            final int selected=i;
            TextView tab=action(names[i],()->{cancelPresses();page=selected;buildKeys();listener.layoutChanged();});
            tab.setTag("PAGE:"+i);tab.setContentDescription(names[i]);pages.addView(tab,new LayoutParams(-1,0,1));
        }
        keys=new LinearLayout(context);keys.setOrientation(VERTICAL);body.addView(keys,new LayoutParams(0,-1,1));
        buildKeys();showPage();
    }

    void policy(EditorPolicy policy) {
        cancelPresses();page=policy.numeric||policy.phone?1:0;buildKeys();
    }
    void update(InputSession session,KeyboardPreferences prefs,int engineStatus) {
        collapsed=prefs.collapsed;showPage();
        boolean showNine=session.nineKey() && session.chinese() && !session.shifted()
            && (session.meta()&(android.view.KeyEvent.META_CTRL_ON|android.view.KeyEvent.META_ALT_ON))==0;
        if(nineKey!=showNine){nineKey=showNine;buildKeys(true);}
        keyboardLayout.setText(R.string.fime_layout_switch);
        keyboardLayout.setSelected(session.nineKey());
        keyboardLayout.setContentDescription(getContext().getString(R.string.fime_switch_layout)+": "+
            getContext().getString(session.nineKey()?R.string.fime_layout_t9:R.string.fime_layout_qwerty));
        keyboardLayout.setEnabled(!session.pending());
        language.setText(session.chinese()?"中/EN":"EN/中");language.setEnabled(session.policy().allowPinyin && !session.pending());
        collapse.setText(collapsed?"+":"−");collapse.setContentDescription(getContext().getString(collapsed?R.string.fime_expand_keyboard:R.string.fime_collapse_keyboard));
        if(session.sending())preedit.setText(R.string.fime_input_sending);
        else if(session.error()!=0) preedit.setText(session.error());
        else if(!session.preedit().isEmpty()) preedit.setText(session.preedit());
        else if(session.chinese() && engineStatus!=0) preedit.setText(engineStatus);
        else preedit.setText("");
        preedit.setVisibility(preedit.getText().length()>0?VISIBLE:GONE);
        if(android.os.Build.VERSION.SDK_INT>=26)language.setTooltipText(getContext().getText(session.chinese()?R.string.fime_pinyin_hint:R.string.fime_english_hint));
        delivery.removeAllViews();delivery.setVisibility(session.pending()&&!session.sending()?VISIBLE:GONE);
        if(session.pending() && !session.sending()) {
            delivery.addView(action(getContext().getString(session.uncertain()?R.string.fime_confirm_retry:R.string.fime_retry_text),
                ()->listener.retryText()),new LayoutParams(0,-1,1));
            delivery.addView(action(getContext().getString(session.uncertain()?R.string.fime_confirm_received:R.string.fime_discard_text),
                ()->listener.discardText()),new LayoutParams(0,-1,1));
        }
        spellingStrip.removeAllViews();
        boolean showSpellings=nineKey && page==0 && !session.digits().isEmpty();
        spellingStrip.setVisibility(showSpellings?VISIBLE:GONE);
        if(showSpellings) {
            LinearLayout words=new LinearLayout(getContext());
            TextView digits=button(session.digits());digits.setTextSize(12);digits.setTextColor(0xffa9b5d2);
            digits.setPadding(dp(8),0,dp(8),0);words.addView(digits,new LayoutParams(-2,-1));
            java.util.List<String> options=session.spellings();
            for(int i=0;i<options.size();i++) {
                final int index=i;
                TextView spelling=action(options.get(i),()->listener.spelling(index));
                spelling.setPadding(dp(10),0,dp(10),0);spelling.setEnabled(!session.pending());
                words.addView(spelling,new LayoutParams(-2,-1));
            }
            spellingStrip.addView(words,new HorizontalScrollView.LayoutParams(-2,-1));
        }
        candidates.removeAllViews();
        boolean showCandidates=session.chinese() && page==0 && session.count()>0;
        candidates.setVisibility(showCandidates?VISIBLE:GONE);
        if(showCandidates) {
            TextView previous=action("‹",()->listener.page(-1));previous.setEnabled(session.page()>0);
            previous.setContentDescription(getContext().getString(R.string.fime_previous_candidates));candidates.addView(previous,new LayoutParams(dp(26),-1));
            HorizontalScrollView scroll=new HorizontalScrollView(getContext());scroll.setHorizontalScrollBarEnabled(false);
            LinearLayout choices=new LinearLayout(getContext());scroll.addView(choices,new HorizontalScrollView.LayoutParams(-2,-1));
            for(int i=0;i<InputSession.PAGE_SIZE;i++) {
                final int index=i;String text=session.candidate(i);if(text.isEmpty())break;
                TextView candidate=action(text,()->listener.candidate(index));candidate.setTextColor(0xffc7d2ff);candidate.setPadding(dp(10),0,dp(10),0);
                choices.addView(candidate,new LayoutParams(-2,-1));
            }
            candidates.addView(scroll,new LayoutParams(0,-1,1));
            TextView next=action("›",()->listener.page(1));next.setEnabled((session.page()+1)*InputSession.PAGE_SIZE<session.count());
            next.setContentDescription(getContext().getString(R.string.fime_next_candidates));candidates.addView(next,new LayoutParams(dp(26),-1));
        }
        for(TextView key:keyViews) {
            // Keep receiving ACTION_UP for a key pressed before an asynchronous commit.
            // InputSession blocks new presses while pending; disabling the View here
            // would swallow the release and could leave a deferred arrow key held.
            key.setAlpha(session.pending()?.45f:1f);
            String token=(String)key.getTag();
            int bit=token.equals("CTRL")?android.view.KeyEvent.META_CTRL_ON:token.equals("ALT")?android.view.KeyEvent.META_ALT_ON:token.equals("SHIFT")?android.view.KeyEvent.META_SHIFT_ON:0;
            key.setSelected(bit!=0 && (session.meta()&bit)!=0);
            key.setTextColor(key.isSelected()?0xff90adff:Color.WHITE);
            if(token.length()==1 && Character.isLetter(token.charAt(0))) key.setText(session.shifted()?token.toUpperCase(java.util.Locale.ROOT):token);
        }
        GradientDrawable background=new GradientDrawable();background.setColor((Math.round(prefs.opacity*255)<<24)|0x172037);
        background.setCornerRadius(dp(13));background.setStroke(dp(1),0xff6474a0);setBackground(background);
    }

    boolean back(){return false;}

    int preferredHeight(){return Math.max(dp(260),contentHeight(52));}
    int minimumHeight(){return contentHeight(32);}
    private int contentHeight(int rowHeight) {
        int height=dp(39)+keys.getChildCount()*dp(rowHeight);
        if(preedit.getVisibility()!=GONE)height+=dp(24);
        if(delivery.getVisibility()!=GONE)height+=dp(30);
        if(spellingStrip.getVisibility()!=GONE)height+=dp(28);
        if(candidates.getVisibility()!=GONE)height+=dp(34);
        return height;
    }

    private void showPage() {
        normal.setVisibility(!collapsed?VISIBLE:GONE);
    }
    private void buildKeys() {
        buildKeys(false);
    }
    private void buildKeys(boolean keepModifiers) {
        if(keepModifiers){for(KeyTouch touch:new ArrayList<>(touches))touch.cancel();}
        else cancelPresses();
        keys.removeAllViews();keyViews.clear();touches.clear();
        for(int i=0;i<4;i++){
            TextView key=(TextView)pages.getChildAt(i);key.setSelected(i==page);key.setTextColor(i==page?0xff90adff:Color.WHITE);
        }
        String[][] rows;
        if(page==1) rows=new String[][]{{"1","2","3","4","5","6","7","8","9","0"},{"+","-","*","/","=","(",")","%","#","BACKSPACE"},{"CTRL","ALT","SHIFT",",",".",":",";","SPACE","ENTER"}};
        else if(page==2) rows=new String[][]{{"!","@","#","$","%","^","&","*","(",")"},{"[","]","{","}","<",">","_","-","=","BACKSPACE"},{"CTRL","ALT","SHIFT","'","\"","\\","/","?","SPACE","ENTER"}};
        else if(page==3) rows=new String[][]{{"F1","F2","F3","F4","F5","F6"},{"F7","F8","F9","F10","F11","F12"},{"ESC","TAB","HOME","END","PGUP","PGDN"},{"LEFT","UP","DOWN","RIGHT","INSERT","DELETE"},{"CTRL","ALT","SHIFT","SPACE","BACKSPACE","ENTER"}};
        else if(nineKey) rows=new String[][]{{"T9:2","T9:3","BACKSPACE"},{"T9:4","T9:5","T9:6"},{"T9:7","T9:8","T9:9"}};
        else rows=new String[][]{{"q","w","e","r","t","y","u","i","o","p"},{"CTRL","a","s","d","f","g","h","j","k","l","ALT"},{"TAB","SHIFT","z","x","c","v","b","n","m","BACKSPACE"}};
        for(String[] tokens:rows) {
            LinearLayout row=new LinearLayout(getContext());keys.addView(row,new LayoutParams(-1,0,1));
            for(String token:tokens) {
                if(token.equals("SPACE")||token.equals("ENTER"))continue;
                TextView key=button(label(token));key.setTag(token);key.setContentDescription(description(token));
                key.setTextSize(token.length()>3?10:15);key.setTypeface(null,Typeface.BOLD);
                if(token.startsWith("T9:"))key.setTextSize(14);
                KeyTouch touch=new KeyTouch(key,token);key.setOnTouchListener(touch);
                key.setOnClickListener(v->{if(!touch.suppressClick){listener.press(token);listener.release(token);}touch.suppressClick=false;});
                touches.add(touch);keyViews.add(key);
                LayoutParams lp=new LayoutParams(0,-1,token.equals("SPACE")?2.1f:token.length()>1?1.35f:1);
                lp.setMargins(dp(1),dp(1),dp(1),dp(1));row.addView(key,lp);
            }
        }
        LinearLayout common=new LinearLayout(getContext());keys.addView(common,new LayoutParams(-1,0,1));
        boolean cursorKeys=page!=3;
        language=action("中/EN",()->listener.language());language.setContentDescription(getContext().getText(R.string.fime_switch_language));
        language.setTextSize(cursorKeys?10:12);
        common.addView(language,new LayoutParams(0,-1,cursorKeys?1.1f:1.2f));
        keyboardLayout=action(getContext().getString(R.string.fime_layout_switch),()->listener.keyboardLayout());
        keyboardLayout.setTextSize(cursorKeys?10:12);
        keyboardLayout.setContentDescription(getContext().getText(R.string.fime_switch_layout));common.addView(keyboardLayout,new LayoutParams(0,-1,cursorKeys?1.05f:1.4f));
        String[] bottomKeys=cursorKeys?new String[]{"HOME","END","LEFT","RIGHT","SPACE","ENTER"}:new String[]{"SPACE","ENTER"};
        for(String token:bottomKeys) {
            TextView key=button(label(token));key.setTag(token);key.setContentDescription(description(token));
            key.setTextSize(token.equals("HOME")||token.equals("END")?10:15);
            KeyTouch touch=new KeyTouch(key,token);key.setOnTouchListener(touch);
            key.setOnClickListener(v->{if(!touch.suppressClick){listener.press(token);listener.release(token);}touch.suppressClick=false;});
            float weight=token.equals("SPACE")?(cursorKeys?1.45f:2)
                :token.equals("HOME")?1.1f:token.equals("LEFT")||token.equals("RIGHT")?.75f
                :token.equals("ENTER")&&cursorKeys?.85f:1;
            touches.add(touch);keyViews.add(key);common.addView(key,new LayoutParams(0,-1,weight));
        }
    }
    private TextView action(String text,Runnable action) {
        TextView result=button(text);result.setTextSize(12);result.setOnClickListener(v->action.run());return result;
    }
    private TextView button(String text) {
        TextView result=new TextView(getContext());result.setText(text);result.setGravity(Gravity.CENTER);result.setTextColor(Color.WHITE);
        // These are static keycaps, not horizontally scrolling editors. setSingleLine
        // gives a centered TextView a million-pixel layout until its first pre-draw.
        result.setMaxLines(1);result.setEllipsize(android.text.TextUtils.TruncateAt.END);result.setFocusable(false);result.setClickable(true);result.setPadding(dp(2),0,dp(2),0);
        StateListDrawable states=new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed},keyBackground(0xff586fa8));
        states.addState(new int[]{android.R.attr.state_selected},keyBackground(0xff344c80));
        states.addState(new int[]{},keyBackground(0x333f506c));result.setBackground(states);
        return result;
    }
    private GradientDrawable keyBackground(int color){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(5));return d;}
    private String label(String token) {
        if(token.startsWith("T9:")) {
            String[] letters={"ABC","DEF","GHI","JKL","MNO","PQRS","TUV","WXYZ"};
            int digit=token.charAt(3)-'2';return token.substring(3)+" "+letters[digit];
        }
        switch(token) {case "BACKSPACE":return "⌫";case "SPACE":return "␣";case "ENTER":return "↵";case "SHIFT":return "⇧";
            case "HOME":return "Home";case "END":return "End";
            case "LEFT":return "←";case "RIGHT":return "→";case "UP":return "↑";case "DOWN":return "↓";default:return token;}
    }
    private CharSequence description(String token) {
        switch(token) {case "BACKSPACE":return getContext().getText(R.string.fime_backspace);case "SPACE":return getContext().getText(R.string.fime_space);
            case "ENTER":return getContext().getText(R.string.fime_enter);default:return token;}
    }
    void cancelPresses() { for(KeyTouch t:new ArrayList<>(touches))t.cancel();listener.cancel(); }
    @Override protected void onDetachedFromWindow(){cancelPresses();super.onDetachedFromWindow();}
    private int dp(float value){return Math.round(value*getResources().getDisplayMetrics().density);}

    private final class Drag implements OnTouchListener {
        final boolean resizing;float x,y;
        Drag(boolean resizing){this.resizing=resizing;}
        public boolean onTouch(View v,MotionEvent e){
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){cancelPresses();x=e.getRawX();y=e.getRawY();return true;}
            if(e.getActionMasked()==MotionEvent.ACTION_MOVE){float dx=e.getRawX()-x,dy=e.getRawY()-y;x=e.getRawX();y=e.getRawY();if(resizing)listener.resize(dx,dy,false);else listener.move(dx,dy,false);return true;}
            if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){if(resizing)listener.resize(0,0,true);else listener.move(0,0,true);return true;}
            return true;
        }
    }
    private final class KeyTouch implements OnTouchListener {
        final TextView view;final String token;boolean down,suppressClick;
        final Runnable repeat=new Runnable(){public void run(){if(down){listener.press(token);handler.postDelayed(this,75);}}};
        KeyTouch(TextView view,String token){this.view=view;this.token=token;}
        public boolean onTouch(View v,MotionEvent e){
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){down=true;view.setPressed(true);listener.press(token);
                if(token.equals("BACKSPACE")||token.equals("DELETE")||token.equals("LEFT")||token.equals("RIGHT")||token.equals("UP")||token.equals("DOWN"))handler.postDelayed(repeat,400);
                return true;
            }
            if(action==MotionEvent.ACTION_MOVE && down && (e.getX()<0||e.getY()<0||e.getX()>v.getWidth()||e.getY()>v.getHeight())){cancel();listener.cancel();}
            if(action==MotionEvent.ACTION_UP){boolean click=down;cancel();if(click){suppressClick=true;v.performClick();}return true;}
            if(action==MotionEvent.ACTION_CANCEL){cancel();listener.cancel();return true;}
            return true;
        }
        void cancel(){handler.removeCallbacks(repeat);if(down){down=false;listener.release(token);}view.setPressed(false);}
    }
}
