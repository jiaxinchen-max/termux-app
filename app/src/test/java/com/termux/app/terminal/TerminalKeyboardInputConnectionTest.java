package com.termux.app.terminal;
import android.view.*;
import android.view.inputmethod.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.util.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28,manifest=Config.NONE)
public class TerminalKeyboardInputConnectionTest {
    TerminalKeyboardInputConnection input;boolean current=true;String text;List<KeyEvent> events;
    @Before public void setup(){text="";events=new ArrayList<>();input=new TerminalKeyboardInputConnection(new BaseInputConnection(new View(RuntimeEnvironment.getApplication()),true){@Override public boolean commitText(CharSequence value,int cursor){text+=value;return true;}},()->current,event->{events.add(event);return true;});}
    @Test public void sendsUnicodeToBoundTerminalAndDoesNotExposeStreamAsEditor(){assertTrue(input.commitText("中文🙂\n",1));assertEquals("中文🙂\n",text);assertNull(input.getTextBeforeCursor(9,0));assertNull(input.getTextAfterCursor(9,0));assertNull(input.getSelectedText(0));assertFalse(input.deleteSurroundingText(1,0));assertFalse(input.setComposingText("ni",1));assertFalse(input.performEditorAction(6));}
    @Test public void pairedControlKeysKeepOriginalMetaState(){KeyEvent down=new KeyEvent(1,2,0,KeyEvent.KEYCODE_C,0,KeyEvent.META_CTRL_ON);KeyEvent up=KeyEvent.changeAction(down,1);assertTrue(input.sendKeyEvent(down));assertTrue(input.sendKeyEvent(up));assertSame(down,events.get(0));assertSame(up,events.get(1));}
    @Test public void switchedSessionRejectsEveryWriteAndKey(){current=false;assertFalse(input.commitText("wrong session",1));assertFalse(input.sendKeyEvent(new KeyEvent(0,29)));assertEquals("",text);assertTrue(events.isEmpty());}
    @Test public void closedConnectionNeverTargetsReusedView(){input.closeConnection();assertFalse(input.commitText("late",1));assertFalse(input.sendKeyEvent(new KeyEvent(0,29)));assertEquals("",text);assertTrue(events.isEmpty());}
}
