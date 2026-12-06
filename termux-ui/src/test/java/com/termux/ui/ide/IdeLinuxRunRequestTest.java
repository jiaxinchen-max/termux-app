package com.termux.ui.ide;

import android.content.Context;
import android.content.SharedPreferences;
import org.robolectric.RuntimeEnvironment;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.util.Properties;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeLinuxRunRequestTest {
    SharedPreferences preferences;
    @Before public void setup() {
        preferences=RuntimeEnvironment.getApplication().getSharedPreferences("linux-request-test",0);
        preferences.edit().clear().commit();
    }
    Properties running() {
        Properties state=new Properties();state.setProperty("state","running");state.setProperty("operation","linux");
        state.setProperty("linuxAction","run");state.setProperty("project","Example");state.setProperty("linuxRequest","first");return state;
    }
    @Test public void recreationBeforeReceiptCannotReplayTheCommand() throws Exception {
        IdeLinuxRunRequest first=new IdeLinuxRunRequest(preferences,"first");
        assertEquals(IdeLinuxRunRequest.Mode.NEW,first.mode(new Properties(),"Example"));assertTrue(first.claim());
        IdeLinuxRunRequest recreated=new IdeLinuxRunRequest(preferences,"first");
        assertFalse(recreated.claim());
        assertEquals(IdeLinuxRunRequest.Mode.FINISHED,recreated.mode(new Properties(),"Example"));
    }
    @Test public void ownedRunCanReattachWhileAnotherProjectCannot() throws Exception {
        IdeLinuxRunRequest receipt=new IdeLinuxRunRequest(preferences,"first");receipt.claim();
        assertEquals(IdeLinuxRunRequest.Mode.ATTACH,receipt.mode(running(),"Example"));
        assertNotEquals(IdeLinuxRunRequest.Mode.ATTACH,receipt.mode(running(),"Other"));
        assertEquals(IdeLinuxRunRequest.Mode.BUSY,new IdeLinuxRunRequest(preferences,"second").mode(running(),"Example"));
    }
    @Test public void terminalOrRecoveredRunNeverAutomaticallyRestarts() {
        Properties state=running();state.setProperty("state","interrupted");
        assertEquals(IdeLinuxRunRequest.Mode.FINISHED,new IdeLinuxRunRequest(preferences,"first").mode(state,"Example"));
    }
}
