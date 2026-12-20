package com.termux.app.terminal;

import android.view.KeyEvent;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** A terminal is a stream, not an editable document. Bind every operation to one session. */
public final class TerminalKeyboardInputConnection extends InputConnectionWrapper {
    private final BooleanSupplier current;
    private final Predicate<KeyEvent> keys;
    private boolean closed;

    public TerminalKeyboardInputConnection(InputConnection delegate, BooleanSupplier current,
                                            Predicate<KeyEvent> keys) {
        super(delegate, false);
        this.current = current;
        this.keys = keys;
    }

    @Override public boolean commitText(CharSequence text, int cursor) {
        return !closed && current.getAsBoolean() && super.commitText(text, cursor);
    }
    @Override public boolean sendKeyEvent(KeyEvent event) {
        return !closed && current.getAsBoolean() && keys.test(event);
    }
    @Override public CharSequence getTextBeforeCursor(int length, int flags) { return null; }
    @Override public CharSequence getTextAfterCursor(int length, int flags) { return null; }
    @Override public CharSequence getSelectedText(int flags) { return null; }
    @Override public boolean deleteSurroundingText(int before, int after) { return false; }
    @Override public boolean setComposingText(CharSequence text, int cursor) { return false; }
    @Override public boolean performEditorAction(int action) { return false; }
    @Override public void closeConnection() { closed = true; }
}
