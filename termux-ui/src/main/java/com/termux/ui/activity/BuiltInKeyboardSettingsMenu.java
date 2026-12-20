package com.termux.ui.activity;

import android.app.Activity;
import android.os.Build;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.ContextCompat;

import com.termux.floatingime.AppKeyboard;
import com.termux.floatingime.KeyboardSettings;
import com.termux.floatingime.R;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Uses the same menu rows, dialogs and palette as the rest of termux-ui Settings. */
final class BuiltInKeyboardSettingsMenu {
    private interface Setter { void set(float value); }

    static void render(Activity activity, SettingsMenuBuilder menu, Runnable refresh) {
        menu.choice(activity.getString(R.string.fime_display_mode),
            new String[]{activity.getString(R.string.fime_floating),activity.getString(R.string.fime_dock)},
            KeyboardSettings.floating(activity)?0:1,which->{
                AppKeyboard.hideAll();KeyboardSettings.floating(activity,which==0);refresh.run();
            });
        percent(activity,menu,R.string.fime_keyboard_width,KeyboardSettings.width(activity),
            new float[]{.4f,.6f,.75f,.85f,.92f,1},value->KeyboardSettings.width(activity,value),refresh);
        percent(activity,menu,R.string.fime_keyboard_height,KeyboardSettings.height(activity),
            new float[]{0,.2f,.25f,.3f,.4f,.5f,.6f,.76f,.9f},value->KeyboardSettings.height(activity,value),refresh);
        percent(activity,menu,R.string.fime_keyboard_opacity,KeyboardSettings.opacity(activity),
            new float[]{.45f,.6f,.75f,.85f,.92f,1},value->KeyboardSettings.opacity(activity,value),refresh);
        menu.row(activity.getString(R.string.fime_preview),null,view->preview(activity));
        menu.row(activity.getString(R.string.fime_reset_layout),null,view->{
            KeyboardSettings.reset(activity);refresh.run();Toast.makeText(activity,R.string.fime_layout_reset,Toast.LENGTH_SHORT).show();
        });
        menu.row(activity.getString(R.string.fime_open_source_licenses),null,view->licenses(activity));
    }

    private static void percent(Activity activity,SettingsMenuBuilder menu,int label,float current,
                                float[] defaults,Setter setter,Runnable refresh) {
        List<Float> values=new ArrayList<>();int selected=-1;
        for(float value:defaults){values.add(value);if(Math.abs(value-current)<.0001f)selected=values.size()-1;}
        if(selected<0){values.add(current);selected=values.size()-1;}
        String[] labels=new String[values.size()];
        for(int i=0;i<labels.length;i++)labels[i]=values.get(i)==0?activity.getString(R.string.fime_automatic_height):
            java.text.NumberFormat.getPercentInstance(activity.getResources().getConfiguration().locale).format(values.get(i));
        menu.choice(activity.getString(label),labels,selected,which->{
            AppKeyboard.hideAll();setter.set(values.get(which));refresh.run();
        });
    }

    private static void preview(Activity activity) {
        EditText input=new EditText(activity);input.setHint(R.string.fime_test_input);input.setMinLines(3);
        input.setGravity(Gravity.TOP);input.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setTextColor(ContextCompat.getColor(activity,com.termux.ui.R.color.local_games_on_surface));
        if(Build.VERSION.SDK_INT>=26)input.setTooltipText(activity.getText(R.string.fime_floating_help));
        androidx.appcompat.app.AlertDialog dialog=new FrostedDialogBuilder(activity,com.termux.ui.R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.fime_preview).setView(input).setPositiveButton(android.R.string.ok,null).create();
        dialog.show();input.requestFocus();input.post(()->AppKeyboard.show(input));
    }

    private static void licenses(Activity activity) {
        try(InputStream input=activity.getAssets().open("AOSP-Pinyin-NOTICE.txt");ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] buffer=new byte[4096];int count;while((count=input.read(buffer))!=-1)out.write(buffer,0,count);
            TextView text=new TextView(activity);text.setText(out.toString("UTF-8"));text.setTextSize(12);
            text.setTextColor(ContextCompat.getColor(activity,com.termux.ui.R.color.local_games_on_surface));
            int inset=Math.round(16*activity.getResources().getDisplayMetrics().density);text.setPadding(inset,inset,inset,inset);
            ScrollView scroll=new ScrollView(activity);scroll.addView(text);
            new FrostedDialogBuilder(activity,com.termux.ui.R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.fime_open_source_licenses).setView(scroll).setPositiveButton(android.R.string.ok,null).show();
        }catch(java.io.IOException e){Toast.makeText(activity,R.string.fime_license_unavailable,Toast.LENGTH_LONG).show();}
    }
}
