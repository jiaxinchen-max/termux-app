package com.termux.ui.ide;

import io.github.rosemoe.sora.lang.completion.CompletionItem;

/** Display metadata remains independent from the semantic edit/receipt. */
abstract class IdeCompletionItem extends CompletionItem {
    final String type;
    final IdeCompletionSnapshot.ApiInfo api;
    IdeCompletionItem(IdeCompletionSnapshot.Edit edit){super(edit.name,edit.detail);type=edit.kind;api=edit.api;}
}
