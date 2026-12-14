package com.termux.app.terminal.io;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.viewpager.widget.PagerAdapter;
import androidx.viewpager.widget.ViewPager;

import com.termux.R;
import com.termux.ui.keyboard.*;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import com.termux.app.TermuxActivity;
import com.termux.shared.termux.extrakeys.ExtraKeysView;
import com.termux.terminal.TerminalSession;

public class TerminalToolbarViewPager {

    public static class PageAdapter extends PagerAdapter {

        final TermuxActivity mActivity;
        String mSavedTextInput;
        final List<ExtraKeyboardLayouts.Page> pages;
        final Map<Integer,ExtraKeysView> grids=new HashMap<>();
        private boolean restoring=true;
        public void restored(){restoring=false;}
        public int keyPageCount(){return pages.size();}
        public ExtraKeysView grid(int page){return grids.get(page);}
        public void close(){for(ExtraKeysView grid:grids.values()){grid.cancelInteractions();grid.setExtraKeysViewClient(null);}grids.clear();}
        public String textDraft(){
            EditText input=mActivity.findViewById(R.id.terminal_toolbar_text_input);
            return input==null?mSavedTextInput:input.getText().toString();
        }

        public PageAdapter(TermuxActivity activity, String savedTextInput) {
            this.mActivity = activity;
            this.mSavedTextInput = savedTextInput;
            this.pages=activity.getTermuxTerminalExtraKeys().sharedPages();
        }

        @Override
        public int getCount() {
            return keyPageCount()+1;
        }

        @Override
        public boolean isViewFromObject(@NonNull View view, @NonNull Object object) {
            return view == object;
        }

        @NonNull
        @Override
        public Object instantiateItem(@NonNull ViewGroup collection, int position) {
            LayoutInflater inflater = LayoutInflater.from(mActivity);
            View layout;
            if (position < keyPageCount()) {
                layout = inflater.inflate(R.layout.view_terminal_toolbar_extra_keys, collection, false);
                ExtraKeysView extraKeysView = (ExtraKeysView) layout;
                extraKeysView.setExtraKeysViewClient(mActivity.getTermuxTerminalExtraKeys());
                extraKeysView.setButtonTextAllCaps(mActivity.getProperties().shouldExtraKeysTextBeAllCaps());
                grids.put(position,extraKeysView);
                if(position==mActivity.getTerminalToolbarViewPager().getCurrentItem())mActivity.setExtraKeysView(extraKeysView);
                mActivity.styleTerminalToolbar(layout);
                extraKeysView.reload(pages.get(position).keys,
                        mActivity.getTerminalToolbarDefaultHeight());

                // apply extra keys fix if enabled in prefs
//                if (mActivity.getProperties().isUsingFullScreen() && mActivity.getProperties().isUsingFullScreenWorkAround()) {
//                    FullScreenWorkAround.apply(mActivity);
//                }

            } else {
                layout = inflater.inflate(R.layout.view_terminal_toolbar_text_input, collection, false);
                mActivity.styleTerminalToolbar(layout);
                final EditText editText = layout.findViewById(R.id.terminal_toolbar_text_input);

                if (mSavedTextInput != null) {
                    editText.setText(mSavedTextInput);
                    mSavedTextInput = null;
                }

                editText.setOnEditorActionListener((v, actionId, event) -> {
                    TerminalSession session = mActivity.getCurrentSession();
                    if (session != null) {
                        if (session.isRunning()) {
                            String textToSend = editText.getText().toString();
                            if (textToSend.length() == 0) textToSend = "\r";
                            session.write(textToSend);
                        } else {
                            mActivity.getTermuxTerminalSessionClient().removeFinishedSession(session);
                        }
                        editText.setText("");
                    }
                    return true;
                });
            }
            collection.addView(layout);
            return layout;
        }

        @Override
        public void destroyItem(@NonNull ViewGroup collection, int position, @NonNull Object view) {
            if(position==keyPageCount()){
                EditText input=((View)view).findViewById(R.id.terminal_toolbar_text_input);
                if(input!=null)mSavedTextInput=input.getText().toString();
            }
            ExtraKeysView grid=grids.remove(position);
            if(grid!=null){grid.cancelInteractions();grid.setExtraKeysViewClient(null);}
            collection.removeView((View) view);
        }

    }


    public static class OnPageChangeListener extends ViewPager.SimpleOnPageChangeListener {

        final TermuxActivity mActivity;
        final ViewPager mTerminalToolbarViewPager;

        public OnPageChangeListener(TermuxActivity activity, ViewPager viewPager) {
            this.mActivity = activity;
            this.mTerminalToolbarViewPager = viewPager;
        }

        @Override
        public void onPageSelected(int position) {
            PageAdapter adapter=(PageAdapter)mTerminalToolbarViewPager.getAdapter();
            if(adapter==null)return;
            for(ExtraKeysView grid:adapter.grids.values())grid.cancelInteractions();
            if (position < adapter.keyPageCount()) {
                mActivity.setExtraKeysView(adapter.grid(position));
                if(!adapter.restoring){
                    ExtraKeyboardPreferences settings=ExtraKeyboardPreferences.load(mActivity);
                    ExtraKeyboardPreferences.savePage(mActivity,ExtraKeyboardPreferences.TERMINAL,settings.keySchemes().activeId(),position);
                }
                mActivity.getTerminalView().requestFocus();
            } else {
                mActivity.setExtraKeysView(null);
//                final EditText editText = mTerminalToolbarViewPager.findViewById(R.id.terminal_toolbar_text_input);
                // this lead screen flicker
//                if (editText != null) editText.requestFocus();
            }
        }

    }

}
