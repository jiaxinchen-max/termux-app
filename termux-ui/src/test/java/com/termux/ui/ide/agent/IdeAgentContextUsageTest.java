package com.termux.ui.ide.agent;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class IdeAgentContextUsageTest {
    private JSONObject estimate()throws Exception {
        return new JSONObject().put("tokens",44298).put("localTokens",44298).put("source","estimated")
            .put("trigger",100000).put("window",131072).put("windowSource","cached")
            .put("breakdown",new JSONObject().put("summary",1225).put("rules",19488).put("recent",15884).put("fixed",7701));
    }
    @Test public void showsWholeInputAndFourLocalPartsWithoutCallingTheWholeInputASummary()throws Exception {
        String value=IdeAgentContextUsage.format(estimate(),"configured");
        assertTrue(value.startsWith("本地预估输入 44298 token"));assertTrue(value.contains("摘要 1225"));assertTrue(value.contains("规则与记忆（含环境） 19488"));
        assertTrue(value.contains("近期原文 15884"));assertTrue(value.contains("系统与工具 7701"));assertTrue(value.contains("已验证缓存"));assertFalse(value.contains("摘要 44298"));
    }
    @Test public void calibratedEstimateKeepsUncalibratedBreakdownAndPreservesRealZero()throws Exception {
        JSONObject event=estimate().put("tokens",50000).put("source","calibrated");
        String value=IdeAgentContextUsage.format(event,"configured");assertTrue(value.startsWith("校准预估输入 50000"));assertTrue(value.contains("本地预估输入 44298"));assertTrue(value.contains("摘要 1225"));
        event=estimate().put("tokens",0).put("localTokens",0).put("breakdown",new JSONObject().put("summary",0).put("rules",0).put("recent",0).put("fixed",0));
        value=IdeAgentContextUsage.format(event,"configured");assertTrue(value.contains("本地预估输入 0"));assertTrue(value.contains("摘要 0"));
    }
    @Test public void invalidCountsOrInconsistentPartsNeverBecomeValidZeroOrLeakPayload()throws Exception {
        for(Object bad:new Object[]{-1,1.5,"123",9007199254740992L,JSONObject.NULL}){
            JSONObject event=estimate();event.getJSONObject("breakdown").put("summary",bad).put("content","PRIVATE_CONTENT");
            String value=IdeAgentContextUsage.format(event,"configured");assertTrue(value.contains("分项未返回"));assertFalse(value.contains("摘要 0"));assertFalse(value.contains("PRIVATE_"));
            value=IdeAgentContextUsage.format(estimate().put("tokens",bad),"configured");assertTrue(value.contains("预估输入 未返回"));
        }
        JSONObject event=estimate();event.getJSONObject("breakdown").put("summary",1226);assertTrue(IdeAgentContextUsage.format(event,"configured").contains("分项未返回"));
        assertTrue(IdeAgentContextUsage.format(estimate().put("tokens",44000).put("source","calibrated"),"configured").contains("分项未返回"));
    }
    @Test public void missingMetricsRemainUnknownAndOnlyKnownWindowSourcesAreDisplayed()throws Exception {
        String value=IdeAgentContextUsage.format(new JSONObject().put("windowSource","PRIVATE_PROVIDER_DATA"),"configured");
        assertTrue(value.contains("预估输入 未返回"));assertTrue(value.contains("整理阈值 未返回"));assertTrue(value.contains("模型窗口 未返回"));assertFalse(value.contains("PRIVATE_"));
        JSONObject event=estimate();event.remove("windowSource");assertTrue(IdeAgentContextUsage.format(event,"detected").contains("模型接口"));
    }
}
