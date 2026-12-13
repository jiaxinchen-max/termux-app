package com.termux.ui.ide;

import android.content.Context;
import android.graphics.Color;
import android.view.KeyEvent;
import androidx.core.content.ContextCompat;
import com.termux.shared.termux.extrakeys.*;
import com.termux.ui.R;
import org.json.*;
import java.util.*;

/** Bounded editor layouts in the terminal's extra-keys format. No terminal or process dependency. */
public final class IdeEditorKeys {
    private static final String NAVIGATION_KEYS = "'TAB','SHIFT','CTRL','LEFT','DOWN','UP','RIGHT'";
    private static final String EDIT_KEYS = "{key:'(',popup:')'},{key:'{',popup:'}'},{key:'[',popup:']'},';',"
        + "{key:'UNDO',display:'↶'},{key:'REDO',display:'↷'}";
    static final String LEGACY_DEFAULT = "[[" + NAVIGATION_KEYS + "," + EDIT_KEYS + "]]";
    public static final String DEFAULT = "[[" + NAVIGATION_KEYS + "],[" + EDIT_KEYS + "]]";
    static final int MAX_LAYOUT_LENGTH = 16384;
    private static final Set<String> ACTIONS = new HashSet<>(Arrays.asList("UNDO","REDO","COPY","CUT","PASTE","SELECT_ALL","SAVE"));
    private static final Set<String> UNSUPPORTED = new HashSet<>(Arrays.asList("KEYBOARD","DRAWER","SCROLL","FN","TOGGLE_FULLSCREEN","VOLUME_UP","VOLUME_DOWN","SHELL","RUN","EXIT"));
    private IdeEditorKeys() { }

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

    static int rowHeight(Context context) {
        return Math.round(36 * context.getResources().getDisplayMetrics().density);
    }

    public static final class Page {
        final String name;
        final ExtraKeysInfo keys;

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

    static String codingLayout(Context context) {
        String controls = "[['ESC','TAB','HOME','UP','END','BKSP','DEL','PGUP','PGDN','?'],\n"
            + "['SHIFT','CTRL','ALT','LEFT','DOWN','RIGHT',{key:'SPACE',display:'␣'},'ENTER',')',']'],\n"
            + "[{key:'UNDO',display:'↶'},{key:'REDO',display:'↷'},'COPY','CUT','PASTE','SAVE','SELECT_ALL','}','>','!']]";
        String letters = "[['q','w','e','r','t','y','u','i','o','p'],\n"
            + "['a','s','d','f','g','h','j','k','l','BKSP'],\n"
            + "[{key:'SHIFT',display:'⇧'},'z','x','c','v','b','n','m',{key:'SPACE',display:'␣'},'ENTER']]";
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
        ExtraKeysInfo info = new ExtraKeysInfo(text, "all", ExtraKeysConstants.CONTROL_CHARS_ALIASES);
        for (ExtraKeyButton[] row : info.getMatrix()) for (ExtraKeyButton key : row) {
            validateButton(key); if (key.getPopup() != null) validateButton(key.getPopup());
        }
        return info;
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
            }
        }
        if (object.has("key") == object.has("macro")) throw new JSONException("Specify either key or macro");
    }
    private static void bounded(String text, int limit) throws JSONException {
        if (text.isEmpty() || text.length() > limit) throw new JSONException("Text length must be 1–" + limit);
        for (int i=0;i<text.length();i++) if (Character.isISOControl(text.charAt(i))) throw new JSONException("Use named keys for control characters");
    }
    public static void validateButton(ExtraKeyButton button) throws JSONException {
        String[] keys = button.isMacro() ? button.getKey().split(" ", -1) : new String[]{button.getKey()};
        if (keys.length > 32) throw new JSONException("Macro exceeds 32 keys");
        int meta = 0;
        for (String key : keys) {
            bounded(key, 128);
            if (UNSUPPORTED.contains(key)) throw new JSONException("Unsupported editor key: " + key);
            int modifier = modifier(key);
            if (modifier != 0) { meta |= modifier; continue; }
            if (meta != 0 && !ExtraKeysConstants.PRIMARY_KEY_CODES_FOR_STRINGS.containsKey(key)
                    && !ACTIONS.contains(key) && keyCode(key) == KeyEvent.KEYCODE_UNKNOWN)
                throw new JSONException("Unsupported key combination: " + key);
            meta = 0;
        }
        if (button.isMacro() && meta != 0) throw new JSONException("Macro ends with a modifier");
    }
    public static int modifier(String key) {
        switch (key) { case "CTRL": return KeyEvent.META_CTRL_ON; case "ALT": return KeyEvent.META_ALT_ON;
            case "SHIFT": return KeyEvent.META_SHIFT_ON; default: return 0; }
    }
    private static int keyCode(String text) {
        if (text.length() != 1) return KeyEvent.KEYCODE_UNKNOWN;
        char c=Character.toLowerCase(text.charAt(0));
        if (c>='a'&&c<='z') return KeyEvent.KEYCODE_A+c-'a';
        if (c>='0'&&c<='9') return KeyEvent.KEYCODE_0+c-'0';
        return KeyEvent.KEYCODE_UNKNOWN;
    }

    /** UI thread only. Runs through Sora's commands and key handling, preserving undo/selection semantics. */
    public static void perform(IdeCodeEditor editor, ExtraKeyButton button, int modifiers, Runnable save) {
        if (!editor.isLayoutReady()) return;
        try { validateButton(button); } catch (JSONException invalid) { return; }
        String[] keys = button.isMacro() ? button.getKey().split(" ") : new String[]{button.getKey()};
        editor.getText().beginBatchEdit();
        try {
            int meta = modifiers;
            for (String key : keys) {
                int modifier = modifier(key);
                if (modifier != 0) { meta |= modifier; continue; }
                execute(editor, key, meta, save); meta = 0;
            }
        } finally { editor.getText().endBatchEdit(); }
    }
    /** Native text target for Agent composition; Enter inserts a newline and never submits a request. */
    public static void perform(android.widget.EditText input, ExtraKeyButton button, int modifiers) {
        if(!input.isEnabled())return;
        try{validateButton(button);}catch(JSONException invalid){return;}
        android.view.inputmethod.InputConnection connection=input.onCreateInputConnection(new android.view.inputmethod.EditorInfo());
        if(connection==null)return;connection.beginBatchEdit();
        try{
            int meta=modifiers;
            for(String key:button.isMacro()?button.getKey().split(" "):new String[]{button.getKey()}){
                int modifier=modifier(key);if(modifier!=0){meta|=modifier;continue;}
                execute(input,connection,key,meta);meta=0;
            }
        }finally{connection.endBatchEdit();}
    }
    private static void execute(android.widget.EditText input,android.view.inputmethod.InputConnection connection,String key,int meta){
        boolean ctrl=(meta&KeyEvent.META_CTRL_ON)!=0,shift=(meta&KeyEvent.META_SHIFT_ON)!=0;
        if(ctrl&&(meta&KeyEvent.META_ALT_ON)==0)switch(key.toUpperCase(Locale.ROOT)){
            case "A":key="SELECT_ALL";break;case "C":key="COPY";break;case "X":key="CUT";break;case "V":key="PASTE";break;
            case "Z":key=shift?"REDO":"UNDO";break;case "Y":key="REDO";break;case "S":key="SAVE";break;
        }
        int action=0;
        switch(key){case "SELECT_ALL":action=android.R.id.selectAll;break;case "COPY":action=android.R.id.copy;break;case "CUT":action=android.R.id.cut;break;
            case "PASTE":action=android.R.id.paste;break;case "UNDO":action=android.R.id.undo;break;case "REDO":action=android.R.id.redo;break;case "SAVE":return;}
        if(action!=0){input.onTextContextMenuItem(action);return;}
        if((meta&(KeyEvent.META_CTRL_ON|KeyEvent.META_ALT_ON))==0){
            switch(key){case "SPACE":connection.commitText(" ",1);return;case "TAB":connection.commitText("\t",1);return;case "ENTER":connection.commitText("\n",1);return;}
            if(!ExtraKeysConstants.PRIMARY_KEY_CODES_FOR_STRINGS.containsKey(key)){connection.commitText(shift?key.toUpperCase(Locale.ROOT):key,1);return;}
        }
        Integer code=ExtraKeysConstants.PRIMARY_KEY_CODES_FOR_STRINGS.get(key);if(code==null)code=keyCode(key);if(code==KeyEvent.KEYCODE_UNKNOWN)return;
        long now=android.os.SystemClock.uptimeMillis();
        input.onKeyDown(code,new KeyEvent(now,now,KeyEvent.ACTION_DOWN,code,0,meta,android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_SOFT_KEYBOARD|KeyEvent.FLAG_KEEP_TOUCH_MODE));
        input.onKeyUp(code,new KeyEvent(now,now,KeyEvent.ACTION_UP,code,0,0,android.view.KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_SOFT_KEYBOARD|KeyEvent.FLAG_KEEP_TOUCH_MODE));
        connection.clearMetaKeyStates(meta);
    }
    private static void execute(IdeCodeEditor editor, String key, int meta, Runnable save) {
        boolean ctrl = (meta & KeyEvent.META_CTRL_ON) != 0;
        boolean shift = (meta & KeyEvent.META_SHIFT_ON) != 0;
        if (ctrl && (meta & KeyEvent.META_ALT_ON) == 0) {
            switch (key.toUpperCase(Locale.ROOT)) {
                case "A": key="SELECT_ALL"; break; case "C": key="COPY"; break;
                case "X": key="CUT"; break; case "V": key="PASTE"; break;
                case "Z": key=shift?"REDO":"UNDO"; break; case "Y": key="REDO"; break;
                case "S": key="SAVE"; break;
            }
        }
        if (key.equals("COPY")) { editor.copyText(); return; }
        if (key.equals("SELECT_ALL")) { editor.selectAll(); return; }
        Integer code = ExtraKeysConstants.PRIMARY_KEY_CODES_FOR_STRINGS.get(key);
        boolean navigation = Arrays.asList("LEFT","RIGHT","UP","DOWN","HOME","END","PGUP","PGDN","ESC").contains(key);
        if (!editor.isEditable() && !navigation) return;
        switch (key) {
            case "UNDO": if (editor.canUndo()) editor.undo(); return;
            case "REDO": if (editor.canRedo()) editor.redo(); return;
            case "CUT": editor.cutText(); return; case "PASTE": editor.pasteText(); return;
            case "SAVE": save.run(); return;
        }
        if (code == null && meta != 0) code = keyCode(key);
        if (code != null && code != KeyEvent.KEYCODE_UNKNOWN) {
            long now = android.os.SystemClock.uptimeMillis();
            // Sora tracks Shift/Alt through MetaKeyKeyListener, not only event flags.
            boolean shiftDown = (meta & KeyEvent.META_SHIFT_ON) != 0 && !editor.getKeyMetaStates().isShiftPressed();
            boolean altDown = (meta & KeyEvent.META_ALT_ON) != 0 && !editor.getKeyMetaStates().isAltPressed();
            if (shiftDown) editor.onKeyDown(KeyEvent.KEYCODE_SHIFT_LEFT,new KeyEvent(now,now,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SHIFT_LEFT,0,meta));
            if (altDown) editor.onKeyDown(KeyEvent.KEYCODE_ALT_LEFT,new KeyEvent(now,now,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ALT_LEFT,0,meta));
            try {
                editor.onKeyDown(code, new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta));
                editor.onKeyUp(code, new KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, 0));
            } finally {
                if (altDown) editor.onKeyUp(KeyEvent.KEYCODE_ALT_LEFT,new KeyEvent(now,now,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ALT_LEFT,0,0));
                if (shiftDown) editor.onKeyUp(KeyEvent.KEYCODE_SHIFT_LEFT,new KeyEvent(now,now,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_SHIFT_LEFT,0,0));
                editor.getKeyMetaStates().clearMetaStates((shiftDown?KeyEvent.META_SHIFT_ON:0)|(altDown?KeyEvent.META_ALT_ON:0));
            }
        } else if (meta == 0) editor.commitText(key, true);
    }
}
