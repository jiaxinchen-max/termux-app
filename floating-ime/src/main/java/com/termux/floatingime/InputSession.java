package com.termux.floatingime;

import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import java.util.Locale;

/** IME-owned preedit. No tentative Latin text is inserted into the host editor or Wine. */
final class InputSession {
    static final int MAX_PINYIN=32, PAGE_SIZE=8;
    private final KeyDispatcher keys=new KeyDispatcher();
    private InputConnection connection;
    private PinyinDecoder decoder;
    private PinyinDecoder.State state;
    private String raw="";
    private boolean chinese, preferChinese=true;
    private int page;
    private int error;
    private EditorPolicy policy=new EditorPolicy(null);
    private T9Composer t9=new T9Composer(new String[0]);
    private boolean nineKey,sending,uncertain;
    private String retryText="";
    private Runnable retryAccepted,changed=()->{};
    private String deferredKey;
    private boolean deferredReleased;
    private int generation;

    void attach(InputConnection connection,EditorInfo info) {
        reset(); this.connection=connection; keys.attach(connection); policy=new EditorPolicy(info);
        chinese=preferChinese && policy.allowPinyin;
    }
    void decoder(PinyinDecoder decoder) {
        this.decoder=decoder;
        String digits=t9.digits();t9=new T9Composer(decoder==null?new String[0]:decoder.spellings());
        for(char c:digits.toCharArray())t9.append(c);
        if(nineKey && !digits.isEmpty())raw=t9.pinyin();
        refresh();
    }
    void onChange(Runnable changed){this.changed=changed;}
    boolean nineKey(){return nineKey;}
    boolean layout(boolean value) {
        return layout(value,()->{});
    }
    boolean layout(boolean value,Runnable accepted) {
        if(pending())return false;
        return flushBest(()->{nineKey=value;accepted.run();});
    }
    java.util.List<String> spellings(){return t9.options();}
    String digits(){return t9.digits();}
    void spelling(int index){if(!pending()){t9.choose(index);raw=t9.pinyin();refresh();}}
    boolean sending(){return sending;}
    boolean uncertain(){return uncertain;}
    boolean pending(){return sending || !retryText.isEmpty();}
    void retryText() {
        if(sending || retryText.isEmpty())return;
        String text=retryText;Runnable accepted=retryAccepted;
        retryText="";retryAccepted=null;uncertain=false;
        commit(text,accepted);
    }
    void discardText(){if(!sending){retryText="";retryAccepted=null;deferredKey=null;uncertain=false;error=0;clearComposition();}}
    EditorPolicy policy() { return policy; }
    boolean chinese() { return chinese; }
    boolean shifted() { return keys.shifted(); }
    int meta() { return keys.meta(); }
    int error() { return error; }
    String raw() { return raw; }
    int page() { return page; }
    int count() { return state==null?0:state.count; }
    String preedit() {
        if(sending)return retryText;
        if(!retryText.isEmpty() && raw.isEmpty())return retryText;
        if(raw.isEmpty() && !t9.digits().isEmpty())return t9.digits();
        if(state==null || state.fixed<=0) return raw;
        int fixed=Math.min(state.fixed,state.best.length()), consumed=Math.min(raw.length(),state.consumed);
        return state.best.substring(0,fixed)+raw.substring(consumed);
    }
    String candidate(int local) {
        int index=page*PAGE_SIZE+local;
        if(decoder==null || state==null || index>=state.count || local<0) return "";
        String result=decoder.candidate(index);
        return index==0?result.substring(Math.min(state.fixed,result.length())):result;
    }
    void page(int delta) { page=Math.max(0,Math.min(Math.max(0,(count()-1)/PAGE_SIZE),page+delta)); }
    boolean language(boolean value) {
        return language(value,()->{});
    }
    boolean language(boolean value,Runnable accepted) {
        if(value && !policy.allowPinyin || pending())return false;
        return flushBest(()->{preferChinese=value;chinese=value;keys.releaseAll();error=0;accepted.run();});
    }
    void press(String key) {
        if(pending()) {if("ESC".equals(key))discardText();return;}
        error=0;
        if(key.startsWith("T9:") && chinese && nineKey && !keys.chord() && !keys.shifted()) {
            if(key.length()!=4 || !t9.append(key.charAt(3)))error=R.string.fime_composition_full;
            else {raw=t9.pinyin();refresh();}
            return;
        }
        int code=code(key);
        if("CTRL".equals(key)||"ALT".equals(key)||"SHIFT".equals(key)) {
            flushBest(()->{if(!keys.toggle(code))error=R.string.fime_input_rejected;});
            return;
        }
        if("BACKSPACE".equals(key) && !keys.chord()) {
            if(!t9.digits().isEmpty()) {t9.backspace();raw=t9.pinyin();refresh();}
            else if(!raw.isEmpty()) { raw=raw.substring(0,raw.length()-1); refresh(); }
            else delete();
            return;
        }
        if("ESC".equals(key) && (!raw.isEmpty() || !t9.digits().isEmpty())) { clearComposition(); return; }
        if("SPACE".equals(key) && !keys.chord() && (!raw.isEmpty() || !t9.digits().isEmpty())) { choose(0); return; }
        if("ENTER".equals(key) && !keys.chord()) {
            if(!t9.digits().isEmpty()){choose(0);return;}
            if(!raw.isEmpty()) { commit(preedit(),this::clearComposition); return; }
            if(policy.action!=0 && connection!=null) {
                try { if(connection.performEditorAction(policy.action)) return; }
                catch(RuntimeException ignored) { }
            }
        }
        if(key.codePointCount(0,key.length())==1 && !keys.chord()) {
            String text=keys.shifted()?key.toUpperCase(Locale.ROOT):key;
            if(chinese && !keys.shifted() && text.length()==1
                && ((text.charAt(0)>='a' && text.charAt(0)<='z') || text.equals("'"))) {
                if(raw.length()>=MAX_PINYIN) { error=R.string.fime_composition_full; return; }
                raw+=text; refresh(); return;
            }
            if(raw.isEmpty() && t9.digits().isEmpty())commit(text);
            else {
                String composition=composition();
                if(composition!=null)commit(composition+text,this::clearComposition);
            }
            return;
        }
        if("SPACE".equals(key) && !keys.chord()) { commit(" "); return; }
        deferredKey=key;deferredReleased=false;
        flushBest(()->{
            if(!keys.press(code))error=R.string.fime_input_rejected;
            if(deferredReleased)keys.release(code);
            deferredKey=null;
        });
    }
    void release(String key) {
        if(key.equals(deferredKey))deferredReleased=true;
        if(!"CTRL".equals(key)&&!"ALT".equals(key)&&!"SHIFT".equals(key)) keys.release(code(key));
    }
    void releaseKeys() { keys.releaseAll(); }
    void reset() {
        generation++;sending=false;uncertain=false;retryText="";retryAccepted=null;
        deferredKey=null;deferredReleased=false;
        keys.releaseAll();clearComposition();error=0;
    }
    void detach() { reset(); connection=null; keys.attach(null); }

    void choose(int local) {
        if(pending())return;
        if(!t9.digits().isEmpty() && !t9Covered()){error=R.string.fime_t9_disambiguate;return;}
        if(raw.isEmpty()) return;
        if(decoder==null || state==null || state.count==0) {
            if(!t9.digits().isEmpty()){error=R.string.fime_t9_disambiguate;return;}
            commit(preedit(),this::clearComposition);
            return;
        }
        int index=page*PAGE_SIZE+local;
        if(local<0 || index>=state.count) return;
        // Selecting the whole sentence needs no engine mutation before the host accepts it.
        if(index==0) {
            int decoded=state.decoded;
            String tail=raw.substring(Math.min(raw.length(),decoded));
            commit(state.best,()->acceptedTail(decoded,tail));
            return;
        }
        state=decoder.choose(index); page=0;
        if(state.syllables>0 && state.fixed>=state.syllables) {
            int decoded=state.decoded;
            String tail=raw.substring(Math.min(raw.length(),decoded));
            commit(state.best,()->acceptedTail(decoded,tail));
        }
    }
    private boolean flushBest() {
        return flushBest(()->{});
    }
    private boolean flushBest(Runnable accepted) {
        String text=composition();
        return text!=null && commit(text,()->{clearComposition();accepted.run();});
    }
    private String composition() {
        if(pending())return null;
        if(!t9.digits().isEmpty() && !t9Covered()){error=R.string.fime_t9_disambiguate;return null;}
        if(!t9.digits().isEmpty() && (state==null || state.count==0 || state.decoded<raw.length())) {
            error=R.string.fime_t9_disambiguate;return null;
        }
        if(raw.isEmpty()) return "";
        return state!=null && !state.best.isEmpty()
            ?state.best+raw.substring(Math.min(raw.length(),state.decoded)):preedit();
    }
    private boolean t9Covered(){return raw.replace("'","").length()==t9.digits().length();}
    private void acceptedTail(int decoded,String tail) {
        if(!t9.digits().isEmpty()){t9.consume(decoded);raw=t9.pinyin();}
        else raw=tail;
        refresh();
    }
    private boolean commit(String text) {
        return commit(text,()->{});
    }
    private boolean commit(String text,Runnable accepted) {
        if(pending())return false;
        if(text.isEmpty()){accepted.run();return true;}
        if(connection instanceof AsyncTextInput) {
            InputConnection target=connection;int epoch=generation;
            retryText=text;retryAccepted=accepted;sending=true;
            try {
                boolean queued=((AsyncTextInput)connection).submitText(text,result->{
                    if(generation!=epoch || connection!=target)return;
                    sending=false;
                    if(result==AsyncTextInput.Result.ACCEPTED) {
                        retryText="";retryAccepted=null;uncertain=false;error=0;accepted.run();
                    } else {
                        uncertain=result==AsyncTextInput.Result.UNKNOWN;
                        error=uncertain?R.string.fime_input_uncertain:R.string.fime_input_rejected;
                    }
                    changed.run();
                });
                if(!queued){sending=false;error=R.string.fime_input_rejected;}
            }catch(RuntimeException disconnected){sending=false;error=R.string.fime_input_rejected;}
            changed.run();
            return !pending() && error==0;
        }
        try { if(connection!=null && connection.commitText(text,1)) { error=0;accepted.run();return true; } }
        catch(RuntimeException disconnected) { }
        error=R.string.fime_input_rejected; return false;
    }
    private void delete() {
        if(connection==null) { error=R.string.fime_input_rejected; return; }
        try {
            if(!policy.password) {
                CharSequence selected=connection.getSelectedText(0);
                if(selected!=null && selected.length()>0) {
                    if(!connection.commitText("",1)) error=R.string.fime_input_rejected;
                    return;
                }
                CharSequence before=connection.getTextBeforeCursor(2,0);
                int length=before==null?0:before.length();
                int chars=length>=2 && Character.isSurrogatePair(before.charAt(length-2),before.charAt(length-1))?2:1;
                if(connection.deleteSurroundingText(chars,0)) return;
            }
            if(!keys.press(KeyEvent.KEYCODE_DEL)) error=R.string.fime_input_rejected;
        } catch(RuntimeException disconnected) { error=R.string.fime_input_rejected; }
    }
    private void clearComposition() { raw="";t9.clear();page=0;state=null;if(decoder!=null)decoder.search(""); }
    private void refresh() { page=0; state=decoder==null?null:decoder.search(raw); }
    static int code(String key) {
        switch(key) {
            case "CTRL": return KeyEvent.KEYCODE_CTRL_LEFT;
            case "ALT": return KeyEvent.KEYCODE_ALT_LEFT;
            case "SHIFT": return KeyEvent.KEYCODE_SHIFT_LEFT;
            case "BACKSPACE": return KeyEvent.KEYCODE_DEL;
            case "SPACE": return KeyEvent.KEYCODE_SPACE;
            case "ENTER": return KeyEvent.KEYCODE_ENTER;
            case "ESC": return KeyEvent.KEYCODE_ESCAPE;
            case "TAB": return KeyEvent.KEYCODE_TAB;
            case "LEFT": return KeyEvent.KEYCODE_DPAD_LEFT;
            case "RIGHT": return KeyEvent.KEYCODE_DPAD_RIGHT;
            case "UP": return KeyEvent.KEYCODE_DPAD_UP;
            case "DOWN": return KeyEvent.KEYCODE_DPAD_DOWN;
            case "HOME": return KeyEvent.KEYCODE_MOVE_HOME;
            case "END": return KeyEvent.KEYCODE_MOVE_END;
            case "PGUP": return KeyEvent.KEYCODE_PAGE_UP;
            case "PGDN": return KeyEvent.KEYCODE_PAGE_DOWN;
            case "INSERT": return KeyEvent.KEYCODE_INSERT;
            case "DELETE": return KeyEvent.KEYCODE_FORWARD_DEL;
        }
        if(key.matches("F([1-9]|1[0-2])")) return KeyEvent.KEYCODE_F1+Integer.parseInt(key.substring(1))-1;
        if(key.length()==1) {
            char c=Character.toLowerCase(key.charAt(0));
            if(c>='a' && c<='z') return KeyEvent.KEYCODE_A+c-'a';
            if(c>='0' && c<='9') return KeyEvent.KEYCODE_0+c-'0';
            switch(c) {
                case ',': return KeyEvent.KEYCODE_COMMA;
                case '.': return KeyEvent.KEYCODE_PERIOD;
                case '/': return KeyEvent.KEYCODE_SLASH;
                case '\\': return KeyEvent.KEYCODE_BACKSLASH;
                case ';': return KeyEvent.KEYCODE_SEMICOLON;
                case '\'': return KeyEvent.KEYCODE_APOSTROPHE;
                case '[': return KeyEvent.KEYCODE_LEFT_BRACKET;
                case ']': return KeyEvent.KEYCODE_RIGHT_BRACKET;
                case '-': return KeyEvent.KEYCODE_MINUS;
                case '=': return KeyEvent.KEYCODE_EQUALS;
                case '`': return KeyEvent.KEYCODE_GRAVE;
            }
        }
        return KeyEvent.KEYCODE_UNKNOWN;
    }
}
