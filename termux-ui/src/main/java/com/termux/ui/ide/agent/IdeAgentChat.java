package com.termux.ui.ide.agent;

import org.json.JSONArray;
import org.json.JSONObject;
import org.apache.commons.compress.utils.BoundedInputStream;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Small display adapter for pi's typed messages. It never rewrites model or transcript storage. */
public final class IdeAgentChat {
    public static final String USER="user",ASSISTANT="assistant",THINKING="thinking",TOOL="tool",SYSTEM="system";
    public static final int LIMIT=160000,MAX_MESSAGES=200;
    private IdeAgentChat(){}
    public static String responseNotice(String reason){return "length".equals(reason)?"模型达到输出长度上限，本轮未完成。若没有正文，请降低或关闭思考，或提高输出上限。":"模型结束了响应，但未返回正文。请检查模型的思考设置及服务端输出。";}
    public static final class Message {
        public final String id,role,title,text;public final boolean error,streaming;public final List<String> images;
        public Message(String id,String role,String title,String text,boolean error){this(id,role,title,text,error,false);}
        public Message(String id,String role,String title,String text,boolean error,boolean streaming){this(id,role,title,text,error,streaming,Collections.emptyList());}
        public Message(String id,String role,String title,String text,boolean error,boolean streaming,List<String> images){this.images=Collections.unmodifiableList(new ArrayList<>(images));this.id=id;this.role=role;this.title=title;this.text=text;this.error=error;this.streaming=streaming;}
    }
    /** Captured before a new prompt can append to the journal, preventing history/live duplication. */
    public static final class Source {
        public final File project,conversation;
        private final File journal;private final long length;private final String fallback,pending;
        public Source(File conversation,String fallback,String pending){this(conversation,fallback,pending,null);}
        public Source(File conversation,String fallback,String pending,File project){
            this.conversation=conversation;this.project=project;
            File[] files=conversation==null?null:new File(conversation,"sdk").listFiles(f->f.isFile()&&f.getName().endsWith(".jsonl"));
            if(files!=null)Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());
            journal=files==null||files.length==0||files[0].length()>32L*1024*1024?null:files[0];
            length=journal==null?0:journal.length();this.fallback=fallback;this.pending=pending;
        }
        public List<Message> read(){
            LinkedHashMap<String,JSONObject> entries=new LinkedHashMap<>();String leaf=null;
            if(journal!=null)try(FileInputStream input=new FileInputStream(journal);BufferedReader reader=new BufferedReader(new InputStreamReader(new BoundedInputStream(input,length),StandardCharsets.UTF_8))){
                for(String line;!Thread.currentThread().isInterrupted()&&(line=reader.readLine())!=null;)try{
                    JSONObject entry=new JSONObject(line);String id=entry.optString("id");if(!id.isEmpty()){entries.put(id,entry);leaf=id;}
                }catch(org.json.JSONException incomplete){/* An interrupted journal can end with an incomplete line. */}
            }catch(IOException unavailable){/* Keep the human-readable transcript available. */}
            List<Message> out=new ArrayList<>();Set<String> seen=new HashSet<>();int total=0;
            while(leaf!=null&&!leaf.isEmpty()&&seen.add(leaf)&&out.size()<MAX_MESSAGES&&total<LIMIT){
                JSONObject entry=entries.get(leaf);if(entry==null)break;JSONObject message=entry.optJSONObject("message");
                if("message".equals(entry.optString("type"))&&message!=null){
                    String role=message.optString("role"),text=content(message.opt("content"));
                    List<String> images=Collections.emptyList();try{if(!ASSISTANT.equals(role))images=IdeAgentImages.save(conversation,message.optJSONArray("content"));}catch(IOException unavailable){/* Original SDK image blocks remain recoverable. */}
                    if(USER.equals(role)){IdeAgentAttachments.Message attached=IdeAgentAttachments.restore(conversation,text);if(attached!=null){text=attached.display;images=attached.previews;}}
                    if(ASSISTANT.equals(role)&&"length".equals(message.optString("stopReason")))out.add(new Message("sdk:"+leaf+":notice",SYSTEM,"错误",responseNotice("length"),true));
                    if(ASSISTANT.equals(role)&&text.isEmpty()&&"error".equals(message.optString("stopReason"))){role=SYSTEM;text=message.optString("errorMessage");}
                    if(ASSISTANT.equals(role)&&message.optJSONArray("content")!=null){
                        JSONArray blocks=message.optJSONArray("content");for(int i=blocks.length()-1;i>=0;i--){JSONObject block=blocks.optJSONObject(i);if(block==null)continue;
                            String kind=block.optString("type"),value="thinking".equals(kind)?block.optString("thinking"):"text".equals(kind)?block.optString("text"):"";
                            // SDK content chunks are transport details. Keep adjacent text of
                            // one channel together, but never cross thinking/tool/image boundaries.
                            if("text".equals(kind)||"thinking".equals(kind)){
                                int first=i;
                                while(first>0){JSONObject previous=blocks.optJSONObject(first-1);if(previous==null||!kind.equals(previous.optString("type")))break;first--;}
                                StringBuilder joined=new StringBuilder();for(int j=first;j<=i;j++)joined.append(blocks.optJSONObject(j).optString("thinking".equals(kind)?"thinking":"text"));
                                value=joined.toString();i=first;
                            }
                            if(kind.equals("image"))try{List<String> preview=IdeAgentImages.save(conversation,new JSONArray().put(block));if(!preview.isEmpty())out.add(new Message("sdk:"+leaf+":"+i,ASSISTANT,"Agent","",false,false,preview));}catch(IOException unavailable){/* Recoverable derived preview. */}
                            if(!value.isEmpty()){out.add(new Message("sdk:"+leaf+":"+i,"thinking".equals(kind)?THINKING:ASSISTANT,"thinking".equals(kind)?"思考":"Agent",value,false));total+=value.length();}
                        }
                    }else if((!text.isEmpty()||!images.isEmpty())&&(USER.equals(role)||ASSISTANT.equals(role)||SYSTEM.equals(role)||"toolResult".equals(role))){
                        boolean tool="toolResult".equals(role);if(tool&&text.length()>12000)text=text.substring(0,12000);
                        out.add(new Message("sdk:"+leaf,tool?TOOL:role,SYSTEM.equals(role)?"错误":message.optString("toolName"),text,SYSTEM.equals(role)||message.optBoolean("isError"),false,images));total+=text.length();
                    }
                }
                leaf=entry.isNull("parentId")?null:entry.optString("parentId");
            }
            Collections.reverse(out);
            if(out.isEmpty()&&!fallback.isEmpty())out.add(new Message("legacy",ASSISTANT,"",fallback,false));
            if(pending!=null&&!pending.isEmpty()){
                String last="";for(int i=out.size()-1;i>=0;i--)if(USER.equals(out.get(i).role)){last=out.get(i).text;break;}
                if(!last.equals(pending))out.add(new Message("pending",USER,"",pending,false));
            }
            return out;
        }
        private static String content(Object value){
            if(value instanceof String)return (String)value;
            StringBuilder text=new StringBuilder();if(value instanceof JSONArray){JSONArray blocks=(JSONArray)value;
                for(int i=0;i<blocks.length();i++){JSONObject block=blocks.optJSONObject(i);if(block!=null&&"text".equals(block.optString("type"))){if(text.length()>0)text.append('\n');text.append(block.optString("text"));}}
            }return text.toString();
        }
    }
    private static final class Mutable {
        final String id=UUID.randomUUID().toString(),role,title;final boolean error;final StringBuilder text;String activity="";boolean streaming;List<String> images=Collections.emptyList();
        Mutable(String role,String title,String text,boolean error){this.role=role;this.title=title;this.text=new StringBuilder(text);this.error=error;}
    }
    public static final class Buffer {
        private final List<Mutable> messages=new ArrayList<>();private int length;
        public void append(String label,String text){
            finish();
            String role=label.startsWith("你")?USER:"Agent".equals(label)?ASSISTANT:label.startsWith("工具")?TOOL:SYSTEM;
            messages.add(new Mutable(role,label,text,"工具失败".equals(label)||"错误".equals(label)));length+=text.length();trim();
        }
        public void attachImages(List<String> images){if(!messages.isEmpty())messages.get(messages.size()-1).images=new ArrayList<>(images);}
        public void delta(String text){
            channel(ASSISTANT,"Agent",text);
        }
        public void thinking(String text){channel(THINKING,"思考",text);}
        private void channel(String role,String title,String value){
            if(messages.isEmpty()||!role.equals(messages.get(messages.size()-1).role)){finish();messages.add(new Mutable(role,title,"",false));}
            Mutable last=messages.get(messages.size()-1);last.streaming=true;last.text.append(value);length+=value.length();trim();
        }
        public void finish(){for(Mutable row:messages)row.streaming=false;}
        public void activity(String value){
            if(!messages.isEmpty()&&THINKING.equals(messages.get(messages.size()-1).role))return;
            if(messages.isEmpty()||!ASSISTANT.equals(messages.get(messages.size()-1).role))messages.add(new Mutable(ASSISTANT,"Agent","",false));
            Mutable last=messages.get(messages.size()-1);if(last.text.length()==0)last.activity=value;
        }
        private void trim(){while(messages.size()>MAX_MESSAGES||length>LIMIT){Mutable first=messages.get(0);int excess=length-LIMIT;
            if(messages.size()==1&&excess>0){first.text.delete(0,excess);length-=excess;break;}
            length-=first.text.length();messages.remove(0);
        }}
        public List<Message> snapshot(boolean running){
            List<Message> out=new ArrayList<>();for(int i=0;i<messages.size();i++){Mutable value=messages.get(i);
                if(value.text.length()==0&&value.images.isEmpty()&&(!running||i!=messages.size()-1))continue;
                out.add(new Message(value.id,value.role,value.title,value.text.length()==0&&running?value.activity:value.text.toString(),value.error,running&&value.streaming,value.images));
            }return out;
        }
    }
}
