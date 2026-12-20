package com.termux.floatingime;

import org.junit.*;
import java.io.File;
import java.io.IOException;
import static org.junit.Assert.*;

public class NativePinyinDecoderTest {
    private NativePinyinDecoder decoder;
    @Before public void open() throws Exception { decoder=new NativePinyinDecoder(new File(System.getProperty("floatingime.test.dictionary"))); }
    @After public void close(){if(decoder!=null)decoder.close();}
    @Test public void decodesRealOfflinePhrases(){
        String[][] examples={{"nihao","你好"},{"zhongguo","中国"},{"ceshi","测试"},{"zhongwen","中文"},{"xi'an","西安"}};
        for(String[] pair:examples){PinyinDecoder.State s=decoder.search(pair[0]);assertTrue(s.count>0);assertEquals(pair[1],s.best);assertEquals(pair[0].length(),s.decoded);}
    }
    @Test public void partialChoiceKeepsUnconvertedSyllables(){
        PinyinDecoder.State s=decoder.search("nihao");int index=-1;
        for(int i=1;i<s.count;i++)if(decoder.candidate(i).equals("你")){index=i;break;}
        assertTrue(index>0);s=decoder.choose(index);
        assertEquals(1,s.fixed);assertEquals(2,s.syllables);assertEquals(2,s.consumed);assertEquals("你好",s.best);
        s=decoder.choose(0);assertEquals(2,s.fixed);assertEquals(1,s.count);
    }
    @Test public void candidatesBeyondFirstPageAreAvailable(){
        PinyinDecoder.State s=decoder.search("shi");assertTrue(s.count>8);
        assertFalse(decoder.candidate(8).isEmpty());assertFalse(decoder.candidate(s.count-1).isEmpty());
    }
    @Test public void rejectsInvalidInputsAndIndicesWithoutNativeCrash(){
        for(String raw:new String[]{"","你好","abc\u0000def","A","a?","aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})assertEquals(0,decoder.search(raw).count);
        PinyinDecoder.State s=decoder.search("nihao");assertEquals("",decoder.candidate(-1));assertEquals("",decoder.candidate(Integer.MAX_VALUE));
        assertEquals(s.best,decoder.choose(Integer.MAX_VALUE).best);assertEquals(s.best,decoder.choose(-1).best);
    }
    @Test public void preservesUndecodedTailPosition(){
        PinyinDecoder.State s=decoder.search("nihaozzz");assertTrue(s.decoded>0);assertTrue(s.decoded<9);
        assertFalse(s.best.isEmpty());
    }
    @Test public void closedDecoderCanBeReopenedAndMissingDictionaryFailsCleanly() throws Exception {
        decoder.close();decoder.close();
        try{new NativePinyinDecoder(new File("/missing-pinyin-dictionary"));fail();}catch(IOException expected){ }
        decoder=new NativePinyinDecoder(new File(System.getProperty("floatingime.test.dictionary")));
        assertEquals("你好",decoder.search("nihao").best);
    }
    @Test public void fullLengthPinyinStaysBounded(){
        for(int i=1;i<=32;i++){StringBuilder s=new StringBuilder();for(int j=0;j<i;j++)s.append((j&1)==0?'n':'i');PinyinDecoder.State state=decoder.search(s.toString());assertTrue(state.decoded<=i);assertTrue(state.best.length()<=16);}
    }
    @Test public void failedNativeInitializationCanBeCleanedUpAndRetried() throws Exception {
        java.lang.reflect.Method open=NativePinyinDecoder.class.getDeclaredMethod("openNative",String.class);open.setAccessible(true);
        assertEquals(false,open.invoke(null,"/missing-pinyin-dictionary"));
        assertEquals(true,open.invoke(null,System.getProperty("floatingime.test.dictionary")));
        assertEquals("你好",decoder.search("nihao").best);
    }
    @Test public void selectingWordsDoesNotCreateUserDictionaryOrHistory() throws Exception {
        decoder.close();java.nio.file.Path dir=java.nio.file.Files.createTempDirectory("ime-no-learning");
        java.nio.file.Path dict=dir.resolve("system.dat");java.nio.file.Files.copy(new File(System.getProperty("floatingime.test.dictionary")).toPath(),dict);
        try {
            decoder=new NativePinyinDecoder(dict.toFile());decoder.search("nihao");decoder.choose(0);decoder.close();
            assertArrayEquals(new String[]{"system.dat"},dir.toFile().list());
        } finally {java.nio.file.Files.deleteIfExists(dict);java.nio.file.Files.deleteIfExists(dir);}
    }
}
