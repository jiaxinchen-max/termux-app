package com.termux.ui.activity;

import com.termux.ui.keyboard.*;
import android.app.Activity;
import android.content.SharedPreferences;
import android.view.*;
import android.widget.*;
import androidx.appcompat.widget.TooltipCompat;
import com.google.android.material.button.MaterialButton;
import com.termux.shared.termux.extrakeys.*;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import java.util.function.BooleanSupplier;

/** Paged editor keys, as a stationary overlay immediately above the Agent's system IME. */
final class IdeAgentKeysBar extends FrameLayout implements AutoCloseable,SharedPreferences.OnSharedPreferenceChangeListener {
    private final Activity activity;private final FrameLayout host;private final EditText input;
    private final BooleanSupplier available;private final IdeImeController controller;
    private final ExtraKeyboardView keyboard;private final SharedPreferences preferences;
    private String hostId=ExtraKeyboardPreferences.IDE_AGENT;
    private final View composer, conversation;private final int composerMargin;
    private final int[] hostLocation=new int[2],conversationLocation=new int[2];
    private ExtraKeysView configured;private String scheme;private int keysHeight;private boolean closed;
    IdeAgentKeysBar(Activity activity,FrameLayout host,EditText input,BooleanSupplier available,IdeImeController controller,java.util.function.Predicate<String> navigate){
        super(host.getContext());this.activity=activity;this.host=host;this.input=input;this.available=available;this.controller=controller;
        View parent=input;
        while(parent.getId()!=R.id.ide_agent_composer&&parent.getParent() instanceof View)parent=(View)parent.getParent();
        composer=parent.getId()==R.id.ide_agent_composer?parent:null;
        View pane=composer!=null&&composer.getParent() instanceof View?(View)composer.getParent():null;
        View viewport=pane==null?null:pane.findViewById(R.id.ide_agent_scroll);
        conversation=viewport!=null?viewport:composer;
        composerMargin=composer!=null&&composer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams?((ViewGroup.MarginLayoutParams)composer.getLayoutParams()).bottomMargin:0;
        setId(R.id.ide_agent_extra_keys);setFocusable(false);setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        keyboard=new ExtraKeyboardView(host.getContext());addView(keyboard,new FrameLayout.LayoutParams(-1,-1));setVisibility(GONE);
        preferences=activity.getSharedPreferences(ExtraKeyboardPreferences.PREFERENCES,Activity.MODE_PRIVATE);
        keyboard.setKeyClient(new ExtraKeysView.IExtraKeysView(){
            @Override public void onExtraKeyButtonClick(View view,ExtraKeyButton key,MaterialButton button){
                ExtraKeysView grid=keyboard.keys();if(!canInput()||grid==null||button.getParent()!=grid){keyboard.cancelInteractions();return;}
                int modifier=IdeEditorKeys.modifier(key.getKey());if(!key.isMacro()&&modifier!=0){keyboard.toggleModifier(modifier);return;}
                if(!key.isMacro()&&keyboard.modifiers()==0&&navigate.test(key.getKey()))return;
                IdeEditorKeys.perform(input,key,keyboard.modifiers());IdeKeyboard.input(input);
            }
            @Override public boolean performExtraKeyButtonHapticFeedback(View view,ExtraKeyButton key,MaterialButton button){return false;}
        });
        keyboard.onPageChanged(page->ExtraKeyboardPreferences.savePage(activity,hostId,scheme,page));
        host.addView(this,new FrameLayout.LayoutParams(0,0,Gravity.BOTTOM|Gravity.LEFT));reload();preferences.registerOnSharedPreferenceChangeListener(this);controller.agentKeys(this);
    }
    private boolean canInput(){return !closed&&getVisibility()==VISIBLE&&!keyboard.isPaging()&&available.getAsBoolean()&&input.hasFocus()&&input.isShown()&&activity.hasWindowFocus();}
    void global(boolean global){hostId=global?ExtraKeyboardPreferences.GLOBAL_AGENT:ExtraKeyboardPreferences.IDE_AGENT;reload();}
    void reload(){
        if(closed)return;ExtraKeyboardPreferences settings=ExtraKeyboardPreferences.load(activity);ExtraKeyboardSchemes schemes=settings.keySchemes();scheme=schemes.activeId();
        java.util.List<ExtraKeyboardLayouts.Page> pages;
        try{pages=ExtraKeyboardLayouts.pages(schemes.layout(activity));}catch(org.json.JSONException invalid){try{pages=ExtraKeyboardLayouts.pages(ExtraKeyboardLayouts.DEFAULT);}catch(org.json.JSONException impossible){throw new IllegalStateException(impossible);}}
        int height=keyboard.load(pages,settings.page(activity,hostId,scheme,pages.size()));keysHeight=settings.visible?height:0;configured=null;getLayoutParams().height=keysHeight;requestLayout();
        if(keysHeight==0){reserveSpace(0);hide();}
        if(input.hasFocus())IdeKeyboard.input(input);host.invalidate();
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences prefs,String key){if(ExtraKeyboardPreferences.isConfigurationKey(key))reload();}
    void position(View focus,int ime,int keyboardTop){
        boolean eligible=!closed&&keysHeight>0&&focus==input&&input.isShown()&&available.getAsBoolean();
        host.getLocationOnScreen(hostLocation);int hostBottom=hostLocation[1]+host.getHeight();
        if(eligible)eligible=alignConversation();
        int space=0;
        if(eligible&&composer!=null&&composer.getParent() instanceof View){
            View pane=(View)composer.getParent();int[] at=new int[2];pane.getLocationOnScreen(at);
            int below=Math.max(0,Math.round(hostBottom-(at[1]+pane.getHeight()-controller.displacement())));
            space=Math.max(0,keysHeight-below);
        }
        reserveSpace(space);
        boolean show=eligible&&activity.hasWindowFocus();
        if(!show){hide();return;}if(getVisibility()!=VISIBLE)setVisibility(VISIBLE);
        setTranslationY(Math.min(hostBottom,keyboardTop)-hostBottom);
        ExtraKeysView grid=keyboard.keys();if(grid!=null&&grid!=configured){configured=grid;
            for(int i=0;i<grid.getChildCount();i++){View button=grid.getChildAt(i);String key=String.valueOf(button.getContentDescription());
                if("SAVE".equals(key)||"CTRL S".equals(key)){button.setEnabled(false);button.setAlpha(.35f);TooltipCompat.setTooltipText(button,getContext().getString(R.string.ide_agent_file_key_only));}}
        }
    }
    private boolean alignConversation(){
        if(conversation==null||!conversation.isShown()||conversation.getWidth()<=0)return false;
        conversation.getLocationOnScreen(conversationLocation);
        int contentLeft=hostLocation[0]+host.getPaddingLeft();
        int left=Math.max(contentLeft,conversationLocation[0]);
        int right=Math.min(hostLocation[0]+host.getWidth()-host.getPaddingRight(),conversationLocation[0]+conversation.getWidth());
        if(right<=left)return false;
        FrameLayout.LayoutParams layout=(FrameLayout.LayoutParams)getLayoutParams();
        int width=right-left,margin=left-contentLeft;
        if(layout.width!=width||layout.leftMargin!=margin){
            layout.width=width;layout.leftMargin=margin;setLayoutParams(layout);
        }
        return true;
    }
    private void reserveSpace(int height){
        if(composer==null||!(composer.getLayoutParams() instanceof ViewGroup.MarginLayoutParams))return;
        ViewGroup.MarginLayoutParams layout=(ViewGroup.MarginLayoutParams)composer.getLayoutParams();
        if(layout.bottomMargin!=composerMargin+height){layout.bottomMargin=composerMargin+height;composer.setLayoutParams(layout);}
    }
    int reservedHeight(View focus){return !closed&&focus==input&&getVisibility()==VISIBLE?keysHeight:0;}
    void hide(){if(getVisibility()!=GONE){keyboard.cancelInteractions();setVisibility(GONE);}}
    @Override public void close(){if(closed)return;closed=true;reserveSpace(0);keyboard.cancelInteractions();keyboard.setKeyClient(null);keyboard.onPageChanged(null);preferences.unregisterOnSharedPreferenceChangeListener(this);host.removeView(this);controller.removeAgentKeys(this);}
}
