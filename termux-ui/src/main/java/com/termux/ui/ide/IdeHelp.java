package com.termux.ui.ide;

import android.view.View;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import com.termux.ui.R;

/** Short, anchored help for IDE controls. Never bind editors or drag handles. */
public final class IdeHelp {
    private IdeHelp() { }

    /** Keeps the control's existing click action and accessible name. */
    public static void bind(View anchor, int text) {
        bind(anchor, anchor.getContext().getText(text));
    }

    public static void bind(View anchor, CharSequence text) {
        TooltipCompat.setTooltipText(anchor, text);
        ViewCompat.replaceAccessibilityAction(anchor,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SHOW_TOOLTIP,
            anchor.getContext().getString(R.string.local_games_help), (view, arguments) -> show(view, text));
    }

    /** Passive labels also expose help by tap, keyboard activation and TalkBack click. */
    public static void label(View anchor, int text) {
        label(anchor, anchor.getContext().getText(text));
    }

    public static void label(View anchor, CharSequence text) {
        bind(anchor, text);
        anchor.setFocusable(true);
        anchor.setOnClickListener(view -> show(view, text));
    }

    private static boolean show(View anchor, CharSequence text) {
        boolean shown = anchor.performLongClick();
        // Older Android versions do not expose tooltip text in accessibility nodes.
        anchor.announceForAccessibility(text);
        return shown;
    }

    /** Call after show(): reuse the existing title instead of adding a help row. */
    public static void title(AlertDialog dialog, int text) {
        View title = dialog.findViewById(androidx.appcompat.R.id.alertTitle);
        if (title != null) label(title, text);
    }
}
