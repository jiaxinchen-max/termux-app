package com.termux.ui.ide.agent;

import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=26)
public class IdeAgentModelDiscoveryTest {
    @Test public void parsesOpenAiListWithoutEmptyDuplicateOrControlIds()throws Exception {
        assertEquals(Arrays.asList("vendor/chat-a","chat-b"),IdeAgentModelDiscovery.parse("{\"data\":[{\"id\":\"vendor/chat-a\"},{\"id\":\" chat-b \"},{\"id\":\"vendor/chat-a\"},{\"id\":\"\"},{\"id\":\"bad\\nmodel\"},{\"id\":12},{\"name\":\"ignored\"}]}"));
        assertTrue(IdeAgentModelDiscovery.parse("{\"data\":[]}").isEmpty());
        assertThrows(Exception.class,()->IdeAgentModelDiscovery.parse("{\"error\":{\"message\":\"not allowed\"}}"));
        assertThrows(Exception.class,()->IdeAgentModelDiscovery.parse("not JSON"));
    }
    @Test public void serviceUrlCanBeValidatedWithoutAModelAndLargeListsRemainBounded()throws Exception {
        assertEquals("http://127.0.0.1:8032/v1",IdeAgentSettings.normalizeBaseUrl("http://127.0.0.1:8032/v1/chat/completions/"));
        assertThrows(IllegalArgumentException.class,()->IdeAgentSettings.normalizeBaseUrl("http://user:secret@example.com/v1"));
        assertFalse(IdeAgentSettings.validModelId("bad\u0000model"));
        org.json.JSONArray values=new org.json.JSONArray();for(int i=0;i<=IdeAgentSettings.MAX_MODELS;i++)values.put(new org.json.JSONObject().put("id","model-"+i));
        assertThrows(Exception.class,()->IdeAgentModelDiscovery.parse(new org.json.JSONObject().put("data",values).toString()));
    }
}
