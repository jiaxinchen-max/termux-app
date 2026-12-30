package com.termux.ui.ide.agent;

import org.json.JSONObject;
import java.util.Locale;

/** Numeric, bounded per-request statistics. Missing provider fields never become zero. */
final class IdeAgentRequestMetrics {
    private String request="",detail="";
    private int recorded=-1;
    private Long totalInput=0L,totalOutput=0L;
    void begin(String id){if(!request.equals(id)){request=id;recorded=-1;totalInput=totalOutput=0L;}}
    String detail(){return detail;}
    static Long number(JSONObject value,String name){
        Object raw=value.opt(name);if(!(raw instanceof Number))return null;
        double n=((Number)raw).doubleValue();return Double.isFinite(n)&&n>=0&&n<=9007199254740991L&&n==Math.floor(n)?((Number)raw).longValue():null;
    }
    private static String count(Long value){return value==null?"未返回":value.toString();}
    private static String time(Long value,String missing){return value==null?missing:value+" ms";}
    private static Long sum(Long a,Long b){return a==null||b==null||a>9007199254740991L-b?null:a+b;}
    /** Export an allowlist, never arbitrary engine/provider payloads or message content. */
    static JSONObject diagnostic(JSONObject value) throws org.json.JSONException {
        String id=value.optString("request_id"),purpose=value.optString("purpose"),status=value.optString("status");
        if(!id.matches("[a-f0-9-]{36}")||!java.util.Arrays.asList("main","summary","subagent").contains(purpose)||
            !java.util.Arrays.asList("stop","toolUse","length","error","aborted","correcting").contains(status)||number(value,"attempt")==null)return null;
        JSONObject safe=new JSONObject().put("request_id",id).put("purpose",purpose).put("status",status);
        for(String key:new String[]{"attempt","first_response_ms","first_text_ms","first_thinking_ms","first_tool_ms","elapsed_ms",
                "input_tokens","output_tokens","cache_read_tokens","cache_write_tokens","reasoning_tokens","image_count"})
            safe.put(key,number(value,key)==null?JSONObject.NULL:number(value,key));
        String clientRequestId=value.optString("client_request_id"),completionId=value.optString("provider_completion_id");
        safe.put("client_request_id",clientRequestId.equals(id+"-"+number(value,"attempt"))?clientRequestId:JSONObject.NULL);
        safe.put("provider_completion_id",completionId.matches("chatcmpl-[A-Za-z0-9_-]{1,96}")?completionId:JSONObject.NULL);
        Long input=number(value,"input_tokens"),read=number(value,"cache_read_tokens"),write=number(value,"cache_write_tokens"),output=number(value,"output_tokens"),thinking=number(value,"reasoning_tokens");
        Long imageTokens=number(value,"image_tokens");
        safe.put("image_tokens",input!=null&&imageTokens!=null&&imageTokens<=input?imageTokens:JSONObject.NULL);
        if(input==null||read!=null&&read>input||write!=null&&write>input||read!=null&&write!=null&&read>input-write){
            read=null;safe.put("cache_read_tokens",JSONObject.NULL).put("cache_write_tokens",JSONObject.NULL);
        }
        safe.put("uncached_input_tokens",input!=null&&read!=null?input-read:JSONObject.NULL);
        if(output==null||thinking!=null&&thinking>output)safe.put("reasoning_tokens",JSONObject.NULL);
        JSONObject prefix=value.optJSONObject("request_prefix");
        if(prefix!=null&&java.util.Arrays.asList("initial","appended","identical","rewritten","truncated","unavailable").contains(prefix.optString("state"))){
            JSONObject filtered=new JSONObject().put("state",prefix.getString("state"));
            for(String key:new String[]{"message_count","previous_message_count","shared_messages","first_changed_message","previous_attempt"})
                filtered.put(key,number(prefix,key)==null?JSONObject.NULL:number(prefix,key));
            for(String key:new String[]{"fixed_fingerprint","messages_fingerprint"})
                if(prefix.optString(key).matches("[a-f0-9]{64}"))filtered.put(key,prefix.getString(key));
            if(prefix.opt("fixed_unchanged") instanceof Boolean)filtered.put("fixed_unchanged",prefix.getBoolean("fixed_unchanged"));
            if(prefix.optString("previous_request_id").matches("[a-f0-9-]{36}"))filtered.put("previous_request_id",prefix.getString("previous_request_id"));
            if(java.util.Arrays.asList("message_limit","unhashable").contains(prefix.optString("reason")))filtered.put("reason",prefix.getString("reason"));
            safe.put("request_prefix",filtered);
        }
        return safe;
    }
    boolean record(JSONObject value){
        Long attempt=number(value,"attempt");
        if(!"main".equals(value.optString("purpose"))||!request.equals(value.optString("request_id"))||attempt==null||attempt<=recorded||attempt>Integer.MAX_VALUE)return false;
        String status=value.optString("status");
        if(!java.util.Arrays.asList("stop","toolUse","length","error","aborted","correcting").contains(status))return false;
        if(attempt!=recorded+1L)totalInput=totalOutput=null;
        recorded=attempt.intValue();
        Long input=number(value,"input_tokens"),output=number(value,"output_tokens"),read=number(value,"cache_read_tokens"),write=number(value,"cache_write_tokens");
        if(input==null||read!=null&&read>input||write!=null&&write>input||read!=null&&write!=null&&read>input-write){read=write=null;}
        totalInput=sum(totalInput,input);totalOutput=sum(totalOutput,output);
        Long elapsed=number(value,"elapsed_ms"),first=number(value,"first_response_ms"),text=number(value,"first_text_ms");
        if(elapsed!=null){if(first!=null&&first>elapsed)first=null;if(text!=null&&text>elapsed)text=null;}
        detail="上次主请求实际输入 "+count(input)+"，输出 "+count(output)+" token（尝试 "+(recorded+1)+"）；缓存读取 "+count(read)+"，写入 "+count(write)+
            (input!=null&&input>0&&read!=null?"；命中 "+String.format(Locale.ROOT,"%.1f%%",100.0*read/input):"；命中率未返回")+
            "\n首响应 "+time(first,"未产生有效输出")+"；首字 "+time(text,"未产生正文")+"；请求耗时 "+time(elapsed,"未返回")+
            (recorded>0?"\n含重试合计：输入 "+count(totalInput)+"，输出 "+count(totalOutput)+" token（仅累加实际返回值）":"");
        return true;
    }
}
