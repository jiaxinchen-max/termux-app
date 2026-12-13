package com.termux.ui.ide.agent;

import com.termux.shared.markdown.MarkdownUtils;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Presentation-only adapter for exact pi tool results, preserving stored transcripts/model context. */
public final class IdeAgentToolOutput {
    private final String marker,text;
    public IdeAgentToolOutput(String tool,boolean error,String text){
        marker="\n"+(error?"工具失败":"工具 · "+tool)+"\n";this.text=text;
    }
    public String render(String transcript){
        if(text.isEmpty())return transcript;
        return transcript.replace(marker+text+"\n",marker+"\n"+MarkdownUtils.getMarkdownCodeForString(text,true)+"\n\n");
    }
    /** Read only the latest bounded SDK journal; no engine launch, credential access or disk writes. */
    public static List<IdeAgentToolOutput> history(File conversation){
        List<IdeAgentToolOutput> out=new ArrayList<>();if(conversation==null)return out;
        File[] journals=new File(conversation,"sdk").listFiles(f->f.isFile()&&f.getName().endsWith(".jsonl")&&f.length()<=32L*1024*1024);
        if(journals==null||journals.length==0)return out;
        Arrays.sort(journals,Comparator.comparingLong(File::lastModified).reversed());
        try(BufferedReader reader=new BufferedReader(new InputStreamReader(new FileInputStream(journals[0]),StandardCharsets.UTF_8))){
            for(String line;(line=reader.readLine())!=null;){
                try{
                    JSONObject entry=new JSONObject(line),message=entry.optJSONObject("message");
                    if(!"message".equals(entry.optString("type"))||message==null||!"toolResult".equals(message.optString("role")))continue;
                    JSONArray content=message.optJSONArray("content");StringBuilder text=new StringBuilder();
                    if(content!=null)for(int i=0;i<content.length();i++){JSONObject item=content.optJSONObject(i);if(item!=null&&"text".equals(item.optString("type"))){if(text.length()>0)text.append('\n');text.append(item.optString("text"));}}
                    if(text.length()>12000)text.setLength(12000);
                    out.add(new IdeAgentToolOutput(message.optString("toolName"),message.optBoolean("isError"),text.toString()));
                    if(out.size()>256)out.remove(0);
                }catch(org.json.JSONException malformed){/* Keep other complete journal entries usable. */}
            }
        }catch(IOException ignored){/* Original Markdown remains readable if an SDK journal is unavailable. */}
        return out;
    }
}
