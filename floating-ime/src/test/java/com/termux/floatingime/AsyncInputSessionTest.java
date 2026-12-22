package com.termux.floatingime;

import android.text.InputType;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import java.io.File;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class AsyncInputSessionTest {
    private InputSession session;
    private Deferred editor;
    private NativePinyinDecoder decoder;
    @Before public void setup() throws Exception {
        session=new InputSession();editor=new Deferred();EditorInfo info=new EditorInfo();info.inputType=InputType.TYPE_CLASS_TEXT;
        session.attach(editor,info);decoder=new NativePinyinDecoder(new File(System.getProperty("floatingime.test.dictionary")));
        session.decoder(decoder);for(char c:"nihao".toCharArray())session.press(String.valueOf(c));
    }
    @After public void close(){session.detach();decoder.close();}
    @Test public void doesNotClearOrSubmitTwiceBeforeAcknowledgement(){
        session.choose(0);assertTrue(session.sending());assertEquals("nihao",session.raw());
        session.choose(0);session.press("SPACE");assertEquals(1,editor.count);assertFalse(session.layout(true));
        editor.complete(AsyncTextInput.Result.ACCEPTED);assertFalse(session.pending());assertEquals("",session.raw());
    }
    @Test public void rejectionKeepsPreeditAndExplicitRetryCommitsOriginalText(){
        session.choose(0);editor.complete(AsyncTextInput.Result.REJECTED);assertEquals("nihao",session.raw());
        assertTrue(session.pending());assertFalse(session.language(false));session.press("x");assertEquals("nihao",session.raw());
        session.retryText();assertEquals(2,editor.count);assertEquals("你好",editor.last);
        editor.complete(AsyncTextInput.Result.ACCEPTED);assertEquals("",session.raw());
    }
    @Test public void lostAcknowledgementNeverRetriesAutomatically(){
        session.choose(0);editor.complete(AsyncTextInput.Result.UNKNOWN);assertTrue(session.uncertain());
        session.choose(0);session.press("ENTER");assertEquals(1,editor.count);
        session.discardText();assertFalse(session.pending());assertEquals("",session.raw());assertEquals(1,editor.count);
    }
    @Test public void lateOldTargetAcknowledgementCannotMutateNewTarget(){
        session.choose(0);AsyncTextInput.Callback old=editor.callback;
        BaseInputConnection replacement=new BaseInputConnection(new View(RuntimeEnvironment.getApplication()),true);
        session.attach(replacement,new EditorInfo());session.language(false);session.press("x");
        old.completed(AsyncTextInput.Result.ACCEPTED);assertEquals("x",replacement.getEditable().toString());
        assertEquals("",session.raw());assertFalse(session.pending());
    }
    @Test public void unqueuedCommitRemainsRetryableAndDirectEnglishIsPreserved(){
        session.press("ESC");assertTrue(session.language(false));editor.queue=false;session.press("A");
        assertTrue(session.pending());assertFalse(session.sending());assertEquals("A",session.preedit());
        editor.queue=true;session.retryText();editor.complete(AsyncTextInput.Result.ACCEPTED);assertFalse(session.pending());
    }
    @Test public void punctuationIsCommittedWithTheCompositionWithoutLosingTheTrigger(){
        session.press(",");assertEquals("你好,",editor.last);assertEquals(1,editor.count);
        editor.complete(AsyncTextInput.Result.ACCEPTED);assertEquals("",session.raw());
    }
    @Test public void navigationReleasedBeforeAcknowledgementCannotLeaveAStuckKey(){
        session.press("TAB");session.release("TAB");assertTrue(editor.events.isEmpty());
        editor.complete(AsyncTextInput.Result.ACCEPTED);assertEquals(2,editor.events.size());
        assertEquals(android.view.KeyEvent.ACTION_DOWN,editor.events.get(0).getAction());
        assertEquals(android.view.KeyEvent.ACTION_UP,editor.events.get(1).getAction());
    }
    @Test public void compactCursorKeysWaitForCommitAndPreserveEarlyRelease(){
        String[] tokens={"HOME","END","LEFT","RIGHT"};
        int[] codes={android.view.KeyEvent.KEYCODE_MOVE_HOME,android.view.KeyEvent.KEYCODE_MOVE_END,android.view.KeyEvent.KEYCODE_DPAD_LEFT,android.view.KeyEvent.KEYCODE_DPAD_RIGHT};
        for(int i=0;i<tokens.length;i++) {
            if(i>0){session.attach(editor,new EditorInfo());for(char c:"nihao".toCharArray())session.press(String.valueOf(c));}
            editor.events.clear();session.press(tokens[i]);session.release(tokens[i]);
            assertTrue(editor.events.isEmpty());assertEquals("你好",editor.last);
            editor.complete(AsyncTextInput.Result.ACCEPTED);assertEquals(2,editor.events.size());
            assertEquals(codes[i],editor.events.get(0).getKeyCode());assertEquals(codes[i],editor.events.get(1).getKeyCode());
            assertEquals(android.view.KeyEvent.ACTION_DOWN,editor.events.get(0).getAction());
            assertEquals(android.view.KeyEvent.ACTION_UP,editor.events.get(1).getAction());
        }
    }
    @Test public void rejectedCursorCommitDoesNotSendNavigationUntilExplicitRetrySucceeds(){
        session.press("END");session.release("END");editor.complete(AsyncTextInput.Result.REJECTED);
        assertTrue(editor.events.isEmpty());assertEquals("nihao",session.raw());assertTrue(session.pending());
        session.retryText();editor.complete(AsyncTextInput.Result.ACCEPTED);
        assertEquals(2,editor.events.size());assertEquals(android.view.KeyEvent.KEYCODE_MOVE_END,editor.events.get(0).getKeyCode());
        assertEquals(android.view.KeyEvent.ACTION_UP,editor.events.get(1).getAction());
    }
    @Test public void languageSwitchFinishesOnAckWithoutSecondTap() {
        int[] applied={0};assertFalse(session.language(false,()->applied[0]++));
        assertTrue(session.chinese());assertEquals(0,applied[0]);
        editor.complete(AsyncTextInput.Result.ACCEPTED);
        assertFalse(session.chinese());assertEquals(1,applied[0]);assertEquals("",session.raw());
    }
    @Test public void layoutRejectionKeepsCompositionAndRetryCompletesSwitch() {
        assertFalse(session.layout(true));editor.complete(AsyncTextInput.Result.REJECTED);
        assertFalse(session.nineKey());assertEquals("nihao",session.raw());
        session.retryText();editor.complete(AsyncTextInput.Result.ACCEPTED);
        assertTrue(session.nineKey());assertEquals("",session.raw());
    }
    @Test public void detachedLayoutAckCannotSwitchTheReplacementSession() {
        session.layout(true);AsyncTextInput.Callback old=editor.callback;
        session.detach();session.attach(new BaseInputConnection(new View(RuntimeEnvironment.getApplication()),true),new EditorInfo());
        old.completed(AsyncTextInput.Result.ACCEPTED);assertFalse(session.nineKey());
    }
    static final class Deferred extends BaseInputConnection implements AsyncTextInput {
        Callback callback;int count;String last;boolean queue=true;
        final java.util.List<android.view.KeyEvent> events=new java.util.ArrayList<>();
        Deferred(){super(new View(RuntimeEnvironment.getApplication()),true);}
        public boolean submitText(String text,Callback callback){if(!queue)return false;this.callback=callback;last=text;count++;return true;}
        @Override public boolean sendKeyEvent(android.view.KeyEvent event){events.add(event);return true;}
        void complete(Result result){callback.completed(result);}
    }
}
