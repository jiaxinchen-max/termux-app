package com.termux.ui.ide;

import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.*;
import androidx.core.content.ContextCompat;
import com.termux.ui.R;
import io.github.rosemoe.sora.widget.base.EditorPopupWindow;

/** SignatureHelpWindow adaptation using the pinned Sora popup and host colors. */
final class IdeSignatureWindow extends EditorPopupWindow {
    private final TextView text;
    private final ScrollView scroll;
    IdeSignatureWindow(IdeCodeEditor editor) {
        super(editor, FEATURE_SCROLL_AS_CONTENT | FEATURE_HIDE_WHEN_FAST_SCROLL);
        android.content.Context context = editor.getContext(); int padding = Math.round(8 * editor.getDpUnit());
        text = new TextView(context); text.setId(R.id.ide_signature_text); text.setTextSize(14);
        text.setTextColor(ContextCompat.getColor(context, R.color.local_games_on_surface));
        text.setPadding(padding, padding, padding, padding); text.setFocusable(false);
        scroll = new ScrollView(context); scroll.setId(R.id.ide_signature_window); scroll.setFocusable(false); scroll.addView(text);
        GradientDrawable background = new GradientDrawable();
        background.setColor(ContextCompat.getColor(context, R.color.local_games_surface));
        background.setCornerRadius(context.getResources().getDimension(R.dimen.ui_corner_radius_panel));
        background.setStroke(Math.max(1, Math.round(editor.getDpUnit())), ContextCompat.getColor(context, R.color.local_games_on_surface_secondary));
        scroll.setBackground(background); setContentView(scroll); getPopup().setFocusable(false);
        getPopup().setOutsideTouchable(false);
    }
    void display(CharSequence value) {
        IdeCodeEditor editor = (IdeCodeEditor)getEditor();
        if (value.length() == 0 || !editor.isEditable() || !editor.isAttachedToWindow()) { dismiss(); return; }
        if (!text.getText().toString().contentEquals(value)) { text.setText(value); scroll.scrollTo(0, 0); }
        int inset = Math.round(8 * editor.getDpUnit()), width = editor.getWidth() - inset * 2;
        int height = Math.min(Math.round(200 * editor.getDpUnit()), (editor.visibleBottom()-editor.visibleTop()) / 3);
        if (width <= 0 || height <= 0) { dismiss(); return; }
        scroll.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
        int measuredWidth = scroll.getMeasuredWidth(), measuredHeight = scroll.getMeasuredHeight();
        int line = editor.getCursor().getLeftLine(), column = editor.getCursor().getLeftColumn();
        int x = Math.max(inset, Math.min((int)editor.getCharOffsetX(line, column) - measuredWidth / 2,
            editor.getWidth() - measuredWidth - inset));
        int bottom = (int)editor.getCharOffsetY(line, column);
        int above = bottom - editor.getRowHeight() - measuredHeight - inset;
        int y = above >= editor.visibleTop()+inset ? above : Math.max(editor.visibleTop()+inset, Math.min(bottom + inset, editor.visibleBottom() - measuredHeight - inset));
        setSize(measuredWidth, measuredHeight); setLocationAbsolutely(x, y); show();
    }
    void reposition() { if (isShowing()) display(text.getText()); }
    void close() { dismiss(); unregister(); }
}
