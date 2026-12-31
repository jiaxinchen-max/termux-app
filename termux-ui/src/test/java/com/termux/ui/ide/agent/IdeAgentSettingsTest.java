package com.termux.ui.ide.agent;

import org.junit.Test;
import static org.junit.Assert.*;

public class IdeAgentSettingsTest {
    @Test public void guiPresetChangesOnlyExplicitlySelectedToolsAndReasoning()throws Exception {
        for(String format:IdeAgentSettings.REASONING_FORMATS){
            String level="reasoning_effort".equals(format)?"xhigh":"high";
            IdeAgentSettings source=new IdeAgentSettings("https://example.com/v1","a","fixture",4096)
                .withChoices(java.util.Arrays.asList("a","b"),IdeAgentSettings.TOOL_NAMES).withReasoning(level,format)
                .withMode("manual").withContext(65536,20000).withTimeouts(123,45).withThinkingTimeout(30).withConnection("same");
            IdeAgentSettings kept=source.withGuiTools(false),light=source.withGuiTools(true);
            assertEquals(level,kept.reasoningLevel);assertEquals(format,kept.reasoningFormat);
            assertEquals("reasoning_effort".equals(format)?"low":"off",light.reasoningLevel);
            for(IdeAgentSettings value:new IdeAgentSettings[]{kept,light}){
                assertEquals(java.util.Arrays.asList("ide_status","ide_run","ide_logs","ide_screenshot","ide_input"),value.tools);
                assertEquals(source.models,value.models);assertEquals(source.apiKey,value.apiKey);assertEquals(source.baseUrl,value.baseUrl);
                assertEquals(source.connectionId,value.connectionId);assertEquals(source.mode,value.mode);assertEquals(format,value.reasoningFormat);
                assertEquals(4096,value.maxTokens);assertEquals(123,value.taskTimeoutSeconds);assertEquals(45,value.apiTimeoutSeconds);
                assertEquals(30,value.thinkingTimeoutSeconds);assertEquals(65536,value.contextWindow);assertEquals(20000,value.contextTriggerTokens);
                assertEquals(value.reasoningLevel,value.wire().getString("reasoningLevel"));
            }
            assertEquals(level,source.reasoningLevel);assertEquals(IdeAgentSettings.TOOL_NAMES,source.tools);
        }
        IdeAgentSettings defaults=new IdeAgentSettings("https://example.com/v1","a","fixture",0).withGuiTools(true);
        assertEquals(0,defaults.maxTokens);assertEquals(0,defaults.taskTimeoutSeconds);assertEquals(0,defaults.apiTimeoutSeconds);assertEquals(0,defaults.thinkingTimeoutSeconds);
        assertTrue(IdeAgentSettings.unconfigured().tools.contains("ide_wait"));
    }
    @Test public void contextBudgetsSurviveModelModeToolAndConnectionCopies()throws Exception {
        IdeAgentSettings base=new IdeAgentSettings("https://example.com/v1","a","fixture",0);
        assertEquals(131072,base.contextWindow);assertEquals(-1,base.contextTriggerTokens);
        IdeAgentSettings saved=base.withContext(65536,16384).withChoices(java.util.Arrays.asList("a","b"),java.util.Collections.singletonList("read"))
            .withModel("b").withMode("plan").withTimeouts(0,0).withThinkingTimeout(0).withReasoning("off","reasoning_effort").withConnection("test");
        assertEquals(65536,saved.contextWindow);assertEquals(16384,saved.contextTriggerTokens);
        assertEquals(65536,saved.wire().getInt("contextWindow"));assertEquals(16384,saved.wire().getInt("contextTriggerTokens"));
        assertEquals(0,saved.maxTokens);assertEquals(0,saved.apiTimeoutSeconds);assertEquals(0,saved.taskTimeoutSeconds);
        assertEquals(0,saved.withContext(65536,0).contextTriggerTokens);
        assertThrows(IllegalArgumentException.class,()->base.withContext(4096,0));
        assertThrows(IllegalArgumentException.class,()->base.withContext(32768,32769));
        assertThrows(IllegalArgumentException.class,()->base.withContext(65536,-2));
    }
    @Test public void automaticCompressionMigratesOnlyLegacyDefaults()throws Exception {
        assertEquals(-1,IdeAgentSettings.unconfigured().contextTriggerTokens);
        assertEquals(-1,IdeAgentSettings.contextTrigger(new org.json.JSONObject()));
        assertEquals(-1,IdeAgentSettings.contextTrigger(new org.json.JSONObject().put("contextTriggerTokens",32768)));
        for(int value:new int[]{0,16384,100000})assertEquals(value,IdeAgentSettings.contextTrigger(new org.json.JSONObject().put("contextTriggerTokens",value)));
        assertEquals(32768,IdeAgentSettings.contextTrigger(new org.json.JSONObject().put("contextPolicyVersion",1).put("contextTriggerTokens",32768)));
        IdeAgentSettings automatic=new IdeAgentSettings("https://example.com/v1","a","fixture",0).withContext(1000000,-1).withMode("auto").withReasoning("default","reasoning_effort");
        assertEquals(1000000,automatic.wire().getInt("contextWindow"));assertEquals(-1,automatic.wire().getInt("contextTriggerTokens"));
        assertEquals(0,automatic.maxTokens);assertEquals(0,automatic.thinkingTimeoutSeconds);assertEquals(0,automatic.apiTimeoutSeconds);assertEquals(0,automatic.taskTimeoutSeconds);
    }
    @Test public void historicalDefaultsNeverGrantGuiInputAndExplicitChoicesArePreserved()throws Exception {
        for(int[] legacy:new int[][]{{1,9},{2,16},{3,17}}) {
            org.json.JSONObject json=new org.json.JSONObject().put("toolSchemaVersion",legacy[0]).put("tools",new org.json.JSONArray(IdeAgentSettings.TOOL_NAMES.subList(0,legacy[1])));
            assertFalse(IdeAgentSettings.toolChoices(json).contains("ide_input"));
        }
        for(java.util.List<String> selected:java.util.Arrays.asList(java.util.Collections.<String>emptyList(),java.util.Arrays.asList("read","ide_screenshot"),java.util.Arrays.asList("read","ide_input"))) {
            org.json.JSONObject json=new org.json.JSONObject().put("toolSchemaVersion",4).put("tools",new org.json.JSONArray(selected));
            assertEquals(selected,IdeAgentSettings.toolChoices(json));
        }
        assertTrue(IdeAgentSettings.toolChoices(new org.json.JSONObject()).contains("ide_input"));
    }
    @Test public void thinkingProtectionDefaultsAndCopiesSurviveConnectionChanges()throws Exception {
        IdeAgentSettings base=new IdeAgentSettings("https://example.com/v1","a","fixture",0);
        for(IdeAgentSettings defaults:new IdeAgentSettings[]{base,IdeAgentSettings.unconfigured()}){
            assertEquals(0,defaults.maxTokens);assertEquals(0,defaults.taskTimeoutSeconds);
            assertEquals(0,defaults.apiTimeoutSeconds);assertEquals(0,defaults.thinkingTimeoutSeconds);
            for(String field:new String[]{"maxTokens","taskTimeoutSeconds","apiTimeoutSeconds","thinkingTimeoutSeconds"})assertEquals(0,defaults.wire().getInt(field));
        }
        for(int limit:new int[]{0,120,2147483647}) {
            IdeAgentSettings next=base.withThinkingTimeout(limit).withChoices(java.util.Arrays.asList("a","b"),java.util.Collections.singletonList("read"))
                .withModel("b").withMode("plan").withReasoning("high","qwen").withTimeouts(3600,200).withConnection("connection");
            assertEquals(limit,next.thinkingTimeoutSeconds);assertEquals(limit,next.wire().getInt("thinkingTimeoutSeconds"));
            assertEquals(3600,next.taskTimeoutSeconds);assertEquals(200,next.apiTimeoutSeconds);assertEquals("fixture",next.apiKey);
            assertEquals("plan",next.mode);assertEquals("b",next.model);assertEquals(1,next.tools.size());
        }
        assertThrows(IllegalArgumentException.class,()->base.withThinkingTimeout(-1));
    }

    @Test public void timeoutDefaultsAndCopiesKeepUnlimitedOrExplicitBudgets()throws Exception {
        IdeAgentSettings base=new IdeAgentSettings("https://example.com/v1","a","fixture",0);
        assertEquals(0,base.taskTimeoutSeconds);assertEquals(0,base.apiTimeoutSeconds);
        IdeAgentSettings saved=base.withTimeouts(3600,120).withMode("auto").withReasoning("high","qwen").withChoices(java.util.Arrays.asList("a","b"),java.util.Collections.emptyList()).withModel("b");
        assertEquals(3600,saved.taskTimeoutSeconds);assertEquals(120,saved.apiTimeoutSeconds);
        assertEquals(3600,saved.wire().getInt("taskTimeoutSeconds"));assertEquals(120,saved.wire().getInt("apiTimeoutSeconds"));
        assertEquals(0,saved.withTimeouts(0,0).apiTimeoutSeconds);
        assertThrows(IllegalArgumentException.class,()->base.withTimeouts(-1,0));assertThrows(IllegalArgumentException.class,()->base.withTimeouts(0,-1));
    }
    @Test public void noServiceIsPreconfigured() {
        IdeAgentSettings settings = IdeAgentSettings.unconfigured();
        assertEquals("",settings.baseUrl);assertEquals("",settings.model);assertEquals("",settings.apiKey);
        assertFalse(settings.configured());
        assertTrue(new IdeAgentSettings("https://example.com/v1","user-model","user-key",8192).configured());
        assertFalse(new IdeAgentSettings("https://example.com/v1","user-model","",8192).configured());
    }
    @Test public void acceptsChatEndpointAndPreservesCustomModel() {
        IdeAgentSettings settings = new IdeAgentSettings("http://127.0.0.1:8032/v1/chat/completions/", "custom/model", "test", 8192);
        assertEquals("http://127.0.0.1:8032/v1",settings.baseUrl);
        assertEquals("custom/model",settings.model);
    }
    @Test public void selectionsAreImmutableAndAllowNoTools() {
        IdeAgentSettings settings=new IdeAgentSettings("https://example.com/v1","a","key",8192)
            .withChoices(java.util.Arrays.asList("b","a"," b "),java.util.Arrays.asList("read","read","ls"));
        assertEquals(java.util.Arrays.asList("a","b"),settings.models);
        assertEquals(java.util.Arrays.asList("read","ls"),settings.tools);
        assertEquals("b",settings.withModel("b").model);
        assertThrows(IllegalArgumentException.class,()->settings.withModel("unknown"));
        assertThrows(UnsupportedOperationException.class,()->settings.tools.add("bash"));
        assertThrows(IllegalArgumentException.class,()->settings.withChoices(settings.models,java.util.Arrays.asList("evil")));
        assertTrue(settings.withChoices(settings.models,java.util.Collections.emptyList()).tools.isEmpty());
        assertFalse(IdeAgentSettings.unconfigured().withChoices(java.util.Collections.emptyList(),java.util.Collections.emptyList()).configured());
    }
    @Test public void reasoningIsValidatedAndPreservedAcrossModelAndToolChanges() throws Exception {
        IdeAgentSettings base=new IdeAgentSettings("https://example.com/v1","a","key",8192).withChoices(java.util.Arrays.asList("a","b"),IdeAgentSettings.TOOL_NAMES);
        assertEquals("default",base.reasoningLevel);assertEquals("reasoning_effort",base.reasoningFormat);
        for(String format:IdeAgentSettings.REASONING_FORMATS)for(String level:IdeAgentSettings.reasoningLevels(format)){
            IdeAgentSettings selected=base.withReasoning(level,format).withModel("b").withChoices(base.models,java.util.Collections.emptyList());
            assertEquals(level,selected.reasoningLevel);assertEquals(format,selected.reasoningFormat);
            assertEquals(level,selected.wire().getString("reasoningLevel"));assertEquals(format,selected.wire().getString("reasoningFormat"));
            assertEquals("key",selected.apiKey);assertTrue(selected.tools.isEmpty());
        }
        assertThrows(IllegalArgumentException.class,()->base.withReasoning("extreme","reasoning_effort"));
        assertThrows(IllegalArgumentException.class,()->base.withReasoning("low","qwen"));
        assertThrows(IllegalArgumentException.class,()->base.withReasoning("high","unknown"));
        assertEquals("default",base.reasoningLevel);
    }
    @Test public void modesSurviveEveryConfigurationUpdate()throws Exception {
        IdeAgentSettings base=new IdeAgentSettings("https://example.com/v1","a","key",8192).withChoices(java.util.Arrays.asList("a","b"),IdeAgentSettings.TOOL_NAMES);
        assertEquals("manual",base.mode);
        for(String mode:IdeAgentSettings.MODES){IdeAgentSettings next=base.withMode(mode).withModel("b").withReasoning("high","reasoning_effort").withChoices(base.models,java.util.Collections.singletonList("read"));
            assertEquals(mode,next.mode);assertEquals(mode,next.wire().getString("mode"));assertEquals("key",next.apiKey);}
        assertThrows(IllegalArgumentException.class,()->base.withMode("unknown"));
    }
    @Test public void rejectsCredentialUrlsAndNegativeOutputs() {
        for(String value:new String[]{"file:///tmp/key","http://user:key@example.com/v1","https://example.com/v1?key=secret","https://example.com/v1#key"})
            assertThrows(IllegalArgumentException.class,()->new IdeAgentSettings(value,"model","test",8192));
        assertThrows(IllegalArgumentException.class,()->new IdeAgentSettings("http://localhost/v1","model","test",-1));
        assertEquals(5000000,new IdeAgentSettings("http://localhost/v1","model","test",5000000).maxTokens);
    }
    @Test public void serverDefaultAndExplicitLimitsMigrateWithoutReintroducingTheOldDefault()throws Exception {
        assertEquals(0,IdeAgentSettings.unconfigured().maxTokens);
        assertEquals(0,IdeAgentSettings.outputLimit(new org.json.JSONObject().put("maxTokens",8192)));
        assertEquals(12345,IdeAgentSettings.outputLimit(new org.json.JSONObject().put("maxTokens",12345)));
        assertEquals(8192,IdeAgentSettings.outputLimit(new org.json.JSONObject().put("maxTokens",8192).put("outputLimitVersion",1)));
        assertEquals(0,new IdeAgentSettings("http://localhost/v1","model","test",0).withMode("auto").withReasoning("high","qwen").maxTokens);
    }
}
