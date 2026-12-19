package com.termux.ui.wine.artwork;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

/** PNG icons and uncompressed/bitfield Windows icon DIBs, with a one-megapixel bound. */
public final class PeIconDecoder {
    private PeIconDecoder() { }
    public static Bitmap decode(byte[] bytes, int targetPixels) {
        if (bytes.length < 8 || bytes.length > PeIconReader.MAX_ICON_BYTES || targetPixels <= 0) return null;
        try {
            if (PeIconReader.u32(bytes, 0) == 0x474e5089L && PeIconReader.u32(bytes, 4) == 0x0a1a0a0dL) {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                if (!dimensions(options.outWidth, options.outHeight)) return null;
                options.inJustDecodeBounds = false;
                options.inSampleSize = 1;
                while (Math.max(options.outWidth, options.outHeight) / (options.inSampleSize * 2) >= targetPixels)
                    options.inSampleSize *= 2;
                return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            }
            Pixels dib = dib(bytes);
            if (dib == null) return null;
            Bitmap full = Bitmap.createBitmap(dib.colors, dib.width, dib.height, Bitmap.Config.ARGB_8888);
            int largest = Math.max(dib.width, dib.height);
            if (largest <= targetPixels) return full;
            Bitmap scaled = Bitmap.createScaledBitmap(full, Math.max(1, dib.width * targetPixels / largest),
                Math.max(1, dib.height * targetPixels / largest), true);
            if (scaled != full) full.recycle();
            return scaled;
        } catch (RuntimeException | OutOfMemoryError invalid) { return null; }
    }

    static Pixels dib(byte[] bytes) {
        if (bytes.length < 40) return null;
        long header = PeIconReader.u32(bytes, 0);
        if (header != 40 && header != 108 && header != 124 && header != 52 && header != 56) return null;
        if (header > bytes.length) return null;
        int width = (int)PeIconReader.u32(bytes, 4), doubleHeight = (int)PeIconReader.u32(bytes, 8);
        if (doubleHeight == Integer.MIN_VALUE || (doubleHeight & 1) != 0) return null;
        int height = Math.abs(doubleHeight) / 2;
        if (!dimensions(width, height) || PeIconReader.u16(bytes, 12) != 1) return null;
        int bits = PeIconReader.u16(bytes, 14);
        long compression = PeIconReader.u32(bytes, 16);
        if (bits != 1 && bits != 4 && bits != 8 && bits != 16 && bits != 24 && bits != 32) return null;
        if (compression != 0 && !(compression == 3 && (bits == 16 || bits == 32))) return null;
        int start = (int)header;
        long red=0, green=0, blue=0, alpha=0;
        if (compression == 3) {
            int mask = header == 40 ? start : 40;
            if (mask + 12 > bytes.length) return null;
            red=PeIconReader.u32(bytes,mask); green=PeIconReader.u32(bytes,mask+4); blue=PeIconReader.u32(bytes,mask+8);
            if (header >= 56) alpha=PeIconReader.u32(bytes,52);
            if (header == 40) start += 12;
            if (!validMask(red,bits) || !validMask(green,bits) || !validMask(blue,bits)
                    || (alpha != 0 && !validMask(alpha,bits)) || (red & green) != 0 || (red & blue) != 0
                    || (green & blue) != 0 || ((red | green | blue) & alpha) != 0) return null;
        }
        int[] palette=null;
        long used=PeIconReader.u32(bytes,32);
        if (bits <= 8) {
            int count = used == 0 ? 1 << bits : (int)used;
            if (used > (1 << bits) || count <= 0 || start + count * 4 > bytes.length) return null;
            palette=new int[count];
            for (int i=0;i<count;i++) palette[i]=0xff000000 | ((int)PeIconReader.u32(bytes,start+i*4) & 0xffffff);
            start += count * 4;
        } else if (used != 0) return null;
        int stride = ((width * bits + 31) / 32) * 4;
        int maskStride = ((width + 31) / 32) * 4;
        long maskStart = (long)start + stride * height;
        if (maskStart > bytes.length || (bits != 32 && maskStart + (long)maskStride * height > bytes.length)) return null;
        int[] colors=new int[width*height];
        boolean hasAlpha=false;
        for (int y=0;y<height;y++) for (int x=0;x<width;x++) {
            int at=start+(doubleHeight < 0 ? y : height-1-y)*stride;
            int color;
            if (bits <= 8) {
                int index=(bytes[at+x*bits/8] >>> (8-bits-(x*bits)%8)) & ((1<<bits)-1);
                if (index >= palette.length) return null;
                color=palette[index];
            } else if (bits == 24) {
                at+=x*3;
                color=0xff000000 | ((bytes[at+2]&255)<<16) | ((bytes[at+1]&255)<<8) | (bytes[at]&255);
            } else {
                at+=x*bits/8;
                long value=bits == 16 ? PeIconReader.u16(bytes,at) : PeIconReader.u32(bytes,at);
                if (compression == 3) color=(channel(value,alpha,255)<<24) | (channel(value,red,0)<<16)
                    | (channel(value,green,0)<<8) | channel(value,blue,0);
                else if (bits == 32) color=(int)value;
                else color=0xff000000 | (channel(value,0x7c00,0)<<16) | (channel(value,0x3e0,0)<<8) | channel(value,0x1f,0);
            }
            if ((color >>> 24) != 0) hasAlpha=true;
            colors[y*width+x]=color;
        }
        boolean maskAvailable=maskStart+(long)maskStride*height <= bytes.length;
        for (int y=0;y<height;y++) for (int x=0;x<width;x++) {
            int i=y*width+x;
            if (bits == 32 && !hasAlpha) colors[i] |= 0xff000000;
            if (maskAvailable) {
                int at=(int)maskStart+(doubleHeight < 0 ? y : height-1-y)*maskStride+x/8;
                if ((bytes[at] & (0x80 >>> (x%8))) != 0) colors[i] &= 0xffffff;
            }
        }
        return new Pixels(width,height,colors);
    }
    private static boolean validMask(long mask,int bits) {
        if (mask == 0 || (bits < 32 && mask >>> bits != 0)) return false;
        long shifted=mask >>> Long.numberOfTrailingZeros(mask);
        return (shifted & (shifted+1)) == 0;
    }
    private static int channel(long value,long mask,int absent) {
        if (mask == 0) return absent;
        int shift=Long.numberOfTrailingZeros(mask);
        long range=mask >>> shift;
        return (int)(((value & mask) >>> shift)*255/range);
    }
    private static boolean dimensions(int width,int height) { return width>0 && height>0 && width<=1024 && height<=1024; }
    static final class Pixels {
        final int width,height; final int[] colors;
        Pixels(int width,int height,int[] colors) { this.width=width; this.height=height; this.colors=colors; }
    }
}
