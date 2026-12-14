package com.termux.ui.activity;

import android.content.Context;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.io.File;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeAgentApprovalSummaryTest {
    private final Context context=RuntimeEnvironment.getApplication();
    private final File project=new File("/workspace/example");
    @Test public void fileApprovalsOnlyExposeOperationAndTarget()throws Exception {
        JSONObject input=new JSONObject().put("path","/workspace/example/src/Main.java").put("content","SOURCE_SECRET".repeat(20000)).put("oldText","OLD_SECRET").put("newText","NEW_SECRET");
        for(String tool:new String[]{"write","edit"}){
            String summary=IdeAgentApprovalSummary.describe(context,tool,input,project);
            assertTrue(summary,summary.endsWith("src/Main.java"));assertFalse(summary.contains("SECRET"));assertTrue(summary.length()<80);assertFalse(IdeAgentApprovalSummary.hasMoreCommand(tool,input));
        }
    }
    @Test public void scriptsAreSummarizedWhileTheExactCommandRemainsAvailable()throws Exception {
        String command="cat > src/Main.java <<'EOF'\n"+"CODE_BODY\n".repeat(1000)+"EOF";
        JSONObject input=new JSONObject().put("command",command);
        String summary=IdeAgentApprovalSummary.describe(context,"bash",input,project);
        assertTrue(summary.contains("src/Main.java"));assertFalse(summary.contains("CODE_BODY"));assertTrue(summary.length()<300);
        assertFalse(IdeAgentApprovalSummary.describe(context,"ui_terminal",input,project).contains(project.getPath()));
        assertTrue(IdeAgentApprovalSummary.hasMoreCommand("bash",input));assertEquals(command,IdeAgentApprovalSummary.commandText(input));
        String fallback=IdeAgentApprovalSummary.describe(context,"custom",new JSONObject().put("action","save").put("content","SECRET").put("text","SECRET"),project);assertFalse(fallback.contains("SECRET"));
    }
}
