package com.termux.ui.ide;

import android.content.Context;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import com.termux.ui.components.DownloadControl;
import io.github.rosemoe.sora.lang.styling.*;
import io.github.rosemoe.sora.lang.styling.span.*;
import io.github.rosemoe.sora.text.Content;
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;
import java.io.*;
import java.util.*;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeIncrementalSyntaxDeviceTest {
 @Test(timeout=180000) public void originalDocumentIncrementalEditsMatchColdTreesAcrossLanguagesAndRelease()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IncrementalSyntaxPlugin plugin=(IncrementalSyntaxPlugin)IdeSyntaxPlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});long started=SystemClock.elapsedRealtime();int comparisons=0;Map<String,String> languages=new LinkedHashMap<>();languages.put("Demo.java","class Demo {\n String s=\"😀 #fff\";\n int value=1;\n void f(){ value++; }\n}\n");languages.put("layout.xml","<LinearLayout title=\"😀 #fff\">\n <TextView text=\"value\"/>\n</LinearLayout>\n");languages.put("data.json","{\n \"emoji\":\"😀 #fff\",\n \"value\":1\n}\n");languages.put("main.kts","fun main() {\n val value=1\n println(\"😀 #fff\")\n}\n");languages.put("app.log","11-30 10:22:33.123 1000 1001 E Demo: value 😀\n");
  for(Map.Entry<String,String> language:languages.entrySet())for(String separator:Arrays.asList("\n","\r\n","\r")){
   String initial=language.getValue().replace("\n",separator);List<String> snapshots=new ArrayList<>(Arrays.asList(initial,initial.replace("value","renamed"),initial.replace("😀","😁"),initial.replace("#fff","#123456"),"\n"+initial,initial+"\n",initial.substring(0,initial.length()/2),"",initial,initial));
   try(IncrementalSyntaxPlugin.Session session=plugin.openDocument(language.getKey())){
    long changed=0;String previous=null;
    for(String text:snapshots){Styles actual=session.analyze(text,Collections.emptyMap(),Collections.emptyList()),cold=plugin.analyze(language.getKey(),text);assertEquals(language.getKey()+" sep="+separator.replace("\r","CR").replace("\n","LF"),signature(text,cold),signature(text,actual));if(previous!=null&&!previous.equals(text))changed++;previous=text;comparisons++;}
    assertEquals(Long.valueOf(1),session.statistics().get("fullParses"));assertEquals(Long.valueOf(changed),session.statistics().get("incrementalParses"));assertTrue(session.statistics().get("unchanged")>0);
    Map<String,Integer> definitions=Collections.singletonMap("ink",0xff123456);List<String> palette=Collections.singletonList("{\"types\":[\"java\",\"xml\",\"json\",\"kt\",\"kts\",\"log\"],\"styles\":{\"string\":{\"fg\":\"@ink\",\"maybeHexColor\":true},\"keyword\":\"#123456\"}}");Styles recolored=session.analyze(initial,definitions,palette);assertEquals(signature(initial,plugin.analyze(language.getKey(),initial,definitions,palette)),signature(initial,recolored));assertEquals(Long.valueOf(1),session.statistics().get("fullParses"));comparisons++;
   }
  }
  List<IncrementalSyntaxPlugin.Session> live=new ArrayList<>();try{for(int i=0;i<16;i++)live.add(plugin.openDocument("Capacity.java"));try{plugin.openDocument("Overflow.java");fail("session capacity");}catch(IllegalArgumentException expected){}}finally{for(IncrementalSyntaxPlugin.Session s:live){s.close();s.close();assertEquals(Long.valueOf(1),s.statistics().get("closed"));}}
  IncrementalSyntaxPlugin.Session cancelled=plugin.openDocument("Cancelled.java");cancelled.analyze("class A {}",Collections.emptyMap(),Collections.emptyList());Thread.currentThread().interrupt();try{cancelled.analyze("class B {}",Collections.emptyMap(),Collections.emptyList());fail("cancellation");}catch(InterruptedIOException expected){}finally{Thread.interrupted();cancelled.close();}assertEquals(Long.valueOf(1),cancelled.statistics().get("closed"));try{cancelled.analyze("",Collections.emptyMap(),Collections.emptyList());fail("closed session");}catch(IllegalStateException expected){}
  try(IncrementalSyntaxPlugin.Session recovered=plugin.openDocument("Recovery.java")){try{recovered.analyze(String.join("",Collections.nCopies(128*1024+1,"x")),Collections.emptyMap(),Collections.emptyList());fail("size limit");}catch(IllegalArgumentException expected){}assertEquals(signature("class R {}",plugin.analyze("Recovery.java","class R {}")),signature("class R {}",recovered.analyze("class R {}",Collections.emptyMap(),Collections.emptyList())));}
  IdeNativeThemeDeviceTest.write(new File(app.getCacheDir(),"ide-incremental-engine.json"),new JSONObject().put("status","passed").put("cold_style_and_block_comparisons",comparisons).put("languages",5).put("lf_crlf_cr_surrogate_and_whole_replacements",true).put("original_old_tree_parse_reused",true).put("same_text_palette_reuses_tree",true).put("session_capacity_cancel_close_and_recovery",true).put("native_libraries_rebuilt",false).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
 }
 @Test(timeout=60000) public void jsonScalarEditsReuseUnchangedQueriesAndMatchColdResults() throws Exception {
  IncrementalSyntaxPlugin plugin = (IncrementalSyntaxPlugin) IdeSyntaxPluginDeviceTest.candidate();
  String filename = "data.json";
  String original = "{\n    \"count\": 1234,\n    \"name\": \"😀 test\",\n    \"nested\": {\n        \"enabled\": true\n    }\n}\n";
  Map<String, Integer> colors = Collections.emptyMap();
  List<String> palette = Collections.emptyList();
  int rows = new Content(original).getLineCount();
  try (IncrementalSyntaxPlugin.Session session = plugin.openDocument(filename)) {
   Styles initial = session.analyze(original, colors, palette);
   assertEquals(Long.valueOf(rows), session.statistics().get("queriedRows"));
   initial.spans.read().getSpansOnLine(2).get(0).setStyle(0L);

   String edited = original.replace("1234", "1934");
   assertEquals(signature(edited, plugin.analyze(filename, edited)),
       signature(edited, session.analyze(edited, colors, palette)));
   assertEquals(Long.valueOf(rows + 1), session.statistics().get("queriedRows"));
   assertEquals(Long.valueOf(rows - 1), session.statistics().get("reusedRows"));
   assertEquals(signature(edited, plugin.analyze(filename, edited)),
       signature(edited, session.analyze(edited, colors, palette)));
   assertEquals(Long.valueOf(rows + 1), session.statistics().get("queriedRows"));

   String structural = edited.replace("1934", "[1934]");
   assertEquals(signature(structural, plugin.analyze(filename, structural)),
       signature(structural, session.analyze(structural, colors, palette)));
   assertEquals(Long.valueOf(rows + 2), session.statistics().get("queriedRows"));
   String invalid = structural.replace("\"😀 test\"", "\"😀 test");
   assertEquals(signature(invalid, plugin.analyze(filename, invalid)),
       signature(invalid, session.analyze(invalid, colors, palette)));
   assertEquals(Long.valueOf(rows * 2 + 2), session.statistics().get("queriedRows"));
  }
 }
 @Test(timeout=90000) public void multilineAndOtherLanguageEditsReuseOnlyProvenRows() throws Exception {
  IncrementalSyntaxPlugin plugin = (IncrementalSyntaxPlugin) IdeSyntaxPluginDeviceTest.candidate();
  for (String separator : Arrays.asList("\n", "\r\n", "\r")) {
   checkReuse(plugin, "data.json", "{\n    \"lead\": 0,\n    \"value\": 1,\n    \"tail\": true\n}\n",
       "\"value\": 1", "\"value\": [\n        2,\n        3\n    ]", separator);
   checkReuse(plugin, "layout.xml", "<root>\n    <item name='before' />\n    <!-- old body -->\n    <after />\n</root>\n",
       "old body", "new 😀\n    second line", separator);
   checkReuse(plugin, "Main.java", "class Main {\n    int x = 2;\n    /* old body */\n    int y = 3;\n}\n",
       "old body", "new 😀\n    second line", separator);
  }
  checkReuse(plugin, "main.kts", "val before = 2\n/* old body */\nval after = 3\nprintln(after)\n",
      "old body", "new body\nstill a comment", "\n");
  checkReuse(plugin, "logcat.log", "11-30 10:22:33.123 1000 1001 E Snake: old\n"
      + "11-30 10:22:33.124 1000 1001 I Snake: after\n", "E Snake: old", "W Snake: new 😀", "\n");
  checkFallback(plugin, "Main.java", "class Main {\n    int old = 7;\n    void run() { old++; }\n}\n",
      "int old", "int renamed", Collections.emptyList());
  checkFallback(plugin, "main.kt", "val old = 2\nval next = \"before ${old}\"\nprintln(next)\n",
      "${old}", "${old + 1}", Collections.emptyList());
  checkFallback(plugin, "data.json", "{\n    \"first\": 1,\n    \"next\": 2\n}\n", "1", "123",
      Collections.singletonList("{\"types\":[\"json\"],\"local.definitions\":[\"number\"]}"));
 }
 private static void checkReuse(IncrementalSyntaxPlugin plugin, String name, String source,
                                String original, String replacement, String separator) throws Exception {
  String start = source.replace("\n", separator);
  String edited = source.replace(original, replacement).replace("\n", separator);
  try (IncrementalSyntaxPlugin.Session session = plugin.openDocument(name)) {
   session.analyze(start, Collections.emptyMap(), Collections.emptyList());
   long before = session.statistics().get("queriedRows");
   Styles result = session.analyze(edited, Collections.emptyMap(), Collections.emptyList());
   assertEquals(name, signature(edited, plugin.analyze(name, edited)), signature(edited, result));
   long queried = session.statistics().get("queriedRows") - before;
   assertTrue(name + " queried " + queried + " rows", queried > 0 && queried < new Content(edited).getLineCount());
   Styles restored = session.analyze(start, Collections.emptyMap(), Collections.emptyList());
   assertEquals(name + " reverse edit", signature(start, plugin.analyze(name, start)), signature(start, restored));
  }
 }
 private static void checkFallback(IncrementalSyntaxPlugin plugin, String name, String source,
                                    String before, String after, List<String> palette) throws Exception {
  String edited = source.replace(before, after);
  try (IncrementalSyntaxPlugin.Session session = plugin.openDocument(name)) {
   session.analyze(source, Collections.emptyMap(), palette);
   long queried = session.statistics().get("queriedRows");
   Styles result = session.analyze(edited, Collections.emptyMap(), palette);
   assertEquals(name, signature(edited, plugin.analyze(name, edited, Collections.emptyMap(), palette)), signature(edited, result));
   assertEquals(name, new Content(edited).getLineCount(), session.statistics().get("queriedRows") - queried);
  }
 }
 static String signature(String source,Styles styles){Content text=new Content(source);assertEquals(text.getLineCount(),styles.spans.getLineCount());StringBuilder out=new StringBuilder();EditorColorScheme colors=new EditorColorScheme();for(int line=0;line<text.getLineCount();line++){out.append(line).append(':');int previous=-1;for(Span span:styles.spans.read().getSpansOnLine(line)){assertTrue(span.getColumn()>previous);assertTrue(span.getColumn()<=text.getColumnCount(line));previous=span.getColumn();out.append(span.getColumn()).append('=').append(span.getStyle());SpanColorResolver resolver=span.getSpanExt(SpanExtAttrs.EXT_COLOR_RESOLVER);if(resolver!=null)out.append('/').append(resolver.getForegroundColor(span).resolve(colors)).append('/').append(resolver.getBackgroundColor(span).resolve(colors));out.append(';');}}List<String> blocks=new ArrayList<>();if(styles.blocks!=null)for(CodeBlock b:styles.blocks)blocks.add(b.startLine+":"+b.startColumn+":"+b.endLine+":"+b.endColumn);Collections.sort(blocks);return out.append(blocks).toString();}
}
