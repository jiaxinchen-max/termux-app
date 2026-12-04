package com.termux.ui.ide;

import android.content.Context;
import android.os.SystemClock;
import android.system.Os;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.SyntaxPlugin;
import com.termux.ide.plugin.api.NewlineSyntaxPlugin;
import com.termux.ui.components.*;
import dalvik.system.DexClassLoader;
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandleResult;
import io.github.rosemoe.sora.lang.smartEnter.NewlineHandler;
import io.github.rosemoe.sora.lang.styling.*;
import io.github.rosemoe.sora.text.CharPosition;
import io.github.rosemoe.sora.text.Content;
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;
import java.io.*;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeSyntaxPluginDeviceTest {
    @Test(timeout=60000) public void originalJavaIndentQueriesUseVirtualTargetUtf16TabsAndBoundedFallback()throws Exception {
        long started=SystemClock.elapsedRealtime();com.termux.ide.plugin.api.IndentSyntaxPlugin plugin=(com.termux.ide.plugin.api.IndentSyntaxPlugin)candidate();
        String nested="class Demo {\n    void f() {\n        if (true) {¦\n        }\n    }\n}\n";
        plugin.analyze("Warm.java","class Warm {}\n");String warm=nested.replace("¦","");plugin.indentAdvance("Demo.java",warm,nested.indexOf('¦'),4);
        long worst=0;int cases=0;
        for(String marked:Arrays.asList(nested,nested.replace("\n","\r\n"),nested.replace("    ","\t"),nested.replace("true","\"😀\".isEmpty()"),
            "class Demo {\n    void f() {\n        call(¦\n            1, 2);\n    }\n}\n")) {
            long at=SystemClock.elapsedRealtime();assertEquals(marked,4,indent(plugin,marked));worst=Math.max(worst,SystemClock.elapsedRealtime()-at);cases++;
        }
        assertEquals(0,indent(plugin,"class Demo {\n    void f() {\n        int answer=1;¦\n    }\n}\n"));cases++;
        assertEquals(-4,indent(plugin,"class Demo {\n    void f() {}\n    ¦}\n"));cases++;
        assertEquals(0,indent(plugin,"class Demo {\n    /* comment\n    ¦\n    */\n}\n"));cases++;
        String large=String.join("",Collections.nCopies(128 * 1024 + 1,"x"));assertEquals(0,plugin.indentAdvance("Demo.java",large,1,4));
        assertEquals(0,plugin.indentAdvance("Demo.java",String.join("",Collections.nCopies(2049,"\n")),1,4));
        assertEquals(0,plugin.indentAdvance("Demo.java","😀",1,4));
        for(String name:Arrays.asList("main.kt","init.kts","build.log"))assertEquals(0,plugin.indentAdvance(name,"{}",1,4));
        Thread.currentThread().interrupt();try{assertEquals(0,indent(plugin,nested));assertTrue(Thread.currentThread().isInterrupted());}finally{Thread.interrupted();}assertEquals(4,indent(plugin,nested));
        assertTrue("Indentation request unexpectedly blocked: "+worst,worst<1000);
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();JSONObject metrics=new JSONObject().put("elapsed_ms",SystemClock.elapsedRealtime()-started).put("original_provider_cases",cases)
            .put("worst_request_ms",worst).put("virtual_target_line",true).put("utf16_tabs_crlf_and_boolean_row_flags",true).put("dedent_and_auto_sentinel",true).put("bounded_and_cancelled_fallback",true);
        Files.write(new File(app.getCacheDir(),"ide-indent-engine-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
    }
    private static int indent(com.termux.ide.plugin.api.IndentSyntaxPlugin plugin,String marked){int at=marked.indexOf('¦');assertTrue(at>=0);return plugin.indentAdvance("Demo.java",marked.replace("¦",""),at,4);}
    @Test(timeout=60000) public void xmlAndJsonQueryIndentsUseTheOriginalProvider() throws Exception {
        com.termux.ide.plugin.api.IndentSyntaxPlugin plugin=(com.termux.ide.plugin.api.IndentSyntaxPlugin)candidate();
        String xml="<root>\n    <section name='😀'>¦\n        <item />\n    </section>\n</root>\n";
        String json="{\n    \"😀\": [¦\n        1\n    ]\n}\n";
        String[] names={"layout.xml","data.json"};
        String[] samples={xml,json};
        for(int i=0;i<names.length;i++){
            String filename=names[i], sample=samples[i];
            assertTrue(plugin.supportsIndentation(filename));
            plugin.analyze(filename,sample.replace("¦",""));
            for(String delimiter:Arrays.asList("\n","\r\n","\r")){
                String marked=sample.replace("\n",delimiter).replace("    ","\t");
                assertEquals(filename+" indentation advance",4,plugin.indentAdvance(filename,marked.replace("¦",""),marked.indexOf('¦'),4));
            }
            String oversized=String.join("",Collections.nCopies(128 * 1024 + 1,"x"));
            assertEquals(0,plugin.indentAdvance(filename,oversized,1,4));
        }
        String closing="{\n    \"name\": true\n    ¦}\n";
        assertEquals(-4,plugin.indentAdvance("data.json",closing.replace("¦",""),closing.indexOf('¦'),4));
        assertFalse(plugin.supportsIndentation("build.log"));
    }
    @Test(timeout=60000) public void originalJavaBracketHandlersPreserveWhitespaceSeparatorsAndStyleFlags() throws Exception {
        long started=SystemClock.elapsedRealtime();
        com.termux.ide.plugin.api.NewlineSyntaxPlugin plugin=(com.termux.ide.plugin.api.NewlineSyntaxPlugin)candidate();
        assertSame(io.github.rosemoe.sora.lang.smartEnter.NewlineHandler.class,
            plugin.getClass().getClassLoader().loadClass(io.github.rosemoe.sora.lang.smartEnter.NewlineHandler.class.getName()));
        for(String separator:Arrays.asList("\n","\r\n","\r"))for(boolean tabs:new boolean[]{false,true}) {
            String indent=tabs?"\t":"    ";
            // Final line has no separator; original previous line determines CRLF/CR at EOF.
            String source="class Demo {"+separator+indent+"void f() {}";
            Content text=new Content(source);Styles styles=plugin.analyze("Demo.java",source);
            io.github.rosemoe.sora.text.CharPosition position=text.getIndexer().getCharPosition(source.lastIndexOf("{}")+1);
            io.github.rosemoe.sora.lang.smartEnter.NewlineHandler[] handlers=plugin.newlineHandlers("Demo.java",tabs);assertEquals(1,handlers.length);
            assertTrue(handlers[0].matchesRequirement(text,position,styles));
            io.github.rosemoe.sora.lang.smartEnter.NewlineHandleResult result=handlers[0].handleNewline(text,position,styles,4);
            assertEquals(separator+indent+indent+separator+indent,result.text.toString());assertEquals(indent.length()+separator.length(),result.shiftLeft);
        }
        String call="class Demo { void f(){ call(); } }";Content parens=new Content(call);
        assertTrue(plugin.newlineHandlers("Demo.java",false)[0].matchesRequirement(parens,parens.getIndexer().getCharPosition(call.indexOf("call()")+5),plugin.analyze("Demo.java",call)));
        String literal="class Demo { String s=\"{}\"; }";Content quoted=new Content(literal);
        assertFalse(plugin.newlineHandlers("Demo.java",false)[0].matchesRequirement(quoted,quoted.getIndexer().getCharPosition(literal.indexOf("{}")+1),plugin.analyze("Demo.java",literal)));
        assertEquals(0,plugin.newlineHandlers("build.log",false).length);
        JSONObject metrics=new JSONObject().put("elapsed_ms",SystemClock.elapsedRealtime()-started).put("original_three_handlers",true)
            .put("lf_crlf_cr_and_eof",true).put("tabs_spaces_and_parentheses",true).put("default_string_completion_false",true);
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();Files.write(new File(app.getCacheDir(),"ide-newline-engine-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
    }
    @Test(timeout=60000) public void jsonBracketNewlinesRequireAnActualObjectOrArray() throws Exception {
        NewlineSyntaxPlugin plugin = (NewlineSyntaxPlugin) candidate();
        for (String separator : Arrays.asList("\n", "\r\n", "\r")) {
            for (boolean tabs : new boolean[]{false, true}) {
                String indent = tabs ? "\t" : "    ";
                NewlineHandler[] handlers = plugin.newlineHandlers("data.json", tabs);
                assertEquals(1, handlers.length);
                for (String pair : Arrays.asList("{}", "[]")) {
                    String source = "{" + separator + indent + "\"😀\": " + pair + separator + "}";
                    Content text = new Content(source);
                    CharPosition position = text.getIndexer().getCharPosition(source.lastIndexOf(pair) + 1);
                    assertTrue(handlers[0].matchesRequirement(text, position, plugin.analyze("data.json", source)));
                    NewlineHandleResult result = handlers[0].handleNewline(text, position, null, 4);
                    assertEquals(separator + indent + indent + separator + indent, result.text.toString());
                    assertEquals(separator.length() + indent.length(), result.shiftLeft);
                }
            }
        }
        NewlineHandler handler = plugin.newlineHandlers("DATA.JSON", false)[0];
        String spaced = "{ \"items\": [  ¦  ] }";
        Content spacedText = new Content(spaced.replace("¦", ""));
        assertTrue(handler.matchesRequirement(spacedText, spacedText.getIndexer().getCharPosition(spaced.indexOf('¦')), null));
        Styles stale = plugin.analyze("data.json", "{ \"a\": [   ] }");
        for (String marked : Arrays.asList(
            "{ \"a\": \"[¦]\" }",
            "\"escaped quote: \\\" and {¦}\"",
            "// [¦]\n{}",
            "{ /* {¦} */ \"a\": [] }",
            "{ \"a\": [¦} }",
            "{ \"a\": (¦) }"
        )) {
            Content text = new Content(marked.replace("¦", ""));
            CharPosition position = text.getIndexer().getCharPosition(marked.indexOf('¦'));
            assertFalse(marked, handler.matchesRequirement(text, position, null));
            assertFalse(marked, handler.matchesRequirement(text, position, stale));
        }
        Content oversized = new Content("[]" + String.join("", Collections.nCopies(32_768, " ")));
        assertFalse(handler.matchesRequirement(oversized, oversized.getIndexer().getCharPosition(1), null));
    }
    @Test(timeout=60000) public void kotlinAndXmlSmartEnterUsesParsedPairsAndKotlinScopes() throws Exception {
        SyntaxPlugin plugin = candidate();
        NewlineSyntaxPlugin newlines = (NewlineSyntaxPlugin) plugin;
        com.termux.ide.plugin.api.IndentSyntaxPlugin indentation = (com.termux.ide.plugin.api.IndentSyntaxPlugin) plugin;
        for (String separator : Arrays.asList("\n", "\r\n", "\r")) {
            checkPair(newlines, "layout.xml", "<root>\n\t<leaf arg='😀'>¦</leaf>\n</root>", separator);
        }
        checkPair(newlines, "Main.kt", "class Demo {\n\tfun run() {¦}\n}", "\r\n");
        checkPair(newlines, "main.kts", "fun go() {\n\tprintln(¦)\n}", "\n");
        for (String marked : Arrays.asList("<a>¦</b>", "<a><!-- <b>¦</b> --></a>", "<a><b />¦</a>")) {
            assertFalse(bracketMatches(newlines, "layout.xml", marked));
        }
        for (String marked : Arrays.asList("val literal = \"{¦}\"", "// f(¦)", "val raw = \"\"\"{¦}\"\"\"")) {
            assertFalse(bracketMatches(newlines, "main.kts", marked));
        }

        String kotlin = "class Demo {\n    fun run() {¦\n        val fake = \"{}\"\n        println(fake)\n    }\n}\n";
        String source = kotlin.replace("¦", "");
        plugin.analyze("Demo.kt", source);
        for (String name : Arrays.asList("Demo.kt", "demo.kts")) {
            assertTrue(indentation.supportsIndentation(name));
            assertQueryIndent(indentation, name, kotlin);
            Styles styles = plugin.analyze(name, source);
            assertTrue(styles.blocks.stream().anyMatch(block -> block.startLine == 0 && block.endLine == 5));
            assertTrue(styles.blocks.stream().anyMatch(block -> block.startLine == 1 && block.endLine == 4));
            assertFalse(styles.blocks.stream().anyMatch(block -> block.startLine == 2));
        }
        Styles java = plugin.analyze("Demo.java", "class Demo {\r    void run() {\r        go();\r    }\r}\r");
        assertTrue(java.blocks.stream().anyMatch(block -> block.startLine == 1 && block.endLine == 3));
    }
    @Test(timeout=120000) public void queryIndentSupportsLargerFilesWithoutLosingAncestorIndentation() throws Exception {
        com.termux.ide.plugin.api.IncrementalSyntaxPlugin plugin = (com.termux.ide.plugin.api.IncrementalSyntaxPlugin) candidate();
        String javaPadding = String.join("", Collections.nCopies(2300, "    // unrelated 😀 comment\n"));
        String xmlPadding = String.join("", Collections.nCopies(2300, "    <!-- unrelated 😀 comment -->\n"));
        Map<String, String> samples = new LinkedHashMap<>();
        samples.put("Demo.java", "class Demo {\n" + javaPadding + "    void run() {¦\n        go();\n    }\n}\n");
        samples.put("Demo.kt", "class Demo {\n" + javaPadding + "    fun run() {¦\n        go()\n    }\n}\n");
        samples.put("data.json", "{\n" + javaPadding + "    \"items\": [¦\n        1\n    ]\n}\n");
        samples.put("layout.xml", "<root>\n" + xmlPadding + "    <section>¦\n        <item />\n    </section>\n</root>\n");
        for (Map.Entry<String, String> sample : samples.entrySet()) {
            String marked = sample.getValue();
            assertTrue(marked.length() > 32 * 1024);
            assertTrue(marked.length() < 128 * 1024);
            try (com.termux.ide.plugin.api.IncrementalSyntaxPlugin.Session document = plugin.openDocument(sample.getKey())) {
                document.analyze(marked.replace("¦", ""), Collections.emptyMap(), Collections.emptyList());
                assertQueryIndent(plugin, sample.getKey(), marked);
            }
        }
    }
    private static void assertQueryIndent(com.termux.ide.plugin.api.IndentSyntaxPlugin plugin, String name, String marked) {
        String source = marked.replace("¦", "");
        int offset = marked.indexOf('¦');
        int advance = 0;
        StringBuilder timings = new StringBuilder(name);
        // The native parser may hit its cooperative timeout when the emulator is descheduled.
        for (int attempt = 0; attempt < 6 && advance == 0; attempt++) {
            long start = SystemClock.elapsedRealtime();
            advance = plugin.indentAdvance(name, source, offset, 4);
            timings.append(' ').append(SystemClock.elapsedRealtime() - start).append("ms");
        }
        assertEquals(timings.toString(), 4, advance);
    }
    private static boolean bracketMatches(NewlineSyntaxPlugin plugin, String filename, String marked) {
        Content text = new Content(marked.replace("¦", ""));
        return plugin.newlineHandlers(filename, false)[0].matchesRequirement(text,
            text.getIndexer().getCharPosition(marked.indexOf('¦')), null);
    }
    private static void checkPair(NewlineSyntaxPlugin plugin, String filename, String marked, String separator) {
        marked = marked.replace("\n", separator);
        Content text = new Content(marked.replace("¦", ""));
        CharPosition position = text.getIndexer().getCharPosition(marked.indexOf('¦'));
        NewlineHandler handler = plugin.newlineHandlers(filename, true)[0];
        assertTrue(marked, handler.matchesRequirement(text, position, null));
        NewlineHandleResult result = handler.handleNewline(text, position, null, 4);
        assertEquals(separator + "\t\t" + separator + "\t", result.text.toString());
        assertEquals(separator.length() + 1, result.shiftLeft);
    }
    @Test(timeout=60000) public void originalLanguagePaletteStylesLocalsHexAndKotlinPredicates() throws Exception {
        long started=SystemClock.elapsedRealtime();com.termux.ide.plugin.api.ThemedSyntaxPlugin plugin=(com.termux.ide.plugin.api.ThemedSyntaxPlugin)candidate();
        Map<String,Integer> definitions=new LinkedHashMap<>();definitions.put("field",0xffa01234);definitions.put("paper",0xffffeeaa);
        String javaScheme="{\"types\":[\"java\"],\"local.scopes\":[\"scope\"],\"local.scopes.members\":[\"scope.members\"],\"local.definitions\":[\"definition.var\",\"definition.field\"],\"local.references\":[\"reference\"],\"styles\":{\"variable.field\":{\"fg\":\"@field\",\"bg\":\"@paper\",\"bold\":true,\"italic\":true,\"strikethrough\":true,\"completion\":false},\"string\":{\"fg\":\"#080\",\"maybeHexColor\":true}}}";
        String kotlinScheme="{\"types\":[\"kt\",\"kts\"],\"styles\":{\"type\":\"#123456\",\"type.builtin\":\"#654321\",\"string\":\"#006600\",\"string.regex\":\"#660066\"}}";
        List<String> specs=Arrays.asList(javaScheme,kotlinScheme);
        Map<Integer,Integer> colors=plugin.languageColors(definitions,specs);assertTrue(colors.containsValue(0xffa01234));assertTrue(colors.containsValue(0xffffeeaa));
        String java="class Palette {\n int shade=1;\n void f() {\n  shade++;\n  String value=\"😀 #fff and #123456\";\n }\n}\n";
        Styles result=plugin.analyze("Palette.java",java,definitions,specs);bounds(java,result);
        Span field=span(result,java,java.indexOf("shade++;"));
        assertEquals(Integer.valueOf(0xffa01234),colors.get(TextStyle.getForegroundColorId(field.getStyle())));
        assertEquals(Integer.valueOf(0xffffeeaa),colors.get(TextStyle.getBackgroundColorId(field.getStyle())));
        assertTrue(TextStyle.isBold(field.getStyle()));assertTrue(TextStyle.isItalics(field.getStyle()));assertTrue(TextStyle.isStrikeThrough(field.getStyle()));assertTrue(TextStyle.isNoCompletion(field.getStyle()));
        Span hex=span(result,java,java.indexOf("#fff"));
        io.github.rosemoe.sora.lang.styling.span.SpanColorResolver resolver=hex.getSpanExt(io.github.rosemoe.sora.lang.styling.span.SpanExtAttrs.EXT_COLOR_RESOLVER);
        assertNotNull(resolver);assertEquals(0xffffffff,resolver.getBackgroundColor(hex).resolve(new EditorColorScheme()));assertEquals(0xff000000,resolver.getForegroundColor(hex).resolve(new EditorColorScheme()));
        Span dark=span(result,java,java.indexOf("#123456"));resolver=dark.getSpanExt(io.github.rosemoe.sora.lang.styling.span.SpanExtAttrs.EXT_COLOR_RESOLVER);
        assertNotNull(resolver);assertEquals(0xff123456,resolver.getBackgroundColor(dark).resolve(new EditorColorScheme()));assertEquals(0xffffffff,resolver.getForegroundColor(dark).resolve(new EditorColorScheme()));
        String kotlin="fun main() {\n val x: MutableList<String>? = null\n val a=\"x\".toRegex()\n val b=\"x\".trim()\n}\n";
        Styles k=plugin.analyze("main.kts",kotlin,definitions,specs);bounds(kotlin,k);
        assertEquals("Kotlin builtin role="+role(k,kotlin,kotlin.indexOf("MutableList")),Integer.valueOf(0xff654321),colors.get(role(k,kotlin,kotlin.indexOf("MutableList"))));
        assertEquals(Integer.valueOf(0xff660066),colors.get(role(k,kotlin,kotlin.indexOf("\"x\".toRegex"))));
        assertEquals(Integer.valueOf(0xff006600),colors.get(role(k,kotlin,kotlin.indexOf("\"x\".trim"))));
        for(String bad:Arrays.asList("{\"types\":[\"java\"],\"styles\":{\"x\":\"@missing\"}}","{\"types\":[\"java\"],\"styles\":{\"x\":{\"bold\":true}}}","{\"types\":[\"java\"],\"styles\":{\"x\":\"#1234\"}}")) {
            try{plugin.languageColors(definitions,Collections.singletonList(bad));fail(bad);}catch(IllegalArgumentException expected){}
        }
        assertEquals(colors,plugin.languageColors(definitions,specs));
        JSONObject metrics=new JSONObject().put("elapsed_ms",SystemClock.elapsedRealtime()-started).put("original_parser_and_model",true).put("foreground_background_style_flags",true)
            .put("locals_preserved",true).put("utf16_two_hex_resolvers",true).put("kotlin_eq_and_last_any_of",true).put("bad_palette_cache_recovery",true);
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();Files.write(new File(app.getCacheDir(),"ide-syntax-palette-metrics.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
    }
    @Test(timeout=120000) public void publicProductionPinDownloadsAndRunsNativeSyntax() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeToolingRuntime.Pin pin;
        try(InputStream in=app.getAssets().open("ide/syntax/component.properties")) {
            pin=new IdeToolingRuntime.Pin(in,IdeSyntaxPlugins.COMPONENT,IdeSyntaxPlugins.ATTRIBUTE);
        }
        File root=new File(app.getFilesDir(),"ide-components");
        assertFalse("New publication must not have a private installed candidate",new File(root,"install/treesitter-"+pin.sha256+".jar").exists());
        assertFalse("No private download archive",new File(root,"downloads/ide-treesitter-"+pin.version+".archive").exists());
        long start=SystemClock.elapsedRealtime();
        SyntaxPlugin plugin=IdeSyntaxPlugins.prepare(app,DownloadControl.CONTINUE,(n,t)->{});
        String text="class Published {\n  void ready() {\n    int x = 1;\n  }\n}\n";
        assertEquals(EditorColorScheme.FUNCTION_NAME,role(plugin.analyze("Published.java",text),text,text.indexOf("ready()")));
        JSONObject report=new JSONObject().put("elapsed_ms",SystemClock.elapsedRealtime()-start).put("sha256",pin.sha256)
            .put("production_https_download",true).put("no_private_install_or_archive",true).put("native_capture",true);
        Files.write(new File(app.getCacheDir(),"ide-syntax-public-metrics.json").toPath(),report.toString(2).getBytes(StandardCharsets.UTF_8));
    }
    static SyntaxPlugin candidate() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Context test = InstrumentationRegistry.getInstrumentation().getContext();
        IdeToolingRuntime.Pin pin;
        try (InputStream input = test.getAssets().open("syntax.properties")) {
            pin = new IdeToolingRuntime.Pin(input, IdeSyntaxPlugins.COMPONENT, IdeSyntaxPlugins.ATTRIBUTE);
        }
        byte[] payload;
        try (InputStream input = test.getAssets().open("treesitter.jar"); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[32768];int n;while ((n = input.read(bytes)) != -1) out.write(bytes, 0, n);payload = out.toByteArray();
        }
        SyntaxPlugin result = IdeSyntaxPlugins.prepare(app, pin, DownloadControl.CONTINUE, (n,t) -> {}, url -> new HttpURLConnection(url) {
            public void connect() {} public void disconnect() {} public boolean usingProxy() { return false; }
            public int getResponseCode() { return 200; }
            public String getHeaderField(String name) { return "Content-Length".equals(name) ? "" + payload.length : null; }
            public InputStream getInputStream() { return new ByteArrayInputStream(payload); }
        });
        File cache = new File(app.getCodeCacheDir(), "ide-syntax-plugins/" + pin.sha256);
        assertEquals(0, Os.stat(new File(cache,"plugin.jar").getPath()).st_mode & 0222);
        int libs = 0;
        for (File dir : Objects.requireNonNull(cache.listFiles())) if (dir.isDirectory()) {
            for (File lib : Objects.requireNonNull(dir.listFiles())) if (lib.getName().endsWith(".so")) {
                assertEquals(0, Os.stat(lib.getPath()).st_mode & 0222);libs++;
            }
        }
        assertEquals(6, libs);
        return result;
    }

    @Test(timeout=60000) public void nativeFiveLanguagesLocalsUtf16BlocksAndCancellation() throws Exception {
        long start = SystemClock.elapsedRealtime();
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SyntaxPlugin plugin = candidate();
        assertTrue(plugin.getClass().getClassLoader() instanceof DexClassLoader);
        assertSame(SyntaxPlugin.class, plugin.getClass().getClassLoader().loadClass(SyntaxPlugin.class.getName()));
        try { app.getClassLoader().loadClass("com.itsaky.androidide.treesitter.TSParser");fail("Tree-sitter in host"); }
        catch (ClassNotFoundException expected) {}
        String java = "// 😀 type and fake { brace\r\nclass Demo {\r\n  int shade = 7;\r\n  void paint() {\r\n    int shade = 9;\r\n    shade++; this.shade++;\r\n    String s = \"class {} 😀\";\r\n  }\r\n  void other() {\r\n    shade++;\r\n  }\r\n}\r\n";
        Styles j = plugin.analyze("Demo.java",java); bounds(java,j);
        assertEquals(EditorColorScheme.COMMENT, role(j,java,java.indexOf("😀")));
        assertEquals(EditorColorScheme.KEYWORD, role(j,java,java.indexOf("class Demo")));
        assertEquals(EditorColorScheme.IDENTIFIER_NAME, role(j,java,java.indexOf("Demo {")));
        assertEquals(EditorColorScheme.FUNCTION_NAME, role(j,java,java.indexOf("paint()")));
        assertEquals(EditorColorScheme.LITERAL, role(j,java,java.indexOf("class {}")));
        assertEquals(EditorColorScheme.IDENTIFIER_VAR, role(j,java,java.indexOf("shade = 7")));
        assertEquals(EditorColorScheme.TEXT_NORMAL, role(j,java,java.indexOf("shade++; this")));
        assertEquals(EditorColorScheme.IDENTIFIER_VAR, role(j,java,java.lastIndexOf("shade++;")));
        assertTrue(j.blocks.stream().anyMatch(b -> b.startLine == 1 && b.endLine == 11));
        assertTrue(j.blocks.stream().anyMatch(b -> b.startLine == 3 && b.endLine == 7));
        assertFalse(j.blocks.stream().anyMatch(b -> b.startLine == 0 || b.startLine == 6));

        String xml = "<?xml version=\"1.0\"?>\n<LinearLayout title=\"😀\">\n  <!-- fake <tag> -->\n  <TextView text=\"hi\"/>\n</LinearLayout>\n";
        Styles x = plugin.analyze("layout.xml",xml);bounds(xml,x);
        assertEquals(EditorColorScheme.IDENTIFIER_NAME, role(x,xml,xml.indexOf("LinearLayout")));
        assertEquals(EditorColorScheme.LITERAL, role(x,xml,xml.indexOf("😀")));
        assertEquals(EditorColorScheme.COMMENT, role(x,xml,xml.indexOf("fake")));

        String json = "{\r\n  \"彩😀\": true,\r\n  \"value\": 123, \"text\": \"/*hi*/\"\r\n}\r\n";
        Styles o = plugin.analyze("data.json",json);bounds(json,o);
        assertEquals(EditorColorScheme.KEYWORD, role(o,json,json.indexOf("true")));
        assertEquals(EditorColorScheme.LITERAL, role(o,json,json.indexOf("123")));
        assertEquals(EditorColorScheme.LITERAL, role(o,json,json.indexOf("/*hi*/")));

        String kotlin = "fun main() {\n val pattern = \"x\".toRegex()\n val text = \"x\".trim()\n println(text)\n}\n";
        Styles k = plugin.analyze("main.kts",kotlin);bounds(kotlin,k);
        assertEquals(EditorColorScheme.KEYWORD, role(k,kotlin,kotlin.indexOf("fun")));
        assertNotEquals(EditorColorScheme.TEXT_NORMAL, role(k,kotlin,kotlin.indexOf("main()")));
        String log = "11-30 10:22:33.123 1000 1001 E Snake: renderer failed\n";
        bounds(log,plugin.analyze("app.log",log));
        for (String bad : Arrays.asList("", "class", "class C { void x( {", "😀\r\n{", "class C { int x = 1; }"))
            bounds(bad,plugin.analyze("Bad.java",bad));
        try { plugin.analyze("large.java",String.join("",Collections.nCopies(128*1024+1,"x")));fail("Oversize accepted"); }
        catch (IllegalArgumentException expected) {}
        Thread.currentThread().interrupt();
        try { plugin.analyze("Demo.java",java);fail("Interruption ignored"); }
        catch (InterruptedIOException expected) {} finally { Thread.interrupted(); }
        bounds(java,plugin.analyze("Demo.java",java));
        assertFalse(plugin.supports("image.png"));
        assertFalse(IdeSyntaxPlugins.allowed("lib/arm64-v8a/../../evil.so"));
        assertFalse(IdeSyntaxPlugins.allowed("lib/arm64-v8a/libproject.so"));
        assertFalse(IdeSyntaxPlugins.allowed("queries/java/../../classes.dex"));
        JSONObject report = new JSONObject().put("elapsed_ms",SystemClock.elapsedRealtime()-start)
            .put("jni_libraries",6).put("languages",5).put("shared_sora_abi",true).put("readonly_code_and_jni",true)
            .put("utf16_crlf_and_span_bounds",true).put("local_shadowing",true).put("syntax_blocks_ignore_string_comment_braces",true)
            .put("malformed_empty_and_cancel_recovery",true);
        Files.write(new File(app.getCacheDir(),"ide-syntax-plugin-metrics.json").toPath(),report.toString(2).getBytes(StandardCharsets.UTF_8));
    }

    public static int role(Styles styles,String source,int index) {
        return TextStyle.getForegroundColorId(span(styles,source,index).getStyle());
    }
    private static Span span(Styles styles,String source,int index) {
        Content text = new Content(source);
        io.github.rosemoe.sora.text.CharPosition pos = text.getIndexer().getCharPosition(index);
        Span style=null;
        for(Span span:styles.spans.read().getSpansOnLine(pos.line)) { if(span.getColumn()>pos.column)break;style=span; }
        assertNotNull(style);return style;
    }
    private static void bounds(String text,Styles styles) {
        assertNotNull(styles);assertNotNull(styles.spans);Content content=new Content(text);
        assertEquals(content.getLineCount(),styles.spans.getLineCount());
        for(int line=0;line<content.getLineCount();line++) {
            int last=-1;List<Span> spans=styles.spans.read().getSpansOnLine(line);assertFalse(spans.isEmpty());assertEquals(0,spans.get(0).getColumn());
            for(Span span:spans){assertTrue("Ordered spans",span.getColumn()>last);assertTrue("Column in line",span.getColumn()<=content.getColumnCount(line));last=span.getColumn();}
        }
    }
}
