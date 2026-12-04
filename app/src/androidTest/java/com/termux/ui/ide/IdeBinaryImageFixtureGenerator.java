package com.termux.ui.ide;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Fixture authoring only: not a product regression or a migration completion check. */
@RunWith(AndroidJUnit4.class) @SdkSuppress(minSdkVersion=30)
public final class IdeBinaryImageFixtureGenerator {
    @Test public void writeFixedPixelFixturesWithPlatformCodecs()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File output=new File(app.getCacheDir(),"ide-binary-image-fixtures.zip");
        try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(output))){
            image(zip,"main/res/drawable-mdpi/bi_png.png",8,8,0xffcc1133,0xffffaa00,Bitmap.CompressFormat.PNG);
            image(zip,"debug/res/drawable-mdpi/bi_png.png",8,8,0xff1155cc,0xff11bb88,Bitmap.CompressFormat.PNG);
            image(zip,"main/res/drawable-xhdpi/bi_png.png",16,16,0xff9922aa,0xffeeee11,Bitmap.CompressFormat.PNG);
            image(zip,"main/res/drawable/bi_photo.jpg",13,9,0xff445566,0xffcc7744,Bitmap.CompressFormat.JPEG);
            image(zip,"main/res/drawable/bi_webp.webp",11,7,0xffdd33aa,0xff22bbdd,Bitmap.CompressFormat.WEBP_LOSSLESS);
            Bitmap nine=Bitmap.createBitmap(10,10,Bitmap.Config.ARGB_8888);nine.eraseColor(Color.TRANSPARENT);for(int y=1;y<9;y++)for(int x=1;x<9;x++)nine.setPixel(x,y,(x+y)%2==0?0xff118866:0xffeeaa44);for(int i=3;i<=6;i++){nine.setPixel(i,0,Color.BLACK);nine.setPixel(0,i,Color.BLACK);nine.setPixel(i,9,Color.BLACK);nine.setPixel(9,i,Color.BLACK);}write(zip,"main/res/drawable/bi_stretch.9.png",nine,Bitmap.CompressFormat.PNG);
            image(zip,"probes/oversized.png",4096,1,0xff112233,0xff334455,Bitmap.CompressFormat.PNG);
        }
        assertTrue(output.isFile()&&output.length()>0);
    }
    private static void image(ZipOutputStream zip,String name,int width,int height,int first,int second,Bitmap.CompressFormat format)throws Exception{Bitmap b=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);for(int y=0;y<height;y++)for(int x=0;x<width;x++)b.setPixel(x,y,(x/2+y/2)%2==0?first:second);write(zip,name,b,format);}
    private static void write(ZipOutputStream zip,String name,Bitmap b,Bitmap.CompressFormat format)throws Exception{zip.putNextEntry(new ZipEntry(name));try{assertTrue(b.compress(format,100,zip));}finally{b.recycle();zip.closeEntry();}}
}
