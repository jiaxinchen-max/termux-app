package com.termux.floatingime;

import android.text.InputType;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import java.io.File;
import java.util.Arrays;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class T9InputSessionTest {
    private NativePinyinDecoder decoder;
    private InputSession session;
    private BaseInputConnection editor;
    @Before public void setup() throws Exception {
        decoder=new NativePinyinDecoder(new File(System.getProperty("floatingime.test.dictionary")));
        session=new InputSession();editor=new BaseInputConnection(new View(RuntimeEnvironment.getApplication()),true);
        EditorInfo info=new EditorInfo();info.inputType=InputType.TYPE_CLASS_TEXT;
        session.attach(editor,info);session.decoder(decoder);assertTrue(session.layout(true));
    }
    @After public void close(){session.detach();decoder.close();}
    private void digits(String digits){for(char c:digits.toCharArray())session.press("T9:"+c);}
    private void spelling(String value){int index=session.spellings().indexOf(value);assertTrue(value+session.spellings(),index>=0);session.spelling(index);}
    @Test public void realDictionaryResolvesDigitsToChineseWithoutSubmittingNumbers(){
        digits("64426");assertEquals("",editor.getEditable().toString());
        spelling("ni");spelling("hao");assertEquals("ni'hao",session.raw());assertEquals("你好",session.candidate(0));
        session.choose(0);assertEquals("你好",editor.getEditable().toString());assertEquals("",session.digits());
    }
    @Test public void allRealSyllablesRemainSelectableDespitePredictivePathLimit(){
        String[] words=decoder.spellings();assertTrue(words.length>350);
        for(String word:words) {
            String normalized=word.toLowerCase(java.util.Locale.ROOT);
            T9Composer composer=new T9Composer(words);
            for(char digit:T9Composer.code(word).toCharArray())assertTrue(composer.append(digit));
            assertTrue(normalized+Arrays.toString(words),composer.options().contains(normalized));
        }
    }
    @Test public void sameDigitsCanSelectDifferentPinyin(){
        digits("64");assertTrue(session.spellings().contains("mi"));assertTrue(session.spellings().contains("ni"));
        spelling("mi");assertEquals("mi",session.raw());session.press("BACKSPACE");
        assertEquals("64",session.digits());spelling("ni");assertEquals("ni",session.raw());
    }
    @Test public void backspaceUnfixesLastSyllableBeforeDeletingDigits(){
        digits("64426");spelling("ni");spelling("hao");session.press("BACKSPACE");
        assertEquals("64426",session.digits());assertTrue(session.spellings().contains("hao"));
        session.press("BACKSPACE");assertEquals("6442",session.digits());assertEquals("",editor.getEditable().toString());
    }
    @Test public void realPartialCandidateAndPagingDoNotPrematurelyCommit(){
        digits("64426");spelling("ni");spelling("hao");
        int index=-1;
        for(int p=0;p<50 && index<0;p++) {
            session.page(1);
            for(int n=0;n<InputSession.PAGE_SIZE;n++)if("你".equals(session.candidate(n))) {index=n;break;}
        }
        // Search from the first page as well; candidate ordering belongs to the pinned dictionary.
        if(index<0){session.page(-100);for(int n=0;n<InputSession.PAGE_SIZE;n++)if("你".equals(session.candidate(n)))index=n;}
        assertTrue(index>=0);session.choose(index);assertTrue(session.preedit().startsWith("你"));
        assertEquals("",editor.getEditable().toString());session.choose(0);assertEquals("你好",editor.getEditable().toString());
    }
    @Test public void numericPageTokensAreLiteralEvenWhenT9IsSelected(){
        session.press("6");session.press("4");assertEquals("64",editor.getEditable().toString());assertEquals("",session.digits());
    }
    @Test public void emptyDecoderAndExcessiveDigitsAreKeptLocalAndBounded(){
        session.decoder(null);digits("64426");session.choose(0);assertEquals("64426",session.digits());
        assertEquals("",editor.getEditable().toString());assertFalse(session.layout(false));
        T9Composer composer=new T9Composer(decoder.spellings());
        for(int n=0;n<100;n++)composer.append('7');
        assertEquals(T9Composer.MAX_DIGITS,composer.digits().length());assertTrue(composer.work()<=T9Composer.MAX_WORK+1);
    }
}
