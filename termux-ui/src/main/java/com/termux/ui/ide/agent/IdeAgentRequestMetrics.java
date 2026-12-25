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
    private static Long number(JSONObject value,String name){
        Object raw=value.opt(name);if(!(raw instanceof Number))return null;
        double n=((Number)raw).doubleValue();return Double.isFinite(n)&&n>=0&&n<=9007199254740991L&&n==Math.floor(n)?((Number)raw).longValue():null;
    }
    private static String count(Long value){return value==null?"未返回":value.toString();}
    private static String time(Long value,String missing){return value==null?missing:value+" ms";}
    private static Long sum(Long a,Long b){return a==null||b==null||a>9007199254740991L-b?null:a+b;}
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
        detail="最近主请求 · 尝试 "+(recorded+1)+"\n输入 "+count(input)+"，输出 "+count(output)+" token；缓存读取 "+count(read)+"，写入 "+count(write)+
            (input!=null&&input>0&&read!=null?"；命中 "+String.format(Locale.ROOT,"%.1f%%",100.0*read/input):"；命中率未返回")+
            "\n首响应 "+time(first,"未产生有效输出")+"；首字 "+time(text,"未产生正文")+"；请求耗时 "+time(elapsed,"未返回")+
            (recorded>0?"\n含重试合计：输入 "+count(totalInput)+"，输出 "+count(totalOutput)+" token（仅累加实际返回值）":"");
        return true;
    }
}
