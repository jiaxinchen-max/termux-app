package com.termux.floatingime;

/** Optional InputConnection capability. Completion is delivered on the UI thread. */
public interface AsyncTextInput {
    enum Result { ACCEPTED, REJECTED, UNKNOWN }
    interface Callback { void completed(Result result); }
    /** True means queued; only the callback confirms injection. False means nothing was submitted. */
    boolean submitText(String text, Callback callback);
}
