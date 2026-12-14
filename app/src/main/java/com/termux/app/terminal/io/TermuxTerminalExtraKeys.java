package com.termux.app.terminal.io;

import android.annotation.SuppressLint;
import android.view.View;

import androidx.annotation.NonNull;

import com.termux.app.TermuxActivity;
import com.termux.app.terminal.TermuxTerminalSessionActivityClient;
import com.termux.app.terminal.TermuxTerminalViewClient;
import com.termux.shared.termux.extrakeys.ExtraKeysInfo;
import com.termux.shared.termux.terminal.io.TerminalExtraKeys;
import com.termux.view.TerminalView;

import org.json.JSONException;

public class TermuxTerminalExtraKeys extends TerminalExtraKeys {

    final TermuxActivity mActivity;
    final TermuxTerminalViewClient mTermuxTerminalViewClient;
    final TermuxTerminalSessionActivityClient mTermuxTerminalSessionActivityClient;

    public TermuxTerminalExtraKeys(TermuxActivity activity, @NonNull TerminalView terminalView,
                                   TermuxTerminalViewClient termuxTerminalViewClient,
                                   TermuxTerminalSessionActivityClient termuxTerminalSessionActivityClient) {
        super(terminalView);

        mActivity = activity;
        mTermuxTerminalViewClient = termuxTerminalViewClient;
        mTermuxTerminalSessionActivityClient = termuxTerminalSessionActivityClient;

    }

    public java.util.List<com.termux.ui.keyboard.ExtraKeyboardLayouts.Page> sharedPages() {
        com.termux.ui.keyboard.ExtraKeyboardPreferences settings=com.termux.ui.keyboard.ExtraKeyboardPreferences.load(mActivity);
        try{return com.termux.ui.keyboard.ExtraKeyboardLayouts.pages(settings.keySchemes().layout(mActivity));}
        catch(JSONException invalid){return java.util.Collections.emptyList();}
    }
    public ExtraKeysInfo getExtraKeysInfo() {
        java.util.List<com.termux.ui.keyboard.ExtraKeyboardLayouts.Page> pages=sharedPages();
        if(pages.isEmpty())return null;
        com.termux.ui.keyboard.ExtraKeyboardPreferences settings=com.termux.ui.keyboard.ExtraKeyboardPreferences.load(mActivity);
        return pages.get(settings.page(mActivity,com.termux.ui.keyboard.ExtraKeyboardPreferences.TERMINAL,settings.keySchemes().activeId(),pages.size())).keys;
    }
    public int sharedRowCount(){
        java.util.List<com.termux.ui.keyboard.ExtraKeyboardLayouts.Page> pages=sharedPages();
        int rows=0;for(com.termux.ui.keyboard.ExtraKeyboardLayouts.Page page:pages)rows=Math.max(rows,page.keys.getMatrix().length);return rows;
    }

    @SuppressLint("RtlHardcoded")
    @Override
    public void onTerminalExtraKeyButtonClick(View view, String key, boolean ctrlDown, boolean altDown, boolean shiftDown, boolean fnDown) {
        if(java.util.Arrays.asList("SAVE","UNDO","REDO","COPY","CUT","SELECT_ALL").contains(key))return;
        if ("KEYBOARD".equals(key)) {
            if(mTermuxTerminalViewClient != null)
                mTermuxTerminalViewClient.onToggleSoftKeyboardRequest();
        } else if ("DRAWER".equals(key)) {
            mTermuxTerminalViewClient.getActivity().toggleStartDrawerExplicitly();
        } else if ("PASTE".equals(key)) {
            if(mTermuxTerminalSessionActivityClient != null)
                mTermuxTerminalSessionActivityClient.onPasteTextFromClipboard(null);
        }  else if ("SCROLL".equals(key)) {
            TerminalView terminalView = mTermuxTerminalViewClient.getActivity().getTerminalView();
            if (terminalView != null && terminalView.mEmulator != null)
                terminalView.mEmulator.toggleAutoScrollDisabled();
        } else {
            super.onTerminalExtraKeyButtonClick(view, key, ctrlDown, altDown, shiftDown, fnDown);
        }
    }

}
