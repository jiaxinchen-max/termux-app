package com.termux.ui.ide;

import android.content.Context;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.termux.ui.R;
import com.termux.ui.activity.FrostedDialogBuilder;

/** Changes are staged until confirmation; cancel/recreation leaves persisted settings intact. */
public final class IdeEditorSettingsDialog {
    private IdeEditorSettingsDialog() { }
    private interface Toggle { void set(boolean value); }
    public static AlertDialog show(Context context, Runnable applied) {
        return show(context,java.util.Collections.emptyList(),applied);
    }
    public static AlertDialog show(Context context,java.util.List<IdeEditorColors.Choice> choices,Runnable applied) {
        IdeEditorSettings settings = IdeEditorSettings.load(context);
        LinearLayout fields = new LinearLayout(context); fields.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(16 * context.getResources().getDisplayMetrics().density);
        fields.setPadding(padding, 0, padding, 0);
        TextView schemeLabel=label(context,fields,context.getString(R.string.ide_editor_color_scheme));
        Spinner scheme=new Spinner(context,Spinner.MODE_DROPDOWN);scheme.setId(R.id.ide_editor_color_scheme);schemeLabel.setLabelFor(scheme.getId());scheme.setContentDescription(schemeLabel.getText());
        java.util.List<String> keys=new java.util.ArrayList<>(),names=new java.util.ArrayList<>();keys.add("");names.add(context.getString(R.string.ide_editor_color_default));
        for(IdeEditorColors.Choice choice:choices){keys.add(choice.key);names.add(choice.name+" ("+choice.key+")");}
        if(!keys.contains(settings.colorScheme)){keys.add(settings.colorScheme);names.add(context.getString(R.string.ide_editor_color_unavailable,settings.colorScheme));}
        ArrayAdapter<String> schemes=new ArrayAdapter<>(context,android.R.layout.simple_spinner_item,names);schemes.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);scheme.setAdapter(schemes);scheme.setSelection(keys.indexOf(settings.colorScheme));fields.addView(scheme);
        IdeHelp.label(schemeLabel, R.string.ide_editor_color_summary);
        TextView sizeLabel = label(context, fields, context.getString(R.string.ide_editor_font_size, settings.fontSize));
        SeekBar size = new SeekBar(context); size.setId(R.id.ide_editor_font_size);
        size.setContentDescription(context.getString(R.string.ide_editor_font_size, settings.fontSize));
        size.setMax(26); size.setProgress(settings.fontSize - 6); fields.addView(size);
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                settings.fontSize = value + 6;
                String text = context.getString(R.string.ide_editor_font_size, settings.fontSize);
                sizeLabel.setText(text); size.setContentDescription(text);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        toggle(context, fields, R.string.ide_editor_extra_keys, settings.extraKeys, value -> settings.extraKeys = value);
        toggle(context, fields, R.string.ide_keys_soft_keyboard, settings.softKeyboard, value -> settings.softKeyboard = value);
        toggle(context, fields, R.string.ide_editor_wordwrap, settings.wordwrap, value -> settings.wordwrap = value);
        TextView tabLabel = label(context, fields, context.getString(R.string.ide_editor_tab_width));
        Spinner tab = new Spinner(context, Spinner.MODE_DROPDOWN); tab.setId(R.id.ide_editor_tab_width);
        tabLabel.setLabelFor(tab.getId()); tab.setContentDescription(tabLabel.getText());
        ArrayAdapter<String> adapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, new String[]{"2", "4", "6", "8"});
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); tab.setAdapter(adapter);
        tab.setSelection(settings.tabWidth / 2 - 1); fields.addView(tab);
        toggle(context, fields, R.string.ide_editor_soft_tabs, settings.softTabs, value -> settings.softTabs = value);
        IdeHelp.bind(toggle(context, fields, R.string.ide_editor_treesitter, settings.treeSitter, value -> settings.treeSitter = value), R.string.ide_editor_treesitter_summary);
        toggle(context, fields, R.string.ide_editor_java_bracket_newlines, settings.javaBracketNewlines,
            value -> settings.javaBracketNewlines = value);
        toggle(context, fields, R.string.ide_editor_java_query_indentation, settings.javaQueryIndentation,
            value -> settings.javaQueryIndentation = value);
        IdeHelp.bind(toggle(context, fields, R.string.ide_editor_sticky_scroll, settings.stickyScroll, value -> settings.stickyScroll = value), R.string.ide_editor_sticky_scroll_summary);
        toggle(context, fields, R.string.ide_editor_pin_lines, settings.pinLineNumbers, value -> settings.pinLineNumbers = value);
        toggle(context, fields, R.string.ide_editor_folding, settings.folding, value -> settings.folding = value);
        toggle(context, fields, R.string.ide_editor_collapse_comments, settings.collapseComments, value -> settings.collapseComments = value);
        toggle(context, fields, R.string.ide_editor_ligatures, settings.ligatures, value -> settings.ligatures = value);
        IdeHelp.bind(toggle(context, fields, R.string.ide_editor_custom_font, settings.customFont, value -> settings.customFont = value), R.string.ide_editor_custom_font_summary);
        toggle(context, fields, R.string.ide_editor_magnifier, settings.magnifier, value -> settings.magnifier = value);
        IdeHelp.bind(toggle(context, fields, R.string.ide_editor_code_keyboard, settings.visiblePasswordInput, value -> settings.visiblePasswordInput = value), R.string.ide_editor_code_keyboard_summary);
        toggle(context, fields, R.string.ide_editor_icu, settings.useIcu, value -> settings.useIcu = value);
        toggle(context, fields, R.string.ide_editor_delete_empty, settings.deleteEmptyLines, value -> settings.deleteEmptyLines = value);
        toggle(context, fields, R.string.ide_editor_delete_tabs, settings.deleteTabs, value -> settings.deleteTabs = value);
        IdeHelp.bind(toggle(context, fields, R.string.ide_java_google_style, settings.googleJavaStyle, value -> settings.googleJavaStyle = value), R.string.ide_java_format_style_summary);
        IdeHelp.bind(toggle(context, fields, R.string.ide_java_auto_enable, settings.automaticJavaDiagnostics, value -> settings.automaticJavaDiagnostics = value), R.string.ide_java_auto_summary);
        SeekBar completionDelay = new SeekBar(context); completionDelay.setId(R.id.ide_completion_delay);
        IdeHelp.bind(toggle(context, fields, R.string.ide_java_completion_enable, settings.automaticJavaCompletion, value -> {
            settings.automaticJavaCompletion = value;
            completionDelay.setEnabled(value || settings.automaticXmlCompletion || settings.automaticNativeCompletion);
        }), R.string.ide_java_completion_summary);
        IdeHelp.bind(toggle(context, fields, R.string.ide_java_completion_lowercase_classes, settings.matchLowercaseJavaClasses,
            value -> settings.matchLowercaseJavaClasses = value), R.string.ide_java_completion_lowercase_classes_summary);
        IdeHelp.bind(toggle(context, fields, R.string.ide_java_signature_enable, settings.automaticJavaSignature, value -> settings.automaticJavaSignature = value), R.string.ide_java_signature_summary);
        IdeHelp.bind(toggle(context, fields, R.string.ide_xml_completion_enable, settings.automaticXmlCompletion, value -> {
            settings.automaticXmlCompletion = value;
            completionDelay.setEnabled(value || settings.automaticJavaCompletion || settings.automaticNativeCompletion);
        }), R.string.ide_xml_completion_summary);
        IdeHelp.bind(toggle(context, fields, R.string.ide_native_completion_enable, settings.automaticNativeCompletion, value -> {
            settings.automaticNativeCompletion = value;
            completionDelay.setEnabled(value || settings.automaticJavaCompletion || settings.automaticXmlCompletion);
        }), R.string.ide_native_completion_summary);
        TextView delayLabel = label(context, fields, context.getString(R.string.ide_completion_delay, settings.completionDelayMillis));
        delayLabel.setLabelFor(completionDelay.getId());
        IdeHelp.label(delayLabel, R.string.ide_completion_delay_help);
        completionDelay.setContentDescription(delayLabel.getText());
        completionDelay.setMax((IdeEditorSettings.COMPLETION_DELAY_MAX - IdeEditorSettings.COMPLETION_DELAY_MIN) / IdeEditorSettings.COMPLETION_DELAY_STEP);
        completionDelay.setKeyProgressIncrement(1);
        completionDelay.setProgress((settings.completionDelayMillis - IdeEditorSettings.COMPLETION_DELAY_MIN) / IdeEditorSettings.COMPLETION_DELAY_STEP);
        completionDelay.setEnabled(settings.automaticJavaCompletion || settings.automaticXmlCompletion || settings.automaticNativeCompletion);
        completionDelay.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                settings.completionDelayMillis = IdeEditorSettings.COMPLETION_DELAY_MIN + value * IdeEditorSettings.COMPLETION_DELAY_STEP;
                String text = context.getString(R.string.ide_completion_delay, settings.completionDelayMillis);
                delayLabel.setText(text); completionDelay.setContentDescription(text);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        fields.addView(completionDelay);
        label(context, fields, context.getString(R.string.ide_editor_whitespace));
        int[] labels = {R.string.ide_editor_ws_leading, R.string.ide_editor_ws_inner, R.string.ide_editor_ws_trailing,
            R.string.ide_editor_ws_empty, R.string.ide_editor_ws_newline};
        for (int i = 0; i < labels.length; i++) {
            final int flag = 1 << i;
            toggle(context, fields, labels[i], (settings.whitespace & flag) != 0,
                value -> settings.whitespace = value ? settings.whitespace | flag : settings.whitespace & ~flag);
        }
        ScrollView scroll = new ScrollView(context); scroll.addView(fields);
        AlertDialog dialog = new FrostedDialogBuilder(context, R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_editor_settings).setView(scroll)
            .setPositiveButton(android.R.string.ok, (d, w) -> {
                settings.tabWidth = (tab.getSelectedItemPosition() + 1) * 2;
                settings.colorScheme=keys.get(scheme.getSelectedItemPosition());
                settings.save(context); applied.run();
            })
            .setNeutralButton(R.string.ide_editor_reset, (d, w) -> { new IdeEditorSettings().save(context); applied.run(); })
            .setNegativeButton(android.R.string.cancel, null).show();
        return dialog;
    }
    private static TextView label(Context context, LinearLayout fields, String text) {
        TextView label = new TextView(context); label.setText(text); fields.addView(label); return label;
    }
    private static CheckBox toggle(Context context, LinearLayout fields, int text, boolean checked, Toggle update) {
        CheckBox box = new CheckBox(context); box.setText(text); box.setChecked(checked);
        box.setOnCheckedChangeListener((view, value) -> update.set(value)); fields.addView(box); return box;
    }
}
