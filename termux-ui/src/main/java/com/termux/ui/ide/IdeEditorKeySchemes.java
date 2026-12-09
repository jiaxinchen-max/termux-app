package com.termux.ui.ide;

import android.content.Context;
import com.termux.ui.R;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** A draft of the editor's keyboard schemes. The original layout preference backs the standard scheme. */
public final class IdeEditorKeySchemes {
    static final String STANDARD = "standard", CODING = "coding";
    private static final String CUSTOM_PREFIX = "custom:";
    private static final int MAX_SCHEMES = 12, MAX_NAME = 48;
    private final Map<String, String> custom = new LinkedHashMap<>();
    private String active;
    private String standard;
    private String coding;

    IdeEditorKeySchemes(String standard, String encoded) {
        try {
            IdeEditorKeys.pages(standard);
            this.standard = standard;
        } catch (JSONException invalid) {
            this.standard = IdeEditorKeys.DEFAULT;
        }
        // Switch untouched one-page defaults, while preserving legacy custom layouts.
        active = IdeEditorKeys.DEFAULT.equals(this.standard) ? CODING : STANDARD;
        if (encoded == null || encoded.length() > 512 * 1024) return;
        try {
            JSONObject state = new JSONObject(encoded);
            coding = readLayout(state.opt("coding"));
            JSONObject layouts = state.optJSONObject("custom");
            if (layouts != null) {
                for (java.util.Iterator<String> names = layouts.keys(); names.hasNext() && custom.size() < MAX_SCHEMES;) {
                    String name = names.next();
                    String layout = readLayout(layouts.opt(name));
                    if (validName(name) && layout != null) custom.put(name, layout);
                }
            }
            String selected = state.optString("active");
            if (contains(selected)) active = selected;
        } catch (JSONException ignored) { }
    }

    private static String readLayout(Object value) {
        return value instanceof String && ((String) value).length() <= IdeEditorKeys.MAX_LAYOUT_LENGTH ? (String) value : null;
    }

    private static boolean validName(String name) {
        return !name.isEmpty() && name.length() <= MAX_NAME && name.equals(name.trim())
            && name.chars().noneMatch(Character::isISOControl);
    }

    private boolean contains(String id) {
        return STANDARD.equals(id) || CODING.equals(id)
            || id.startsWith(CUSTOM_PREFIX) && custom.containsKey(id.substring(CUSTOM_PREFIX.length()));
    }

    public String activeId() { return active; }

    Map<String, String> names(Context context) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put(CODING, context.getString(R.string.ide_keys_coding));
        result.put(STANDARD, context.getString(R.string.ide_keys_standard));
        custom.keySet().forEach(name -> result.put(CUSTOM_PREFIX + name, name));
        return result;
    }

    void select(String id) {
        if (!contains(id)) throw new IllegalArgumentException("Unknown keyboard scheme");
        active = id;
    }

    public String layout(Context context) {
        if (STANDARD.equals(active)) return standard;
        if (CODING.equals(active)) return coding == null ? IdeEditorKeys.codingLayout(context) : coding;
        return custom.get(active.substring(CUSTOM_PREFIX.length()));
    }

    String defaultLayout(Context context) {
        return CODING.equals(active) ? IdeEditorKeys.codingLayout(context) : IdeEditorKeys.DEFAULT;
    }

    void updateLayout(String layout) throws JSONException {
        IdeEditorKeys.pages(layout);
        if (STANDARD.equals(active)) standard = layout;
        else if (CODING.equals(active)) coding = layout;
        else custom.put(active.substring(CUSTOM_PREFIX.length()), layout);
    }

    boolean canSaveAs() { return custom.size() < MAX_SCHEMES; }

    boolean saveAs(String name, String layout) throws JSONException {
        name = name.trim();
        if (!validName(name) || !canSaveAs() || custom.containsKey(name)) return false;
        IdeEditorKeys.pages(layout);
        custom.put(name, layout);
        active = CUSTOM_PREFIX + name;
        return true;
    }

    boolean isCustom() { return active.startsWith(CUSTOM_PREFIX); }

    void deleteActive() {
        if (isCustom()) {
            custom.remove(active.substring(CUSTOM_PREFIX.length()));
            active = STANDARD;
        }
    }

    String standardLayout() { return standard; }

    String encode() {
        try {
            return new JSONObject().put("active", active).put("coding", coding)
                .put("custom", new JSONObject(custom)).toString();
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
