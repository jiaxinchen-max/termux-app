package com.termux.ui.ide;

import java.io.*;
import org.json.*;

/** Selection and source receipt for asynchronous, non-mutating AST expansion. */
public final class IdeSelectionSnapshot {
    public final IdeDiagnosticsSnapshot sources;
    public final int start,end;
    public IdeSelectionSnapshot(IdeDiagnosticsSnapshot sources,int start,int end)throws IOException {
        this.sources=sources;this.start=start;this.end=end;
        if(start<0||end<start||end>sources.text.length()||split(start)||split(end))throw new IOException("Invalid editor selection");
    }
    public boolean matches(File file,IdeEditorSession session,int left,int right){return left==start&&right==end&&sources.matches(file,session);}
    public int[] expanded(JSONObject result)throws IOException {
        JSONObject range=result.optJSONObject("selection");if(range==null)throw new IOException("Missing expanded selection");
        long left=range.optLong("start",-1),right=range.optLong("end",-1);
        if(left<0||left>start||right<end||right>sources.text.length()||split((int)left)||split((int)right))throw new IOException("Invalid expanded selection");
        return new int[]{(int)left,(int)right};
    }
    private boolean split(int offset){String text=sources.text;return offset>0&&offset<text.length()&&Character.isHighSurrogate(text.charAt(offset-1))&&Character.isLowSurrogate(text.charAt(offset));}
}
