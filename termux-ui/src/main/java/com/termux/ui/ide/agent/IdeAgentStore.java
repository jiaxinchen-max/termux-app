package com.termux.ui.ide.agent;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.channels.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Private project identity, conversation metadata and human-readable durable memories. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentStore {
    public static final int MEMORY_LIMIT = 16000, TRANSCRIPT_LIMIT = 160000;
    public final File root, projectDirectory, conversations, projectMemory, userMemory;
    public static final class Conversation {
        public final String id, title, transcript, lastPrompt, status;
        public final long created, updated;
        public final int turns;
        public final JSONArray plan;
        Conversation(JSONObject value,String transcript) {
            id=value.optString("id");title=value.optString("title","新对话");created=value.optLong("created");updated=value.optLong("updated");
            lastPrompt=value.optString("lastPrompt");status=value.optString("status","idle");turns=value.optInt("turns");
            plan=value.optJSONArray("plan")==null?new JSONArray():value.optJSONArray("plan");this.transcript=transcript;
        }
    }
    public IdeAgentStore(File privateRoot,File project) throws Exception {
        root=privateRoot.getCanonicalFile();Files.createDirectories(root.toPath());
        String identity=project.getCanonicalPath();StringBuilder hash=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8)))hash.append(String.format(Locale.ROOT,"%02x",b&255));
        projectDirectory=inside(new File(root,"projects/"+hash));conversations=inside(new File(projectDirectory,"conversations"));
        Files.createDirectories(conversations.toPath());projectMemory=inside(new File(projectDirectory,"memory.md"));userMemory=inside(new File(root,"preferences.md"));
    }
    private File inside(File file)throws IOException {
        File checked=file.getCanonicalFile();
        if(!checked.getPath().startsWith(root.getPath()+File.separator))throw new IOException("Invalid Agent storage path");
        return checked;
    }
    public File directory(String id)throws IOException {
        if(id==null||!id.matches("[a-f0-9-]{36}"))throw new IOException("Invalid conversation ID");
        File directory=inside(new File(conversations,id));
        if(!directory.getParentFile().equals(conversations))throw new IOException("Invalid conversation directory");return directory;
    }
    private File metadata(String id)throws IOException{return new File(directory(id),"conversation.json");}
    public synchronized Conversation current(boolean fresh)throws Exception {
        if(!fresh) {
            File pointer=new File(projectDirectory,"active");
            if(pointer.isFile())try{return load(read(pointer,128).trim());}catch(FileNotFoundException|NoSuchFileException ignored){}
        }
        long now=System.currentTimeMillis();String id=UUID.randomUUID().toString();
        JSONObject value=new JSONObject().put("schema",1).put("id",id).put("title","新对话").put("created",now).put("updated",now).put("turns",0).put("status","idle");
        write(metadata(id),value.toString());activate(id);return new Conversation(value,"");
    }
    public synchronized Conversation load(String id)throws Exception {
        JSONObject value=new JSONObject(read(metadata(id),512*1024));
        if(value.optInt("schema")!=1||!id.equals(value.getString("id")))throw new IOException("Conversation metadata is invalid");
        File text=new File(directory(id),"transcript.txt");return new Conversation(value,text.isFile()?read(text,1024*1024):"");
    }
    public synchronized List<Conversation> list()throws Exception {
        List<Conversation> values=new ArrayList<>();File[] dirs=conversations.listFiles();
        if(dirs!=null)for(File dir:dirs)if(dir.isDirectory())try{Conversation c=new Conversation(loadMetadata(dir.getName()),"");if(c.turns>0)values.add(c);}catch(Exception invalid){/* A damaged entry never hides other history. */}
        values.sort((a,b)->Long.compare(b.updated,a.updated));return values;
    }
    public synchronized void activate(String id)throws Exception {loadMetadata(id);write(new File(projectDirectory,"active"),id);}
    private JSONObject loadMetadata(String id)throws Exception{return new JSONObject(read(metadata(id),512*1024));}
    public synchronized void snapshot(String id,String transcript,String status,String prompt,boolean newTurn,JSONArray plan)throws Exception {
        JSONObject value=loadMetadata(id);
        if(newTurn){
            value.put("turns",value.optInt("turns")+1);String title=prompt.replaceFirst("\\n\\n\\[附件消息 [a-f0-9-]{36}\\][\\s\\S]*$","").replaceAll("\\s+"," ").trim();
            if(value.optInt("turns")==1&&!value.optBoolean("manualTitle"))value.put("title",title.substring(0,Math.min(64,title.length())));
            value.put("lastPrompt",prompt);
        }
        value.put("status",status).put("updated",System.currentTimeMillis());if(plan!=null)value.put("plan",plan);
        String text=transcript.length()>TRANSCRIPT_LIMIT?transcript.substring(transcript.length()-TRANSCRIPT_LIMIT):transcript;
        write(new File(directory(id),"transcript.txt"),text);write(metadata(id),value.toString());
    }
    public synchronized void rename(String id,String title)throws Exception {
        if(title.trim().isEmpty()||title.length()>120)throw new IOException("会话名称长度应为 1–120 字符");
        JSONObject value=loadMetadata(id);value.put("title",title.trim()).put("manualTitle",true);write(metadata(id),value.toString());
    }
    public synchronized String memory(boolean user)throws IOException {File file=user?userMemory:projectMemory;return file.isFile()?read(file,MEMORY_LIMIT*4):"";}
    public synchronized void memory(boolean user,String text)throws IOException {
        if(text.length()>MEMORY_LIMIT)throw new IOException("记忆不能超过 "+MEMORY_LIMIT+" 字符");write(user?userMemory:projectMemory,text);
    }
    public Lease lease(String id)throws IOException {
        File dir=directory(id);Files.createDirectories(dir.toPath());return new Lease(new File(dir,"owner.lock"));
    }
    public synchronized void delete(String id)throws Exception {
        try(Lease lease=lease(id)){deleteTree(directory(id).toPath());IdeAgentAttachments.forget(directory(id));}
        File active=new File(projectDirectory,"active");if(active.isFile()&&read(active,128).trim().equals(id))Files.delete(active.toPath());
    }
    private void deleteTree(Path file)throws IOException {
        if(Files.isDirectory(file,LinkOption.NOFOLLOW_LINKS))try(DirectoryStream<Path> children=Files.newDirectoryStream(file)){for(Path child:children)deleteTree(child);}
        Files.deleteIfExists(file);
    }
    public static final class Lease implements AutoCloseable {
        private final RandomAccessFile file;private final FileLock lock;
        Lease(File target)throws IOException {
            file=new RandomAccessFile(target,"rw");FileLock acquired;
            try{acquired=file.getChannel().tryLock();}catch(OverlappingFileLockException error){file.close();throw new IOException("会话已在另一窗口运行",error);}
            if(acquired==null){file.close();throw new IOException("会话已在另一窗口运行");}lock=acquired;
        }
        @Override public void close()throws IOException{try{lock.release();}finally{file.close();}}
    }
    private static String read(File file,int limit)throws IOException {
        if(file.length()>limit)throw new IOException("Agent data exceeds size limit");return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);
    }
    private void write(File file,String text)throws IOException {
        file=inside(file);Files.createDirectories(file.getParentFile().toPath());Path temporary=Files.createTempFile(file.getParentFile().toPath(),".agent-",".tmp");
        try{
            try(FileOutputStream out=new FileOutputStream(temporary.toFile())){out.write(text.getBytes(StandardCharsets.UTF_8));out.getFD().sync();}
            Files.move(temporary,file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        }finally{Files.deleteIfExists(temporary);}
    }
}
