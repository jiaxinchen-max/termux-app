package com.termux.ui.activity;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.*;
import com.google.android.material.slider.LabelFormatter;
import com.google.android.material.slider.Slider;
import com.termux.ui.R;
import com.termux.ui.ide.agent.IdeAgentSettings;
import java.util.List;

/** Anchored model/effort card; Material Slider supplies discrete touch and accessibility input. */
final class IdeAgentModelPicker implements AutoCloseable {
    interface Save { void accept(IdeAgentSettings settings)throws Exception; }
    private final Context context;
    private final PopupWindow window;
    private final TextView title;
    private final ImageButton reset;
    private final Slider slider;
    private final List<String> levels;
    private final String[] labels;
    private final Save save;
    private IdeAgentSettings settings;
    private boolean dragging;

    IdeAgentModelPicker(Context context,IdeAgentSettings settings,Save save,Runnable models){
        this.context=context;this.settings=settings;this.save=save;
        levels=IdeAgentSettings.reasoningLevels(settings.reasoningFormat);
        labels=IdeAgentSettingsDialog.reasoningLabels(context,settings.reasoningFormat);
        int surface=color(R.color.ide_agent_composer_surface),foreground=color(R.color.local_games_on_surface);
        int secondary=color(R.color.local_games_on_surface_secondary),accent=color(R.color.ide_agent_send_surface);
        LinearLayout body=new LinearLayout(context);body.setId(R.id.ide_agent_model_picker);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(dp(12),dp(10),dp(12),dp(8));
        FrameLayout heading=new FrameLayout(context);
        title=new TextView(context);title.setId(R.id.ide_agent_reasoning);title.setTextSize(16);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);title.setTextColor(accent);title.setGravity(Gravity.CENTER);title.setSingleLine();
        FrameLayout.LayoutParams titleSize=new FrameLayout.LayoutParams(-1,-1);titleSize.setMarginStart(dp(32));titleSize.setMarginEnd(dp(32));heading.addView(title,titleSize);
        reset=new ImageButton(context);reset.setId(R.id.ide_agent_reasoning_reset);reset.setImageResource(R.drawable.ide_agent_ic_reset);reset.setImageTintList(ColorStateList.valueOf(secondary));reset.setPadding(dp(7),dp(7),dp(7),dp(7));reset.setBackgroundColor(Color.TRANSPARENT);
        reset.setContentDescription(context.getString(R.string.ide_agent_reasoning_reset));TooltipCompat.setTooltipText(reset,reset.getContentDescription());
        heading.addView(reset,new FrameLayout.LayoutParams(dp(32),dp(32),Gravity.END|Gravity.CENTER_VERTICAL));body.addView(heading,new LinearLayout.LayoutParams(-1,dp(32)));
        TextView model=new TextView(context);model.setId(R.id.ide_agent_picker_model);model.setText((settings.model.isEmpty()?context.getString(R.string.ide_agent_model):settings.model)+" ›");model.setTextSize(14);model.setTextColor(secondary);model.setGravity(Gravity.CENTER);model.setSingleLine();model.setEllipsize(TextUtils.TruncateAt.END);model.setFocusable(true);
        model.setContentDescription(context.getString(R.string.ide_agent_model)+": "+settings.model);TooltipCompat.setTooltipText(model,model.getContentDescription());
        body.addView(model,new LinearLayout.LayoutParams(-1,dp(28)));
        slider=new Slider(context);slider.setId(R.id.ide_agent_reasoning_slider);slider.setValueFrom(0);slider.setValueTo(levels.size()-1);slider.setStepSize(1);
        slider.setValue(levels.indexOf(settings.reasoningLevel));slider.setLabelBehavior(LabelFormatter.LABEL_GONE);slider.setLabelFormatter(value->labels[Math.round(value)]);
        slider.setTrackHeight(dp(28));slider.setThumbRadius(dp(16));slider.setThumbTintList(ColorStateList.valueOf(Color.WHITE));slider.setThumbStrokeWidth(dp(1));slider.setThumbStrokeColor(ColorStateList.valueOf(ColorUtils.blendARGB(Color.WHITE,Color.BLACK,.12f)));slider.setThumbElevation(dp(1));slider.setHaloRadius(0);
        slider.setTrackActiveTintList(ColorStateList.valueOf(accent));slider.setTrackInactiveTintList(ColorStateList.valueOf(ColorUtils.blendARGB(surface,foreground,.09f)));
        slider.setTickVisible(true);slider.setTickActiveRadius(dp(2));slider.setTickInactiveRadius(dp(2));slider.setTickActiveTintList(ColorStateList.valueOf(ColorUtils.blendARGB(accent,Color.WHITE,.4f)));slider.setTickInactiveTintList(ColorStateList.valueOf(ColorUtils.blendARGB(surface,foreground,.3f)));
        body.addView(slider,new LinearLayout.LayoutParams(-1,dp(48)));
        GradientDrawable card=new GradientDrawable();card.setColor(surface);card.setCornerRadius(context.getResources().getDimension(R.dimen.ui_corner_radius_model_card));card.setStroke(dp(1),color(R.color.local_games_outline));
        window=new PopupWindow(body,dp(288),-2,true);window.setBackgroundDrawable(card);window.setElevation(dp(10));window.setOutsideTouchable(true);window.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);window.setIsLaidOutInScreen(true);
        model.setOnClickListener(v->{close();models.run();});reset.setOnClickListener(v->{slider.setValue(0);commit();});
        slider.addOnSliderTouchListener(new Slider.OnSliderTouchListener(){public void onStartTrackingTouch(Slider view){dragging=true;}public void onStopTrackingTouch(Slider view){dragging=false;commit();}});
        slider.addOnChangeListener((view,value,fromUser)->{refresh();if(fromUser&&!dragging)commit();});refresh();
    }
    private void refresh(){
        String label=labels[Math.round(slider.getValue())];title.setText(label);
        slider.setContentDescription(context.getString(R.string.ide_agent_reasoning)+": "+label);ViewCompat.setStateDescription(slider,label);
        reset.setEnabled(slider.getValue()!=0);reset.setAlpha(reset.isEnabled()?1f:.4f);
    }
    private void commit(){
        String level=levels.get(Math.round(slider.getValue()));if(level.equals(settings.reasoningLevel))return;
        try{IdeAgentSettings next=settings.withReasoning(level,settings.reasoningFormat);save.accept(next);settings=next;}
        catch(Exception error){slider.setValue(levels.indexOf(settings.reasoningLevel));Toast.makeText(context,String.valueOf(error.getMessage()),Toast.LENGTH_LONG).show();}
    }
    void show(View anchor){
        View root=anchor.getRootView();int[] origin=new int[2],at=new int[2];root.getLocationOnScreen(origin);anchor.getLocationOnScreen(at);
        Rect bounds=new Rect(origin[0],origin[1],origin[0]+root.getWidth(),origin[1]+root.getHeight());
        WindowInsetsCompat insets=ViewCompat.getRootWindowInsets(root);
        if(insets!=null){androidx.core.graphics.Insets safe=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout()|WindowInsetsCompat.Type.ime());bounds.left+=safe.left;bounds.top+=safe.top;bounds.right-=safe.right;bounds.bottom-=safe.bottom;}
        int width=Math.min(dp(288),Math.max(1,bounds.width()-dp(16)));window.setWidth(width);
        View body=window.getContentView();body.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(Math.max(1,bounds.height()-dp(16)),View.MeasureSpec.AT_MOST));
        int height=body.getMeasuredHeight();window.setHeight(height);
        int x=ViewCompat.getLayoutDirection(anchor)==ViewCompat.LAYOUT_DIRECTION_RTL?at[0]:at[0]+anchor.getWidth()-width;
        x=Math.max(bounds.left+dp(8),Math.min(bounds.right-dp(8)-width,x));
        int y=at[1]-height-dp(8);if(y<bounds.top+dp(8))y=at[1]+anchor.getHeight()+dp(8);
        y=Math.max(bounds.top+dp(8),Math.min(bounds.bottom-dp(8)-height,y));
        window.showAtLocation(root,Gravity.TOP|Gravity.LEFT,x,y);
    }
    @Override public void close(){window.dismiss();}
    private int color(int id){return androidx.core.content.ContextCompat.getColor(context,id);}
    private int dp(int value){return Math.round(value*context.getResources().getDisplayMetrics().density);}
}
