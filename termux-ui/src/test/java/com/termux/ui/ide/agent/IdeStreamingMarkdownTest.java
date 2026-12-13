package com.termux.ui.ide.agent;

import org.junit.Test;
import static org.junit.Assert.*;

public class IdeStreamingMarkdownTest {
 @Test public void proseIsVisibleBeforeNewlineOrMessageCompletion(){assertEquals("你好，正在输出",IdeStreamingMarkdown.visible("你好，正在输出",true));assertEquals("**加粗** 文本",IdeStreamingMarkdown.visible("**加粗** 文本",true));}
 @Test public void fenceWaitsForItsCloseButDoesNotHoldEarlierProse(){String before="先显示。\n\n",code="```java\nint value=1;\n";assertEquals(before,IdeStreamingMarkdown.visible(before+code,true));assertEquals(before,IdeStreamingMarkdown.visible(before+code+"```",true));String done=before+code+"```\n继续";assertEquals(done,IdeStreamingMarkdown.visible(done,true));}
 @Test public void fenceMarkersInsideCodeDoNotEndTheBlock(){String value="```java\n~~~\n| x | y |\n";assertEquals("",IdeStreamingMarkdown.visible(value,true));assertEquals(value,IdeStreamingMarkdown.visible(value,false));}
 @Test public void tableAppearsTogetherThenFollowingTextStreams(){String before="表格前\n\n",table="| Name | Value |\n| --- | --- |\n| hello | world |\n";assertEquals(before,IdeStreamingMarkdown.visible(before+table,true));assertEquals(before,IdeStreamingMarkdown.visible(before+table+"| next",true));assertEquals(before+table+"\n后续文字",IdeStreamingMarkdown.visible(before+table+"\n后续文字",true));}
 @Test public void tableWithoutOuterPipesAndShortDividerWaits(){String table="Name | Value\n- | -\none | two\n";assertEquals("",IdeStreamingMarkdown.visible("Name | Val",true));assertEquals("",IdeStreamingMarkdown.visible(table,true));assertEquals(table+"\nnext",IdeStreamingMarkdown.visible(table+"\nnext",true));}
 @Test public void imageWaitsForBalancedSyntax(){String before="图片前 ";assertEquals(before,IdeStreamingMarkdown.visible(before+"![alt](https://example.com/im(a",true));String done=before+"![alt](https://example.com/im(a).png) 后续";assertEquals(done,IdeStreamingMarkdown.visible(done,true));assertEquals("literal \\![x](",IdeStreamingMarkdown.visible("literal \\![x](",true));}
 @Test public void completedOrInterruptedMessageNeverLosesItsUnfinishedTail(){String value="before\n```java\nunfinished";assertEquals(value,IdeStreamingMarkdown.visible(value,false));}
}
