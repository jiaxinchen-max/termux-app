package com.termux.floatingime;

import android.text.InputType;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class InputSessionTest {
    private InputSession session;
    private Recording editor;
    @Before public void start(){session=new InputSession();editor=new Recording();session.attach(editor,info(InputType.TYPE_CLASS_TEXT));}
    @After public void end(){session.detach();}
    private EditorInfo info(int type){EditorInfo i=new EditorInfo();i.inputType=type;return i;}
    private void type(String text){for(int i=0;i<text.length();i++){String key=text.substring(i,i+1);session.press(key);session.release(key);}}
    @Test public void ordinaryEnglishIsCommittedExactlyOnce(){session.language(false);type("hello");assertEquals("hello",editor.getEditable().toString());assertEquals(0,editor.composing);}
    @Test public void pinyinStaysInsideKeyboardUntilCandidateChosen(){session.decoder(new FakeDecoder());type("nihao");assertEquals("nihao",session.preedit());assertEquals("",editor.getEditable().toString());assertEquals(0,editor.composing);session.choose(0);assertEquals("你好",editor.getEditable().toString());assertEquals("",session.preedit());}
    @Test public void rejectedSubmissionKeepsPreeditForRetry(){session.decoder(new FakeDecoder());type("nihao");editor.accept=false;session.choose(0);assertEquals("nihao",session.raw());assertEquals(R.string.fime_input_rejected,session.error());editor.accept=true;session.choose(0);assertEquals("你好",editor.getEditable().toString());assertEquals("",session.raw());assertEquals(0,session.error());}
    @Test public void modeSwitchDoesNotLoseUnparsedTail(){session.decoder(new FakeDecoder());type("nihaox");session.language(false);assertEquals("你好x",editor.getEditable().toString());}
    @Test public void candidateSelectionKeepsUnparsedTailPending(){session.decoder(new FakeDecoder());type("nihaox");session.choose(0);assertEquals("你好",editor.getEditable().toString());assertEquals("x",session.raw());}
    @Test public void partialCandidateDoesNotPrematurelyCommit(){session.decoder(new FakeDecoder());type("nihao");session.choose(1);assertEquals("你hao",session.preedit());assertEquals("",editor.getEditable().toString());session.choose(0);assertEquals("你好",editor.getEditable().toString());}
    @Test public void enterCommitsRawLettersBeforeEditorAction(){session.decoder(new FakeDecoder());EditorInfo i=info(InputType.TYPE_CLASS_TEXT);i.imeOptions=EditorInfo.IME_ACTION_SEARCH;session.attach(editor,i);type("nihao");session.press("ENTER");session.release("ENTER");assertEquals("nihao",editor.getEditable().toString());assertEquals(0,editor.action);session.press("ENTER");assertEquals(EditorInfo.IME_ACTION_SEARCH,editor.action);}
    @Test public void multilineEnterUsesActualKeyPair(){EditorInfo i=info(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);i.imeOptions=EditorInfo.IME_ACTION_DONE;session.attach(editor,i);session.press("ENTER");assertEquals(1,editor.events.size());session.release("ENTER");assertPair(editor.events,KeyEvent.KEYCODE_ENTER);assertEquals(0,editor.action);}
    @Test public void backspaceEditsPreeditBeforeHost(){type("abc");session.press("BACKSPACE");session.release("BACKSPACE");assertEquals("ab",session.raw());assertEquals("",editor.getEditable().toString());assertEquals(0,editor.deletions);}
    @Test public void unicodeBackspaceRemovesWholeSupplementaryCharacter(){session.language(false);editor.commitText("a😀",1);session.press("BACKSPACE");session.release("BACKSPACE");assertEquals("a",editor.getEditable().toString());}
    @Test public void deletingSelectionDoesNotRemoveExtraCharacter(){session.language(false);editor.commitText("abcd",1);editor.setSelection(1,3);session.press("BACKSPACE");session.release("BACKSPACE");assertEquals("ad",editor.getEditable().toString());}
    @Test public void passwordNeverRequestsSurroundingTextOrPinyin(){session.attach(editor,info(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD));assertFalse(session.chinese());assertFalse(session.language(true));type("pass");session.press("BACKSPACE");session.release("BACKSPACE");assertEquals(0,editor.reads);assertEquals(0,editor.composing);assertPair(editor.events,KeyEvent.KEYCODE_DEL);}
    @Test public void numericAndPhonePoliciesStartWithDirectInput(){for(int type:new int[]{InputType.TYPE_CLASS_NUMBER,InputType.TYPE_CLASS_PHONE,InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_VARIATION_PASSWORD}){session.attach(editor,info(type));assertFalse(session.chinese());assertFalse(session.policy().allowPinyin);}}
    @Test public void newEditorCannotReceiveOldCompositionOrKeyRelease(){type("private");session.press("CTRL");session.press("a");Recording next=new Recording();session.attach(next,info(InputType.TYPE_CLASS_TEXT));assertEquals("",session.raw());assertEquals(0,session.meta());assertEquals(0,next.events.size());assertEquals(KeyEvent.ACTION_UP,editor.events.get(editor.events.size()-1).getAction());assertEquals("",next.getEditable().toString());}
    @Test public void controlShortcutSendsKeysWithMetaAndReleasesOnCancel(){session.press("CTRL");session.press("a");session.releaseKeys();assertEquals(4,editor.events.size());assertEquals(KeyEvent.KEYCODE_CTRL_LEFT,editor.events.get(0).getKeyCode());assertEquals(KeyEvent.KEYCODE_A,editor.events.get(1).getKeyCode());assertTrue(editor.events.get(1).isCtrlPressed());assertEquals(KeyEvent.ACTION_UP,editor.events.get(2).getAction());assertEquals(KeyEvent.ACTION_UP,editor.events.get(3).getAction());assertEquals(0,session.meta());assertEquals("",editor.getEditable().toString());}
    @Test public void repeatedArrowUsesOnePressAndFinalRelease(){session.press("LEFT");session.press("LEFT");session.press("LEFT");session.release("LEFT");assertEquals(4,editor.events.size());assertEquals(2,editor.events.get(2).getRepeatCount());assertEquals(KeyEvent.ACTION_UP,editor.events.get(3).getAction());}
    @Test public void cursorKeysCommitCompositionBeforeSendingTargetKeyPairs(){
        String[] tokens={"HOME","END","LEFT","RIGHT"};
        int[] codes={KeyEvent.KEYCODE_MOVE_HOME,KeyEvent.KEYCODE_MOVE_END,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT};
        for(int i=0;i<tokens.length;i++) {
            editor=new Recording();session.attach(editor,info(InputType.TYPE_CLASS_TEXT));session.decoder(new FakeDecoder());type("nihao");
            session.press(tokens[i]);session.release(tokens[i]);
            assertEquals("你好",editor.getEditable().toString());assertEquals("",session.raw());assertPair(editor.events,codes[i]);
        }
    }
    @Test public void rejectedCompositionPreventsCursorMovement(){
        session.decoder(new FakeDecoder());type("nihao");editor.accept=false;
        session.press("HOME");session.release("HOME");
        assertTrue(editor.events.isEmpty());assertEquals("nihao",session.raw());assertEquals(R.string.fime_input_rejected,session.error());
    }
    @Test public void engineUnavailableStillAllowsLatinAndLiteralPinyin(){session.language(false);type("ok");session.language(true);type("nihao");session.press("ENTER");assertEquals("oknihao",editor.getEditable().toString());}
    @Test public void compositionLimitNeverSilentlyDropsInput(){for(int i=0;i<32;i++)type("a");type("b");assertEquals(32,session.raw().length());assertEquals(R.string.fime_composition_full,session.error());session.press("ENTER");assertEquals(32,editor.getEditable().length());}
    @Test public void escapeAndDetachCancelWithoutCommitting(){type("nihao");session.press("ESC");session.release("ESC");assertEquals("",session.raw());assertEquals("",editor.getEditable().toString());type("other");session.detach();assertEquals("",session.raw());assertEquals("",editor.getEditable().toString());}
    @Test public void noConnectionRejectsWithoutDiscardingComposition(){session.attach(null,info(InputType.TYPE_CLASS_TEXT));type("abc");session.press("ENTER");assertEquals("abc",session.raw());assertEquals(R.string.fime_input_rejected,session.error());}
    @Test public void modifierReleaseClearsItsMetaBitsOnTheUpEvent(){
        session.press("CTRL");session.press("a");session.release("a");session.press("CTRL");
        KeyEvent up=editor.events.get(editor.events.size()-1);
        assertEquals(KeyEvent.KEYCODE_CTRL_LEFT,up.getKeyCode());assertEquals(KeyEvent.ACTION_UP,up.getAction());
        assertFalse(up.isCtrlPressed());assertEquals(0,session.meta());
    }
    @Test public void heldKeyRepeatsFollowCurrentModifierState(){
        session.press("CTRL");session.press("LEFT");assertTrue(editor.events.get(1).isCtrlPressed());
        session.press("CTRL");session.press("LEFT");
        KeyEvent repeat=editor.events.get(editor.events.size()-1);
        assertEquals(1,repeat.getRepeatCount());assertFalse(repeat.isCtrlPressed());
        session.release("LEFT");assertFalse(editor.events.get(editor.events.size()-1).isCtrlPressed());
    }
    private static void assertPair(List<KeyEvent> events,int code){assertEquals(2,events.size());assertEquals(code,events.get(0).getKeyCode());assertEquals(KeyEvent.ACTION_DOWN,events.get(0).getAction());assertEquals(KeyEvent.ACTION_UP,events.get(1).getAction());assertEquals(events.get(0).getDownTime(),events.get(1).getDownTime());}

    static final class Recording extends BaseInputConnection {
        final List<KeyEvent> events=new ArrayList<>();boolean accept=true;int composing,action,reads,deletions;
        Recording(){super(new View(RuntimeEnvironment.getApplication()),true);}
        @Override public boolean commitText(CharSequence text,int cursor){return accept && super.commitText(text,cursor);}
        @Override public boolean setComposingText(CharSequence text,int cursor){composing++;return super.setComposingText(text,cursor);}
        @Override public boolean sendKeyEvent(KeyEvent event){events.add(new KeyEvent(event));return accept;}
        @Override public boolean performEditorAction(int action){this.action=action;return accept;}
        @Override public CharSequence getTextBeforeCursor(int n,int flags){reads++;return super.getTextBeforeCursor(n,flags);}
        @Override public CharSequence getSelectedText(int flags){reads++;return super.getSelectedText(flags);}
        @Override public boolean deleteSurroundingText(int before,int after){deletions++;return accept && super.deleteSurroundingText(before,after);}
    }
    static final class FakeDecoder implements PinyinDecoder {
        String raw="";boolean partial;
        public State search(String input){raw=input;partial=false;return state();}
        private State state(){boolean phrase=raw.startsWith("nihao");return new State(phrase?2:0,partial?1:0,phrase?2:0,phrase?5:0,partial?2:0,phrase?"你好":"");}
        public State choose(int index){partial=index==1;return state();}
        public String candidate(int index){return index==0?"你好":"你";}
        public void close(){ }
    }
}
