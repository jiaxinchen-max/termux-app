package com.termux.ui.activity;

import android.content.Context;
import android.content.res.TypedArray;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.view.ContextThemeWrapper;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.ContextCompat;

import com.termux.ui.R;
import com.termux.ui.activity.IdeWorkspaceToolbar.Action;
import com.termux.ui.ide.IdeCodeEditor;

import io.github.rosemoe.sora.event.SelectionChangeEvent;
import io.github.rosemoe.sora.text.Content;
import io.github.rosemoe.sora.widget.component.EditorTextActionWindow;

import java.util.function.Consumer;
import java.util.function.Predicate;

/** Adds semantic actions to Sora's selection popup and uses its handle positioning. */
final class IdeSelectionActionWindow extends EditorTextActionWindow {
    private static final Action[] GENERATORS = {
        Action.GENERATE_ACCESSORS, Action.GENERATE_CONSTRUCTOR, Action.IMPLEMENT_METHODS,
        Action.OVERRIDE_METHODS, Action.GENERATE_TO_STRING, Action.JNI_NAVIGATION,
        Action.JAVA_SIGNATURE, Action.COMMENT_LINES, Action.UNCOMMENT_LINES, Action.EXPAND_SELECTION
    };

    private final IdeCodeEditor editor;
    private final Predicate<Action> available;
    private final Consumer<Action> run;
    private final HorizontalScrollView semanticActions;
    private final TextView definition, references, generate;
    private Selection selection;
    private PopupMenu generationMenu;

    IdeSelectionActionWindow(IdeCodeEditor editor, Predicate<Action> available, Consumer<Action> run) {
        super(editor);
        this.editor = editor;
        this.available = available;
        this.run = run;
        Context context = editor.getContext();
        LinearLayout panel = (LinearLayout) getView();
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setBackgroundResource(R.drawable.ide_bg_action_popup);

        HorizontalScrollView clipboard = panel.findViewById(io.github.rosemoe.sora.R.id.panel_hv);
        int textColor = ContextCompat.getColor(context, R.color.local_games_on_surface);
        LinearLayout clipboardActions = (LinearLayout) clipboard.getChildAt(0);
        for (int index = 0; index < clipboardActions.getChildCount(); index++) {
            ((ImageButton) clipboardActions.getChildAt(index)).setColorFilter(textColor);
        }
        clipboard.getLayoutParams().height = dp(48);

        LinearLayout row = new LinearLayout(context);
        definition = button(row, R.id.ide_selection_definition, R.string.ide_selection_definition, textColor);
        references = button(row, R.id.ide_selection_references, R.string.ide_selection_references, textColor);
        generate = button(row, R.id.ide_selection_generate, R.string.ide_more, textColor);
        generate.setOnClickListener(view -> showGenerationMenu());
        semanticActions = new HorizontalScrollView(context);
        semanticActions.setHorizontalScrollBarEnabled(false);
        semanticActions.addView(row);
        semanticActions.setVisibility(View.GONE);
        panel.addView(semanticActions, 0, new LinearLayout.LayoutParams(-2, dp(44)));
    }

    @Override public void displayWindow() {
        selection = new Selection(editor);
        boolean symbol = selection != null && selection.isIdentifier();
        Action definitionAction = symbol ? firstAvailable(Action.JAVA_DEFINITION, Action.NATIVE_DEFINITION) : null;
        Action referencesAction = symbol ? firstAvailable(Action.JAVA_REFERENCES, Action.NATIVE_REFERENCES) : null;
        bind(definition, definitionAction);
        bind(references, referencesAction);
        boolean generators = false;
        if (selection != null) for (Action action : GENERATORS) generators |= available.test(action);
        generate.setVisibility(generators ? View.VISIBLE : View.GONE);
        boolean showSemantic = definitionAction != null || referencesAction != null || generators;
        semanticActions.setVisibility(showSemantic ? View.VISIBLE : View.GONE);
        setSize(getWidth(), dp(showSemantic ? 92 : 48));
        super.displayWindow();
    }

    @Override protected void onSelectionChange(SelectionChangeEvent event) {
        dismissGenerationMenu();
        super.onSelectionChange(event);
    }

    @Override public void dismiss() {
        selection = null;
        dismissGenerationMenu();
        super.dismiss();
    }

    private void dismissGenerationMenu() {
        PopupMenu menu = generationMenu;
        if (menu != null) {
            generationMenu = null;
            menu.dismiss();
        }
    }

    private Action firstAvailable(Action first, Action second) {
        if (available.test(first)) return first;
        return available.test(second) ? second : null;
    }

    private void bind(TextView button, Action action) {
        button.setVisibility(action == null ? View.GONE : View.VISIBLE);
        if (action != null) {
            button.setContentDescription(editor.getContext().getString(action.title));
            Selection receipt = selection;
            button.setOnClickListener(view -> invoke(receipt, action));
        }
    }

    private void showGenerationMenu() {
        Selection receipt = selection;
        if (receipt == null || !receipt.matches(editor)) return;
        dismissGenerationMenu();
        Context context = new ContextThemeWrapper(editor.getContext(), R.style.ThemeOverlay_TermuxLocalGames_IdePopup);
        PopupMenu menu = new PopupMenu(context, generate);
        menu.setForceShowIcon(true);
        for (Action action : GENERATORS) {
            if (!available.test(action)) continue;
            menu.getMenu().add(action.title).setIcon(IdeWorkspaceToolbar.actionIcon(context, action.icon))
                .setOnMenuItemClickListener(item -> {
                    editor.postInLifecycle(() -> invoke(receipt, action));
                    return true;
                });
        }
        if (menu.getMenu().size() == 0) return;
        menu.setOnDismissListener(closed -> { if (generationMenu == closed) generationMenu = null; });
        generationMenu = menu;
        menu.show();
    }

    private void invoke(Selection receipt, Action action) {
        if (receipt == null || !receipt.matches(editor) || !available.test(action)) return;
        dismiss();
        run.accept(action);
    }

    private TextView button(LinearLayout row, int id, int label, int textColor) {
        Context context = row.getContext();
        TextView button = new TextView(context);
        button.setId(id);
        button.setText(label);
        button.setTextSize(13);
        button.setTextColor(textColor);
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setMinWidth(dp(56));
        button.setPadding(dp(8), 0, dp(8), 0);
        button.setFocusable(true);
        TypedArray attributes = context.obtainStyledAttributes(new int[]{android.R.attr.selectableItemBackground});
        button.setBackground(attributes.getDrawable(0));
        attributes.recycle();
        row.addView(button, new LinearLayout.LayoutParams(-2, -1));
        return button;
    }

    private int dp(int value) { return Math.round(value * editor.getDpUnit()); }

    private static final class Selection {
        final Content text;
        final long version;
        final int start, end;

        Selection(IdeCodeEditor editor) {
            text = editor.getText();
            version = text.getDocumentVersion();
            start = editor.getSelectionStart();
            end = editor.getCursor().getRight();
        }

        boolean matches(IdeCodeEditor editor) {
            return editor.getText() == text && version == text.getDocumentVersion()
                && editor.getSelectionStart() == start && editor.getCursor().getRight() == end;
        }

        boolean isIdentifier() {
            if (start == end) {
                int at = start < text.length() && Character.isJavaIdentifierPart(text.charAt(start)) ? start : start - 1;
                return at >= 0 && Character.isJavaIdentifierPart(text.charAt(at));
            }
            if (start >= text.length() || !Character.isJavaIdentifierStart(Character.codePointAt(text, start))) return false;
            for (int offset = start; offset < end;) {
                int codePoint = Character.codePointAt(text, offset);
                if (!Character.isJavaIdentifierPart(codePoint)) return false;
                offset += Character.charCount(codePoint);
            }
            return true;
        }
    }
}
