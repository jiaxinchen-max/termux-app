package com.termux.ui.ide;

/** Per-document search preferences retained with the draft, without a View reference. */
public final class IdeSearchState {
    public String query = "", replacement = "";
    public boolean visible, replaceVisible, matchCase, wholeWord, regex, expandGroups;
}
