package com.termux.ui.activity;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.*;
import android.view.Gravity;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.termux.ui.R;
import com.termux.ui.ide.agent.*;
import java.util.*;

@androidx.annotation.RequiresApi(26)
final class IdeAgentSettingsDialog {
    static AlertDialog edit(Context context, IdeAgentConnections.Entry connection, Runnable saved) {
        try {
            IdeAgentSettings current=connection==null?IdeAgentSettings.unconfigured():connection.settings;
            LinearLayout body=new LinearLayout(context);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(24,8,24,8);
            EditText name=field(context,body,R.string.ui_agent_connection_name,connection==null?"":connection.name,false);name.setId(R.id.ui_agent_connection_name);
            EditText url=field(context,body,R.string.ide_agent_url,current.baseUrl,false);
            EditText key=field(context,body,R.string.ide_agent_key,"",true);
            Button fetch=new Button(context);fetch.setId(R.id.ide_agent_fetch_models);fetch.setText(R.string.ide_agent_fetch_models);fetch.setAllCaps(false);body.addView(fetch);
            TextView status=new TextView(context);status.setId(R.id.ide_agent_models_status);status.setTextSize(12);body.addView(status);
            AutoCompleteTextView model=new AutoCompleteTextView(context){@Override public boolean enoughToFilter(){return true;}};
            field(context,body,R.string.ide_agent_model,current.model,false,model);model.setThreshold(0);model.setDropDownBackgroundResource(R.drawable.ide_bg_action_popup);
            EditText choices=field(context,body,R.string.ide_agent_models,TextUtils.join("\n",current.models),false);
            choices.setSingleLine(false);choices.setMaxLines(5);choices.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            choices.setId(R.id.ide_agent_models_input);
            url.setId(R.id.ide_agent_url_input);model.setId(R.id.ide_agent_model_input);key.setId(R.id.ide_agent_key_input);
            EditText tokens=field(context,body,R.string.ide_agent_max_tokens,current.maxTokens==0?"":Integer.toString(current.maxTokens),false);tokens.setInputType(InputType.TYPE_CLASS_NUMBER);tokens.setId(R.id.ide_agent_max_tokens_input);
            EditText window=field(context,body,R.string.ide_agent_context_window,Integer.toString(current.contextWindow),false);window.setInputType(InputType.TYPE_CLASS_NUMBER);window.setId(R.id.ide_agent_context_window);
            EditText trigger=field(context,body,R.string.ide_agent_context_trigger,current.contextTriggerTokens<0?"":Integer.toString(current.contextTriggerTokens),false);trigger.setInputType(InputType.TYPE_CLASS_NUMBER);trigger.setId(R.id.ide_agent_context_trigger);
            androidx.appcompat.widget.TooltipCompat.setTooltipText(window,context.getText(R.string.ide_agent_context_window_hint));
            androidx.appcompat.widget.TooltipCompat.setTooltipText(trigger,context.getText(R.string.ide_agent_context_trigger_hint));
            EditText taskTimeout=field(context,body,R.string.ide_agent_task_timeout,current.taskTimeoutSeconds==0?"":Integer.toString(current.taskTimeoutSeconds),false);taskTimeout.setInputType(InputType.TYPE_CLASS_NUMBER);taskTimeout.setId(R.id.ide_agent_task_timeout);
            EditText apiTimeout=field(context,body,R.string.ide_agent_api_timeout,current.apiTimeoutSeconds==0?"":Integer.toString(current.apiTimeoutSeconds),false);apiTimeout.setInputType(InputType.TYPE_CLASS_NUMBER);apiTimeout.setId(R.id.ide_agent_api_timeout);
            EditText thinkingTimeout=field(context,body,R.string.ide_agent_thinking_timeout,current.thinkingTimeoutSeconds==0?"":Integer.toString(current.thinkingTimeoutSeconds),false);thinkingTimeout.setInputType(InputType.TYPE_CLASS_NUMBER);thinkingTimeout.setId(R.id.ide_agent_thinking_timeout);
            thinkingTimeout.setContentDescription(context.getText(R.string.ide_agent_thinking_timeout));
            androidx.appcompat.widget.TooltipCompat.setTooltipText(thinkingTimeout,context.getText(R.string.ide_agent_thinking_timeout_hint));
            TextView formatLabel=new TextView(context);formatLabel.setText(R.string.ide_agent_reasoning_format);formatLabel.setTextSize(12);body.addView(formatLabel);
            Spinner format=new Spinner(context);format.setId(R.id.ide_agent_reasoning_format);format.setContentDescription(formatLabel.getText());
            format.setAdapter(new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,context.getResources().getStringArray(R.array.ide_agent_reasoning_formats)));
            format.setSelection(IdeAgentSettings.REASONING_FORMATS.indexOf(current.reasoningFormat));body.addView(format);
            TextView levelLabel=new TextView(context);levelLabel.setText(R.string.ide_agent_reasoning);levelLabel.setTextSize(12);body.addView(levelLabel);
            Spinner level=new Spinner(context);level.setId(R.id.ide_agent_reasoning_input);level.setContentDescription(levelLabel.getText());body.addView(level);
            String[] selected={current.reasoningLevel};List<String> levels=new ArrayList<>();
            java.util.function.Consumer<String> refreshLevels=protocol->{
                levels.clear();levels.addAll(IdeAgentSettings.reasoningLevels(protocol));if(!levels.contains(selected[0]))selected[0]="high";
                level.setAdapter(new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,reasoningLabels(context,protocol)));
                level.setSelection(levels.indexOf(selected[0]));
            };
            refreshLevels.accept(current.reasoningFormat);
            format.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                public void onItemSelected(AdapterView<?> parent,android.view.View view,int position,long id){refreshLevels.accept(IdeAgentSettings.REASONING_FORMATS.get(position));}
                public void onNothingSelected(AdapterView<?> parent){}
            });
            level.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                public void onItemSelected(AdapterView<?> parent,android.view.View view,int position,long id){selected[0]=levels.get(position);}
                public void onNothingSelected(AdapterView<?> parent){}
            });
            androidx.appcompat.widget.TooltipCompat.setTooltipText(level,context.getText(R.string.ide_agent_reasoning_hint));
            TextView note=new TextView(context);note.setText(R.string.ide_agent_settings_note);note.setTextSize(12);body.addView(note);
            ScrollView scroll=new ScrollView(context);scroll.addView(body);
            AlertDialog dialog=new FrostedDialogBuilder(context,R.style.ThemeOverlay_TermuxLocalGames_Dialog).opaque()
                .setTitle(connection==null?R.string.ui_agent_add_connection:R.string.ui_agent_edit_connection).setView(scroll).setPositiveButton(android.R.string.ok,null)
                .setNegativeButton(android.R.string.cancel,null).create();
            ModelLookup lookup=new ModelLookup(context,current,url,key,model,choices,fetch,status,apiTimeout);
            dialog.setOnDismissListener(d->lookup.close());
            dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                try {
                    IdeAgentSettings value=new IdeAgentSettings(url.getText().toString(),model.getText().toString(),credential(current,url,key),
                        tokens.getText().toString().trim().isEmpty()?0:Integer.parseInt(tokens.getText().toString().trim())).withChoices(Arrays.asList(choices.getText().toString().split("[\\n,]+")),current.tools).withReasoning(levels.get(level.getSelectedItemPosition()),IdeAgentSettings.REASONING_FORMATS.get(format.getSelectedItemPosition())).withMode(current.mode).withTimeouts(seconds(taskTimeout),seconds(apiTimeout)).withThinkingTimeout(seconds(thinkingTimeout)).withContext(Integer.parseInt(window.getText().toString().trim()),trigger.getText().toString().trim().isEmpty()?-1:Integer.parseInt(trigger.getText().toString().trim()));
                    IdeAgentConnections.put(context,connection==null?null:connection.id,name.getText().toString(),value);
                    saved.run();dialog.dismiss();
                }catch(Exception e){status.setText(String.valueOf(e.getMessage()));Toast.makeText(context,String.valueOf(e.getMessage()),Toast.LENGTH_LONG).show();}
            });
            // Saved connections can refresh immediately; new credentials refresh after focus leaves them.
            if(current.configured())lookup.schedule();return dialog;
        }catch(Exception e){Toast.makeText(context,"Agent 配置读取失败："+e.getClass().getSimpleName(),Toast.LENGTH_LONG).show();return null;}
    }
    private static int seconds(EditText input){String value=input.getText().toString().trim();return value.isEmpty()?0:Integer.parseInt(value);}
    static String[] reasoningLabels(Context context,String format){return context.getResources().getStringArray("reasoning_effort".equals(format)?R.array.ide_agent_reasoning_labels:R.array.ide_agent_reasoning_switch_labels);}
    static String reasoningLabel(Context context,IdeAgentSettings settings){return reasoningLabels(context,settings.reasoningFormat)[IdeAgentSettings.reasoningLevels(settings.reasoningFormat).indexOf(settings.reasoningLevel)];}
    private static String credential(IdeAgentSettings current,EditText url,EditText key) {
        String typed=key.getText().toString().trim();if(!typed.isEmpty())return typed;
        if(!current.apiKey.isEmpty()&&IdeAgentSettings.normalizeBaseUrl(url.getText().toString()).equals(current.baseUrl))return current.apiKey;
        throw new IllegalArgumentException(key.getContext().getString(R.string.ide_agent_models_key_required));
    }
    private static final class ModelLookup implements AutoCloseable {
        final Context context;final IdeAgentSettings current;final EditText url,key,choices,apiTimeout;final AutoCompleteTextView model;
        final Button button;final TextView status;final Handler main=new Handler(Looper.getMainLooper());
        final Runnable auto=()->start(true);ArrayAdapter<String> adapter;IdeAgentModelDiscovery request;
        boolean closed;int generation;String attempted="";
        ModelLookup(Context context,IdeAgentSettings current,EditText url,EditText key,AutoCompleteTextView model,EditText choices,Button button,TextView status,EditText apiTimeout){
            this.context=context;this.current=current;this.url=url;this.key=key;this.model=model;this.choices=choices;this.button=button;this.status=status;this.apiTimeout=apiTimeout;
            candidates(current.models);model.setText(current.model,false);
            TextWatcher invalidated=new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){cancel();attempted="";status.setText("");}public void afterTextChanged(Editable e){}};
            url.addTextChangedListener(invalidated);key.addTextChangedListener(invalidated);apiTimeout.addTextChangedListener(invalidated);
            url.setOnFocusChangeListener((v,focus)->{if(!focus)schedule();});key.setOnFocusChangeListener((v,focus)->{if(!focus)schedule();});
            button.setOnClickListener(v->start(false));
            model.setOnFocusChangeListener((v,focus)->{if(focus){start(true);showChoices();}});
            model.setOnClickListener(v->{start(true);showChoices();});
        }
        void candidates(Collection<String> values){adapter=new ArrayAdapter<>(context,android.R.layout.simple_dropdown_item_1line,new ArrayList<>(values));model.setAdapter(adapter);}
        void showChoices(){if(closed)return;model.requestFocus();model.post(()->adapter.getFilter().filter(null,count->{if(!closed&&model.isAttachedToWindow()&&model.hasFocus()&&count>0)model.showDropDown();}));}
        void schedule(){main.removeCallbacks(auto);main.postDelayed(auto,350);}
        void cancel(){generation++;main.removeCallbacks(auto);if(request!=null){request.close();request=null;}button.setEnabled(true);}
        @Override public void close(){closed=true;cancel();model.dismissDropDown();}
        void start(boolean automatic){
            if(closed)return;main.removeCallbacks(auto);
            final String base,secret;
            try{base=IdeAgentSettings.normalizeBaseUrl(url.getText().toString());secret=credential(current,url,key);}
            catch(Exception e){if(!automatic)status.setText(e.getMessage());return;}
            String signature=base+"\n"+secret;if(automatic&&signature.equals(attempted))return;
            cancel();attempted=signature;int version=generation;
            final IdeAgentModelDiscovery fetching;
            try{fetching=new IdeAgentModelDiscovery(context,base,secret,seconds(apiTimeout));}catch(Exception e){status.setText(e.getMessage());return;}
            request=fetching;button.setEnabled(false);status.setText(R.string.ide_agent_models_fetching);
            new Thread(()->{
                List<String> found=null;String failure=null;
                try{if(!automatic&&current.configured())IdeAgentClient.refreshModelMetadata(context,current);found=fetching.fetch();}catch(InterruptedException stopped){return;}catch(Exception e){failure=e.getMessage();}
                List<String> result=found;String error=failure;
                main.post(()->{
                    if(closed||version!=generation)return;request=null;button.setEnabled(true);
                    if(error!=null){status.setText(error);return;}
                    if(result==null||result.isEmpty()){status.setText(R.string.ide_agent_models_empty);return;}
                    LinkedHashSet<String> merged=new LinkedHashSet<>(result);
                    for(String id:choices.getText().toString().split("[\\n,]+"))if(IdeAgentSettings.validModelId(id.trim()))merged.add(id.trim());
                    candidates(merged);choices.setText(TextUtils.join("\n",merged));
                    if(model.getText().toString().trim().isEmpty()&&result.size()==1)model.setText(result.get(0),false);
                    status.setText(context.getString(R.string.ide_agent_models_found,result.size()));
                    if(model.hasFocus())showChoices();
                });
            },"ide-agent-models").start();
        }
    }
    private static EditText field(Context context,LinearLayout parent,int label,String value,boolean password){return field(context,parent,label,value,password,new EditText(context));}
    private static EditText field(Context context,LinearLayout parent,int label,String value,boolean password,EditText input){
        TextView title=new TextView(context);title.setText(label);title.setTextSize(12);parent.addView(title);
        input.setTextSize(13);input.setSingleLine();input.setGravity(Gravity.START);
        input.setInputType(InputType.TYPE_CLASS_TEXT|(password?InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_TEXT_VARIATION_URI));
        input.setText(value);parent.addView(input,new LinearLayout.LayoutParams(-1,-2));return input;
    }
}
