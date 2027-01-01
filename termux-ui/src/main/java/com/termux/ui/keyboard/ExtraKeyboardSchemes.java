package com.termux.ui.keyboard;

import android.content.Context;
import com.termux.ui.R;
import com.termux.shared.termux.settings.properties.TermuxPropertyConstants;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** A draft of the shared keyboard schemes. The original layout preference backs the standard scheme. */
public final class ExtraKeyboardSchemes {
    public static final String STANDARD = "standard", CODING = "coding", TERMINAL = "terminal";
    private static final String CUSTOM_PREFIX = "custom:";
    private static final int MAX_SCHEMES = 12, MAX_NAME = 48;
    private final Map<String, String> custom = new LinkedHashMap<>();
    private String active;
    private String standard;
    private String coding;
    private String terminal;

    public ExtraKeyboardSchemes(String standard, String encoded) {
        try {
            ExtraKeyboardLayouts.pages(standard);
            this.standard = standard;
        } catch (JSONException invalid) {
            this.standard = ExtraKeyboardLayouts.DEFAULT;
        }
        // Switch untouched one-page defaults, while preserving legacy custom layouts.
        active = ExtraKeyboardLayouts.DEFAULT.equals(this.standard) ? CODING : STANDARD;
        if (encoded == null || encoded.length() > 512 * 1024) return;
        try {
            JSONObject state = new JSONObject(encoded);
            coding = readLayout(state.opt("coding"));
            terminal = readLayout(state.opt("terminal"));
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
        if(!(value instanceof String))return null;
        try{ExtraKeyboardLayouts.pages((String)value);return (String)value;}catch(JSONException invalid){return null;}
    }

    private static boolean validName(String name) {
        return !name.isEmpty() && name.length() <= MAX_NAME && name.equals(name.trim())
            && name.chars().noneMatch(Character::isISOControl);
    }

    private boolean contains(String id) {
        return STANDARD.equals(id) || CODING.equals(id) || TERMINAL.equals(id)
            || id.startsWith(CUSTOM_PREFIX) && custom.containsKey(id.substring(CUSTOM_PREFIX.length()));
    }

    public String activeId() { return active; }

    public Map<String, String> names(Context context) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put(CODING, context.getString(R.string.ide_keys_coding));
        result.put(STANDARD, context.getString(R.string.ide_keys_standard));
        result.put(TERMINAL, context.getString(R.string.extra_keyboard_terminal));
        custom.keySet().forEach(name -> result.put(CUSTOM_PREFIX + name, name));
        return result;
    }

    public void select(String id) {
        if (!contains(id)) throw new IllegalArgumentException("Unknown keyboard scheme");
        active = id;
    }

    public String layout(Context context) {
        if (STANDARD.equals(active)) return standard;
        if (CODING.equals(active)) return coding == null ? ExtraKeyboardLayouts.codingLayout(context) : coding;
        if (TERMINAL.equals(active)) return terminal == null ? defaultLayout(context) : terminal;
        return custom.get(active.substring(CUSTOM_PREFIX.length()));
    }

    public String defaultLayout(Context context) {
        if (TERMINAL.equals(active)) return TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS;
        return CODING.equals(active) ? ExtraKeyboardLayouts.codingLayout(context) : ExtraKeyboardLayouts.DEFAULT;
    }

    public void updateLayout(Context context, String layout) throws JSONException {
        ExtraKeyboardLayouts.pages(layout);
        if (STANDARD.equals(active)) standard = layout;
        else if (CODING.equals(active)) coding = defaultLayout(context).equals(layout) ? null : layout;
        else if (TERMINAL.equals(active)) terminal = defaultLayout(context).equals(layout) ? null : layout;
        else custom.put(active.substring(CUSTOM_PREFIX.length()), layout);
    }

    public boolean canSaveAs() { return custom.size() < MAX_SCHEMES; }

    public boolean saveAs(String name, String layout) throws JSONException {
        name = name.trim();
        if (!validName(name) || !canSaveAs() || custom.containsKey(name)) return false;
        ExtraKeyboardLayouts.pages(layout);
        custom.put(name, layout);
        active = CUSTOM_PREFIX + name;
        return true;
    }

    public boolean isCustom() { return active.startsWith(CUSTOM_PREFIX); }

    public void deleteActive() {
        if (isCustom()) {
            custom.remove(active.substring(CUSTOM_PREFIX.length()));
            active = STANDARD;
        }
    }

    public String standardLayout() { return standard; }

    public String encode() {
        try {
            return new JSONObject().put("active", active).put("coding", coding)
                .put("terminal", terminal).put("custom", new JSONObject(custom)).toString();
        } catch (JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
