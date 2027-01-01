package com.termux.ui.activity;

import android.graphics.Bitmap;
import android.util.Base64;
import com.termux.x11.X11RootGeometry;
import com.termux.x11.X11SessionView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;

final class IdeGuiFrame {
    /** Encodes and releases the captured bitmap off the UI thread. */
    static JSONObject encode(Bitmap bitmap) throws Exception {
        Bitmap current=bitmap;
        try {
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            for(int quality=85;;quality-=15){
                bytes.reset();if(!current.compress(Bitmap.CompressFormat.JPEG,quality,bytes))throw new IOException("无法编码运行截图");
                if(bytes.size()<=240*1024)break;
                if(quality<=40){
                    Bitmap smaller=Bitmap.createScaledBitmap(current,Math.max(1,current.getWidth()*3/4),Math.max(1,current.getHeight()*3/4),true);
                    if(current!=bitmap)current.recycle();current=smaller;quality=100;
                }
            }
            int width=current.getWidth(),height=current.getHeight();
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            ByteBuffer row=ByteBuffer.allocate(width*4);
            int[] pixels=new int[width];
            for(int y=0;y<height;y++) {current.getPixels(pixels,0,width,0,y,width,1);row.asIntBuffer().put(pixels);digest.update(row.array());}
            StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));
            String pixelDigest=width+"x"+height+":"+hex;
            return new JSONObject().put("scope","x11_root")
                .put("width",width).put("height",height).put("captured_at",System.currentTimeMillis())
                .put("max_edge",Math.max(width,height)).put("pixel_digest",pixelDigest).put("coordinate_space","image_pixels")
                .put("mime_type","image/jpeg").put("data",Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP));
        } finally {
            if(current!=bitmap)current.recycle();
            bitmap.recycle();
        }
    }

    static String identify(JSONObject image,X11SessionView.AutomationFrame frame) throws JSONException {
        String id=UUID.randomUUID().toString();
        X11RootGeometry geometry=frame.geometry;
        image.put("frame_id",id).put("root_geometry_generation",geometry.generation);
        if (frame.compositor) {
            image.put("scope","desktop_compositor").put("output_width",geometry.width).put("output_height",geometry.height)
                .put("coordinate_mapping","floor((image_pixel + 0.5) * output_size / image_size)");
        } else {
            image.put("x11_width",geometry.width).put("x11_height",geometry.height).put("cursor_included",false)
                .put("coordinate_mapping","floor((image_pixel + 0.5) * x11_size / image_size)");
        }
        return id;
    }
}
