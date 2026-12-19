package com.termux.ui.wine.artwork;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class PeIconFixtures {
    private PeIconFixtures() { }
    public static byte[] dib32(int color) {
        ByteBuffer b=ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(40).putInt(2).putInt(4).putShort((short)1).putShort((short)32);
        for(int i=0;i<4;i++) b.putInt(40+i*4,color);
        return b.array();
    }
    public static byte[] pe(byte[] icon,boolean wide) {
        int raw=(256+icon.length+511)/512*512;
        ByteBuffer b=ByteBuffer.allocate(512+raw).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort(0,(short)0x5a4d);b.putInt(60,128);b.putInt(128,0x4550);b.putShort(134,(short)1);
        int optional=wide?240:224,dir=wide?112:96;
        b.putShort(148,(short)optional);b.putShort(152,(short)(wide?0x20b:0x10b));
        b.putInt(152+dir-4,16);b.putInt(152+dir+16,0x1000);b.putInt(152+dir+20,raw);
        int section=152+optional;
        b.putInt(section+12,0x1000);b.putInt(section+16,raw);b.putInt(section+20,512);
        int r=512;
        b.putShort(r+14,(short)2);
        b.putInt(r+16,3);b.putInt(r+20,0x80000040);
        b.putInt(r+24,14);b.putInt(r+28,0x80000060);
        b.putShort(r+64+14,(short)1);b.putInt(r+64+16,1);b.putInt(r+64+20,0x80000080);
        b.putShort(r+96+14,(short)1);b.putInt(r+96+16,1);b.putInt(r+96+20,0x800000a0);
        b.putShort(r+128+14,(short)1);b.putInt(r+128+16,0);b.putInt(r+128+20,192);
        b.putShort(r+160+14,(short)1);b.putInt(r+160+16,0);b.putInt(r+160+20,208);
        b.putInt(r+192,0x1100);b.putInt(r+196,icon.length);
        b.putInt(r+208,0x10e0);b.putInt(r+212,20);
        b.putShort(r+224+2,(short)1);b.putShort(r+224+4,(short)1);
        b.put(r+230,(byte)2);b.put(r+231,(byte)2);
        b.putShort(r+234,(short)1);b.putShort(r+236,(short)32);
        b.putInt(r+238,icon.length);b.putShort(r+242,(short)1);
        b.position(r+256);b.put(icon);
        return b.array();
    }
}
