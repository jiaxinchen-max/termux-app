package com.termux.x11;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.util.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28,manifest=Config.NONE)
public class X11KeyboardInputConnectionTest {
    X11KeyboardInputConnection connection;Channel channel;
    @Before public void setup(){channel=new Channel();connection=new X11KeyboardInputConnection(new View(RuntimeEnvironment.getApplication()),channel);}
    @Test public void commitsExactUnicodeAndMarksManualInput(){assertTrue(connection.commitText("你好🙂",1));assertEquals("你好🙂",channel.text);assertEquals(1,channel.manual);assertNull(connection.getTextBeforeCursor(50,0));assertFalse(connection.setComposingText("ni",1));assertFalse(connection.deleteSurroundingText(1,0));assertFalse(connection.performEditorAction(EditorInfo.IME_ACTION_DONE));}
    @Test public void closeReleasesAcceptedHeldKeysInReverseOrder(){key(113,true);key(29,true);connection.closeConnection();assertEquals(Arrays.asList("113D","29D","29U","113U"),channel.events);connection.closeConnection();assertEquals(4,channel.events.size());assertFalse(connection.commitText("late",1));}
    @Test public void reconnectRejectsOldInputAndNeverReleasesIntoReplacementServer(){key(113,true);channel.current=false;assertFalse(connection.commitText("late",1));assertFalse(key(29,true));connection.closeConnection();assertEquals(Arrays.asList("113D"),channel.events);assertEquals("",channel.text);}
    @Test public void realPairsAndRepeatsDoNotCreateDuplicateReleases(){key(19,true);key(19,true);key(19,false);connection.closeConnection();assertEquals(Arrays.asList("19D","19D","19U"),channel.events);}
    boolean key(int code,boolean down){return connection.sendKeyEvent(new KeyEvent(down?0:1,code));}
    static class Channel implements X11KeyboardInputConnection.Channel{boolean current=true;int manual;String text="";List<String> events=new ArrayList<>();public boolean current(){return current;}public void manualInput(){manual++;}public void text(String t){text+=t;}public boolean key(int c,boolean d){events.add(c+(d?"D":"U"));return true;}}
}
