package com.termux.ui.activity;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import android.view.inputmethod.InputMethodManager;
import com.termux.ui.R;
import com.termux.ui.ide.agent.*;
import org.json.JSONObject;
import org.json.JSONArray;
import java.util.*;
import java.text.DateFormat;

/** Compact project tool window, with tool approval separate from model text. */
final class IdeAgentPanel extends LinearLayout implements IdeAgentClient.Listener {
    interface Host {
        default boolean global(){return false;}
        default IdeAgentWorkspace workspace(){return null;}
        default void conversationSelected(String id){}
        IdeAgentClient client(boolean fresh) throws Exception;
        IdeAgentClient resume(String id) throws Exception;
        void beforeSend(Runnable send);
        IdeAgentKeysBar keyboard(EditText input,java.util.function.BooleanSupplier visible,java.util.function.Predicate<String> navigate);
        void runningChanged();
        void finished();
        String selection();
    }
    private final Host host;
    private IdeAgentClient client;
    private final TextView status;
    private final IdeAgentChatView transcript;
    private final TextView plan;
    private final EditText prompt;
    private final IdeAgentKeysBar keyboard;
    private final IdeAgentAttachmentComposer attachments;
    private final IdeAgentChatView scroll;
    private final ImageButton send;
    private final Button stop;
    private final TextView queued;
    private boolean following=true, scrolling;
    private float scrollTouchY;
    private final Button modelChoice, toolChoice, modeChoice;
    private IdeAgentModelPicker modelPicker;
    private AlertDialog approval,approvalDetail;
    private AlertDialog auxiliary;
    private String shownApproval;
    private volatile boolean detached;
    private static final class ForkOperation {volatile boolean cancelled;}
    private ForkOperation forkOperation;
    private final Runnable followBottom=()->{if(!detached&&following)scrollToBottom();};
    private boolean deleting;
    private boolean presented=true;
    private final Runnable settings;
    private IdeAgentSettings preferences;
    private long connectionRevision=-1;

    IdeAgentPanel(Context context, Host host, Runnable settings) throws Exception {
        super(context); this.host=host; this.settings=settings;
        setOrientation(VERTICAL);setFocusableInTouchMode(true);setId(R.id.ide_agent_panel);setPadding(dp(8),0,dp(8),dp(8));
        LinearLayout bar=new LinearLayout(context);bar.setGravity(Gravity.CENTER_VERTICAL);
        status=new TextView(context);status.setTextSize(11);status.setMaxLines(2);bar.addView(status,new LayoutParams(0,-2,1));
        if(host.workspace()==null)tool(bar,R.string.ide_agent_history,R.drawable.local_games_ic_view_list,this::history).setId(R.id.ide_agent_history);
        if(host.workspace()==null)tool(bar,R.string.ide_agent_new_chat,R.drawable.local_games_ic_add,()->{
            if(client.running||deleting)return;
            try{listen(client,null);client.close();client=host.client(true);listen(client,this);}catch(Exception e){error(e);}
        });
        tool(bar,R.string.ide_more,R.drawable.ide_ic_more_horizontal,()->{}).setOnClickListener(v->menu(v));
        addView(bar,new LayoutParams(-1,dp(36)));
        plan=new TextView(context);plan.setId(R.id.ide_agent_plan);plan.setTextSize(11);plan.setMaxLines(2);plan.setPadding(dp(4),0,dp(4),dp(4));plan.setOnClickListener(v->showPlan());addView(plan,new LayoutParams(-1,-2));
        transcript=new IdeAgentChatView(context,this::followLatest);scroll=transcript;
        if(host.global())transcript.introduction(context.getString(R.string.ui_agent_intro));
        scroll.setOnTouchListener((v,event)->{
            if(event.getActionMasked()==MotionEvent.ACTION_DOWN){scrolling=true;scrollTouchY=event.getY();}
            else if(event.getActionMasked()==MotionEvent.ACTION_MOVE){if(event.getY()-scrollTouchY>ViewConfiguration.get(context).getScaledTouchSlop())following=false;}
            else if(event.getActionMasked()==MotionEvent.ACTION_UP||event.getActionMasked()==MotionEvent.ACTION_CANCEL){scrolling=false;following=atBottom();}
            transcript.following(following);return false;
        });
        scroll.addOnScrollListener(new RecyclerView.OnScrollListener(){
            @Override public void onScrolled(RecyclerView view,int dx,int dy){if(atBottom())following=true;else if(scrolling&&dy<0)following=false;transcript.following(following);}
            @Override public void onScrollStateChanged(RecyclerView view,int state){if(state==RecyclerView.SCROLL_STATE_IDLE){scrolling=false;following=atBottom();transcript.following(following);}}
        });
        scroll.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(b-t!=ob-ot||r-l!=or-ol)followLatest();});
        FrameLayout viewport=new FrameLayout(context);viewport.setId(R.id.ide_agent_scroll);viewport.addView(transcript,new FrameLayout.LayoutParams(-1,-1));
        addView(viewport,new LayoutParams(-1,0,1));
        queued=new TextView(context);queued.setId(R.id.ide_agent_queue);queued.setTextSize(11);queued.setTextColor(color(R.color.local_games_on_surface_secondary));addView(queued,new LayoutParams(-1,-2));
        LinearLayout composer=new LinearLayout(context);composer.setId(R.id.ide_agent_composer);composer.setOrientation(VERTICAL);
        composer.setPadding(dp(8),dp(6),dp(8),dp(6));
        GradientDrawable card=new GradientDrawable();card.setColor(color(R.color.ide_agent_composer_surface));card.setCornerRadius(getResources().getDimension(R.dimen.ui_corner_radius_composer));card.setStroke(dp(1),color(R.color.local_games_outline));
        composer.setBackground(card);composer.setElevation(dp(2));
        prompt=new EditText(context);prompt.setId(R.id.ide_agent_prompt);prompt.setTextSize(14);prompt.setHint(host.global()?R.string.ui_agent_prompt:R.string.ide_agent_prompt_hint);
        prompt.setTextColor(color(R.color.local_games_on_surface));prompt.setHintTextColor(color(R.color.local_games_on_surface_secondary));
        prompt.setBackgroundColor(Color.TRANSPARENT);prompt.setPadding(dp(8),dp(6),dp(8),dp(6));
        prompt.setMinLines(2);prompt.setMaxLines(5);prompt.setGravity(Gravity.TOP);prompt.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        composer.addView(prompt,new LayoutParams(-1,-2));
        attachments=new IdeAgentAttachmentComposer(context,prompt,composer);
        LinearLayout actions=new LinearLayout(context);actions.setGravity(Gravity.CENTER_VERTICAL);
        Button attach=tool(actions,R.string.ide_agent_context,R.drawable.local_games_ic_add,()->{});attach.setId(R.id.ide_agent_context);
        attach.setOnClickListener(v->contextMenu(v));
        toolChoice=choice(actions,R.string.ide_agent_tools);toolChoice.setId(R.id.ide_agent_tools);toolChoice.setOnClickListener(v->tools());
        modeChoice=choice(actions,R.string.ide_agent_mode);modeChoice.setId(R.id.ide_agent_mode);modeChoice.setOnClickListener(v->modes());
        modelChoice=choice(actions,R.string.ide_agent_model);modelChoice.setId(R.id.ide_agent_model);modelChoice.setGravity(Gravity.CENTER);modelChoice.setOnClickListener(v->modelPicker());
        GradientDrawable pill=new GradientDrawable();pill.setColor(androidx.core.graphics.ColorUtils.blendARGB(color(R.color.ide_agent_composer_surface),color(R.color.local_games_on_surface),.06f));pill.setCornerRadius(getResources().getDimension(R.dimen.ui_corner_radius_composer_option));
        modelChoice.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(androidx.core.graphics.ColorUtils.setAlphaComponent(color(R.color.ide_agent_send_surface),35)),pill,null));modelChoice.setPadding(dp(12),0,dp(12),0);modelChoice.setStateListAnimator(null);modelChoice.setElevation(0);
        LayoutParams modelWidth=new LayoutParams(0,dp(34),1);modelWidth.setMarginStart(dp(4));modelChoice.setLayoutParams(modelWidth);
        modelChoice.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol)refreshChoices();});
        send=new ImageButton(context);send.setId(R.id.ide_agent_send);send.setPadding(dp(9),dp(9),dp(9),dp(9));
        GradientDrawable circle=new GradientDrawable();circle.setShape(GradientDrawable.OVAL);circle.setColor(color(R.color.ide_agent_send_surface));send.setBackground(circle);
        send.setOnClickListener(v->send());
        stop=tool(actions,R.string.ide_agent_stop,R.drawable.ide_agent_ic_stop,()->{client.close();host.finished();changed();});stop.setId(R.id.ide_agent_stop_button);stop.setVisibility(GONE);
        LayoutParams sendSize=new LayoutParams(dp(38),dp(38));sendSize.setMarginStart(dp(6));actions.addView(send,sendSize);
        composer.addView(actions,new LayoutParams(-1,dp(42)));addView(composer,new LayoutParams(-1,-2));
        client=host.client(false);keyboard=host.keyboard(prompt,()->!detached&&presented&&isShown(),this::navigateConversation);listen(client,this);
        transcript.forks(this::canFork,this::fork);
        restoreViewState();
    }
    private void listen(IdeAgentClient target,IdeAgentClient.Listener value){
        if(host.workspace()==null)target.listen(value);else host.workspace().observe(target,value);
    }
    private void saveViewState(){
        if(client==null||host.workspace()==null)return;
        IdeAgentWorkspace.ViewState state=host.workspace().state(client.conversationId);state.following=following;
        if(scroll.getLayoutManager()!=null)state.scroll=scroll.getLayoutManager().onSaveInstanceState();
    }
    private void restoreViewState(){
        if(host.workspace()==null)return;
        IdeAgentWorkspace.ViewState state=host.workspace().state(client.conversationId);following=state.following;transcript.following(following);
        String id=client.conversationId;post(()->{if(detached||!id.equals(client.conversationId))return;if(state.scroll!=null&&scroll.getLayoutManager()!=null)scroll.getLayoutManager().onRestoreInstanceState(state.scroll);else if(following)followLatest();});
    }
    void select(IdeAgentClient next){
        if(client==next){changed();return;}saveViewState();listen(client,null);dismissTransient();
        if(forkOperation!=null){forkOperation.cancelled=true;forkOperation=null;deleting=false;}
        prompt.clearFocus();keyboard.hide();client=next;preferences=null;following=false;
        attachments.bind(next);listen(next,this);restoreViewState();host.conversationSelected(next.conversationId);
    }
    void presented(boolean visible){
        if(presented==visible){if(visible&&client!=null&&client.approval!=null)approval(client.approval);return;}presented=visible;
        if(!visible){saveViewState();prompt.clearFocus();keyboard.hide();dismissTransient();}
        else if(client!=null){changed();if(client.approval!=null)approval(client.approval);}
    }
    private void dismissTransient(){
        if(approvalDetail!=null){approvalDetail.dismiss();approvalDetail=null;}
        if(approval!=null){approval.dismiss();approval=null;}shownApproval=null;
        if(auxiliary!=null){auxiliary.dismiss();auxiliary=null;}if(modelPicker!=null){modelPicker.close();modelPicker=null;}
    }
    private void send() {
        if(host.workspace()!=null&&host.workspace().deleting(client.conversationId))return;
        String text=prompt.getText().toString().trim();if(text.isEmpty()&&!attachments.hasAttachments())return;
        if(attachments.importing()){Toast.makeText(getContext(),"附件仍在导入，请稍候",Toast.LENGTH_LONG).show();return;}
        if(deleting||client.compacting())return;
        if(text.length()>64000){Toast.makeText(getContext(),"消息不能超过 64000 字符",Toast.LENGTH_LONG).show();return;}
        try{
            if(!client.configured()){settings.run();return;}
            IdeAgentClient sending=client;
            host.beforeSend(()->{
                if(detached||client!=sending)return;
                try{if(client.closed()){listen(client,null);client=host.client(false);listen(client,this);}
                    IdeAgentAttachments.Message message=attachments.message(text);
                    if(client.running)client.steer(message);else {client.prompt(message);if(!client.running)return;}
                    attachments.sent();
                    following=true;transcript.following(true);transcript.latest();prompt.setText("");
                    InputMethodManager ime=(InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
                    if(ime!=null)ime.hideSoftInputFromWindow(prompt.getWindowToken(),0);
                    prompt.clearFocus();requestFocus();changed();}
                catch(Exception e){error(e);}
            });
        }catch(Exception e){error(e);}
    }
    @Override public void changed() {
        if(detached)return;
        attachments.bind(client);
        if(approval!=null&&client.approval==null){approval.dismiss();approval=null;shownApproval=null;}
        status.setText(client.title+"\n"+client.status);androidx.appcompat.widget.TooltipCompat.setTooltipText(status,client.contextInfo());status.setContentDescription(client.title+"，"+client.status+"，"+client.contextInfo());send.setEnabled(!deleting&&!client.compacting());
        if(forkOperation!=null)status.setText(client.title+"\n"+getContext().getString(R.string.ide_agent_fork_progress));
        prompt.setEnabled(forkOperation==null);
        android.graphics.drawable.Drawable action=androidx.appcompat.content.res.AppCompatResources.getDrawable(getContext(),R.drawable.ide_agent_ic_send).mutate();
        action.setTint(color(R.color.ide_agent_send_foreground));send.setImageDrawable(action);send.setAlpha(deleting?.4f:1f);
        send.setContentDescription(getContext().getString(client.running?R.string.ide_agent_steer:R.string.ide_agent_send));
        androidx.appcompat.widget.TooltipCompat.setTooltipText(send,send.getContentDescription());
        stop.setVisibility(client.running?VISIBLE:GONE);stop.setEnabled(!deleting);
        int pending=client.pendingMessages(),activeChildren=0;JSONArray childStates=client.subagents();for(int i=0;i<childStates.length();i++)if("running".equals(childStates.optJSONObject(i).optString("state")))activeChildren++;
        queued.setVisibility(pending==0&&activeChildren==0?GONE:VISIBLE);queued.setText((pending>0?getContext().getString(R.string.ide_agent_queued,pending):"")+(pending>0&&activeChildren>0?" · ":"")+(activeChildren>0?getContext().getString(R.string.ide_agent_subagents_active,activeChildren):""));queued.setOnClickListener(v->children());
        if((client.running||deleting)&&modelPicker!=null)modelPicker.close();modeChoice.setEnabled(!client.running&&!deleting);modelChoice.setEnabled(!client.running&&!deleting);toolChoice.setEnabled(!client.running&&!deleting);refreshChoices();
        JSONArray steps=client.plan();int done=0;String current="";
        for(int i=0;i<steps.length();i++){JSONObject step=steps.optJSONObject(i);if(step==null)continue;if("completed".equals(step.optString("status")))done++;if("in_progress".equals(step.optString("status")))current=step.optString("step");}
        plan.setVisibility(steps.length()==0?GONE:VISIBLE);plan.setText(done+"/"+steps.length()+"  "+current);
        IdeAgentChat.Snapshot snapshot=client.chatSnapshot();transcript.show(snapshot.history,snapshot.live);
        followLatest();
        host.runningChanged();
    }
    @Override public void approval(JSONObject request) {
        if(detached||!presented||!isShown()||request.optString("id").equals(shownApproval))return;
        if(approval!=null)approval.dismiss();
        shownApproval=request.optString("id");String id=shownApproval;
        IdeAgentClient approving=client;
        JSONObject input=request.optJSONObject("input");String tool=request.optString("tool");
        TextView detail=new TextView(getContext());detail.setId(R.id.ide_agent_approval_summary);detail.setTextSize(14);detail.setTextColor(color(R.color.local_games_on_surface));detail.setTextIsSelectable(true);detail.setPadding(dp(14),dp(8),dp(14),dp(8));
        String body=IdeAgentApprovalSummary.describe(getContext(),tool,input,client.project);
        detail.setText(("bash".equals(tool)?getContext().getString(R.string.ide_agent_shell_notice)+"\n\n":"memory".equals(tool)?getContext().getString(host.global()?R.string.ui_agent_page_memory_notice:R.string.ide_agent_memory_notice)+"\n\n":"")+client.redact(body));
        ScrollView content=new ScrollView(getContext());content.addView(detail);
        FrostedDialogBuilder builder=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).opaque();
        boolean moreCommand=IdeAgentApprovalSummary.hasMoreCommand(tool,input);
        if(moreCommand)builder.setNeutralButton(R.string.ide_agent_approval_view_command,null);
        approval=builder
            .setTitle(getContext().getString(R.string.ide_agent_allow_tool,tool)).setView(content)
            .setPositiveButton(R.string.ide_agent_allow,(d,w)->approving.approve(id,true))
            .setNegativeButton(R.string.ide_agent_deny,(d,w)->approving.approve(id,false))
            .setOnCancelListener(d->approving.approve(id,false)).create();
        approval.setOnDismissListener(d->{if(approvalDetail!=null){approvalDetail.dismiss();approvalDetail=null;}});
        approval.show();
        if(moreCommand)approval.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            TextView command=new TextView(getContext());command.setText(client.redact(IdeAgentApprovalSummary.commandText(input)));command.setTypeface(Typeface.MONOSPACE);command.setTextIsSelectable(true);command.setPadding(dp(16),dp(12),dp(16),dp(12));
            ScrollView scrollCommand=new ScrollView(getContext());scrollCommand.addView(command);
            approvalDetail=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).opaque().setTitle(R.string.ide_agent_approval_command).setView(scrollCommand).setPositiveButton(android.R.string.ok,null).show();
        });
    }
    @Override public void finished(){if(approval!=null){approval.dismiss();approval=null;}shownApproval=null;host.finished();changed();}
    private void menu(View anchor){
        if(deleting)return;
        androidx.appcompat.widget.PopupMenu popup=new androidx.appcompat.widget.PopupMenu(new androidx.appcompat.view.ContextThemeWrapper(getContext(),R.style.ThemeOverlay_TermuxLocalGames_IdePopup),anchor);
        popup.getMenu().add(host.global()?R.string.ui_agent_device_memory:R.string.ide_agent_project_memory).setEnabled(!client.running).setOnMenuItemClickListener(i->{memory(false);return true;});
        popup.getMenu().add(host.global()?R.string.ui_agent_page_preferences:R.string.ide_agent_user_memory).setEnabled(!client.running).setOnMenuItemClickListener(i->{memory(true);return true;});
        popup.getMenu().add(R.string.ide_agent_compact).setEnabled(!client.running&&!deleting).setOnMenuItemClickListener(i->{
            try{if(client.closed()){listen(client,null);client=host.client(false);listen(client,this);}client.compactContext();}catch(Exception error){error(error);}return true;
        });
        popup.getMenu().add(R.string.ide_agent_subagents).setOnMenuItemClickListener(i->{children();return true;});
        popup.getMenu().add(R.string.ide_agent_plan).setOnMenuItemClickListener(i->{showPlan();return true;});
        if(host.workspace()==null){
            popup.getMenu().add(R.string.ide_agent_rename).setEnabled(!client.running).setOnMenuItemClickListener(i->{rename(client.conversationId);return true;});
            popup.getMenu().add(R.string.ide_agent_delete_conversation).setEnabled(!client.running).setOnMenuItemClickListener(i->{delete(client.conversationId);return true;});
        }popup.show();
    }
    void configurationChanged(){
        client.close();preferences=null;changed();
    }
    private void refreshChoices(){
        try{
            long revision=IdeAgentConnections.revision();if(revision!=connectionRevision){preferences=null;connectionRevision=revision;}
            if(preferences==null)preferences=client.settings();
            IdeAgentSettings cfg=preferences;
            String model=cfg.model.isEmpty()?getContext().getString(R.string.ide_agent_model):cfg.model;
            String reasoningLabel=IdeAgentSettingsDialog.reasoningLabel(getContext(),cfg);
            if("default".equals(cfg.reasoningLevel))reasoningLabel=getContext().getString(R.string.ide_agent_reasoning_default_short);
            String displayModel=model;
            if(modelChoice.getWidth()>0){float room=modelChoice.getWidth()-modelChoice.getPaddingLeft()-modelChoice.getPaddingRight()-modelChoice.getPaint().measureText("  "+reasoningLabel);
                displayModel=TextUtils.ellipsize(model,modelChoice.getPaint(),Math.max(0,room),TextUtils.TruncateAt.END).toString();}
            android.text.SpannableString caption=new android.text.SpannableString(displayModel+"  "+reasoningLabel);
            caption.setSpan(new android.text.style.ForegroundColorSpan(color(R.color.local_games_on_surface_secondary)),displayModel.length(),caption.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            modelChoice.setText(caption);modelChoice.setContentDescription(getContext().getString(R.string.ide_agent_model)+": "+cfg.model+", "+getContext().getString(R.string.ide_agent_reasoning)+": "+reasoningLabel);
            androidx.appcompat.widget.TooltipCompat.setTooltipText(modelChoice,modelChoice.getContentDescription());
            int mode=IdeAgentSettings.MODES.indexOf(cfg.mode);modeChoice.setText(getResources().getStringArray(R.array.ide_agent_mode_short)[mode]+" ⌄");modeChoice.setContentDescription(getContext().getString(R.string.ide_agent_mode)+": "+cfg.mode);
            androidx.appcompat.widget.TooltipCompat.setTooltipText(modeChoice,getResources().getStringArray(R.array.ide_agent_mode_labels)[mode]);
            toolChoice.setText(getContext().getString(R.string.ide_agent_tools_count,(int)cfg.tools.stream().filter(client.availableTools()::contains).count())+" ⌄");
        }catch(Exception e){error(e);}
    }
    private void contextMenu(View anchor){
        if(deleting||host.workspace()!=null&&host.workspace().deleting(client.conversationId))return;
        androidx.appcompat.widget.PopupMenu popup=new androidx.appcompat.widget.PopupMenu(new androidx.appcompat.view.ContextThemeWrapper(getContext(),R.style.ThemeOverlay_TermuxLocalGames_IdePopup),anchor);
        popup.getMenu().add("选择图片").setIcon(android.R.drawable.ic_menu_gallery).setOnMenuItemClickListener(i->{attachments.choose(true);return true;});
        popup.getMenu().add("选择文件").setIcon(android.R.drawable.ic_menu_upload).setOnMenuItemClickListener(i->{attachments.choose(false);return true;});
        String selection=host.selection();
        popup.getMenu().add(host.global()?R.string.ui_agent_attach_context:R.string.ide_agent_attach_selection).setIcon(R.drawable.ide_ic_selection).setEnabled(!selection.isEmpty()).setOnMenuItemClickListener(i->{prompt.append((prompt.length()==0?"":"\n")+selection);return true;});
        popup.setForceShowIcon(true);popup.show();
    }
    private void models(View anchor){
        if(client.running||deleting)return;
        try{
            IdeAgentSettings cfg=client.settings();if(!cfg.configured()){settings.run();return;}
            androidx.appcompat.widget.PopupMenu popup=new androidx.appcompat.widget.PopupMenu(new androidx.appcompat.view.ContextThemeWrapper(getContext(),R.style.ThemeOverlay_TermuxLocalGames_IdePopup),anchor);
            for(String model:cfg.models)popup.getMenu().add(1,popup.getMenu().size(),0,model).setCheckable(true).setChecked(model.equals(cfg.model)).setOnMenuItemClickListener(i->{
                try{client.saveSettings(cfg.withModel(model));configurationChanged();}catch(Exception e){error(e);}return true;
            });
            popup.getMenu().setGroupCheckable(1,true,true);
            popup.show();
        }catch(Exception e){error(e);}
    }
    private void modelPicker(){
        if(client.running||deleting)return;
        try{
            if(modelPicker!=null)modelPicker.close();
            modelPicker=new IdeAgentModelPicker(getContext(),client.settings(),cfg->{client.saveSettings(cfg);configurationChanged();},()->models(modelChoice));
            modelPicker.show(modelChoice);
        }catch(Exception error){error(error);}
    }
    private void modes(){
        if(client.running||deleting)return;
        try{IdeAgentSettings cfg=client.settings();
            auxiliary=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_agent_mode)
                .setSingleChoiceItems(getResources().getStringArray(R.array.ide_agent_mode_labels),IdeAgentSettings.MODES.indexOf(cfg.mode),(dialog,which)->{
                    try{client.saveSettings(cfg.withMode(IdeAgentSettings.MODES.get(which)));configurationChanged();dialog.dismiss();}catch(Exception error){error(error);}
                }).setNegativeButton(android.R.string.cancel,null).create();auxiliary.show();
            TextView notice=new TextView(getContext());notice.setText(R.string.ide_agent_mode_hint);notice.setTextSize(12);notice.setTextColor(color(R.color.local_games_on_surface_secondary));notice.setPadding(dp(16),dp(10),dp(16),dp(12));auxiliary.getListView().addFooterView(notice,null,false);
        }catch(Exception error){error(error);}
    }
    private void children(){
        JSONArray states=client.subagents();StringBuilder text=new StringBuilder();for(int i=0;i<states.length();i++){JSONObject child=states.optJSONObject(i);text.append(child.optString("state")).append(" · ").append(child.optString("task")).append("\n").append(child.optString("progress")).append('\n').append(child.optString("error")).append('\n');}
        auxiliary=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_agent_subagents).setMessage(text.length()==0?getContext().getString(R.string.ide_agent_no_subagents):text.toString()).setPositiveButton(android.R.string.ok,null).show();
    }
    @StringRes static int toolLabel(String name) {
        switch (name) {
            case "read": return R.string.ide_agent_tool_read;
            case "ls": return R.string.ide_agent_tool_ls;
            case "find": return R.string.ide_agent_tool_find;
            case "grep": return R.string.ide_agent_tool_grep;
            case "write": return R.string.ide_agent_tool_write;
            case "edit": return R.string.ide_agent_tool_edit;
            case "bash": return R.string.ide_agent_tool_bash;
            case "memory": return R.string.ide_agent_tool_memory;
            case "update_plan": return R.string.ide_agent_plan;
            case "ide_status": return R.string.ide_agent_tool_ide_status;
            case "ide_build": return R.string.ide_agent_tool_ide_build;
            case "ide_run": return R.string.ide_agent_tool_ide_run;
            case "ide_debug": return R.string.ide_agent_tool_ide_debug;
            case "ide_logs": return R.string.ide_agent_tool_ide_logs;
            case "ide_wait": return R.string.ide_agent_tool_ide_wait;
            case "subagent": return R.string.ide_agent_tool_subagent;
            case "ide_screenshot": return R.string.ide_agent_tool_ide_screenshot;
            case "ide_input": return R.string.ide_agent_tool_ide_input;
            case "ui_context": return R.string.ide_agent_tool_ui_context;
            case "ui_logs": return R.string.ide_agent_tool_ui_logs;
            case "ui_terminal": return R.string.ide_agent_tool_ui_terminal;
            case "ui_files": return R.string.ide_agent_tool_ui_files;
            case "ui_control": return R.string.ide_agent_tool_ui_control;
            case "ui_input": return R.string.ide_agent_tool_ui_input;
            case "ui_screenshot": return R.string.ide_agent_tool_ui_screenshot;
            default: throw new IllegalArgumentException("Unknown Agent tool: " + name);
        }
    }

    private void tools(){
        if(client.running||deleting)return;
        try{
            IdeAgentSettings cfg=client.settings();
            List<String> names=client.availableTools();String[] labels=new String[names.size()];boolean[] checked=new boolean[names.size()];
            for(int i=0;i<checked.length;i++){
                String name=names.get(i);
                labels[i]=getResources().getString(toolLabel(name));
                checked[i]=cfg.tools.contains(name);
            }
            FrostedDialogBuilder builder=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog);
            builder.setTitle(R.string.ide_agent_tools)
                .setMultiChoiceItems(labels,checked,(d,i,value)->checked[i]=value)
                .setPositiveButton(android.R.string.ok,(d,w)->{
                    try{List<String> enabled=new ArrayList<>(cfg.tools);enabled.removeAll(names);for(int i=0;i<checked.length;i++)if(checked[i])enabled.add(names.get(i));
                        client.saveSettings(cfg.withChoices(cfg.models,enabled));configurationChanged();}catch(Exception e){error(e);}
                }).setNegativeButton(android.R.string.cancel,null);
            if(names.contains("ide_input")&&names.contains("ide_screenshot"))builder.setNeutralButton(R.string.ide_agent_gui_preset,(d,w)->guiPreset(cfg));
            auxiliary=builder.create();auxiliary.show();
        }catch(Exception e){error(e);}
    }
    private void guiPreset(IdeAgentSettings cfg){
        if(client.running||deleting)return;
        auxiliary=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_agent_gui_preset)
            .setItems(new String[]{getContext().getString(R.string.ide_agent_gui_keep_reasoning),getContext().getString(
                "reasoning_effort".equals(cfg.reasoningFormat)?R.string.ide_agent_gui_low_reasoning:R.string.ide_agent_gui_no_reasoning)},(d,which)->{
                if(client.running||deleting)return;
                try{client.saveSettings(cfg.withGuiTools(which==1));configurationChanged();}catch(Exception e){error(e);}
            }).setNegativeButton(android.R.string.cancel,null).create();auxiliary.show();
    }
    private Button choice(LinearLayout row,int label){
        Button button=new Button(getContext());button.setText(label);button.setAllCaps(false);button.setTextSize(12);button.setSingleLine();button.setEllipsize(TextUtils.TruncateAt.END);
        button.setMinWidth(0);button.setMinimumWidth(0);button.setMinHeight(0);button.setMinimumHeight(0);button.setPadding(dp(6),0,dp(6),0);
        button.setTextColor(color(R.color.local_games_on_surface));button.setBackgroundResource(R.drawable.ide_bg_sidebar_button);
        row.addView(button,new LayoutParams(-2,dp(40)));return button;
    }
    private int color(int resource){return ContextCompat.getColor(getContext(),resource);}
    private void history(){
        if(client.running||deleting)return;
        try{
            List<IdeAgentStore.Conversation> items=client.store.list();String[] labels=new String[items.size()];
            for(int i=0;i<items.size();i++){IdeAgentStore.Conversation c=items.get(i);labels[i]=c.title+"\n"+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(c.updated));}
            auxiliary=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_agent_history)
                .setItems(labels,(d,which)->{try{listen(client,null);client.close();client=host.resume(items.get(which).id);listen(client,this);}catch(Exception e){error(e);}})
                .setNegativeButton(android.R.string.cancel,null).create();auxiliary.show();
            auxiliary.getListView().setOnItemLongClickListener((parent,view,position,id)->{
                String selected=items.get(position).id;auxiliary.dismiss();
                auxiliary=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(items.get(position).title)
                    .setItems(new String[]{getContext().getString(R.string.ide_agent_rename),getContext().getString(R.string.ide_agent_delete_conversation)},(d,which)->{if(which==0)rename(selected);else delete(selected);}).show();return true;
            });
        }catch(Exception e){error(e);}
    }
    private boolean canFork(){return client!=null&&!client.running&&!deleting&&!detached&&client.approval==null&&client.pendingMessages()==0&&!attachments.importing();}
    private void fork(IdeAgentChat.ForkPoint point){
        if(!canFork()||!client.conversationId.equals(point.conversationId))return;
        if(host.workspace()!=null){startFork(point);return;}
        if(prompt.length()>0||attachments.hasAttachments()){
            auxiliary=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_agent_fork_message)
                .setMessage(R.string.ide_agent_fork_draft_note).setNegativeButton(android.R.string.cancel,null)
                .setPositiveButton(R.string.ide_agent_fork_discard,(d,w)->startFork(point)).show();
        }else startFork(point);
    }
    private void startFork(IdeAgentChat.ForkPoint point){
        if(!canFork()||!client.conversationId.equals(point.conversationId))return;
        ForkOperation operation=new ForkOperation();forkOperation=operation;IdeAgentClient previous=client;
        listen(previous,null);previous.close();deleting=true;changed();Context app=getContext().getApplicationContext();
        new Thread(()->{
            String id=null;Exception failure=null;
            try{
                if(!previous.awaitClosed(12000))throw new java.io.IOException("会话仍在停止，请稍后重试");
                id=IdeAgentSessionFork.create(app,previous,point,()->operation.cancelled||detached);
            }catch(Exception error){failure=error;}
            String created=id;Exception result=failure;
            post(()->{
                if(forkOperation!=operation)return;forkOperation=null;deleting=false;if(detached)return;
                try{
                    IdeAgentClient next=host.resume(result==null?created:previous.conversationId);
                    if(result==null&&host.workspace()==null)attachments.discard();
                    select(next);following=true;
                    if(result!=null)error(result);
                }catch(Exception error){listen(previous,this);error(error);}
            });
        },"ide-agent-fork").start();
    }
    private void rename(String id){
        EditText value=new EditText(getContext());value.setSingleLine();
        try{value.setText(client.store.load(id).title);}catch(Exception e){error(e);return;}
        auxiliary=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_agent_rename).setView(value)
            .setPositiveButton(android.R.string.ok,(d,w)->{try{client.store.rename(id,value.getText().toString());if(id.equals(client.conversationId))client.title=value.getText().toString();changed();}catch(Exception e){error(e);}}).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void delete(String id){
        auxiliary=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_agent_delete_conversation)
            .setMessage(R.string.ide_agent_delete_note).setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                IdeAgentClient previous=client;boolean current=id.equals(previous.conversationId);
                if(current){listen(previous,null);previous.close();}deleting=true;changed();
                new Thread(()->{Exception failure=null;try{if(current&&!previous.awaitClosed(12000))throw new java.io.IOException("会话仍在停止，请稍后重试");previous.store.delete(id);}catch(Exception e){failure=e;}
                    Exception result=failure;post(()->{deleting=false;if(detached)return;if(result!=null){listen(previous,this);error(result);return;}
                        try{if(current)client=host.client(true);listen(client,this);}catch(Exception e){error(e);}});
                },"ide-agent-delete").start();
            }).show();
    }
    private void memory(boolean user){
        try{
            LinearLayout body=new LinearLayout(getContext());body.setOrientation(VERTICAL);body.setPadding(dp(12),0,dp(12),0);
            TextView note=new TextView(getContext());note.setText(host.global()?R.string.ui_agent_page_memory_notice:R.string.ide_agent_memory_notice);note.setTextSize(12);body.addView(note);
            EditText value=new EditText(getContext());value.setId(R.id.ide_agent_memory_input);value.setGravity(Gravity.TOP);value.setTextSize(13);value.setMinLines(5);value.setMaxLines(12);
            value.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            String original=client.store.memory(user);
            value.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(IdeAgentStore.MEMORY_LIMIT)});value.setText(original);body.addView(value,new LayoutParams(-1,-2));
            auxiliary=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(user?(host.global()?R.string.ui_agent_page_preferences:R.string.ide_agent_user_memory):host.global()?R.string.ui_agent_device_memory:R.string.ide_agent_project_memory)
                .setView(body).setPositiveButton(android.R.string.ok,null).setNegativeButton(android.R.string.cancel,null).setNeutralButton(R.string.ide_agent_clear_memory,null).create();
            auxiliary.show();AlertDialog dialog=auxiliary;
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->value.setText(""));
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{
                    String text=value.getText().toString(),key=client.settings().apiKey;
                    if(!key.isEmpty()&&text.contains(key))throw new java.io.IOException("请勿在记忆中保存 API 密钥");client.store.memory(user,text,original);dialog.dismiss();
                }catch(Exception e){error(e);}});
        }catch(Exception e){error(e);}
    }
    private void showPlan(){
        StringBuilder text=new StringBuilder();JSONArray steps=client.plan();for(int i=0;i<steps.length();i++){JSONObject step=steps.optJSONObject(i);if(step!=null)text.append("completed".equals(step.optString("status"))?"✓ ":"in_progress".equals(step.optString("status"))?"→ ":"□ ").append(step.optString("step")).append('\n');}
        auxiliary=new FrostedDialogBuilder(getContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_agent_plan).setMessage(text.length()==0?getContext().getString(R.string.ide_agent_no_plan):text.toString()).setPositiveButton(android.R.string.ok,null).show();
    }
    private boolean navigateConversation(String key){
        int delta=0;boolean edge=false;
        switch(key){
            case "UP":delta=-dp(48);break;case "DOWN":delta=dp(48);break;
            case "PGUP":delta=-Math.max(dp(48),scroll.getHeight()*4/5);break;
            case "PGDN":delta=Math.max(dp(48),scroll.getHeight()*4/5);break;
            case "HOME":edge=true;break;case "END":edge=true;break;default:return false;
        }
        following=false;scroll.removeCallbacks(followBottom);
        transcript.following(false);
        if(edge){if(key.equals("END")){following=true;transcript.following(true);transcript.latest();scrollToBottom();}else {LinearLayoutManager layout=(LinearLayoutManager)scroll.getLayoutManager();layout.scrollToPositionWithOffset(0,0);}}
        else scroll.scrollBy(0,delta);
        if(!edge)following=atBottom();return true;
    }
    private boolean atBottom(){return transcript.atLatestWindow()&&!scroll.canScrollVertically(1);}
    private void scrollToBottom(){
        if(!transcript.atLatestWindow()||scroll.isComputingLayout())return;
        int count=scroll.getAdapter()==null?0:scroll.getAdapter().getItemCount();if(count==0)return;
        LinearLayoutManager layout=(LinearLayoutManager)scroll.getLayoutManager();View last=layout.findViewByPosition(count-1);
        if(last!=null){int delta=layout.getDecoratedBottom(last)-(scroll.getHeight()-scroll.getPaddingBottom());if(delta>0)scroll.scrollBy(0,delta);}
        else{layout.scrollToPosition(count-1);scroll.postOnAnimation(followBottom);}
    }
    private void followLatest(){transcript.following(following);scroll.removeCallbacks(followBottom);if(following&&!scrolling)scroll.postOnAnimation(followBottom);}
    void detach(){saveViewState();detached=true;if(forkOperation!=null)forkOperation.cancelled=true;attachments.close();keyboard.close();transcript.close();scroll.removeCallbacks(followBottom);listen(client,null);dismissTransient();}
    private void error(Exception error){Toast.makeText(getContext(),String.valueOf(error.getMessage()),Toast.LENGTH_LONG).show();}
    private Button tool(LinearLayout row,int title,int icon,Runnable click){
        Button button=IdeWorkspaceToolbar.iconButton(getContext(),title,icon);button.setPadding(dp(6),0,dp(6),0);button.setOnClickListener(v->click.run());row.addView(button,new LayoutParams(dp(36),dp(36)));return button;
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
}
