package com.termux.ui.activity;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.view.OneShotPreDrawListener;
import java.util.function.BooleanSupplier;

/** Follows standalone task output without interrupting history reading or text selection. */
final class IdeTaskLogFollower implements AutoCloseable {
    private final ScrollView scroll;
    private final TextView text;
    private final BooleanSupplier current;
    private OneShotPreDrawListener pending;
    private boolean first = true, touching, closed;

    // Passive observation only: returning false leaves click/accessibility handling to ScrollView.
    @SuppressLint("ClickableViewAccessibility")
    IdeTaskLogFollower(ScrollView scroll, TextView text, BooleanSupplier current) {
        this.scroll = scroll; this.text = text; this.current = current;
        scroll.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) touching = true;
            else if (event.getActionMasked() == MotionEvent.ACTION_UP
                || event.getActionMasked() == MotionEvent.ACTION_CANCEL) touching = false;
            return false;
        });
    }

    void render(String output) {
        if (closed || !current.getAsBoolean() || text.hasSelection() || output.contentEquals(text.getText())) return;
        if (pending != null) { pending.removeListener(); pending = null; }
        int previousY = scroll.getScrollY();
        boolean follow = !touching && (first || !scroll.canScrollVertically(1));
        first = false;
        text.setText(output);
        pending = OneShotPreDrawListener.add(scroll, () -> {
            pending = null;
            if (closed || !current.getAsBoolean() || touching || text.hasSelection()
                || scroll.getScrollY() != previousY) return;
            if (follow) scroll.scrollTo(0, scroll.getChildAt(0).getBottom());
        });
    }

    @SuppressLint("ClickableViewAccessibility") // Only removes the passive observer.
    @Override public void close() {
        closed = true;
        if (pending != null) { pending.removeListener(); pending = null; }
        scroll.setOnTouchListener(null);
    }
}
