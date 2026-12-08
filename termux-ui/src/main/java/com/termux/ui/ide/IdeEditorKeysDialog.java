package com.termux.ui.ide;

import android.content.Context;
import android.graphics.Typeface;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.termux.shared.termux.extrakeys.*;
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
final class IdeEditorKeysDialog {
    private IdeEditorKeysDialog() { }
    static AlertDialog show(Context context, String draft, Consumer<String> confirmed) {
        int unit=Math.round(context.getResources().getDisplayMetrics().density);
        LinearLayout body=new LinearLayout(context); body.setOrientation(LinearLayout.VERTICAL); body.setPadding(12*unit,0,12*unit,0);
        ImageButton more=new ImageButton(context); more.setImageResource(R.drawable.local_games_ic_overflow);
        more.setContentDescription(context.getText(R.string.ide_keys_options));
        IdeHelp.bind(more,R.string.ide_keys_help);
        body.addView(more,new LinearLayout.LayoutParams(44*unit,44*unit));
        HorizontalScrollView preview=new HorizontalScrollView(context); preview.setId(R.id.ide_keys_preview); preview.setFillViewport(true);
        ExtraKeysView keys=new ExtraKeysView(context,null); keys.setMinimumKeyWidth(48*unit); keys.setButtonTextAllCaps(false);
        preview.setDescendantFocusability(android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        preview.addView(keys,new HorizontalScrollView.LayoutParams(-2,-1));
        body.addView(preview,new LinearLayout.LayoutParams(-1,44*unit));
        EditText input=new EditText(context); input.setId(R.id.ide_keys_layout); input.setTypeface(Typeface.MONOSPACE);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setMinLines(4); input.setMaxLines(9); input.setText(draft); input.setSelectAllOnFocus(false);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(16384)});
        input.setContentDescription(context.getText(R.string.ide_keys_layout)); IdeHelp.bind(input,R.string.ide_keys_help);
        body.addView(input,new LinearLayout.LayoutParams(-1,-2));
        Runnable refresh=()->{
            try {
                ExtraKeysInfo info=IdeEditorKeys.parse(input.getText().toString());
                int height=44*unit*info.getMatrix().length;
                preview.getLayoutParams().height=height; preview.requestLayout();
                keys.reload(info,height); input.setError(null);
            } catch (JSONException error) { input.setError(context.getString(R.string.ide_keys_invalid,error.getMessage())); }
        };
        android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
        Runnable autoPreview=()->{
            try { IdeEditorKeys.parse(input.getText().toString()); refresh.run(); }
            catch (JSONException ignored) { /* Keep the last valid preview while editing. */ }
        };
        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after) { }
            @Override public void onTextChanged(CharSequence s,int start,int before,int count) { handler.removeCallbacks(autoPreview);handler.postDelayed(autoPreview,250); }
            @Override public void afterTextChanged(android.text.Editable text) { }
        });
        more.setOnClickListener(v->{
            PopupMenu menu=new PopupMenu(context,more);
            menu.getMenu().add(R.string.ide_keys_copy_terminal).setOnMenuItemClickListener(item->{
                try { input.setText(terminalLayout(context)); refresh.run(); }
                catch (Exception error) { input.setError(context.getString(R.string.ide_keys_invalid,error.getMessage())); }
                return true;
            });
            menu.getMenu().add(R.string.ide_editor_reset).setOnMenuItemClickListener(item->{input.setText(IdeEditorKeys.DEFAULT);refresh.run();return true;});
            menu.show();
        });
        ScrollView scroll=new ScrollView(context); scroll.addView(body);
        AlertDialog dialog=new FrostedDialogBuilder(context,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_keys_layout).setView(scroll)
            .setPositiveButton(android.R.string.ok,null).setNeutralButton(R.string.ide_keys_preview,null)
            .setNegativeButton(android.R.string.cancel,null).create();
        dialog.setOnShowListener(ignored->{
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
                String text=input.getText().toString();
                try { IdeEditorKeys.parse(text); confirmed.accept(text); dialog.dismiss(); }
                catch (JSONException error) { input.setError(context.getString(R.string.ide_keys_invalid,error.getMessage())); }
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->refresh.run());
            refresh.run();
        });
        dialog.setOnDismissListener(ignored->{handler.removeCallbacks(autoPreview);keys.cancelInteractions();keys.setExtraKeysViewClient(null);});
        dialog.show(); return dialog;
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
