package com.termux.ui.activity;

import android.net.Uri;
import io.noties.markwon.image.ImageItem;
import io.noties.markwon.image.SchemeHandler;
import com.termux.ui.ide.agent.IdeAgentImages;
import java.io.*;
import java.util.*;

/** Local Markdown images are restricted to this project and this conversation's previews. */
final class IdeAgentLocalImages extends SchemeHandler {
    private final File project,previews,attachments;
    IdeAgentLocalImages(File project,File conversation){this.project=project;previews=conversation==null?null:new File(conversation,"images");attachments=conversation==null?null:new File(conversation,"attachments");}
    @Override public Collection<String> supportedSchemes(){return Collections.singletonList("file");}
    String destination(String raw)throws IOException{return checked(raw).toURI().toASCIIString();}
    File checked(String raw)throws IOException {
        Uri uri=Uri.parse(raw);String scheme=uri.getScheme();
        if(scheme!=null&&!scheme.equals("file")||uri.getAuthority()!=null&&!uri.getAuthority().isEmpty()||uri.getQuery()!=null||uri.getFragment()!=null)throw new IOException("Unsupported local image URI");
        String path=uri.getPath();if(path==null||path.isEmpty())throw new IOException("Missing image path");
        File file=new File(path);if(!file.isAbsolute()){if(project==null)throw new IOException("No project image root");file=new File(project,path);}file=file.getCanonicalFile();
        if(!within(project,file)&&!within(previews,file)&&!within(attachments,file))throw new IOException("Image is outside this project/conversation");
        if(within(project,file))for(String part:file.getPath().substring(project.getCanonicalPath().length()).split("/"))if(Arrays.asList(".git",".ssh",".npmrc",".netrc",".pypirc").contains(part)||part.equals(".env")||part.startsWith(".env.")||part.matches(".*\\.(jks|keystore|pem|key)$"))throw new IOException("Protected image path");
        return file;
    }
    private static boolean within(File root,File file)throws IOException{return root!=null&&!java.nio.file.Files.isSymbolicLink(root.toPath())&&file.getPath().startsWith(root.getCanonicalPath()+File.separator);}
    @Override public ImageItem handle(String raw,Uri uri){
        try{File file=checked(raw);if(!file.isFile()||file.length()>IdeAgentImages.MAX_BYTES)throw new IOException("Image unavailable or too large");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();try(InputStream input=new FileInputStream(file)){byte[] buffer=new byte[8192];for(int n;(n=input.read(buffer))!=-1;){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(bytes.size()+n>IdeAgentImages.MAX_BYTES)throw new IOException("Image too large");bytes.write(buffer,0,n);}}
            return ImageItem.withDecodingNeeded(null,new ByteArrayInputStream(bytes.toByteArray()));
        }catch(IOException error){throw new IllegalStateException("Cannot load local Markdown image",error);}
    }
}
