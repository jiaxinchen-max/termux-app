package com.termux.ui.ide.agent;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.util.*;

/** One atomic, Keystore-encrypted collection. Top-level active fields preserve v1 compatibility. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentConnections {
    public static final int MAX_CONNECTIONS=50;
    private static long revision;
    public static synchronized long revision(){return revision;}
    public static final class Entry {
        public final String id,name;
        public final IdeAgentSettings settings;
        Entry(String id,String name,IdeAgentSettings settings){this.id=id;this.name=name;this.settings=settings.withConnection(id);}
    }
    public final List<Entry> entries;
    public final String activeId;
    private IdeAgentConnections(List<Entry> entries,String activeId){this.entries=Collections.unmodifiableList(entries);this.activeId=activeId;}
    public Entry find(String id){for(Entry entry:entries)if(entry.id.equals(id))return entry;return null;}
    public IdeAgentSettings active(){Entry entry=find(activeId);return entry==null?IdeAgentSettings.unconfigured():entry.settings;}
    public static synchronized IdeAgentConnections load(Context context)throws Exception {
        AtomicFile file=IdeAgentSettings.file(context);
        if(!file.getBaseFile().exists())return new IdeAgentConnections(new ArrayList<>(),"");
        JSONObject json=new JSONObject(new String(file.readFully(),StandardCharsets.UTF_8));
        List<Entry> entries=new ArrayList<>();String id="";
        IdeAgentSettings active=IdeAgentSettings.decode(json);
        if(active.configured()){
            id=json.optString("connectionId","legacy");
            entries.add(new Entry(id,json.optString("connectionName",URI.create(active.baseUrl).getHost()),active));
        }
        JSONArray others=json.optJSONArray("connections");
        if(others!=null)for(int i=0;i<others.length();i++){
            JSONObject entry=others.getJSONObject(i);String key=entry.getString("connectionId");
            for(Entry existing:entries)if(existing.id.equals(key))throw new IOException("重复的模型连接 ID");
            entries.add(new Entry(key,entry.getString("connectionName"),IdeAgentSettings.decode(entry)));
            if(entries.size()>MAX_CONNECTIONS)throw new IOException("模型连接数量超限");
        }
        return new IdeAgentConnections(entries,id);
    }
    public static synchronized String put(Context context,String id,String name,IdeAgentSettings settings)throws Exception {
        name=name.trim();if(name.isEmpty()||name.length()>80||name.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("连接名称应为 1–80 个字符");
        if(!settings.configured())throw new IllegalArgumentException("请填写 API 地址、模型和密钥");
        IdeAgentConnections current=load(context);List<Entry> next=new ArrayList<>(current.entries);
        if(id==null){if(next.size()>=MAX_CONNECTIONS)throw new IllegalArgumentException("最多保存 "+MAX_CONNECTIONS+" 个连接");id=UUID.randomUUID().toString();}
        else if(current.find(id)==null)throw new IOException("模型连接已被删除");
        Entry entry=new Entry(id,name,settings);String active=current.activeId.isEmpty()?id:current.activeId;
        next.removeIf(e->e.id.equals(entry.id));next.add(entry);
        write(context,new IdeAgentConnections(next,active));
        if(active.equals(id))changed(context);return id;
    }
    public static synchronized void select(Context context,String id)throws Exception {
        IdeAgentConnections current=load(context);if(current.find(id)==null)throw new IOException("模型连接不存在");
        if(current.activeId.equals(id))return;
        write(context,new IdeAgentConnections(new ArrayList<>(current.entries),id));changed(context);
    }
    public static synchronized void remove(Context context,String id)throws Exception {
        IdeAgentConnections current=load(context);if(current.find(id)==null)throw new IOException("模型连接不存在");
        List<Entry> next=new ArrayList<>(current.entries);next.removeIf(e->e.id.equals(id));
        String active=current.activeId.equals(id)?(next.isEmpty()?"":next.get(0).id):current.activeId;
        write(context,new IdeAgentConnections(next,active));if(current.activeId.equals(id))changed(context);
    }
    static synchronized void saveActive(Context context,IdeAgentSettings value)throws Exception {
        IdeAgentConnections current=load(context);
        if(!value.connectionId.isEmpty()&&!value.connectionId.equals(current.activeId))throw new IOException("当前模型连接已切换，请重新打开模型选项");
        Entry active=current.find(current.activeId);String id=active==null?UUID.randomUUID().toString():active.id;
        List<Entry> next=new ArrayList<>(current.entries);next.removeIf(e->e.id.equals(id));
        if(value.configured())next.add(new Entry(id,active==null?URI.create(value.baseUrl).getHost():active.name,value));
        else if(!value.baseUrl.isEmpty()||!value.model.isEmpty()||!value.apiKey.isEmpty())throw new IllegalArgumentException("请填写 API 地址、模型和密钥");
        write(context,new IdeAgentConnections(next,value.configured()?id:(next.isEmpty()?"":next.get(0).id)));
    }
    private static void write(Context context,IdeAgentConnections value)throws Exception {
        JSONObject json=value.active().encode().put("connectionsVersion",1);JSONArray others=new JSONArray();
        for(Entry entry:value.entries){
            if(entry.id.equals(value.activeId))json.put("connectionId",entry.id).put("connectionName",entry.name);
            else others.put(entry.settings.encode().put("connectionId",entry.id).put("connectionName",entry.name));
        }
        json.put("connections",others);AtomicFile file=IdeAgentSettings.file(context);FileOutputStream output=null;
        try{output=file.startWrite();output.write(json.toString().getBytes(StandardCharsets.UTF_8));file.finishWrite(output);}catch(Exception error){file.failWrite(output);throw error;}
    }
    private static void changed(Context context){revision++;IdeAgentClient.connectionsChanged(context);}
}
