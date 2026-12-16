package com.termux.ui.activity;

import android.content.Context;
import android.text.Spanned;
import android.widget.TextView;
import androidx.appcompat.view.ContextThemeWrapper;
import com.termux.ui.R;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdeAgentMarkdownBlocksTest {
    private IdeAgentMarkdown markdown;
    @Before public void create(){Context context=new ContextThemeWrapper(RuntimeEnvironment.getApplication(),R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);markdown=new IdeAgentMarkdown(new TextView(context),()->{});}
    @After public void close(){markdown.close();}
    private com.termux.ui.ide.agent.IdeAgentChat.Message code(String path,String... fields)throws Exception{
        com.termux.ui.ide.agent.IdeAgentChat.Buffer buffer=new com.termux.ui.ide.agent.IdeAgentChat.Buffer();String tool=fields.length==1?"write":"edit";
        if(fields.length==1)buffer.toolCode(new org.json.JSONObject().put("id","preview").put("tool",tool).put("path",path).put("field","content").put("text",fields[0]));
        else for(int i=0;i<fields.length;i++)buffer.toolCode(new org.json.JSONObject().put("id","preview").put("tool",tool).put("path",path).put("editIndex",i/2).put("field",i%2==0?"oldText":"newText").put("text",fields[i]));
        buffer.finish();return buffer.snapshot(false).get(0);
    }
    @Test public void toolSourceHasCodeBlocksAndTokenColorsWithoutParsingEmbeddedMarkdown()throws Exception{
        String source="public class Demo {\n String s = \"```java\\n修改前\\n![image](file:///blocked.png)\";\n}\n";
        com.termux.ui.ide.agent.IdeAgentChat.Message message=code("Demo.java",source);Spanned styled=markdown.toolBlocks(message).get(0);
        assertTrue(styled.toString(),styled.toString().contains(source.trim()));
        assertEquals(1,styled.getSpans(0,styled.length(),io.noties.markwon.core.spans.CodeBlockSpan.class).length);
        assertTrue(styled.getSpans(0,styled.length(),android.text.style.ForegroundColorSpan.class).length>0);
        assertEquals(0,styled.getSpans(0,styled.length(),io.noties.markwon.image.AsyncDrawableSpan.class).length);
        assertEquals("Demo.java\n\n"+source,message.text);long parsed=markdown.statistics()[0];assertSame(styled,markdown.toolBlocks(message).get(0));assertEquals(parsed,markdown.statistics()[0]);
    }
    @Test public void editSectionsKeepSourceBoundariesAndUnknownLanguagesRemainCode()throws Exception{
        com.termux.ui.ide.agent.IdeAgentChat.Message message=code("code.unknown","修改后\n```\nold","new\n![x](x)","","last");Spanned styled=markdown.toolBlocks(message).get(0);
        assertEquals(3,styled.getSpans(0,styled.length(),io.noties.markwon.core.spans.CodeBlockSpan.class).length);
        assertTrue(styled.toString().contains("（空内容）"));assertTrue(styled.toString().contains("修改后\n```\nold"));assertTrue(styled.toString().contains("![x](x)"));
        assertEquals(0,styled.getSpans(0,styled.length(),io.noties.markwon.image.AsyncDrawableSpan.class).length);
    }
    @Test public void aliasesInNormalFencesUseExistingGrammar(){Spanned styled=markdown.blocks("```js\nconst value = 42;\n```",false,false).get(0);assertTrue(styled.getSpans(0,styled.length(),android.text.style.ForegroundColorSpan.class).length>0);}
    @Test public void preservesWholeFormattedMessageTablesLinksAndUnicode(){
        String code="int number = 42;\n".repeat(2000);
        List<Spanned> blocks=markdown.blocks("```java\n"+code+"```\n\n[link][r]\n\n[r]: https://example.org",false,false);
        StringBuilder plain=new StringBuilder();Set<String> spans=new HashSet<>();
        for(Spanned block:blocks){assertEquals(1,blocks.size());plain.append(block);for(Object span:block.getSpans(0,block.length(),Object.class))spans.add(span.getClass().getSimpleName());}
        assertTrue(plain.toString(),plain.toString().contains(code.trim()));assertTrue(spans.toString(),spans.contains("CodeBlockSpan"));assertTrue(spans.contains("LinkSpan"));assertTrue(spans.contains("ForegroundColorSpan"));
        blocks=markdown.blocks("😀正文".repeat(20000),false,true);plain.setLength(0);
        for(Spanned block:blocks){assertEquals(1,blocks.size());assertFalse(Character.isHighSurrogate(block.charAt(block.length()-1)));plain.append(block);}
        assertEquals("😀正文".repeat(20000),plain.toString());
        assertTrue(markdown.blocks("| A | B |\n| --- | --- |\n| v | x |",false,false).stream().anyMatch(b->b.getSpans(0,b.length(),io.noties.markwon.ext.tables.TableSpan.class).length>0));
    }
    @Test public void completedMessagesReuseCacheWhileChangedMessagesReparse(){
        String source="**completed**\n\n```java\nint n=1;\n```\n\ntail";
        markdown.blocks(source,false,false);long before=markdown.statistics()[0];
        markdown.blocks(source,false,false);long[] after=markdown.statistics();
        assertEquals(before,after[0]);assertTrue(after[1]>0);
        markdown.trimFragments(1);assertTrue(markdown.statistics()[2]<=1);
    }
    @Test public void unfinishedCodeAndTableAreVisibleDuringStreaming()throws Exception {
        for(String source:Arrays.asList("visible\n\n```java\nint unfinished", "| Name | Value |\n| --- | --- |\n| received | text |\n")){
            List<Spanned> blocks=markdown.blocks(source,true,false);assertEquals(1,blocks.size());
            Spanned text=blocks.get(0);
            if(source.contains("unfinished"))assertTrue(text.toString().contains("unfinished"));
            else{
                java.lang.reflect.Field field=io.noties.markwon.ext.tables.TableRowSpan.class.getDeclaredField("cells");field.setAccessible(true);
                StringBuilder cells=new StringBuilder();for(io.noties.markwon.ext.tables.TableRowSpan row:text.getSpans(0,text.length(),io.noties.markwon.ext.tables.TableRowSpan.class))for(Object cell:(List<?>)field.get(row))cells.append(((io.noties.markwon.ext.tables.TableRowSpan.Cell)cell).text());
                assertTrue(cells.toString(),cells.toString().contains("received"));
            }
        }
    }
    @Test public void recycledImagesNeverShareTheirDrawableOrViewCallbacks(){
        Spanned cached=markdown.blocks("![fixture](data:image/png;base64,AAAA)",false,false).get(0);
        TextView first=new TextView(RuntimeEnvironment.getApplication()),second=new TextView(RuntimeEnvironment.getApplication());
        markdown.bind(first,cached);markdown.bind(second,cached);
        io.noties.markwon.image.AsyncDrawableSpan original=cached.getSpans(0,cached.length(),io.noties.markwon.image.AsyncDrawableSpan.class)[0];
        io.noties.markwon.image.AsyncDrawableSpan a=((Spanned)first.getText()).getSpans(0,first.length(),io.noties.markwon.image.AsyncDrawableSpan.class)[0];
        io.noties.markwon.image.AsyncDrawableSpan b=((Spanned)second.getText()).getSpans(0,second.length(),io.noties.markwon.image.AsyncDrawableSpan.class)[0];
        assertNotSame(original.getDrawable(),a.getDrawable());assertNotSame(a.getDrawable(),b.getDrawable());
        markdown.unbind(first);assertEquals(0,first.length());assertEquals(cached.toString(),second.getText().toString());markdown.unbind(second);
    }
    @Test public void incrementalTextRetainsTheAlreadyLoadedImage(){
        TextView target=new TextView(RuntimeEnvironment.getApplication());String image="![fixture](data:image/png;base64,AAAA)";
        markdown.bind(target,markdown.blocks(image+"\n\nfirst",true,false).get(0));
        io.noties.markwon.image.AsyncDrawable drawable=((Spanned)target.getText()).getSpans(0,target.length(),io.noties.markwon.image.AsyncDrawableSpan.class)[0].getDrawable();
        markdown.bind(target,markdown.blocks(image+"\n\nfirst and more text",true,false).get(0));
        io.noties.markwon.image.AsyncDrawable retained=((Spanned)target.getText()).getSpans(0,target.length(),io.noties.markwon.image.AsyncDrawableSpan.class)[0].getDrawable();
        assertSame("Appending text restarted the image loader",drawable,retained);markdown.unbind(target);
    }
    @Test public void tableRowsHaveFullHeightBeforeTheirFirstVisibleDrawAndAfterWidthChanges()throws Exception {
        TextView target=new TextView(RuntimeEnvironment.getApplication());target.setTextSize(18);
        String table="| Name | Description |\n| --- | --- |\n| A | "+"Wrapped cell content. ".repeat(10)+" |\n\nTAIL";
        java.lang.reflect.Field layouts=io.noties.markwon.ext.tables.TableRowSpan.class.getDeclaredField("layouts");layouts.setAccessible(true);
        for(int width:Arrays.asList(480,260,480)){
            target.setMinWidth(width);target.setMaxWidth(width);
            for(int update=0;update<3;update++){
                markdown.bind(target,markdown.blocks(table+" word".repeat(update),true,false,"table").get(0));
                Spanned bound=(Spanned)target.getText();io.noties.markwon.ext.tables.TableRowSpan[] rows=bound.getSpans(0,bound.length(),io.noties.markwon.ext.tables.TableRowSpan.class);assertEquals(2,rows.length);
                for(io.noties.markwon.ext.tables.TableRowSpan row:rows){assertFalse("First measure has no cell layouts",((List<?>)layouts.get(row)).isEmpty());android.graphics.Paint.FontMetricsInt metrics=new android.graphics.Paint.FontMetricsInt();assertEquals(width,row.getSize(target.getPaint(),bound,bound.getSpanStart(row),bound.getSpanEnd(row),metrics));assertTrue(metrics.descent-metrics.ascent>0);}
            }
        }
        markdown.unbind(target);
    }
    @Test public void tableCallbacksAreIsolatedPerMessageAndReleasedOnRecycle()throws Exception {
        String source="| A | B |\n| --- | --- |\n| v | x |";
        Spanned left=markdown.blocks(source,false,false,new Object()).get(0);
        Spanned right=markdown.blocks(source,false,false,new Object()).get(0);
        io.noties.markwon.ext.tables.TableRowSpan a=left.getSpans(0,left.length(),io.noties.markwon.ext.tables.TableRowSpan.class)[0];
        io.noties.markwon.ext.tables.TableRowSpan b=right.getSpans(0,right.length(),io.noties.markwon.ext.tables.TableRowSpan.class)[0];assertNotSame(a,b);
        TextView target=new TextView(RuntimeEnvironment.getApplication());markdown.bind(target,left);
        java.lang.reflect.Field invalidator=a.getClass().getDeclaredField("invalidator");invalidator.setAccessible(true);assertNotNull(invalidator.get(a));
        markdown.unbind(target);assertNull("Recycled table retained its TextView",invalidator.get(a));
    }
    @Test public void semanticPartitionsKeepSameVisibleTextAsWholeMarkdown()throws Exception {
        java.lang.reflect.Field field=markdown.getClass().getDeclaredField("markwon");field.setAccessible(true);io.noties.markwon.Markwon engine=(io.noties.markwon.Markwon)field.get(markdown);
        for(String source:Arrays.asList("# heading\n\n**text**\n\nend", "- one\n\n  continued\n\n- two\n\nend", "> one\n\n> two\n\nend", "```java\nint x=1;\n\nint y=2;\n```\n\nend", "[label][r]\n\ntext\n\n[r]: https://example.org")){
            StringBuilder actual=new StringBuilder();for(Spanned block:markdown.blocks(source,false,false))actual.append(block);
            assertEquals(source,engine.toMarkdown(source).toString(),actual.toString());
        }
    }
}
