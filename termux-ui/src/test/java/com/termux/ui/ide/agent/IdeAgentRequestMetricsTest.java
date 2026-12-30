package com.termux.ui.ide.agent;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30,shadows=com.termux.ui.diagnostics.DiagnosticOs.class)
public class IdeAgentRequestMetricsTest {
    @org.junit.Rule public org.junit.rules.TemporaryFolder temporary=new org.junit.rules.TemporaryFolder();
    @org.junit.Before public void filesystem(){com.termux.ui.diagnostics.DiagnosticOs.configure();}
    private static final String ID="a83f7537-1afe-4d3a-9c87-dcf06d39b341";
    private static JSONObject metrics() throws Exception {
        return new JSONObject().put("request_id",ID).put("purpose","main").put("status","stop").put("attempt",0);
    }
    @Test public void exportContainsOnlyBoundedCountersAndPrivateFingerprints() throws Exception {
        String fingerprint=new String(new char[64]).replace('\0','a');
        JSONObject raw=metrics().put("input_tokens",100).put("cache_read_tokens",60).put("cache_write_tokens",10)
            .put("output_tokens",20).put("reasoning_tokens",15).put("first_thinking_ms",30).put("first_tool_ms",40)
            .put("messages","PRIVATE_CONTENT").put("authorization","PRIVATE_CREDENTIAL").put("image","PRIVATE_IMAGE")
            .put("provider","PRIVATE_ENDPOINT").put("path","PRIVATE_PROJECT").put("thinking","PRIVATE_REASONING")
            .put("request_prefix",new JSONObject().put("state","appended").put("shared_messages",3).put("message_count",5)
                .put("first_changed_message",JSONObject.NULL).put("fixed_fingerprint",fingerprint).put("fixed_unchanged",true)
                .put("previous_request_id",ID).put("previous_attempt",0).put("messages","PRIVATE_NESTED"));
        JSONObject safe=IdeAgentRequestMetrics.diagnostic(raw);
        assertNotNull(safe);assertFalse(safe.toString().contains("PRIVATE_"));assertEquals(40,safe.getLong("uncached_input_tokens"));
        assertEquals(15,safe.getLong("reasoning_tokens"));assertEquals(30,safe.getLong("first_thinking_ms"));assertEquals(40,safe.getLong("first_tool_ms"));
        JSONObject prefix=safe.getJSONObject("request_prefix");assertEquals(fingerprint,prefix.getString("fixed_fingerprint"));
        assertTrue(prefix.getBoolean("fixed_unchanged"));assertEquals(ID,prefix.getString("previous_request_id"));assertTrue(prefix.isNull("first_changed_message"));
        assertTrue(raw.has("messages"));
    }
    @Test public void malformedAndInconsistentCountsStayUnknown() throws Exception {
        for(Object bad:new Object[]{-1,1.5,"12",9007199254740992L,JSONObject.NULL}){
            JSONObject safe=IdeAgentRequestMetrics.diagnostic(metrics().put("input_tokens",100).put("output_tokens",20)
                .put("cache_read_tokens",bad).put("reasoning_tokens",bad).put("first_tool_ms",bad));
            assertTrue(safe.isNull("cache_read_tokens"));assertTrue(safe.isNull("uncached_input_tokens"));
            assertTrue(safe.isNull("reasoning_tokens"));assertTrue(safe.isNull("first_tool_ms"));
        }
        JSONObject safe=IdeAgentRequestMetrics.diagnostic(metrics().put("input_tokens",100).put("cache_read_tokens",90).put("cache_write_tokens",20)
            .put("output_tokens",20).put("reasoning_tokens",21).put("uncached_input_tokens",999));
        assertTrue(safe.isNull("cache_read_tokens"));assertTrue(safe.isNull("cache_write_tokens"));assertTrue(safe.isNull("uncached_input_tokens"));assertTrue(safe.isNull("reasoning_tokens"));
        safe=IdeAgentRequestMetrics.diagnostic(metrics().put("input_tokens",0).put("cache_read_tokens",0).put("output_tokens",0).put("reasoning_tokens",0));
        assertEquals(0,safe.getLong("uncached_input_tokens"));assertEquals(0,safe.getLong("reasoning_tokens"));
        safe=IdeAgentRequestMetrics.diagnostic(metrics().put("cache_read_tokens",0).put("reasoning_tokens",0));
        assertTrue(safe.isNull("uncached_input_tokens"));assertTrue(safe.isNull("reasoning_tokens"));
    }
    @Test public void correlationAndImageUsageAreValidatedBeforeExport() throws Exception {
        JSONObject raw=metrics().put("client_request_id",ID+"-0").put("provider_completion_id","chatcmpl-test")
            .put("image_count",2).put("input_tokens",120).put("image_tokens",0);
        JSONObject safe=IdeAgentRequestMetrics.diagnostic(raw);
        assertEquals(ID+"-0",safe.getString("client_request_id"));
        assertEquals("chatcmpl-test",safe.getString("provider_completion_id"));
        assertEquals(2,safe.getInt("image_count"));
        assertEquals(0,safe.getInt("image_tokens"));
        safe=IdeAgentRequestMetrics.diagnostic(raw.put("client_request_id",ID+"-1").put("provider_completion_id","chatcmpl-bad/path")
            .put("image_count","2").put("image_tokens",121));
        for(String key:new String[]{"client_request_id","provider_completion_id","image_count","image_tokens"})assertTrue(key,safe.isNull(key));
    }
    @Test public void invalidEnumsIdsAndFingerprintsCannotLeakProviderText() throws Exception {
        assertNull(IdeAgentRequestMetrics.diagnostic(metrics().put("request_id","PRIVATE_ID")));
        assertNull(IdeAgentRequestMetrics.diagnostic(metrics().put("purpose","PRIVATE_PURPOSE")));
        assertNull(IdeAgentRequestMetrics.diagnostic(metrics().put("status","PRIVATE_STATUS")));
        assertNull(IdeAgentRequestMetrics.diagnostic(metrics().put("attempt","0")));
        JSONObject safe=IdeAgentRequestMetrics.diagnostic(metrics().put("request_prefix",new JSONObject().put("state","unavailable")
            .put("reason","PRIVATE_REASON").put("fixed_fingerprint","PRIVATE_FINGERPRINT").put("previous_request_id","PRIVATE_ID")));
        assertFalse(safe.toString().contains("PRIVATE_"));
        safe=IdeAgentRequestMetrics.diagnostic(metrics().put("request_prefix",new JSONObject().put("state","PRIVATE_STATE")));
        assertFalse(safe.has("request_prefix"));
        for(String purpose:new String[]{"summary","subagent"})assertEquals(purpose,IdeAgentRequestMetrics.diagnostic(metrics().put("purpose",purpose)).getString("purpose"));
    }
    private static void event(IdeAgentClient client,JSONObject value) throws Exception {
        java.lang.reflect.Method method=IdeAgentClient.class.getDeclaredMethod("event",JSONObject.class);method.setAccessible(true);method.invoke(client,value);
    }
    @Test public void localViewAndLastProviderInputStaySeparateAndOldEventsCannotReplaceThem() throws Exception {
        android.content.Context context=org.robolectric.RuntimeEnvironment.getApplication();
        IdeAgentClient client=new IdeAgentClient(context,temporary.newFolder("usage-project"),true,
            new IdeAgentSettings("http://127.0.0.1:1/v1","fixture","fixture",0),temporary.newFolder("usage-state"));
        client.running=true;
        try {
            event(client,new JSONObject().put("type","context_usage").put("tokens",44298).put("source","estimated").put("localTokens",44298)
                .put("breakdown",new JSONObject().put("summary",1225).put("rules",19488).put("recent",15884).put("fixed",7701)));
            event(client,new JSONObject().put("type","request_state").put("phase","attempt").put("request_id",ID).put("attempt",0));
            event(client,metrics().put("type","request_metrics").put("input_tokens",21643).put("output_tokens",100));
            String value=client.contextInfo();assertTrue(value.contains("本地预估输入 44298"));assertTrue(value.contains("摘要 1225"));assertTrue(value.contains("上次主请求实际输入 21643"));
            for(String purpose:new String[]{"summary","subagent"})event(client,metrics().put("type","request_metrics").put("purpose",purpose).put("input_tokens",999));
            event(client,new JSONObject().put("type","context_usage").put("request_id","outdated").put("attempt",0).put("tokens",999));
            assertEquals(value,client.contextInfo());
            event(client,new JSONObject().put("type","context_usage").put("tokens",400).put("localTokens",400).put("source","estimated")
                .put("breakdown",new JSONObject().put("summary",0).put("rules",100).put("recent",200).put("fixed",100)));
            value=client.contextInfo();assertTrue(value.contains("本地预估输入 400"));assertTrue(value.contains("上次主请求实际输入 21643"));assertFalse(value.contains("近期原文 15884"));
        } finally {client.close();}
    }
    @Test public void summaryAndChildDiagnosticsReachExportLogWithoutOwningMainUi() throws Exception {
        android.content.Context context=org.robolectric.RuntimeEnvironment.getApplication();
        IdeAgentClient client=new IdeAgentClient(context,temporary.newFolder("project"),true,
            new IdeAgentSettings("http://127.0.0.1:1/v1","fixture","fixture",0),temporary.newFolder("state"));
        client.running=true;
        java.util.Set<String> ids=new java.util.HashSet<>();
        try {
            String main=java.util.UUID.randomUUID().toString();ids.add(main);
            event(client,new JSONObject().put("type","request_state").put("phase","attempt").put("request_id",main).put("attempt",0));
            event(client,metrics().put("type","request_metrics").put("request_id",main).put("input_tokens",100).put("output_tokens",10));
            String ui=client.contextInfo();
            for(String purpose:new String[]{"summary","subagent"}){
                String id=java.util.UUID.randomUUID().toString();ids.add(id);
                event(client,metrics().put("type","request_metrics").put("request_id",id).put("purpose",purpose)
                    .put("input_tokens",999).put("output_tokens",5).put("thinking","PRIVATE_THINKING").put("image","PRIVATE_IMAGE"));
                assertEquals(ui,client.contextInfo());
            }
            java.lang.reflect.Method flush=com.termux.ui.diagnostics.DiagnosticLog.class.getDeclaredMethod("flush");flush.setAccessible(true);flush.invoke(null);
            java.io.File file=new java.io.File(context.getFilesDir(),"front/diagnostics/operations.jsonl");
            java.util.Set<String> purposes=new java.util.HashSet<>();
            for(String line:java.nio.file.Files.readAllLines(file.toPath(),java.nio.charset.StandardCharsets.UTF_8)){
                JSONObject row=new JSONObject(line);if(!ids.remove(row.optString("operationId")))continue;
                assertEquals("agent_request",row.getString("operation"));assertFalse(row.toString().contains("PRIVATE_"));
                purposes.add(new JSONObject(row.getString("detail")).getString("purpose"));
            }
            assertTrue(ids.isEmpty());assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("main","summary","subagent")),purposes);
        } finally {client.close();}
    }
}
