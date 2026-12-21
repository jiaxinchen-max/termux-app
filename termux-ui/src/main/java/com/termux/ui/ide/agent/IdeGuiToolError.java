package com.termux.ui.ide.agent;

import java.io.IOException;
import org.json.JSONObject;

/** A definite pre-dispatch refusal, distinct from an uncertain bridge timeout. */
public final class IdeGuiToolError extends IOException {
    public final String code, recovery;
    public IdeGuiToolError(String code, String message, String recovery) {
        super(message); this.code=code; this.recovery=recovery;
    }
    public JSONObject rejected() throws org.json.JSONException {
        return new JSONObject().put("state","rejected").put("submitted",false).put("completed",false)
            .put("error_code",code).put("reason",getMessage()).put("recovery",recovery);
    }
    public static Throwable cause(Throwable error) {
        while ((error instanceof java.util.concurrent.ExecutionException || error instanceof java.util.concurrent.CompletionException)
                && error.getCause()!=null) error=error.getCause();
        return error;
    }
    public static JSONObject uncertain(Throwable error) throws org.json.JSONException {
        return new JSONObject().put("state","unknown").put("submitted",JSONObject.NULL).put("completed",false)
            .put("error_code","input_result_unknown").put("reason",String.valueOf(cause(error)))
            .put("recovery","动作可能已执行。先 ide_status / ide_logs 检查运行，再 ide_screenshot 只读观察；禁止直接重放输入。");
    }
}
