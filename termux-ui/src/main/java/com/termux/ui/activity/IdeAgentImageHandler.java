package com.termux.ui.activity;

import android.net.Uri;
import android.util.LruCache;
import io.noties.markwon.image.ImageItem;
import io.noties.markwon.image.SchemeHandler;
import java.io.*;
import java.net.*;
import java.util.*;

/** Small bounded network adapter; Markwon owns decoding, sizing and view scheduling. */
final class IdeAgentImageHandler extends SchemeHandler {
    private static final int LIMIT=4*1024*1024;
    private final LruCache<String,byte[]> cache=new LruCache<String,byte[]>(LIMIT){protected int sizeOf(String key,byte[] value){return value.length;}};
    @Override public Collection<String> supportedSchemes(){return Arrays.asList("http","https");}
    @Override public ImageItem handle(String raw,Uri uri){
        byte[] saved=cache.get(raw);if(saved!=null)return ImageItem.withDecodingNeeded(null,new ByteArrayInputStream(saved));
        HttpURLConnection connection=null;
        try{
            URL url=new URL(raw);if(url.getUserInfo()!=null)throw new IOException("Image URL must not contain credentials");
            connection=(HttpURLConnection)url.openConnection();connection.setConnectTimeout(10000);connection.setReadTimeout(10000);connection.setRequestProperty("Accept","image/*");
            int code=connection.getResponseCode();if(code<200||code>=300||connection.getContentLengthLong()>LIMIT)throw new IOException("Image response unavailable or too large");
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();try(InputStream in=connection.getInputStream()){
                byte[] buffer=new byte[8192];for(int n;(n=in.read(buffer))!=-1;){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(bytes.size()+n>LIMIT)throw new IOException("Image too large");bytes.write(buffer,0,n);}
            }
            saved=bytes.toByteArray();cache.put(raw,saved);return ImageItem.withDecodingNeeded(connection.getContentType(),new ByteArrayInputStream(saved));
        }catch(IOException error){throw new IllegalStateException("Cannot load Markdown image",error);}
        finally{if(connection!=null)connection.disconnect();}
    }
}
