package com.termux.ui.keyboard;

import com.termux.ui.ide.IdeHelp;

import android.content.Context;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.TooltipCompat;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.settings.properties.TermuxPropertyConstants;
import com.termux.ui.R;
import com.termux.ui.activity.FrostedDialogBuilder;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.function.Consumer;

/** Stages the terminal-compatible matrix; the same widget previews it without an input client. */
public final class ExtraKeyboardDialog {
    private ExtraKeyboardDialog() { }

    public static AlertDialog show(Context context, Runnable applied) {
        ExtraKeyboardPreferences settings = ExtraKeyboardPreferences.load(context);
        return show(context, settings.keySchemes(), (schemes, visible) -> {
            settings.save(context, schemes, visible);
            applied.run();
        });
    }

    public static AlertDialog show(Context context, ExtraKeyboardSchemes draft, Consumer<ExtraKeyboardSchemes> confirmed) {
        return show(context,draft,(schemes,visible)->confirmed.accept(schemes));
    }
    private static AlertDialog show(Context context, ExtraKeyboardSchemes draft, java.util.function.BiConsumer<ExtraKeyboardSchemes,Boolean> confirmed) {
        int unit=Math.round(context.getResources().getDisplayMetrics().density);
        LinearLayout body=new LinearLayout(context); body.setOrientation(LinearLayout.VERTICAL); body.setPadding(12*unit,0,12*unit,0);
        androidx.appcompat.widget.SwitchCompat visible=new androidx.appcompat.widget.SwitchCompat(context);
        visible.setId(R.id.ide_editor_extra_keys);visible.setText(R.string.extra_keyboard_visible);
        TooltipCompat.setTooltipText(visible,context.getText(R.string.extra_keyboard_scope));
        visible.setChecked(ExtraKeyboardPreferences.load(context).visible);
        body.addView(visible,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout header = new LinearLayout(context);
        Button scheme = new Button(context);
        scheme.setId(R.id.ide_keys_scheme);
        scheme.setAllCaps(false);
        scheme.setText(draft.names(context).get(draft.activeId()));
        TooltipCompat.setTooltipText(scheme, context.getText(R.string.ide_keys_scheme));
        scheme.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.local_games_ic_chevron_right, 0);
        header.addView(scheme, new LinearLayout.LayoutParams(0, 44*unit, 1));
        ImageButton more=new ImageButton(context); more.setImageResource(R.drawable.local_games_ic_overflow);
        more.setContentDescription(context.getText(R.string.ide_keys_options));
        IdeHelp.bind(more,R.string.ide_keys_help);
        header.addView(more,new LinearLayout.LayoutParams(44*unit,44*unit));
        body.addView(header,new LinearLayout.LayoutParams(-1,-2));
        TextView swipeHint = new TextView(context);
        swipeHint.setText(R.string.ide_keys_preview_swipe);
        body.addView(swipeHint, new LinearLayout.LayoutParams(-1, -2));
        ExtraKeyboardView preview = new ExtraKeyboardView(context);
        preview.setId(R.id.ide_keys_preview);
        body.addView(preview,new LinearLayout.LayoutParams(-1,0));
        EditText input=new EditText(context); input.setId(R.id.ide_keys_layout); input.setTypeface(Typeface.MONOSPACE);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMinLines(4); input.setMaxLines(9); input.setText(draft.layout(context)); input.setSelectAllOnFocus(false);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(ExtraKeyboardLayouts.MAX_LAYOUT_LENGTH)});
        input.setContentDescription(context.getText(R.string.ide_keys_layout)); IdeHelp.bind(input,R.string.ide_keys_help);
        body.addView(input,new LinearLayout.LayoutParams(-1,-2));
        Consumer<Boolean> refresh = reportError -> {
            try {
                java.util.List<ExtraKeyboardLayouts.Page> pages = ExtraKeyboardLayouts.pages(input.getText().toString());
                int height = preview.load(pages, preview.getCurrentItem());
                swipeHint.setVisibility(pages.size() > 1 ? View.VISIBLE : View.GONE);
                preview.getLayoutParams().height=height; preview.requestLayout();
                input.setError(null);
            } catch (JSONException error) {
                if (reportError) input.setError(context.getString(R.string.ide_keys_invalid,error.getMessage()));
            }
        };
        android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable autoPreview = () -> refresh.accept(false);
        Runnable openScheme = () -> {
            scheme.setText(draft.names(context).get(draft.activeId()));
            input.setText(draft.layout(context));
            refresh.accept(true);
        };
        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) { }
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) { handler.removeCallbacks(autoPreview);handler.postDelayed(autoPreview,250); }
            @Override public void afterTextChanged(android.text.Editable text) { }
        });
        scheme.setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(context, scheme);
            draft.names(context).forEach((id, title) -> menu.getMenu().add(title).setOnMenuItemClickListener(item -> {
                try {
                    draft.updateLayout(context, input.getText().toString());
                    draft.select(id);
                    openScheme.run();
                } catch (JSONException error) {
                    input.setError(context.getString(R.string.ide_keys_invalid,error.getMessage()));
                }
                return true;
            }));
            menu.show();
        });
        more.setOnClickListener(v->{
            PopupMenu menu=new PopupMenu(context,more);
            menu.getMenu().add(R.string.ide_keys_save_scheme).setEnabled(draft.canSaveAs()).setOnMenuItemClickListener(item -> {
                String layout = input.getText().toString();
                try { ExtraKeyboardLayouts.pages(layout); }
                catch (JSONException error) {
                    input.setError(context.getString(R.string.ide_keys_invalid,error.getMessage()));
                    return true;
                }
                nameScheme(context, draft, layout, openScheme);
                return true;
            });
            if (draft.isCustom()) menu.getMenu().add(R.string.ide_keys_delete_scheme).setOnMenuItemClickListener(item -> {
                draft.deleteActive();
                openScheme.run();
                return true;
            });
            menu.getMenu().add(R.string.ide_keys_copy_terminal).setOnMenuItemClickListener(item->{
                try { input.setText(terminalLayout(context)); refresh.accept(true); }
                catch (Exception error) { input.setError(context.getString(R.string.ide_keys_invalid,error.getMessage())); }
                return true;
            });
            menu.getMenu().add(R.string.ide_editor_reset).setOnMenuItemClickListener(item->{
                input.setText(draft.defaultLayout(context));refresh.accept(true);return true;
            });
            menu.show();
        });
        ScrollView scroll=new ScrollView(context); scroll.addView(body);
        AlertDialog dialog=new FrostedDialogBuilder(context,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.extra_keyboard_title).setView(scroll)
            .setPositiveButton(android.R.string.ok,null).setNeutralButton(R.string.ide_keys_preview,null)
            .setNegativeButton(android.R.string.cancel,null).create();
        dialog.setOnShowListener(ignored->{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                try { draft.updateLayout(context, input.getText().toString()); confirmed.accept(draft,visible.isChecked()); dialog.dismiss(); }
                catch (JSONException | IllegalStateException error) { input.setError(context.getString(R.string.ide_keys_invalid,error.getMessage())); }
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->refresh.accept(true));
            refresh.accept(true);
        });
        dialog.setOnDismissListener(ignored->{handler.removeCallbacks(autoPreview);preview.cancelInteractions();});
        dialog.show(); return dialog;
    }

    private static void nameScheme(Context context, ExtraKeyboardSchemes draft, String layout, Runnable saved) {
        EditText name = new EditText(context);
        name.setSingleLine();
        name.setHint(R.string.ide_keys_scheme_name);
        AlertDialog dialog = new FrostedDialogBuilder(context, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_keys_save_scheme).setView(name)
            .setPositiveButton(android.R.string.ok, null).setNegativeButton(android.R.string.cancel, null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                if (draft.saveAs(name.getText().toString(), layout)) {
                    saved.run();
                    dialog.dismiss();
                } else name.setError(context.getString(R.string.ide_keys_scheme_name_invalid));
            } catch (JSONException error) {
                name.setError(context.getString(R.string.ide_keys_invalid,error.getMessage()));
            }
        });
    }
    private static String terminalLayout(Context context) throws IOException {
        for (String path:TermuxConstants.TERMUX_PROPERTIES_FILE_PATHS_LIST) {
            File file=new File(path);
            if (!file.isFile()) continue;
            if (file.length()>1024*1024) throw new IOException("Terminal properties exceed 1 MiB");
            Properties properties=new Properties();
            try (Reader reader=new InputStreamReader(new FileInputStream(file),StandardCharsets.UTF_8)) { properties.load(reader); }
            return com.termux.shared.termux.settings.properties.TermuxSharedProperties.getExtraKeysInternalPropertyValueFromValue(properties.getProperty("extra-keys"));
        }
        return TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS;
    }
}
