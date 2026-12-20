package com.termux.floatingime;

import android.text.InputType;
import android.view.inputmethod.EditorInfo;

final class EditorPolicy {
    final boolean password, numeric, phone, allowPinyin, multiline;
    final int action;
    EditorPolicy(EditorInfo info) {
        int type=info==null?InputType.TYPE_CLASS_TEXT:info.inputType;
        int kind=type&InputType.TYPE_MASK_CLASS, variation=type&InputType.TYPE_MASK_VARIATION;
        numeric=kind==InputType.TYPE_CLASS_NUMBER;
        phone=kind==InputType.TYPE_CLASS_PHONE;
        password=(kind==InputType.TYPE_CLASS_TEXT && (variation==InputType.TYPE_TEXT_VARIATION_PASSWORD
            || variation==InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            || variation==InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
            || (numeric && variation==InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        allowPinyin=!password && !numeric && !phone && !(kind==InputType.TYPE_CLASS_TEXT
            && (variation==InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            || variation==InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS || variation==InputType.TYPE_TEXT_VARIATION_URI));
        multiline=(type&InputType.TYPE_TEXT_FLAG_MULTI_LINE)!=0 && kind==InputType.TYPE_CLASS_TEXT;
        int options=info==null?0:info.imeOptions;
        int requested=options&EditorInfo.IME_MASK_ACTION;
        action=!multiline && (options&EditorInfo.IME_FLAG_NO_ENTER_ACTION)==0
            && requested!=EditorInfo.IME_ACTION_NONE && requested!=EditorInfo.IME_ACTION_UNSPECIFIED?requested:0;
    }
}
