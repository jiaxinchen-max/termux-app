package com.termux.floatingime;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowInsets;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;

/** Internal preferences and editor example; no launcher or system IME registration. */
public final class KeyboardSettingsActivity extends Activity {
    public static final String EXTRA_LAYOUT_ONLY = "keyboard.layout_only";
    private void hideKeyboard(){AppKeyboard.hide(this);}
    @Override public void onCreate(Bundle saved){
        super.onCreate(saved);
        FrameLayout root=new FrameLayout(this);ScrollView scroll=new ScrollView(this);
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);int margin=dp(20);body.setPadding(margin,margin,margin,margin);
        scroll.addView(body,new ScrollView.LayoutParams(-1,-2));root.addView(scroll,new FrameLayout.LayoutParams(-1,-1));setContentView(root);
        body.setOnApplyWindowInsetsListener((view,insets)->{
            int left=insets.getSystemWindowInsetLeft(),top=insets.getSystemWindowInsetTop(),right=insets.getSystemWindowInsetRight(),bottom=insets.getSystemWindowInsetBottom();
            if(Build.VERSION.SDK_INT>=30){android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());left=safe.left;top=safe.top;right=safe.right;bottom=safe.bottom;}
            view.setPadding(margin+left,margin+top,margin+right,margin+bottom);return insets;
        });
        boolean layoutOnly=getIntent().getBooleanExtra(EXTRA_LAYOUT_ONLY,false);
        TextView title=new TextView(this);title.setText(layoutOnly?R.string.fime_builtin_settings:R.string.fime_keyboard_short);title.setTextSize(24);body.addView(title);
        if(!layoutOnly){
        TextView modeTitle=new TextView(this);modeTitle.setText(R.string.fime_mode);body.addView(modeTitle);
        RadioGroup modes=new RadioGroup(this);
        RadioButton builtIn=new RadioButton(this);builtIn.setId(android.view.View.generateViewId());builtIn.setText(R.string.fime_mode_builtin);modes.addView(builtIn);
        RadioButton system=new RadioButton(this);system.setId(android.view.View.generateViewId());system.setText(R.string.fime_mode_system);modes.addView(system);
        modes.check(KeyboardMode.builtIn(this)?builtIn.getId():system.getId());
        modes.setOnCheckedChangeListener((group,id)->KeyboardMode.setBuiltIn(this,id==builtIn.getId()));body.addView(modes);
        }
        KeyboardPreferences prefs=new KeyboardPreferences(this,getResources().getConfiguration().orientation==2);
        Switch floating=new Switch(this);floating.setText(R.string.fime_default_floating);floating.setChecked(prefs.floating);floating.setOnCheckedChangeListener((v,checked)->{KeyboardPreferences latest=new KeyboardPreferences(this,getResources().getConfiguration().orientation==2);latest.floating=checked;latest.save();hideKeyboard();});body.addView(floating,new LinearLayout.LayoutParams(-1,dp(56)));
        button(body,R.string.fime_reset_layout,()->{hideKeyboard();getSharedPreferences("keyboard_layout",MODE_PRIVATE).edit().clear().apply();floating.setChecked(true);Toast.makeText(this,R.string.fime_layout_reset,Toast.LENGTH_SHORT).show();});
        EditText test=new EditText(this);test.setHint(R.string.fime_test_input);test.setMinLines(3);test.setGravity(android.view.Gravity.TOP);test.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);test.setShowSoftInputOnFocus(false);body.addView(test,new LinearLayout.LayoutParams(-1,dp(130)));
        AppKeyboard.register(this,getWindow());
        test.setOnClickListener(v->AppKeyboard.show(test));
        button(body,R.string.fime_open_keyboard,()->AppKeyboard.show(test));
        if(Build.VERSION.SDK_INT>=26){floating.setTooltipText(getText(R.string.fime_floating_help));title.setTooltipText(getText(R.string.fime_builtin_help));}
        else{floating.setContentDescription(getText(R.string.fime_floating_help));title.setContentDescription(getText(R.string.fime_builtin_help));}
        button(body,R.string.fime_open_source_licenses,this::licenses);
    }
    @Override protected void onPause(){hideKeyboard();super.onPause();}
    @Override protected void onDestroy(){AppKeyboard.unregister(getWindow());super.onDestroy();}
    @Override public void onBackPressed(){if(AppKeyboard.showing(this))hideKeyboard();else super.onBackPressed();}
    private void button(LinearLayout body,int text,Runnable action){Button button=new Button(this);button.setText(text);button.setAllCaps(false);button.setOnClickListener(v->action.run());body.addView(button,new LinearLayout.LayoutParams(-1,dp(52)));}
    private void licenses(){
        try(InputStream input=getAssets().open("AOSP-Pinyin-NOTICE.txt");ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] buffer=new byte[4096];int n;while((n=input.read(buffer))!=-1)out.write(buffer,0,n);
            TextView text=new TextView(this);text.setText(new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8));text.setTextSize(12);text.setPadding(dp(16),dp(8),dp(16),dp(8));
            ScrollView scroll=new ScrollView(this);scroll.addView(text);new AlertDialog.Builder(this).setTitle(R.string.fime_open_source_licenses).setView(scroll).setPositiveButton(android.R.string.ok,null).show();
        }catch(IOException e){Toast.makeText(this,R.string.fime_license_unavailable,Toast.LENGTH_LONG).show();}
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
