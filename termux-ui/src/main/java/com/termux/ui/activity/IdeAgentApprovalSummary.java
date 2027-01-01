package com.termux.ui.activity;

import android.content.Context;
import com.termux.ui.R;
import org.json.JSONObject;
import java.io.File;

/** Approval prose describes the requested operation and its target. */
final class IdeAgentApprovalSummary {
    static String describe(Context context,String tool,JSONObject input,File project){
        JSONObject args=input==null?new JSONObject():input;
        if (tool.equals("ui_control") && args.optString("action").equals("runtime_apply"))
            return shortText(args.optString("confirmation"), 12000);
        if(tool.equals("write")||tool.equals("edit"))return context.getString(tool.equals("write")?R.string.ide_agent_approval_write:R.string.ide_agent_approval_edit)+"\n"+path(args.optString("path"),project);
        if(command(tool)){
            String value=commandText(args);int newline=value.indexOf('\n');
            String first=newline<0?value:value.substring(0,newline);
            return context.getString(R.string.ide_agent_approval_command)+"\n"+shortText(first,180)+"\n"+(tool.equals("ui_terminal")?context.getString(R.string.ide_agent_approval_terminal):context.getString(R.string.ide_agent_approval_directory,project.getPath()));
        }
        StringBuilder body=new StringBuilder();
        // Finite scalar metadata only. Unknown tools cannot accidentally expose entire files.
        String[] fields=tool.equals("ui_input")
            ?new String[]{"action","target_id","button","x","y","to_x","to_y","duration_ms","key","modifiers","text"}
            :new String[]{"action","path","target","module","task","scope","entity_id","resolution","refresh_rate","operation"};
        for(String key:fields){
            Object value=args.opt(key);
            if(tool.equals("ui_input")&&key.equals("modifiers")&&value instanceof org.json.JSONArray)
                value=shortText(value.toString(),160);
            if(value==null||value==JSONObject.NULL||value instanceof JSONObject||value instanceof org.json.JSONArray)continue;
            if(body.length()>0)body.append('\n');body.append(key).append(": ").append(key.equals("path")?path(String.valueOf(value),project):shortText(String.valueOf(value),tool.equals("ui_input")&&key.equals("text")?4096:160));
        }
        return body.length()==0?tool:body.toString();
    }
    static boolean command(String tool){return tool.equals("bash")||tool.equals("ui_terminal");}
    static String commandText(JSONObject args){return args==null?"":args.optString("command",args.optString("text")).trim();}
    static boolean hasMoreCommand(String tool,JSONObject input){String value=commandText(input);return command(tool)&&(value.contains("\n")||value.length()>180);}
    private static String path(String value,File project){String prefix=project.getPath()+File.separator;return value.startsWith(prefix)?value.substring(prefix.length()):value;}
    private static String shortText(String value,int limit){return value.length()<=limit?value:value.substring(0,limit)+"…";}
}
