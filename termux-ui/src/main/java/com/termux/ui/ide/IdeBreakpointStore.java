package com.termux.ui.ide;

import android.content.Context;
import android.util.AtomicFile;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Host-private persistent intent; verified bindings belong to a single live session. */
@androidx.annotation.RequiresApi(26)
public final class IdeBreakpointStore {
    public static final class Point {
        public final String path,hash;
        public final int line;
        public final boolean enabled;
        Point(String path,int line,boolean enabled,String hash){this.path=path;this.line=line;this.enabled=enabled;this.hash=hash;}
    }
    private static final Object LOCK=new Object();
    private static final java.util.concurrent.atomic.AtomicLong REVISION=new java.util.concurrent.atomic.AtomicLong();
    public static long revision(){return REVISION.get();}
    private final File project;
    private final AtomicFile file;
    public IdeBreakpointStore(Context context,File project)throws IOException {
        this.project=project.getCanonicalFile();
        File root=new File(context.getFilesDir(),"ide-debug/"+hash(this.project.getPath()));
        if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Cannot create breakpoint storage");
        file=new AtomicFile(new File(root,"breakpoints.json"));
    }
    public List<Point> read()throws IOException {
        synchronized(LOCK) {
            try(InputStream in=file.openRead()) {
                ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] bytes=new byte[4096];int count;
                while((count=in.read(bytes))>=0){if(out.size()+count>256*1024)throw new IOException("Breakpoint storage exceeds limit");out.write(bytes,0,count);}
                JSONArray rows=new JSONArray(new String(out.toByteArray(),StandardCharsets.UTF_8));
                if(rows.length()>512)throw new IOException("Too many breakpoints");
                List<Point> result=new ArrayList<>();
                for(int i=0;i<rows.length();i++) {
                    JSONObject row=rows.getJSONObject(i);String path=row.getString("path");inside(path);
                    int line=row.getInt("line");if(line<1||line>1000000)throw new IOException("Invalid breakpoint line");
                    result.add(new Point(path,line,row.getBoolean("enabled"),row.getString("hash")));
                }
                return result;
            }catch(FileNotFoundException missing){return new ArrayList<>();}
            catch(JSONException invalid){throw new IOException("Invalid breakpoint storage",invalid);}
        }
    }
    public void toggle(File source,int line,String text)throws IOException {
        if(line<1||line>1000000)throw new IOException("Invalid breakpoint line");
        String path=relative(source);
        synchronized(LOCK){List<Point> points=read();boolean removed=points.removeIf(p->p.path.equals(path)&&p.line==line);
            if(!removed){if(points.size()>=512)throw new IOException("Breakpoint limit reached");points.add(new Point(path,line,true,hash(text)));}write(points);}
    }
    public void enabled(Point point,boolean enabled)throws IOException {
        synchronized(LOCK){List<Point> points=read();for(int i=0;i<points.size();i++)if(points.get(i).path.equals(point.path)&&points.get(i).line==point.line)
            points.set(i,new Point(point.path,point.line,enabled,point.hash));write(points);}
    }
    public void remove(Point point)throws IOException {
        synchronized(LOCK){List<Point> points=read();points.removeIf(p->p.path.equals(point.path)&&p.line==point.line);write(points);}
    }
    public void rebase(File source,List<int[]> edits,String text)throws IOException {
        String path=relative(source),digest=hash(text);
        synchronized(LOCK){List<Point> points=read(),next=new ArrayList<>();Set<String> unique=new HashSet<>();
            for(Point p:points) {
                int line=p.line;
                if(p.path.equals(path))for(int[] edit:edits) {
                    int startLine=edit[0],removedLines=edit[1],insertedLines=edit[2];
                    if(line>startLine+removedLines)line+=insertedLines-removedLines;
                    else if(line>=startLine)line=startLine;
                }
                line=Math.max(1,line);String key=p.path+":"+line;
                if(unique.add(key))next.add(new Point(p.path,line,p.enabled,p.path.equals(path)?digest:p.hash));
            }write(next);}
    }
    public String relative(File source)throws IOException {return project.toPath().relativize(inside(source.getCanonicalPath()).toPath()).toString().replace(File.separatorChar,'/');}
    private File inside(String path)throws IOException {
        File result=new File(path);if(!result.isAbsolute())result=new File(project,path);
        result=result.getCanonicalFile();if(!result.getPath().startsWith(project.getPath()+File.separator))throw new IOException("Breakpoint path leaves project");return result;
    }
    private void write(List<Point> points)throws IOException {
        JSONArray rows=new JSONArray();
        try{for(Point p:points)rows.put(new JSONObject().put("path",p.path).put("line",p.line).put("enabled",p.enabled).put("hash",p.hash));}
        catch(JSONException invalid){throw new IOException(invalid);}
        FileOutputStream out=null;
        try{out=file.startWrite();out.write(rows.toString().getBytes(StandardCharsets.UTF_8));file.finishWrite(out);REVISION.incrementAndGet();}
        catch(IOException e){file.failWrite(out);throw e;}
    }
    public static String hash(String text){return hash(text.getBytes(StandardCharsets.UTF_8));}
    public static String hash(byte[] bytes) {
        try{StringBuilder s=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))s.append(String.format(Locale.ROOT,"%02x",b&255));return s.toString();}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
}
