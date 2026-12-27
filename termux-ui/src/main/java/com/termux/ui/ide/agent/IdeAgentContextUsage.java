package com.termux.ui.ide.agent;

import org.json.JSONObject;

/** Current local estimates are separate from the last provider request's usage. */
final class IdeAgentContextUsage {
    private IdeAgentContextUsage() { }
    private static String count(Long value){return value==null?"未返回":value.toString();}
    static String format(JSONObject value,String defaultWindowSource){
        boolean calibrated="calibrated".equals(value.optString("source"));
        Long total=IdeAgentRequestMetrics.number(value,"tokens"),local=IdeAgentRequestMetrics.number(value,"localTokens");
        StringBuilder text=new StringBuilder(calibrated?"校准预估输入 ":"本地预估输入 ").append(count(total)).append(" token（")
            .append(calibrated?"用量校准估算":"本地估算").append('）');
        JSONObject parts=value.optJSONObject("breakdown");
        Long summary=parts==null?null:IdeAgentRequestMetrics.number(parts,"summary"),
            rules=parts==null?null:IdeAgentRequestMetrics.number(parts,"rules"),
            recent=parts==null?null:IdeAgentRequestMetrics.number(parts,"recent"),
            fixed=parts==null?null:IdeAgentRequestMetrics.number(parts,"fixed");
        if(total!=null&&local!=null&&summary!=null&&rules!=null&&recent!=null&&fixed!=null&&
                summary+rules+recent+fixed==local&&(calibrated?total>=local:total.equals(local))){
            if(calibrated)text.append("\n本地预估输入 ").append(local).append(" token");
            text.append("\n本地预估分项（token）：摘要 ").append(summary).append("，规则与记忆（含环境） ").append(rules)
                .append("\n近期原文 ").append(recent).append("，系统与工具 ").append(fixed);
        }else text.append("\n本地预估分项未返回");
        String source=value.optString("windowSource",defaultWindowSource);
        return text.append("\n整理阈值 ").append(count(IdeAgentRequestMetrics.number(value,"trigger")))
            .append("，模型窗口 ").append(count(IdeAgentRequestMetrics.number(value,"window")))
            .append("，窗口来源：").append("detected".equals(source)?"模型接口":"cached".equals(source)?"已验证缓存":"连接设置").toString();
    }
}
