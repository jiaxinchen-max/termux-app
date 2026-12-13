package com.termux.ui.activity;

import android.content.Context;
import android.text.InputType;
import android.view.Gravity;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.termux.ui.R;
import com.termux.ui.ide.agent.IdeAgentSettings;

@androidx.annotation.RequiresApi(26)
final class IdeAgentSettingsDialog {
    static AlertDialog show(Context context, Runnable saved) {
        try {
            IdeAgentSettings current=IdeAgentSettings.load(context);
            LinearLayout body=new LinearLayout(context);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(24,8,24,8);
            EditText url=field(context,body,R.string.ide_agent_url,current.baseUrl,false);
            EditText model=field(context,body,R.string.ide_agent_model,current.model,false);
            EditText choices=field(context,body,R.string.ide_agent_models,android.text.TextUtils.join("\n",current.models),false);
            choices.setSingleLine(false);choices.setMaxLines(5);choices.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            choices.setId(R.id.ide_agent_models_input);
            EditText key=field(context,body,R.string.ide_agent_key,"",true);
            url.setId(R.id.ide_agent_url_input);model.setId(R.id.ide_agent_model_input);key.setId(R.id.ide_agent_key_input);
            EditText tokens=field(context,body,R.string.ide_agent_max_tokens,Integer.toString(current.maxTokens),false);tokens.setInputType(InputType.TYPE_CLASS_NUMBER);
            TextView note=new TextView(context);note.setText(R.string.ide_agent_settings_note);note.setTextSize(12);body.addView(note);
            ScrollView scroll=new ScrollView(context);scroll.addView(body);
            AlertDialog dialog=new FrostedDialogBuilder(context,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_agent_settings).setView(scroll).setPositiveButton(android.R.string.ok,null)
                .setNeutralButton(R.string.ide_agent_clear_settings,(d,w)->{
                    try{IdeAgentSettings.clear(context);saved.run();}catch(Exception e){Toast.makeText(context,"Agent 配置清除失败",Toast.LENGTH_LONG).show();}
                })
                .setNegativeButton(android.R.string.cancel,null).create();
            dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                try {
                    new IdeAgentSettings(url.getText().toString(),model.getText().toString(),key.getText().length()==0?current.apiKey:key.getText().toString(),
                        Integer.parseInt(tokens.getText().toString())).withChoices(java.util.Arrays.asList(choices.getText().toString().split("[\\n,]+")),current.tools).save(context);
                    saved.run();dialog.dismiss();
                }catch(Exception e){Toast.makeText(context,String.valueOf(e.getMessage()),Toast.LENGTH_LONG).show();}
            });return dialog;
        }catch(Exception e){Toast.makeText(context,"Agent 配置读取失败："+e.getClass().getSimpleName(),Toast.LENGTH_LONG).show();return null;}
    }
    private static EditText field(Context context,LinearLayout parent,int label,String value,boolean password){
        TextView title=new TextView(context);title.setText(label);title.setTextSize(12);parent.addView(title);
        EditText input=new EditText(context);input.setTextSize(13);input.setSingleLine();input.setGravity(Gravity.START);
        input.setInputType(InputType.TYPE_CLASS_TEXT|(password?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_VARIATION_URI));
        input.setText(value);parent.addView(input,new LinearLayout.LayoutParams(-1,-2));return input;
    }
}
