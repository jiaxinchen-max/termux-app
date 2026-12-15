package com.termux.ui.ide.agent;

import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Derived private previews. Original typed image blocks remain in the SDK journal. */
public final class IdeAgentImages {
    public static final int MAX_BYTES=4*1024*1024;
    private IdeAgentImages(){}
    public static List<String> save(File conversation,JSONArray blocks)throws IOException {
        List<String> images=new ArrayList<>();if(conversation==null||blocks==null)return images;
        for(int i=0;i<blocks.length()&&images.size()<20;i++){
            JSONObject block=blocks.optJSONObject(i);if(block==null||!"image".equals(block.optString("type")))continue;
            String mime=block.optString("mimeType"),data=block.optString("data");
            String reference=block.optString("termuxImage");
            if(reference.matches("images/[a-f0-9]{64}\\.(png|jpg)")){
                File image=new File(conversation,reference),root=new File(conversation,"images");
                if(!Files.isSymbolicLink(root.toPath())&&!Files.isSymbolicLink(image.toPath())&&image.getCanonicalPath().startsWith(root.getCanonicalPath()+File.separator)&&image.isFile()&&image.length()<=MAX_BYTES)images.add(image.toURI().toASCIIString());
                continue;
            }
            if(!Arrays.asList("image/png","image/jpeg").contains(mime)||data.length()>((MAX_BYTES+2)/3)*4)continue;
            byte[] bytes;try{bytes=Base64.getDecoder().decode(data);}catch(IllegalArgumentException malformed){continue;}
            if(bytes.length>MAX_BYTES||bytes.length<8)continue;
            boolean png=bytes[0]==(byte)0x89&&bytes[1]=='P'&&bytes[2]=='N'&&bytes[3]=='G';
            boolean jpeg=bytes[0]==(byte)0xff&&bytes[1]==(byte)0xd8;
            if(!(mime.equals("image/png")&&png||mime.equals("image/jpeg")&&jpeg))continue;
            File root=conversation.getCanonicalFile(),directory=new File(root,"images");
            if(Files.isSymbolicLink(directory.toPath()))throw new IOException("Invalid image cache directory");
            Files.createDirectories(directory.toPath());
            StringBuilder hash=new StringBuilder();try{for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))hash.append(String.format(Locale.ROOT,"%02x",b&255));}catch(Exception error){throw new IOException(error);}
            File target=new File(directory,hash+(png?".png":".jpg"));
            if(!target.isFile()||target.length()!=bytes.length||Files.isSymbolicLink(target.toPath())){
                Path temporary=Files.createTempFile(directory.toPath(),".preview-",".tmp");
                try{Files.write(temporary,bytes);Files.move(temporary,target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}finally{Files.deleteIfExists(temporary);}
            }
            images.add(target.toURI().toASCIIString());
        }
        return images;
    }
}
