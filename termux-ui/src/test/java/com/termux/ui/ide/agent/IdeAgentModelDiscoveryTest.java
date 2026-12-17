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
    @Test public void parsesNativeModelsAndPrefersTheActuallyLoadedWindow()throws Exception {
        String body="{\"models\":[{\"type\":\"llm\",\"key\":\"qwen/qwen4-35b-a3b\",\"max_context_length\":1048576,\"loaded_instances\":[{\"id\":\"qwen/qwen4-35b-a3b\",\"config\":{\"context_length\":32768}}]},{\"type\":\"llm\",\"key\":\"other\",\"max_context_length\":262144},{\"type\":\"embedding\",\"key\":\"embeddings\",\"max_context_length\":8192}]}";
        assertEquals(Arrays.asList("qwen/qwen4-35b-a3b","other"),IdeAgentModelDiscovery.parse(body));
        assertEquals(32768,IdeAgentModelDiscovery.parseContextWindow(body,"qwen/qwen4-35b-a3b"));
        assertEquals(262144,IdeAgentModelDiscovery.parseContextWindow(body,"other"));
        assertEquals(0,IdeAgentModelDiscovery.parseContextWindow(body,"embeddings"));
        assertEquals(0,IdeAgentModelDiscovery.parseContextWindow(body,"qwen/qwen4"));
        assertEquals(1048576,IdeAgentModelDiscovery.parseContextWindow(body.replace("32768","1048576"),"qwen/qwen4-35b-a3b"));
    }
    @Test public void matchesInstancesAndVariantsAndNeverBorrowsAnotherModelWindow()throws Exception {
        String body="{\"models\":[{\"key\":\"chat\",\"variants\":[\"chat@q4\"],\"max_context_length\":1048576,\"loaded_instances\":[{\"id\":\"small\",\"config\":{\"context_length\":32768}},{\"id\":\"large\",\"config\":{\"context_length\":131072}}]},{\"key\":\"no-size\"}]}";
        assertEquals(131072,IdeAgentModelDiscovery.parseContextWindow(body,"large"));
        assertEquals(32768,IdeAgentModelDiscovery.parseContextWindow(body,"chat"));
        assertEquals(32768,IdeAgentModelDiscovery.parseContextWindow(body,"chat@q4"));
        assertEquals(0,IdeAgentModelDiscovery.parseContextWindow(body,"no-size"));
    }
    @Test public void validatesProviderCapacityFieldsAndAcceptsPlainIdLists()throws Exception {
        for(String field:Arrays.asList("context_length","context_window","max_context_length","loaded_context_length")){
            assertEquals(1048576,IdeAgentModelDiscovery.parseContextWindow("{\"data\":[{\"id\":\"chat\",\""+field+"\":1048576}]}","chat"));
            for(String value:Arrays.asList("null","-1","0","8191","2097153","1048576.5","\"1048576\"","true"))
                assertEquals(field+":"+value,0,IdeAgentModelDiscovery.parseContextWindow("{\"data\":[{\"id\":\"chat\",\""+field+"\":"+value+"}]}","chat"));
        }
        assertEquals(0,IdeAgentModelDiscovery.parseContextWindow("{\"data\":[{\"id\":\"chat\"}]}","chat"));
    }
    @Test public void fallsBackToSameServiceNativeDirectoryWithoutRedirectingOrRetryingAuth()throws Exception {
        List<String> urls=new ArrayList<>();
        int result=IdeAgentModelDiscovery.detectContextWindow("https://host.example/proxy/v1","chat",url->{
            urls.add(url);return url.endsWith("/api/v1/models")?"{\"models\":[{\"key\":\"chat\",\"max_context_length\":1048576}]}":"{\"data\":[{\"id\":\"chat\"}]}";
        });
        assertEquals(1048576,result);assertEquals(Arrays.asList("https://host.example/proxy/v1/models","https://host.example/proxy/api/v1/models"),urls);
        assertEquals(Collections.singletonList("https://host.example/proxy/api/v1/models"),IdeAgentModelDiscovery.modelUrls("https://host.example/proxy/api/v1"));
        assertEquals(Arrays.asList("https://v1/models","https://v1/api/v1/models"),IdeAgentModelDiscovery.modelUrls("https://v1"));
        urls.clear();assertEquals(32768,IdeAgentModelDiscovery.detectContextWindow("https://host.example/v1","chat",url->{urls.add(url);return "{\"data\":[{\"id\":\"chat\",\"context_window\":32768}]}";}));assertEquals(1,urls.size());
        for(int status:new int[]{401,403}){
            urls.clear();assertEquals(0,IdeAgentModelDiscovery.detectContextWindow("https://host.example/v1","chat",url->{urls.add(url);throw new IdeAgentModelDiscovery.HttpFailure(status,"rejected");}));assertEquals(1,urls.size());
        }
        assertEquals(0,IdeAgentModelDiscovery.detectContextWindow("https://host.example/v1","chat",url->{throw new java.io.IOException("offline");}));
        assertThrows(InterruptedException.class,()->IdeAgentModelDiscovery.detectContextWindow("https://host.example/v1","chat",url->{throw new InterruptedException();}));
    }
    @Test public void detectedCapacityOnlyChangesTheRuntimeCopyAndKeepsFallbackAndLimitPolicies()throws Exception {
        IdeAgentSettings original=new IdeAgentSettings("https://host.example/v1","chat","fake-key",0).withContext(131072,100000);
        IdeAgentSettings detected=original.withDetectedContextWindow(32768);
        assertEquals(32768,detected.contextWindow);assertEquals(32768,detected.contextTriggerTokens);
        assertEquals(131072,original.contextWindow);assertEquals(100000,original.contextTriggerTokens);
        assertSame(original,original.withDetectedContextWindow(0));
        for(int threshold:new int[]{-1,0})assertEquals(threshold,original.withContext(131072,threshold).withDetectedContextWindow(1048576).contextTriggerTokens);
        assertEquals(0,detected.maxTokens);assertEquals(0,detected.taskTimeoutSeconds);assertEquals(0,detected.apiTimeoutSeconds);assertEquals(0,detected.thinkingTimeoutSeconds);
        assertThrows(IllegalArgumentException.class,()->new IdeAgentSettings("https://host.example/v1","chat","fake-key",40000).withDetectedContextWindow(32768));
    }
}
