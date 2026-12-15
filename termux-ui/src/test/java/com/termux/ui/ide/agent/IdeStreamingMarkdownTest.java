package com.termux.ui.ide.agent;

import org.junit.Test;
import static org.junit.Assert.*;

public class IdeStreamingMarkdownTest {
 @Test public void proseIsVisibleBeforeNewlineOrMessageCompletion(){assertEquals("你好，正在输出",IdeStreamingMarkdown.visible("你好，正在输出",true));assertEquals("**加粗** 文本",IdeStreamingMarkdown.visible("**加粗** 文本",true));}
 @Test public void unfinishedCodeAndTablesRemainVisibleForEveryPrefix(){
  for(String value:new String[]{"```java\nint value=1;\n", "```java\n~~~\n| x | y |\n", "Name | Value\n- | -\none | two\n", "| A | B |\n| --- | --- |\n| one | two |\n", "before\n\n~~~python\nprint('hello')\n"}){
   for(int end=1;end<=value.length();end++)assertEquals(value.substring(0,end),IdeStreamingMarkdown.visible(value.substring(0,end),true));
  }
 }
 @Test public void incompleteImageSyntaxInsideCodeIsLiteral(){String value="```text\n![not an image](unfinished\n";assertEquals(value,IdeStreamingMarkdown.visible(value,true));}
 @Test public void imageWaitsForBalancedSyntax(){String before="图片前 ";assertEquals(before,IdeStreamingMarkdown.visible(before+"![alt](https://example.com/im(a",true));String done=before+"![alt](https://example.com/im(a).png) 后续";assertEquals(done,IdeStreamingMarkdown.visible(done,true));assertEquals("literal \\![x](",IdeStreamingMarkdown.visible("literal \\![x](",true));}
 @Test public void completedOrInterruptedMessageNeverLosesItsUnfinishedTail(){String value="before\n```java\nunfinished";assertEquals(value,IdeStreamingMarkdown.visible(value,false));}
}
