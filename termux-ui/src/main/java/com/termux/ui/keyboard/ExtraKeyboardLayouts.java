package com.termux.ui.keyboard;

import android.content.Context;
import android.graphics.Color;
import android.view.KeyEvent;
import androidx.core.content.ContextCompat;
import com.termux.shared.termux.extrakeys.*;
import com.termux.ui.R;
import org.json.*;
import java.util.*;

/** Shared layout syntax and geometry. Host adapters own action semantics. */
public final class ExtraKeyboardLayouts {
    private static final String NAVIGATION_KEYS = "'TAB','SHIFT','CTRL','LEFT','DOWN','UP','RIGHT'";
    private static final String EDIT_KEYS = "{key:'(',popup:')'},{key:'{',popup:'}'},{key:'[',popup:']'},';',"
        + "{key:'UNDO',display:'↶'},{key:'REDO',display:'↷'}";
    public static final String LEGACY_DEFAULT = "[[" + NAVIGATION_KEYS + "," + EDIT_KEYS + "]]";
    public static final String DEFAULT = "[[" + NAVIGATION_KEYS + "],[" + EDIT_KEYS + "]]";
    public static final int MAX_LAYOUT_LENGTH = 16384;
    private static final ExtraKeysConstants.ExtraKeyDisplayMap KEY_LABELS = compactLabels();

    private ExtraKeyboardLayouts() { }

    private static ExtraKeysConstants.ExtraKeyDisplayMap compactLabels() {
        ExtraKeysConstants.ExtraKeyDisplayMap labels = new ExtraKeysConstants.ExtraKeyDisplayMap();
        labels.putAll(ExtraKeysInfo.getCharDisplayMapForStyle("all"));
        labels.remove("ESC");
        labels.remove("CTRL");
        labels.remove("ALT");
        labels.put("SHIFT", "SHFT");
        labels.put("SPACE", "␣");
        labels.put("COPY", "Copy");
        labels.put("CUT", "Cut");
        labels.put("SAVE", "Save");
        labels.put("SELECT_ALL", "All");
        labels.put("UNDO", "↶");
        labels.put("REDO", "↷");
        return labels;
    }

    public static int layoutKeys(ExtraKeysView keys, ExtraKeysInfo info) {
        Context context = keys.getContext();
        float density = context.getResources().getDisplayMetrics().density;
        int columns = 0;
        for (ExtraKeyButton[] row : info.getMatrix()) columns = Math.max(columns, row.length);
        int width = Math.round((columns > 8 ? 32 : 40) * density), rowHeight = rowHeight(context);
        int height = rowHeight * info.getMatrix().length;
        keys.setMinimumKeyWidth(width);
        keys.setButtonTextAllCaps(false);
        keys.setButtonColors(ContextCompat.getColor(context, R.color.ide_keys_text),
            ContextCompat.getColor(context, R.color.ide_keys_active_text), Color.TRANSPARENT,
            ContextCompat.getColor(context, R.color.ide_keys_pressed));
        keys.reload(info, height);
        keys.cancelInteractions();
        return height;
    }

    public static int rowHeight(Context context) {
        return Math.round(36 * context.getResources().getDisplayMetrics().density);
    }

    public static final class Page {
        public final String name;
        public final ExtraKeysInfo keys;

        Page(String name, ExtraKeysInfo keys) {
            this.name = name;
            this.keys = keys;
        }
    }

    public static List<Page> pages(String text) throws JSONException {
        JSONArray array = layoutArray(text);
        if (array.length() == 0) return Collections.emptyList();
        JSONArray first = array.optJSONArray(0);
        if (first != null && first.optJSONArray(0) == null)
            return Collections.singletonList(new Page("", parse(text)));
        if (array.length() > 6) throw new JSONException("Use at most 6 pages");
        List<Page> pages = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONArray rows = array.optJSONArray(i);
            String name = "";
            if (rows == null) {
                JSONObject page = array.getJSONObject(i);
                Object label = page.opt("name");
                if (label != null && label != JSONObject.NULL) {
                    if (!(label instanceof String)) throw new JSONException("Expected a page name");
                    name = ((String) label).trim();
                    if (!name.isEmpty()) bounded(name, 32);
                }
                rows = page.getJSONArray("keys");
            }
            if (rows.length() == 0) throw new JSONException("Each page needs at least one row");
            pages.add(new Page(name, parse(rows.toString())));
        }
        return Collections.unmodifiableList(pages);
    }

    public static String codingLayout(Context context) {
        String controls = "[['ESC','TAB','HOME','END','UP','BKSP','DEL','PGUP','PGDN','!'],\n"
            + "['SHIFT','CTRL','ALT','LEFT','DOWN','RIGHT',{key:'SPACE',display:'␣'},'ENTER','^','&'],\n"
            + "[{key:'UNDO',display:'↶'},{key:'REDO',display:'↷'},'COPY','CUT','PASTE','SAVE','SELECT_ALL','*','%','$']]";
        String letters = "[['q','w','e','r','t','y','u','i','o','p'],\n"
            + "['a','s','d','f','g','h','j','k','l','BKSP'],\n"
            + "['SHIFT','z','x','c','v','b','n','m',{key:'SPACE',display:'␣'},'ENTER']]";
        String numbers = "[['1','2','3','4','5','6','7','8','9','0'],\n"
            + "[{key:'(',popup:')'},{key:'[',popup:']'},{key:'{',popup:'}'},{key:'<',popup:'>'},"
            + "{key:'=',popup:'!'},{key:'+',popup:'*'},{key:'-',popup:'/'},{key:'&',popup:'|'},"
            + "{key:'%',popup:'^'},{key:'_',popup:'~'}],\n"
            + "[{key:'.',popup:'?'},{key:',',popup:';'},{key:':',popup:'@'},';',{key:'\"',popup:\"'\"},"
            + "{key:'\\\\',popup:'`'},{key:'#',popup:'$'},{key:'SPACE',display:'␣'},'BKSP','ENTER']]";
        return "[\n" + namedPage(context, R.string.ide_keys_controls, controls) + ",\n"
            + namedPage(context, R.string.ide_keys_letters, letters) + ",\n"
            + namedPage(context, R.string.ide_keys_numbers, numbers) + "\n]";
    }

    private static String namedPage(Context context, int label, String rows) {
        return "{name:" + JSONObject.quote(context.getString(label)) + ", keys:" + rows + "}";
    }

    public static ExtraKeysInfo parse(String text) throws JSONException {
        JSONArray rows = layoutArray(text);
        if (rows.length() > 4) throw new JSONException("Use at most 4 rows");
        int total = 0;
        for (int r = 0; r < rows.length(); r++) {
            JSONArray row = rows.getJSONArray(r);
            if (row.length() == 0 || row.length() > 32 || (total += row.length()) > 64)
                throw new JSONException("Row " + (r+1) + ": use 1–32 keys, at most 64 in total");
            for (int k = 0; k < row.length(); k++) try { validateKey(row.get(k), false); }
            catch (JSONException error) { throw new JSONException("[" + (r+1) + "," + (k+1) + "] " + error.getMessage()); }
        }
        return new ExtraKeysInfo(text, KEY_LABELS, ExtraKeysConstants.CONTROL_CHARS_ALIASES);
    }

    private static JSONArray layoutArray(String text) throws JSONException {
        if (text == null || text.length() > MAX_LAYOUT_LENGTH) throw new JSONException("Layout exceeds 16384 characters");
        int depth = 0; char quote = 0; boolean escaped = false;
        for (char c : text.toCharArray()) {
            if (quote != 0) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == quote) quote = 0;
            } else if (c == '\'' || c == '"') quote = c;
            else if (c == '[' || c == '{') { if (++depth > 7) throw new JSONException("Layout nesting exceeds 7"); }
            else if (c == ']' || c == '}') depth--;
        }
        JSONTokener tokenizer = new JSONTokener(text);
        Object array = tokenizer.nextValue();
        if (!(array instanceof JSONArray) || tokenizer.nextClean() != 0) throw new JSONException("Expected a layout array");
        return (JSONArray) array;
    }

    private static void validateKey(Object value, boolean popup) throws JSONException {
        if (value instanceof String) { bounded((String)value, 128); return; }
        if (!(value instanceof JSONObject)) throw new JSONException("Expected key text or object");
        JSONObject object = (JSONObject)value;
        for (Iterator<String> it = object.keys(); it.hasNext();) {
            String field = it.next();
            if (!Arrays.asList("key","macro","display","popup").contains(field)) throw new JSONException("Unknown field: " + field);
            if (field.equals("popup")) {
                if (popup) throw new JSONException("Nested popup is unsupported");
                validateKey(object.get(field), true);
            } else {
                if (!(object.get(field) instanceof String)) throw new JSONException(field + " must be text");
                bounded(object.getString(field), field.equals("macro") ? 512 : field.equals("display") ? 32 : 128);
                if(field.equals("macro")){
                    String[] keys=object.getString(field).split(" ",-1);
                    if(keys.length>32)throw new JSONException("Macro exceeds 32 keys");
                    for(String key:keys)bounded(key,128);
                    if(Arrays.asList("CTRL","ALT","SHIFT","FN").contains(keys[keys.length-1]))throw new JSONException("Macro ends with a modifier");
                }
            }
        }
        if (object.has("key") == object.has("macro")) throw new JSONException("Specify either key or macro");
    }
    private static void bounded(String text, int limit) throws JSONException {
        if (text.isEmpty() || text.length() > limit) throw new JSONException("Text length must be 1–" + limit);
        for (int i=0;i<text.length();i++) if (Character.isISOControl(text.charAt(i))) throw new JSONException("Use named keys for control characters");
    }
    public static int modifier(String key) {
        switch(key){case "CTRL":return KeyEvent.META_CTRL_ON;case "ALT":return KeyEvent.META_ALT_ON;case "SHIFT":return KeyEvent.META_SHIFT_ON;default:return 0;}
    }
}
