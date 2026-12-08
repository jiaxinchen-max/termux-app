package com.termux.ui.ide;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import com.termux.ui.R;
import com.termux.ui.activity.FrostedDialogBuilder;
import com.termux.ui.activity.IdeKeyboard;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.jar.JarFile;
import org.json.*;

/** Small parameter UI. Models, enum filtering, constraints and recipes come from the native plugin. */
public final class IdeTemplateWizard extends DialogFragment {
    public interface Listener { void createFromTemplate(String id, JSONObject parameters) throws Exception; }
    private JSONArray templates;
    private int selected;
    private JSONObject values = new JSONObject();
    private final Map<String, View> controls = new LinkedHashMap<>();
    private LinearLayout fields;
    private TextView error;
    public static IdeTemplateWizard create(JSONObject metadata) {
        IdeTemplateWizard wizard = new IdeTemplateWizard(); Bundle args = new Bundle();
        args.putString("metadata", metadata.toString()); wizard.setArguments(args); return wizard;
    }
    @NonNull @Override public Dialog onCreateDialog(Bundle saved) {
        try {
            JSONObject metadata = new JSONObject(requireArguments().getString("metadata"));
            templates = metadata.getJSONArray("items");
            if (saved != null) { selected = saved.getInt("selected"); values = new JSONObject(saved.getString("values", "{}")); }
            else for (int i = 0; i < templates.length(); i++) if ("template_empty".equals(templates.getJSONObject(i).getString("id"))) selected = i;
            LinearLayout content = new LinearLayout(requireContext()); content.setOrientation(LinearLayout.VERTICAL);
            int padding = Math.round(16 * getResources().getDisplayMetrics().density); content.setPadding(padding, 0, padding, 0);
            IdeHelp.label(label(content, getString(R.string.ide_template_kind)), R.string.ide_template_profile);
            Spinner selector = new Spinner(requireContext()); selector.setId(R.id.ide_template_kind);
            selector.setContentDescription(getString(R.string.ide_template_kind));
            List<String> labels = new ArrayList<>(), ids = new ArrayList<>();
            for (int i = 0; i < templates.length(); i++) {
                JSONObject template = templates.getJSONObject(i);
                labels.add(templateLabel(template));
                ids.add(template.getString("id"));
            }
            selector.setAdapter(templateAdapter(labels, loadThumbnails(metadata.optString("gallery"), ids)));
            selector.setSelection(selected); content.addView(selector);
            fields = new LinearLayout(requireContext()); fields.setOrientation(LinearLayout.VERTICAL); content.addView(fields);
            error = label(content, ""); error.setId(R.id.ide_template_error);
            error.setVisibility(View.GONE);
            rebuild();
            selector.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                public void onNothingSelected(AdapterView<?> parent) { }
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    if (position == selected) return;
                    try { collect(); selected = position; rebuild(); showError(""); }
                    catch (JSONException e) { showError(e.getMessage()); }
                }
            });
            ScrollView scroll = new ScrollView(requireContext()); scroll.addView(content);
            return new FrostedDialogBuilder(requireContext(), R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                .setTitle(R.string.ide_new_project).setView(scroll).setPositiveButton(android.R.string.ok, null)
                .setNegativeButton(android.R.string.cancel, null).create();
        } catch (JSONException e) { throw new IllegalArgumentException("Invalid template metadata", e); }
    }
    @Override public void onStart() {
        super.onStart();
        requireDialog().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        requireDialog().getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            | WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED);
        ((AlertDialog) requireDialog()).getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                collect(); IdeWorkspace.requireProjectName(values.getString("project_app_name"));
                ((Listener) requireActivity()).createFromTemplate(templates.getJSONObject(selected).getString("id"), new JSONObject(values.toString()));
                dismiss();
            } catch (Exception e) { showError(e.getMessage()); }
        });
    }
    @Override public void onSaveInstanceState(@NonNull Bundle saved) {
        try { collect(); } catch (JSONException ignored) { }
        saved.putInt("selected", selected); saved.putString("values", values.toString()); super.onSaveInstanceState(saved);
    }
    private void rebuild() throws JSONException {
        controls.clear(); fields.removeAllViews(); JSONObject next = new JSONObject();
        JSONArray parameters = templates.getJSONObject(selected).getJSONArray("parameters");
        for (int i = 0; i < parameters.length(); i++) {
            JSONObject parameter = parameters.getJSONObject(i); String key = parameter.getString("id");
            Object value = values.has(key) ? values.get(key) : parameter.get("default");
            String title = parameterLabel(key, parameter.getString("label"));
            View control;
            switch (parameter.getString("type")) {
                case "string": {
                    EditText edit = new EditText(requireContext()); edit.setSingleLine(); edit.setText(String.valueOf(value)); edit.setHint(title);
                    edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                    edit.setShowSoftInputOnFocus(true);edit.setOnClickListener(IdeKeyboard::show);
                    edit.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(key.equals("project_app_name") ? 80 : 99)});
                    label(fields, title); control = edit; break;
                }
                case "boolean": {
                    CheckBox check = new CheckBox(requireContext()); check.setText(title); check.setChecked(Boolean.TRUE.equals(value)); control = check; break;
                }
                case "enum": {
                    JSONArray options = parameter.getJSONArray("options"); List<String> names = new ArrayList<>(), keys = new ArrayList<>();
                    for (int j = 0; j < options.length(); j++) { names.add(options.getJSONObject(j).getString("label")); keys.add(options.getJSONObject(j).getString("value")); }
                    int index = keys.indexOf(String.valueOf(value)); if (index < 0) index = keys.indexOf(parameter.getString("default")); if (index < 0) index = 0;
                    Spinner spinner = new Spinner(requireContext()); spinner.setAdapter(adapter(names)); spinner.setTag(keys); spinner.setSelection(index);
                    value = keys.get(index); label(fields, title); control = spinner; break;
                }
                default: throw new JSONException("Unsupported template parameter");
            }
            next.put(key, value); control.setId(controlId(key)); control.setContentDescription(title); controls.put(key, control); fields.addView(control);
        }
        values = next;
    }
    @SuppressWarnings("unchecked") private void collect() throws JSONException {
        for (Map.Entry<String, View> entry : controls.entrySet()) {
            View control = entry.getValue(); Object value;
            if (control instanceof EditText) value = ((EditText) control).getText().toString().trim();
            else if (control instanceof CheckBox) value = ((CheckBox) control).isChecked();
            else value = ((List<String>) control.getTag()).get(((Spinner) control).getSelectedItemPosition());
            values.put(entry.getKey(), value);
        }
    }
    private ArrayAdapter<String> adapter(List<String> names) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); return adapter;
    }
    private Map<Integer, Bitmap> loadThumbnails(String archiveName, List<String> ids) {
        Map<Integer, Bitmap> images = new HashMap<>();
        if (!archiveName.matches("template-gallery-[0-9a-f]{64}\\.jar")) return images;
        File path = new File(requireContext().getFilesDir(), "ide-components/install/" + archiveName);
        try (JarFile gallery = new JarFile(path)) {
            for (int position = 0; position < ids.size(); position++) {
                String id = ids.get(position);
                if (!id.matches("template_[A-Za-z_]+")) continue;
                java.util.jar.JarEntry entry = gallery.getJarEntry("thumbnails/" + id + ".png");
                if (entry == null || entry.getSize() <= 0 || entry.getSize() > 32768) continue;
                try (InputStream input = gallery.getInputStream(entry)) {
                    Bitmap image = BitmapFactory.decodeStream(input);
                    if (image != null) images.put(position, image);
                }
            }
        } catch (IOException unavailable) { }
        return images;
    }
    private ArrayAdapter<String> templateAdapter(List<String> labels, Map<Integer, Bitmap> images) {
        if (images.isEmpty()) return adapter(labels);
        ArrayAdapter<String> result = new ArrayAdapter<String>(requireContext(), android.R.layout.simple_spinner_item, labels) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                return bindThumbnail((TextView) super.getView(position, recycled, parent), position, 40);
            }
            @Override public View getDropDownView(int position, View recycled, ViewGroup parent) {
                return bindThumbnail((TextView) super.getDropDownView(position, recycled, parent), position, 56);
            }
            private TextView bindThumbnail(TextView text, int position, int size) {
                Bitmap image = images.get(position);
                BitmapDrawable icon = image == null ? null : new BitmapDrawable(getResources(), image);
                if (icon != null) {
                    int height = Math.round(size * getResources().getDisplayMetrics().density);
                    int width = Math.max(1, height * image.getWidth() / image.getHeight());
                    icon.setBounds(0, 0, width, height);
                    text.setCompoundDrawablePadding(Math.round(8 * getResources().getDisplayMetrics().density));
                }
                text.setCompoundDrawablesRelative(icon, null, null, null);
                return text;
            }
        };
        result.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return result;
    }
    private void showError(String text) {
        error.setText(text == null ? getString(R.string.ide_io_error) : text);
        error.setVisibility(error.length() == 0 ? View.GONE : View.VISIBLE);
    }
    private TextView label(LinearLayout parent, String text) { TextView view = new TextView(requireContext()); view.setText(text); parent.addView(view); return view; }
    private String parameterLabel(String key, String fallback) {
        switch (key) {
            case "project_app_name": return getString(R.string.ide_project_name);
            case "package_name": return getString(R.string.ide_application_id);
            case "wizard_language": return getString(R.string.ide_template_language);
            case "minimum_sdk": return getString(R.string.ide_template_min_sdk);
            case "msg_use_kts": return getString(R.string.ide_template_kts);
            default: return fallback;
        }
    }
    private int controlId(String key) {
        switch (key) {
            case "project_app_name": return R.id.ide_template_name;
            case "package_name": return R.id.ide_template_package;
            case "wizard_language": return R.id.ide_template_language;
            case "minimum_sdk": return R.id.ide_template_min_sdk;
            case "msg_use_kts": return R.id.ide_template_kts;
            default: return View.NO_ID;
        }
    }
    private String templateLabel(JSONObject template) throws JSONException {
        switch (template.getString("id")) {
            case "template_no_activity": return getString(R.string.ide_template_none);
            case "template_empty": return getString(R.string.ide_template_empty);
            case "template_basic": return getString(R.string.ide_template_basic);
            case "template_navigation_drawer": return getString(R.string.ide_template_drawer);
            case "template_navigation_tabs": return getString(R.string.ide_template_bottom);
            case "template_tabs": return getString(R.string.ide_template_tabs);
            case "template_no_AndroidX": return getString(R.string.ide_template_platform);
            case "template_compose": return getString(R.string.ide_template_compose);
            default: return template.getString("label");
        }
    }
}
