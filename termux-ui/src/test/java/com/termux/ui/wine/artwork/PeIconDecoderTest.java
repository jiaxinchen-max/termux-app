package com.termux.ui.wine.artwork;

import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import static org.junit.Assert.*;

public class PeIconDecoderTest {
    @Test public void dib32ReadsBottomUpPixelsAndAndMask() {
        byte[] icon=PeIconFixtures.dib32(0xff0000ff);
        ByteBuffer.wrap(icon).order(ByteOrder.LITTLE_ENDIAN).putInt(48,0xffff0000).putInt(52,0xff00ff00);
        icon[60]=0x40;
        PeIconDecoder.Pixels p=PeIconDecoder.dib(icon);
        assertNotNull(p);assertEquals(2,p.width);assertEquals(2,p.height);
        assertArrayEquals(new int[]{0xffff0000,0x0000ff00,0xff0000ff,0xff0000ff},p.colors);
    }
    @Test public void zeroAlpha32UsesOpaqueColorsAndTransparencyMask() {
        byte[] icon=PeIconFixtures.dib32(0x00123456);icon[56]=(byte)128;
        PeIconDecoder.Pixels p=PeIconDecoder.dib(icon);
        assertEquals(0xff123456,p.colors[0]);assertEquals(0x00123456,p.colors[2]);
    }
    @Test public void indexedAnd24BitIconsRespectPaletteAndRowPadding() {
        ByteBuffer indexed=ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        indexed.putInt(40).putInt(2).putInt(4).putShort((short)1).putShort((short)1);
        indexed.putInt(40,0x000000ff).putInt(44,0x0000ff00);
        indexed.put(48,(byte)0x40);indexed.put(52,(byte)0x80);
        assertArrayEquals(new int[]{0xff00ff00,0xff0000ff,0xff0000ff,0xff00ff00},PeIconDecoder.dib(indexed.array()).colors);
        ByteBuffer rgb=ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        rgb.putInt(40).putInt(2).putInt(4).putShort((short)1).putShort((short)24);
        rgb.put(50,(byte)255);
        assertEquals(0xffff0000,PeIconDecoder.dib(rgb.array()).colors[0]);
    }
    @Test public void bitfield565ReadsExplicitMasks() {
        ByteBuffer b=ByteBuffer.allocate(68).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(40).putInt(2).putInt(4).putShort((short)1).putShort((short)16).putInt(3);
        b.putInt(40,0xf800).putInt(44,0x7e0).putInt(48,0x1f);
        b.putShort(56,(short)0xf800);
        assertEquals(0xffff0000,PeIconDecoder.dib(b.array()).colors[0]);
    }
    @Test public void rejectsHugeDimensionsCompressionAndMissingMasks() {
        byte[] icon=PeIconFixtures.dib32(0xff123456);
        ByteBuffer.wrap(icon).order(ByteOrder.LITTLE_ENDIAN).putInt(4,Integer.MAX_VALUE);
        assertNull(PeIconDecoder.dib(icon));
        icon=PeIconFixtures.dib32(0);icon[16]=1;assertNull(PeIconDecoder.dib(icon));
        assertNull(PeIconDecoder.dib(new byte[20]));
    }
}
