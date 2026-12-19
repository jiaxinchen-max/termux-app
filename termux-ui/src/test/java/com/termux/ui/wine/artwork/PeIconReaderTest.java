package com.termux.ui.wine.artwork;

import org.junit.Test;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import static org.junit.Assert.*;

public class PeIconReaderTest {
    private PeIconReader reader(byte[] source) {
        return new PeIconReader(new PeIconReader.Source() {
            public long length(){return source.length;}
            public void read(long offset,byte[] bytes){System.arraycopy(source,(int)offset,bytes,0,bytes.length);}
        });
    }
    @Test public void extractsExactIconBytesFromPe32AndPe64() throws Exception {
        byte[] icon=PeIconFixtures.dib32(0xff123456);
        for(boolean wide:new boolean[]{false,true}) {
            java.util.List<byte[]> actual=reader(PeIconFixtures.pe(icon,wide)).read();
            assertEquals(1,actual.size()); assertArrayEquals(icon,actual.get(0));
        }
    }
    @Test public void missingIconIsAnEmptyResult() throws Exception {
        byte[] file=PeIconFixtures.pe(PeIconFixtures.dib32(0),false);
        file[512+14]=0;
        assertTrue(reader(file).read().isEmpty());
    }

    @Test public void extractsNamedIconGroupsAlongsideNumericIconResources() throws Exception {
        byte[] icon=PeIconFixtures.dib32(0xff123456);
        byte[] file=PeIconFixtures.pe(icon,false);
        // The group directory can name its entry MAINICON rather than assigning a number.
        ByteBuffer b=ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort(512+96+12,(short)1).putShort(512+96+14,(short)0)
            .putInt(512+96+16,0x80000000 | 384);
        b.position(512+384);b.putShort((short)8);
        for(char c:"MAINICON".toCharArray()) b.putChar(c);
        java.util.List<byte[]> actual=reader(file).read();
        assertEquals(1,actual.size());assertArrayEquals(icon,actual.get(0));
    }
    @Test public void truncationAndInvalidResourceOffsetsFailBoundedly() throws Exception {
        byte[] file=PeIconFixtures.pe(PeIconFixtures.dib32(0),false);
        for(int length:new int[]{0,2,63,128,151,223,511,600,900}) reject(Arrays.copyOf(file,length));
        byte[] broken=file.clone();ByteBuffer.wrap(broken).order(ByteOrder.LITTLE_ENDIAN).putInt(512+192,0xfffffff0);
        reject(broken);
        broken=file.clone();broken[512+14]=(byte)255;broken[512+15]=(byte)255;reject(broken);
    }
    @Test public void invalidHeadersAndOversizedIconsCannotAllocateTheirDeclaredSize() throws Exception {
        byte[] file=PeIconFixtures.pe(PeIconFixtures.dib32(0),false);
        byte[] broken=file.clone();broken[0]=0;reject(broken);
        broken=file.clone();ByteBuffer.wrap(broken).order(ByteOrder.LITTLE_ENDIAN).putInt(60,Integer.MAX_VALUE);reject(broken);
        broken=file.clone();ByteBuffer.wrap(broken).order(ByteOrder.LITTLE_ENDIAN).putInt(512+196,Integer.MAX_VALUE);
        assertTrue(reader(broken).read().isEmpty());
    }
    private void reject(byte[] file) throws Exception {
        try {reader(file).read();fail("invalid input accepted");}catch(IOException expected){}
    }
}
