package com.termux.ui.ide.agent;

import org.json.JSONArray;
import org.json.JSONObject;
import org.apache.commons.compress.utils.BoundedInputStream;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Small display adapter for pi's typed messages. It never rewrites model or transcript storage. */
public final class IdeAgentChat {
    public static final String USER="user",ASSISTANT="assistant",THINKING="thinking",TOOL="tool",TOOL_CODE="tool_code",SYSTEM="system";
    public static final int LIMIT=160000,MAX_MESSAGES=200;
    private IdeAgentChat(){}
    public static String responseNotice(String reason){return "length".equals(reason)?"模型达到输出长度上限，本轮未完成。若没有正文，请降低或关闭思考，或提高输出上限。":"模型结束了响应，但未返回正文。请检查模型的思考设置及服务端输出。";}
    public static final class Edit {
        public final String before,after;
        Edit(String before,String after){this.before=before;this.after=after;}
        @Override public boolean equals(Object other){if(!(other instanceof Edit))return false;Edit edit=(Edit)other;return Objects.equals(before,edit.before)&&Objects.equals(after,edit.after);}
        @Override public int hashCode(){return Objects.hash(before,after);}
    }
    /** Derived display metadata only; never serialized into the SDK journal or tool arguments. */
    public static final class CodePreview {
        public final String tool,path,content;public final List<Edit> edits;
        private CodePreview(String tool,String path,String content,List<Edit> edits){this.tool=tool;this.path=path;this.content=content;this.edits=Collections.unmodifiableList(new ArrayList<>(edits));}
        @Override public boolean equals(Object other){if(!(other instanceof CodePreview))return false;CodePreview code=(CodePreview)other;return tool.equals(code.tool)&&path.equals(code.path)&&Objects.equals(content,code.content)&&edits.equals(code.edits);}
        @Override public int hashCode(){return Objects.hash(tool,path,content,edits);}
    }
    private static String string(JSONObject value,String field){Object text=value==null?null:value.opt(field);return text instanceof String?(String)text:null;}
    private static List<Edit> editArguments(JSONObject args){
        List<Edit> out=new ArrayList<>();Object edits=args.opt("edits");
        if(edits instanceof String)try{edits=new JSONArray((String)edits);}catch(org.json.JSONException incomplete){edits=null;}
        if(edits instanceof JSONArray){JSONArray values=(JSONArray)edits;for(int i=0;i<values.length();i++){JSONObject value=values.optJSONObject(i);out.add(new Edit(string(value,"oldText"),string(value,"newText")));}}
        String before=string(args,"oldText"),after=string(args,"newText");if(before!=null||after!=null)out.add(new Edit(before,after));
        return out;
    }
    private static String editValue(String value,boolean streaming){return value==null?(streaming?"（正在接收）":"（未收到内容）"):value.isEmpty()?"（空内容）":value;}
    private static String codeText(String tool,String path,String content,List<Edit> edits,boolean streaming){
        if("write".equals(tool))return path+"\n\n"+content;
        StringBuilder text=new StringBuilder(path).append("\n\n");
        if(edits.isEmpty())return text.append(streaming?"正在接收修改内容…":"未收到可显示的修改内容").toString();
        for(int i=0;i<edits.size();i++){
            if(i>0)text.append("\n\n");if(edits.size()>1)text.append("修改 ").append(i+1).append('\n');
            Edit edit=edits.get(i);text.append("修改前\n").append(editValue(edit.before,streaming)).append("\n\n修改后\n").append(editValue(edit.after,streaming));
        }
        return text.toString();
    }
    public static final class ForkPoint {
        public final String conversationId,journal,entryId;public final long length;
        public ForkPoint(String conversationId,String journal,long length,String entryId){this.conversationId=conversationId;this.journal=journal;this.length=length;this.entryId=entryId;}
        @Override public boolean equals(Object other){if(!(other instanceof ForkPoint))return false;ForkPoint p=(ForkPoint)other;return conversationId.equals(p.conversationId)&&journal.equals(p.journal)&&length==p.length&&entryId.equals(p.entryId);}
        @Override public int hashCode(){return Objects.hash(conversationId,journal,length,entryId);}
    }
    public static final class Snapshot {
        public final Source history;public final List<Message> live;
        Snapshot(Source history,List<Message> live){this.history=history;this.live=live;}
    }
    public static final class Message {
        public final String id,role,title,text;public final boolean error,streaming;public final List<String> images;public final CodePreview code;
        public final ForkPoint forkPoint;
        public Message(String id,String role,String title,String text,boolean error){this(id,role,title,text,error,false);}
        public Message(String id,String role,String title,String text,boolean error,boolean streaming){this(id,role,title,text,error,streaming,Collections.emptyList());}
        public Message(String id,String role,String title,String text,boolean error,boolean streaming,List<String> images){this(id,role,title,text,error,streaming,images,null);}
        private Message(String id,String role,String title,String text,boolean error,boolean streaming,List<String> images,CodePreview code){this(id,role,title,text,error,streaming,images,code,null);}
        private Message(String id,String role,String title,String text,boolean error,boolean streaming,List<String> images,CodePreview code,ForkPoint forkPoint){this.images=Collections.unmodifiableList(new ArrayList<>(images));this.id=id;this.role=role;this.title=title;this.text=text;this.error=error;this.streaming=streaming;this.code=code;this.forkPoint=forkPoint;}
        Message forkable(ForkPoint point){return new Message(id,role,title,text,error,streaming,images,code,point);}
    }
    /** Captured before a new prompt can append to the journal, preventing history/live duplication. */
    public static final class Source {
        public final File project,conversation;
        private final File journal;private final long length;private final String fallback,pending;private final boolean oversized;
        private boolean currentFormat,readFailed;
        public Source(File conversation,String fallback,String pending){this(conversation,fallback,pending,null);}
        public Source(File conversation,String fallback,String pending,File project){
            this.conversation=conversation;this.project=project;
            File[] files=conversation==null?null:new File(conversation,"sdk").listFiles(f->f.isFile()&&f.getName().endsWith(".jsonl"));
            if(files!=null)Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());
            oversized=files!=null&&files.length>0&&files[0].length()>32L*1024*1024;
            journal=files==null||files.length==0||oversized?null:files[0];
            length=journal==null?0:journal.length();this.fallback=fallback;this.pending=pending;
        }
        /** Compatibility tail for callers which only need the latest display snapshot. */
        public List<Message> read(){
            List<Message> all=indexed();int first=all.size(),characters=0;
            while(first>0&&all.size()-first<MAX_MESSAGES){int n=all.get(first-1).text.length();if(first<all.size()&&characters+n>LIMIT)break;characters+=n;first--;}
            return new ArrayList<>(all.subList(first,all.size()));
        }
        private List<Message> index;
        private static final class Entry {
            final long offset;final int bytes,count;final String id,parent;
            Entry(long offset,int bytes,JSONObject value,int count){this.offset=offset;this.bytes=bytes;id=value.optString("id");parent=value.optString("parentId");this.count=count;}
        }
        /** Worker-only lazy list: retain byte offsets, not the entire journal or rendered history. */
        public synchronized List<Message> indexed(){
            if(index!=null)return index;
            Map<String,Entry> entries=new HashMap<>();List<Message> tail=new ArrayList<>();String leaf=null;
            if(oversized)tail.add(new Message("history-too-large",SYSTEM,"错误","会话记录超过 32 MiB，无法继续读取历史。",true));
            if(journal!=null)try(InputStream input=new BufferedInputStream(new BoundedInputStream(new FileInputStream(journal),length))){
                ByteArrayOutputStream line=new ByteArrayOutputStream();byte[] buffer=new byte[8192];long offset=0;
                for(int n;(n=input.read(buffer))!=-1;){
                    if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();
                    int start=0;
                    for(int i=0;i<n;i++)if(buffer[i]=='\n'){
                        line.write(buffer,start,i-start);Entry e=entry(line.toByteArray(),offset);if(e!=null){entries.put(e.id,e);leaf=e.id;}
                        offset+=line.size()+1;line.reset();start=i+1;
                    }
                    line.write(buffer,start,n-start);
                }
                if(line.size()>0){Entry e=entry(line.toByteArray(),offset);if(e!=null){entries.put(e.id,e);leaf=e.id;}}
            }catch(IOException unavailable){readFailed=true;tail.add(new Message("history-error",SYSTEM,"错误","历史消息读取失败，请重新打开会话重试。",true));}
            List<Entry> chain=new ArrayList<>();Set<String> seen=new HashSet<>();String lastUser="";
            while(leaf!=null&&!leaf.isEmpty()&&seen.add(leaf)){
                Entry e=entries.get(leaf);if(e==null)break;if(e.count>0)chain.add(e);leaf=e.parent;
            }
            Collections.reverse(chain);
            if(chain.isEmpty()&&fallback!=null&&!fallback.isEmpty())tail.add(0,new Message("legacy",ASSISTANT,"",fallback,false));
            if(pending!=null&&!pending.isEmpty()){
                for(int i=chain.size()-1;i>=0;i--){List<Message> rows=load(chain.get(i));for(int j=rows.size()-1;j>=0;j--)if(USER.equals(rows.get(j).role)){lastUser=rows.get(j).text;break;}if(!lastUser.isEmpty())break;}
                if(!lastUser.equals(pending))tail.add(new Message("pending",USER,"",pending,false));
            }
            int[] ends=new int[chain.size()];int size=0;for(int i=0;i<ends.length;i++){size+=chain.get(i).count;ends[i]=size;}
            final int historySize=size;
            index=new AbstractList<Message>(){
                final LinkedHashMap<Integer,List<Message>> cache=new LinkedHashMap<>(16,.75f,true);int characters;
                @Override public int size(){return historySize+tail.size();}
                @Override public Message get(int position){
                    if(position<0||position>=size())throw new IndexOutOfBoundsException();if(position>=historySize)return tail.get(position-historySize);
                    int lo=0,hi=ends.length-1;while(lo<hi){int mid=(lo+hi)>>>1;if(position<ends[mid])hi=mid;else lo=mid+1;}
                    List<Message> rows=cache.get(lo);if(rows==null){rows=load(chain.get(lo));cache.put(lo,rows);for(Message row:rows)characters+=row.text.length();
                        Iterator<List<Message>> it=cache.values().iterator();while(cache.size()>1&&(cache.size()>64||characters>LIMIT*2)){for(Message row:it.next())characters-=row.text.length();it.remove();}}
                    int part=position-(lo==0?0:ends[lo-1]);
                    return part<rows.size()?rows.get(part):new Message("sdk:"+chain.get(lo).id+":unavailable:"+part,SYSTEM,"错误","此条历史消息暂时无法读取，请重新打开会话重试。",true);
                }
            };
            return index;
        }
        private Entry entry(byte[] bytes,long offset){
            try{JSONObject value=new JSONObject(new String(bytes,StandardCharsets.UTF_8));
                if("session".equals(value.optString("type"))){currentFormat=offset==0&&value.optInt("version")==3&&project!=null&&project.getPath().equals(value.optString("cwd"));return null;}
                if(value.optString("id").isEmpty())return null;return new Entry(offset,bytes.length,value,decode(value,false).size());}
            catch(org.json.JSONException incomplete){readFailed=true;return null;}
        }
        public synchronized boolean durable(){indexed();return currentFormat&&!readFailed&&journal!=null&&length>0&&!java.nio.file.Files.isSymbolicLink(journal.toPath())&&!java.nio.file.Files.isSymbolicLink(journal.getParentFile().toPath());}
        private List<Message> load(Entry entry){
            try(RandomAccessFile input=new RandomAccessFile(journal,"r")){input.seek(entry.offset);byte[] bytes=new byte[entry.bytes];input.readFully(bytes);return decode(new JSONObject(new String(bytes,StandardCharsets.UTF_8)),true);}
            catch(IOException|org.json.JSONException unavailable){return Collections.emptyList();}
        }
        private List<Message> decode(JSONObject entry,boolean imagesReady){
            List<Message> out=new ArrayList<>();String leaf=entry.optString("id");JSONObject message=entry.optJSONObject("message");
                if("custom".equals(entry.optString("type"))&&"termux-context-notice".equals(entry.optString("customType"))){
                    JSONObject data=entry.optJSONObject("data");if(data!=null)out.add(new Message("sdk:"+leaf,SYSTEM,"系统",data.optString("text"),"failed".equals(data.optString("phase")),false));return out;
                }
                if("custom".equals(entry.optString("type"))&&"termux-unprocessed-steering".equals(entry.optString("customType"))){
                    JSONObject data=entry.optJSONObject("data");if(data==null)return out;
                    String text=data.optString("text");List<String> previews=Collections.emptyList();
                    if(imagesReady){IdeAgentAttachments.Message attached=IdeAgentAttachments.restore(conversation,text);if(attached!=null){text=attached.display;previews=attached.previews;}}
                    out.add(new Message("sdk:"+leaf,USER,"追加指令未处理",text+"\n"+data.optString("reason"),true,false,previews));return out;
                }
                if("message".equals(entry.optString("type"))&&message!=null){
                    String role=message.optString("role"),text=content(message.opt("content"));
                    boolean failed="error".equals(message.optString("stopReason"))||message.optBoolean("reasoningBudgetExhausted");
                    List<String> images=Collections.emptyList();try{if(!ASSISTANT.equals(role)){JSONArray blocks=message.optJSONArray("content");if(imagesReady)images=IdeAgentImages.save(conversation,blocks);else if(blocks!=null)for(int i=0;i<blocks.length();i++)if(blocks.optJSONObject(i)!=null&&"image".equals(blocks.optJSONObject(i).optString("type"))){images=Collections.singletonList("deferred");break;}}}catch(IOException unavailable){/* Original SDK image blocks remain recoverable. */}
                    if(USER.equals(role)&&imagesReady){IdeAgentAttachments.Message attached=IdeAgentAttachments.restore(conversation,text);if(attached!=null){text=attached.display;images=attached.previews;}}
                    if(ASSISTANT.equals(role)&&"length".equals(message.optString("stopReason")))out.add(new Message("sdk:"+leaf+":notice",SYSTEM,"错误",responseNotice("length"),true));
                    if(ASSISTANT.equals(role)&&!text.isEmpty()&&failed)out.add(new Message("sdk:"+leaf+":notice",SYSTEM,"错误",message.optString("errorMessage","模型请求失败"),true));
                    if(ASSISTANT.equals(role)&&text.isEmpty()&&failed){role=SYSTEM;text=message.optString("errorMessage");}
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
                            if(kind.equals("image")){List<String> preview=Collections.emptyList();if(imagesReady)try{preview=IdeAgentImages.save(conversation,new JSONArray().put(block));}catch(IOException unavailable){/* Recoverable derived preview. */}out.add(new Message("sdk:"+leaf+":"+i,ASSISTANT,"Agent",imagesReady&&preview.isEmpty()?"图片暂时无法读取":"",false,false,preview));}
                            if(kind.equals("toolCall")&&Arrays.asList("write","edit").contains(block.optString("name"))){
                                JSONObject args=block.optJSONObject("arguments");if(args!=null){
                                    String tool=block.optString("name"),path=args.optString("path");List<Edit> edits=editArguments(args);
                                    out.add(new Message("sdk:"+leaf+":"+i,TOOL_CODE,"工具 · "+tool,codeText(tool,path,args.optString("content"),edits,false),false,false,Collections.emptyList(),new CodePreview(tool,path,string(args,"content"),edits)));
                                }
                            }
                            if(!value.isEmpty()){out.add(new Message("sdk:"+leaf+":"+i,"thinking".equals(kind)?THINKING:ASSISTANT,"thinking".equals(kind)?"思考":"Agent",value,false));}
                        }
                    }else if((!text.isEmpty()||!images.isEmpty())&&(USER.equals(role)||ASSISTANT.equals(role)||SYSTEM.equals(role)||"toolResult".equals(role))){
                        boolean tool="toolResult".equals(role);if(tool&&text.length()>12000)text=text.substring(0,12000);
                        out.add(new Message("sdk:"+leaf,tool?TOOL:role,SYSTEM.equals(role)?"错误":message.optString("toolName"),text,SYSTEM.equals(role)||message.optBoolean("isError"),false,images));
                    }
                }
            Collections.reverse(out);
            if(currentFormat&&!readFailed&&journal!=null&&message!=null&&"message".equals(entry.optString("type"))){
                boolean safe=USER.equals(message.optString("role"));
                if(ASSISTANT.equals(message.optString("role"))&&"stop".equals(message.optString("stopReason"))&&!message.optBoolean("reasoningBudgetExhausted")&&message.optString("errorMessage").isEmpty()){
                    safe=true;JSONArray blocks=message.optJSONArray("content");if(blocks!=null)for(int i=0;i<blocks.length();i++)if(blocks.optJSONObject(i)!=null&&"toolCall".equals(blocks.optJSONObject(i).optString("type")))safe=false;
                }
                if(safe)for(int i=0;i<out.size();i++){Message row=out.get(i);if((USER.equals(row.role)||ASSISTANT.equals(row.role))&&!row.error)out.set(i,row.forkable(new ForkPoint(conversation.getName(),journal.getName(),length,leaf)));}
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
        final String id,role,title;final boolean error;final StringBuilder text;String activity="";boolean streaming;List<String> images=Collections.emptyList();
        Message cached;CodePreview code;long revision,cachedRevision=-1;
        Mutable(String role,String title,String text,boolean error){this(UUID.randomUUID().toString(),role,title,text,error);}
        Mutable(String id,String role,String title,String text,boolean error){this.id=id;this.role=role;this.title=title;this.text=new StringBuilder(text);this.error=error;}
    }
    public static final class Buffer {
        private final List<Mutable> messages=new ArrayList<>();private int length;private Message contextProgress;
        private static final class Code {
            final Mutable row;final String tool;final Map<String,StringBuilder> fields=new HashMap<>();final TreeMap<Integer,Map<String,StringBuilder>> edits=new TreeMap<>();String path="";int editCount;boolean dirty,renderedStreaming;
            Code(String id,String tool){this.tool=tool;row=new Mutable("tool-code:"+id,TOOL_CODE,"工具 · "+tool,"",false);}
            String value(String field){StringBuilder value=fields.get(field);return value==null?"":value.toString();}
            List<Edit> replacements(){List<Edit> values=new ArrayList<>();for(int i=0;i<editCount;i++){Map<String,StringBuilder> fields=edits.get(i);values.add(new Edit(part(fields,"oldText"),part(fields,"newText")));}return values;}
            private String part(Map<String,StringBuilder> fields,String key){return fields==null||!fields.containsKey(key)?null:fields.get(key).toString();}
        }
        private final Map<String,Code> codes=new HashMap<>();
        public void clear(){messages.clear();codes.clear();length=requestStart=0;requestRow=null;contextProgress=null;}
        private int requestStart;private Mutable requestRow;
        /** Only the unfinished model request is replaced; prior tool results and images survive. */
        public void beginRequest(){
            finish();requestStart=messages.size();requestRow=new Mutable(ASSISTANT,"Agent","",false);
            if(!messages.isEmpty()){
                Mutable last=messages.get(messages.size()-1);
                if(ASSISTANT.equals(last.role)&&last.text.length()==0&&last.images.isEmpty()){requestStart--;requestRow=last;}
            }
            if(requestStart==messages.size())messages.add(requestRow);
        }
        public void resetRequest(){
            if(requestRow==null)return;
            while(messages.size()>requestStart){Mutable removed=messages.remove(messages.size()-1);length-=removed.text.length();codes.values().removeIf(code->code.row==removed);}
            requestRow.text.setLength(0);requestRow.activity="";requestRow.streaming=false;requestRow.revision++;messages.add(requestRow);
        }
        public void toolCode(JSONObject event){
            String id=event.optString("id"),tool=event.optString("tool");if(id.isEmpty()||!Arrays.asList("write","edit").contains(tool))return;
            Code code=codes.get(id);
            if(code==null){
                if(!messages.isEmpty()){Mutable last=messages.get(messages.size()-1);if(ASSISTANT.equals(last.role)&&last.text.length()==0)messages.remove(messages.size()-1);}
                for(Mutable row:messages)if(!TOOL_CODE.equals(row.role))row.streaming=false;
                code=new Code(id,tool);codes.put(id,code);messages.add(code.row);
            }
            code.path=event.optString("path",code.path);String field=event.optString("field");
            if(tool.equals("edit")&&event.has("editCount")){int count=event.optInt("editCount",code.editCount);if(count>=0){code.editCount=count;code.edits.tailMap(count).clear();}}
            Map<String,StringBuilder> fields=null;
            if(tool.equals("write")&&field.equals("content"))fields=code.fields;
            else if(tool.equals("edit")&&Arrays.asList("oldText","newText").contains(field)){
                int index=event.optInt("editIndex",0);if(index>=0){code.editCount=Math.max(code.editCount,index+1);fields=code.edits.computeIfAbsent(index,ignored->new HashMap<>());}
            }
            if(fields!=null){StringBuilder text=fields.computeIfAbsent(field,ignored->new StringBuilder());if(event.optBoolean("reset"))text.setLength(0);text.append(event.optString("text"));}
            code.row.streaming=!event.optBoolean("done");code.row.revision++;code.dirty=true;
        }
        public void append(String label,String text){
            finish();
            String role=label.startsWith("你")?USER:"Agent".equals(label)?ASSISTANT:label.startsWith("工具")?TOOL:SYSTEM;
            messages.add(new Mutable(role,label,text,"工具失败".equals(label)||"错误".equals(label)));length+=text.length();trim();
        }
        public void attachImages(List<String> images){if(!messages.isEmpty()){Mutable row=messages.get(messages.size()-1);row.images=new ArrayList<>(images);row.revision++;}}
        public void delta(String text){
            channel(ASSISTANT,"Agent",text);
        }
        public void thinking(String text){channel(THINKING,"思考",text);}
        private void channel(String role,String title,String value){
            if(messages.isEmpty()||!role.equals(messages.get(messages.size()-1).role)){finish();messages.add(new Mutable(role,title,"",false));}
            Mutable last=messages.get(messages.size()-1);last.streaming=true;last.text.append(value);last.revision++;length+=value.length();trim();
        }
        public void finish(){for(Mutable row:messages)row.streaming=false;contextProgress=null;}
        /** Maintenance has its own transient row; real reasoning and code remain intact. */
        public void contextActivity(String value){
            finish();if(value!=null&&!value.isEmpty())contextProgress=new Message("live:context-compaction",SYSTEM,"系统",value,false);
        }
        public void activity(String value){
            if(!messages.isEmpty()&&(THINKING.equals(messages.get(messages.size()-1).role)||TOOL_CODE.equals(messages.get(messages.size()-1).role)))return;
            if(messages.isEmpty()||!ASSISTANT.equals(messages.get(messages.size()-1).role))messages.add(new Mutable(ASSISTANT,"Agent","",false));
            Mutable last=messages.get(messages.size()-1);if(last.text.length()==0&&!last.activity.equals(value)){last.activity=value;last.revision++;}
        }
        // Display budgets belong to the sliding window. Keep live natural messages up to
        // the journal safety budget, including the beginning of a single long response.
        private void trim(){while(messages.size()>1&&length+messages.size()*128L>32L*1024*1024){Mutable removed=messages.remove(0);requestStart=Math.max(0,requestStart-1);length-=removed.text.length();codes.values().removeIf(code->code.row==removed);}}
        public List<Message> snapshot(boolean running){
            for(Code code:codes.values()){boolean active=running&&code.row.streaming;if(code.dirty||code.renderedStreaming!=active){length-=code.row.text.length();code.row.text.setLength(0);List<Edit> edits=code.replacements();code.row.text.append(codeText(code.tool,code.path,code.value("content"),edits,active));code.row.code=new CodePreview(code.tool,code.path,code.fields.containsKey("content")?code.value("content"):null,edits);length+=code.row.text.length();code.row.revision++;code.renderedStreaming=active;code.dirty=false;}}trim();
            List<Message> out=new ArrayList<>();for(int i=0;i<messages.size();i++){Mutable value=messages.get(i);
                if(value.text.length()==0&&value.images.isEmpty()&&(!running||i!=messages.size()-1||contextProgress!=null))continue;
                boolean streaming=running&&value.streaming;
                if(value.cached==null||value.cachedRevision!=value.revision||value.cached.streaming!=streaming){value.cached=new Message(value.id,value.role,value.title,value.text.length()==0&&running?value.activity:value.text.toString(),value.error,streaming,value.images,value.code);value.cachedRevision=value.revision;}
                out.add(value.cached);
            }if(running&&contextProgress!=null)out.add(contextProgress);return out;
        }
    }
}
