package com.termux.ui.ide;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeJniNavigationTest {
    @Test public void encodesNestedClassesUnderscoresAndUtf16() {
        assertEquals("pkg_1sub_Outer_00024Inner_m_1_0540d_0d83d_0dc0d",
            IdeJniNavigation.encode("pkg_sub/Outer$Inner/m_名🐍"));
    }

    @Test public void leadingUnderscoreIsPartOfTheMethodName() {
        IdeJniNavigation.Export export = IdeJniNavigation.parseExport("Java_com_demo_Game__1open");
        assertNotNull(export);
        assertEquals("_open", export.method);
        assertNull(export.parameters);
    }

    @Test public void decodesLongExportParameterTypes() {
        IdeJniNavigation.Export export = IdeJniNavigation.parseExport("Java_com_demo_Game__1open__I_3Ljava_lang_String_2");
        assertNotNull(export);
        assertEquals("Java_com_demo_Game__1open", export.base);
        assertEquals("_open", export.method);
        assertEquals(Arrays.asList("I", "[Ljava/lang/String;"), export.parameters);
        assertNull(IdeJniNavigation.parseExport("Java_com_demo_Game_open__V"));
    }

    @Test public void checksCompleteRegistrationDescriptor() {
        String owner = "com/demo/Game", parameters = "(final int[] values, Widget... items)";
        String returnType = IdeJniNavigation.returnType("public static native java.util.List<Widget> [] ");
        assertEquals("java.util.List[]", returnType);
        String descriptor = "([I[Lcom/api/Widget;)[Ljava/util/List;";
        assertTrue(IdeJniNavigation.registrationMatches(owner, parameters, returnType,
            Collections.singletonMap("Widget", "com.api.Widget"), descriptor));
        assertFalse(IdeJniNavigation.registrationMatches(owner, parameters, returnType,
            Collections.singletonMap("Widget", "com.other.Widget"), descriptor));
        assertFalse(IdeJniNavigation.registrationMatches(owner, parameters, "java.util.List",
            Collections.singletonMap("Widget", "com.api.Widget"), descriptor));
        assertTrue(IdeJniNavigation.registrationMatches(owner, "()", "void", Collections.emptyMap(), "()V"));
        assertFalse(IdeJniNavigation.registrationMatches(owner, "()", "void", Collections.emptyMap(), "()[V"));
    }

    @Test public void matchesCRegistrationCountAndExactPointer() throws Exception {
        String source = "static void first(JNIEnv *env, jclass cls) {}\n"
            + "static void second(JNIEnv *env, jclass cls) {}\n"
            + "static JNINativeMethod methods[] = {{\"go\", \"()V\", (void *)&first}, {\"skip\", \"()V\", second}};\n"
            + "void install(JNIEnv *env) {\n"
            + "  (*env)->RegisterNatives(env, (*env)->FindClass(env, \"demo/Game$Inner\"), &methods[0], 1);\n}\n";
        List<IdeJniRegistrations.Binding> bindings = IdeJniRegistrations.find(source,
            Arrays.asList(function(source, "first"), function(source, "second")));
        assertEquals(1, bindings.size());
        IdeJniRegistrations.Binding binding = bindings.get(0);
        assertEquals("demo/Game$Inner", binding.owner);
        assertEquals("go", binding.method);
        assertEquals("()V", binding.descriptor);
        assertEquals("first", binding.function.name);
        assertEquals("(void *)&first", source.substring(binding.pointerStart, binding.pointerEnd));
        assertEquals(source.lastIndexOf("first"), binding.symbolOffset);
    }

    @Test public void retainsExternalPointerWhenOnlyAnUnrelatedDefinitionIsLocal() throws Exception {
        String source = "namespace other { int step(int i) { return 0; } }\n"
            + "extern \"C\" int step(int);\n"
            + "static JNINativeMethod table[] = {{\"step\", \"(I)I\", reinterpret_cast<void*>(&step)}};\n"
            + "void install(JNIEnv *env) { env->RegisterNatives(env->FindClass(\"demo/Game\"), table, 1); }\n";
        IdeSymbolOutline.Symbol decoy = new IdeSymbolOutline.Symbol(new JSONObject()
            .put("name", "step").put("scope", "other").put("kind", "function"), source.indexOf("step"));
        IdeSymbolOutline.Symbol prototype = new IdeSymbolOutline.Symbol(new JSONObject()
            .put("name", "step").put("kind", "prototype"), source.indexOf("step", decoy.offset + 1));
        List<IdeJniRegistrations.Binding> bindings = IdeJniRegistrations.find(source, Arrays.asList(decoy, prototype));
        assertEquals(1, bindings.size());
        assertNull(bindings.get(0).function);
        assertEquals(source.lastIndexOf("step"), bindings.get(0).symbolOffset);
        assertTrue(bindings.get(0).names(prototype));
    }

    @Test public void ignoresUnprovenClassExpressionsAndShadowedTables() throws Exception {
        String source = "static void run(JNIEnv*, jclass) {}\n"
            + "static JNINativeMethod table[] = {{\"run\", \"()V\", reinterpret_cast<void*>(run)}};\n"
            + "void install(JNIEnv *env, bool swap) {\n"
            + "  jclass owner = env->FindClass(\"demo/Game\");\n"
            + "  if (swap) { owner = env->FindClass(\"demo/Other\"); }\n"
            + "  env->RegisterNatives(owner, table, std::size(table));\n"
            + "  env->RegisterNatives(swap ? owner : env->FindClass(\"demo/Other\"), table, 1);\n"
            + "  JNINativeMethod table[] = {{\"run\", \"()V\", (void *)run}};\n"
            + "  env->RegisterNatives(env->FindClass(\"demo/Game\"), table, 1);\n"
            + "}\n";
        assertTrue(IdeJniRegistrations.find(source, Collections.singletonList(function(source, "run"))).isEmpty());
    }

    @Test public void retainsSeparateTableAndQualifiedCallOffsets() {
        String declaration = "const JNINativeMethod methods[] = {{\"go\", \"()V\", (void*)go}, {\"skip\", \"()V\", skip}};";
        String caller = "void install(JNIEnv *env) {\n"
            + "    env->RegisterNatives(env->FindClass(\"demo/Game\"), &::lib::methods[0], 1);\n}\n";
        IdeJniRegistrations.Table table = IdeJniRegistrations.inspect(declaration).tables.get(0);
        IdeJniRegistrations.Call call = IdeJniRegistrations.inspect(caller).calls.get(0);
        assertEquals(declaration.indexOf("methods"), table.offset);
        assertEquals(caller.indexOf("methods"), call.tableOffset);
        assertEquals("::lib::methods", call.tableName);
        assertEquals("methods", call.simpleTableName());
        assertNull(call.local);
        List<IdeJniRegistrations.Binding> bindings = IdeJniRegistrations.bind(call, table, Collections.emptyList());
        assertEquals(1, bindings.size());
        assertEquals("go", bindings.get(0).method);
        assertEquals("demo/Game", bindings.get(0).owner);
    }

    @Test public void derivesRowAndCountFromMacroDefinitions() throws Exception {
        String source = "#define ENTRY(prefix, method, signature) \\\n"
            + " {#method, signature, reinterpret_cast<void*>(prefix ## _ ## method)}\n"
            + "#define SIZE(x) ((jint) (sizeof((x)) / sizeof((x)[0])))\n"
            + "int Game_step(JNIEnv*, jclass) { return 1; }\n"
            + "JNINativeMethod table[] = {ENTRY(Game, step, \"()I\")};\n"
            + "void install(JNIEnv *env) {\n"
            + "    env->RegisterNatives(env->FindClass(\"demo/Game\"), table, SIZE(table));\n}\n";
        List<IdeJniRegistrations.Binding> bindings = IdeJniRegistrations.find(source,
            Collections.singletonList(function(source, "Game_step")));
        assertEquals(1, bindings.size());
        assertEquals("step", bindings.get(0).method);
        assertEquals("Game_step", bindings.get(0).function.name);
        assertEquals(-1, bindings.get(0).symbolOffset);
        assertEquals("ENTRY(Game, step, \"()I\")", source.substring(bindings.get(0).pointerStart, bindings.get(0).pointerEnd));
    }

    @Test public void usesRealPointerArgumentAndRejectsUnprovenCountMacros() throws Exception {
        String source = "#define ENTRY(method, signature, callback) {method, signature, (void*)callback}\n"
            + "#define SIZE(x) (sizeof(x) / sizeof(x[0]))\n"
            + "int step(JNIEnv*, jclass) { return 1; }\n"
            + "JNINativeMethod table[] = {ENTRY(\"step\", \"()I\", &step)};\n"
            + "void install(JNIEnv *env) {\n"
            + "    env->RegisterNatives(env->FindClass(\"demo/Game\"), table, SIZE(table));\n}\n";
        List<IdeJniRegistrations.Binding> bindings = IdeJniRegistrations.find(source,
            Collections.singletonList(function(source, "step")));
        assertEquals(1, bindings.size());
        assertEquals(source.indexOf("&step") + 1, bindings.get(0).symbolOffset);
        assertTrue(IdeJniRegistrations.find(source.replace("sizeof(x) / sizeof(x[0])", "sizeof(x)"),
            Collections.emptyList()).isEmpty());
        assertTrue(IdeJniRegistrations.find(source.replace("void install", "#undef SIZE\nvoid install"),
            Collections.emptyList()).isEmpty());
        assertTrue(IdeJniRegistrations.find(source.replace("#define SIZE(x) (sizeof(x) / sizeof(x[0]))",
            "#if FLAG\n#define SIZE(x) (sizeof(x) / sizeof(x[0]))\n#endif"), Collections.emptyList()).isEmpty());
    }

    @Test public void resolvesCRegistrationWrapperWithReorderedArgumentsAndPartialCount() {
        String source = "#define REGISTER(context, table, size, clazz) do { \\\n"
            + "  (*(context))->RegisterNatives((context), (clazz), (table), (size)); \\\n"
            + "} while (0)\n"
            + "JNINativeMethod names[] = {{\"first\", \"()V\", first}, {\"second\", \"()V\", second}};\n"
            + "void install(JNIEnv *env) {\n"
            + "    jclass cls = (*env)->FindClass(env, \"demo/Game\");\n"
            + "    REGISTER(env, &names[0], (1), cls);\n}\n";
        IdeJniRegistrations registrations = IdeJniRegistrations.inspect(source);
        assertEquals(1, registrations.calls.size());
        IdeJniRegistrations.Call call = registrations.calls.get(0);
        assertEquals(source.lastIndexOf("names"), call.tableOffset);
        assertEquals("demo/Game", call.owner);
        List<IdeJniRegistrations.Binding> bindings = registrations.localBindings(Collections.emptyList());
        assertEquals(1, bindings.size());
        assertEquals("first", bindings.get(0).method);
        assertTrue(IdeJniRegistrations.inspect(source.replace("RegisterNatives((context)", "RegisterNatives(other"))
            .calls.isEmpty());
        assertTrue(IdeJniRegistrations.inspect(source.replace("void install", "#undef REGISTER\nvoid install"))
            .calls.isEmpty());
    }

    @Test public void resolvesCppRegistrationWrapperWithClassAndArrayLengthInMacro() {
        String source = "#define REGISTER(context, path, methods) \\\n"
            + " ((context)->RegisterNatives((context)->FindClass(path), methods, ELEMENTS(methods)))\n"
            + "#define ELEMENTS(x) (sizeof(x) / sizeof((x)[0]))\n"
            + "void install(JNIEnv *env) { REGISTER(env, \"demo/Game\", ::lib::methods); }\n";
        List<IdeJniRegistrations.Call> calls = IdeJniRegistrations.inspect(source).calls;
        assertEquals(1, calls.size());
        assertEquals("demo/Game", calls.get(0).owner);
        assertEquals("::lib::methods", calls.get(0).tableName);
        assertEquals("std::size(::lib::methods)", calls.get(0).count);
        assertTrue(IdeJniRegistrations.inspect(source.replace("ELEMENTS(methods)", "ELEMENTS(other)")).calls.isEmpty());
        assertTrue(IdeJniRegistrations.inspect(source.replace("REGISTER(env,", "REGISTER(pickEnv(),")).calls.isEmpty());
    }

    @Test public void appliesHeaderMacrosOnlyAtResolvedUseOffsets() {
        String header = "#ifndef GUARD\r\n#define GUARD\r\n"
            + "#define ROW(method, signature, fn) {method, signature, (void*)fn}\r\n"
            + "#define COUNT(a) (sizeof(a) / sizeof((a)[0]))\r\n"
            + "#define REGISTER(e, k, a, size) \\\r\n"
            + "  ((e)->RegisterNatives((e)->FindClass(k), (a), (size)))\r\n#endif\r\n";
        String source = "#include \"registration.h\"\n"
            + "JNINativeMethod table[] = {ROW(\"step\", \"()V\", &step)};\n"
            + "void install(JNIEnv* env) {\n"
            + "  REGISTER(env, \"demo/Game\", table, COUNT(table));\n"
            + "  REGISTER(env, \"demo/Unresolved\", table, 1);\n}\n";
        Map<String, Boolean> candidates = IdeJniRegistrations.headerCandidates(header);
        assertFalse(candidates.get("ROW"));
        assertFalse(candidates.get("COUNT"));
        assertTrue(candidates.get("REGISTER"));
        Map<Integer, String> uses = IdeJniRegistrations.macroUses(source, candidates.keySet(), 12);
        assertEquals(4, uses.size());
        Map<Integer, IdeJniRegistrations.Macro> resolved = new LinkedHashMap<>();
        for (String name : candidates.keySet()) {
            IdeJniRegistrations.Macro definition = IdeJniRegistrations.headerDefinition(header, header.indexOf(name + '('), name);
            assertNotNull(definition);
            resolved.put(source.indexOf(name + '('), definition);
        }
        assertNull(IdeJniRegistrations.headerDefinition(header, header.indexOf("FindClass"), "FindClass"));
        List<IdeJniRegistrations.Binding> bindings = IdeJniRegistrations.inspect(source, resolved).localBindings(Collections.emptyList());
        assertEquals(1, bindings.size());
        assertEquals("demo/Game", bindings.get(0).owner);
        assertEquals(source.indexOf("&step") + 1, bindings.get(0).symbolOffset);
        assertTrue(IdeJniRegistrations.inspect(source).calls.isEmpty());
    }

    @Test public void resolvesRuntimeArrayBySlotAndUsesTheLastWrite() throws Exception {
        String source = "static void previous(JNIEnv*, jclass) {}\n"
            + "static void latest(JNIEnv*, jclass) {}\n"
            + "static void other(JNIEnv*, jclass) {}\n"
            + "int install(JNIEnv *env) {\n"
            + "  JNINativeMethod slots[3] = {0};\n"
            + "  slots[1] = (JNINativeMethod){\"other\", \"()V\", (void*)&other};\n"
            + "  slots[0] = (JNINativeMethod){\"next\", \"()V\", (void*)&previous};\n"
            + "  slots[0] = (JNINativeMethod){\"next\", \"()V\", (void*)&latest};\n"
            + "  return (*env)->RegisterNatives(env, (*env)->FindClass(env, \"demo/Game\"), &slots[0], 02);\n}\n";
        List<IdeJniRegistrations.Binding> bindings = IdeJniRegistrations.find(source,
            Arrays.asList(function(source, "previous"), function(source, "latest"), function(source, "other")));
        assertEquals(2, bindings.size());
        assertEquals("latest", bindings.get(0).function.name);
        assertEquals("other", bindings.get(1).function.name);
        assertEquals(source.indexOf("&latest") + 1, bindings.get(0).symbolOffset);
        assertEquals(1, IdeJniRegistrations.inspect(source.replace(", 02);", ", 0x1);"))
            .localBindings(Collections.emptyList()).size());
    }

    @Test public void declinesRuntimeTablesWithUncertainContents() {
        String source = "void install(JNIEnv* env) {\n"
            + "  JNINativeMethod table[2]{};\n"
            + "  table[0] = JNINativeMethod{\"go\", \"()V\", (void*)go};\n"
            + "  env->RegisterNatives(env->FindClass(\"demo/Game\"), table, 1);\n}\n";
        assertEquals(1, IdeJniRegistrations.inspect(source).localBindings(Collections.emptyList()).size());
        for (String changed : Arrays.asList(
                source.replace("table[0]", "table[index]"),
                source.replace("table[0]", "table[1]"),
                source.replace(", table, 1)", ", table, 2)"),
                source.replace("  table[0]", "  if (mutate(table)) table[0]"),
                source.replace("  env->RegisterNatives", "  alter(table);\n  env->RegisterNatives"),
                source.replace("  table[0]", "#if FLAG\n  table[0]").replace("  env->RegisterNatives", "#endif\n  env->RegisterNatives"))) {
            assertTrue(changed, IdeJniRegistrations.inspect(changed).localBindings(Collections.emptyList()).isEmpty());
        }
    }

    @Test public void keepsConditionalAlternativesAndEvaluatesIndexAndCount() {
        String source = "void install(JNIEnv* env, bool alternate) {\n"
            + "  JNINativeMethod methods[3]{};\n"
            + "  int count = 0;\n"
            + "  if (alternate) { methods[count++] = {\"go\", \"()V\", &first}; }\n"
            + "  else { methods[count] = {\"go\", \"()V\", &second}; ++count; }\n"
            + "  if (alternate) methods[count] = {\"outside\", \"()V\", &ignored};\n"
            + "  env->RegisterNatives(env->FindClass(\"demo/Game\"), methods, count);\n}\n";
        List<IdeJniRegistrations.Binding> bindings = IdeJniRegistrations.inspect(source).localBindings(Collections.emptyList());
        assertEquals(2, bindings.size());
        assertEquals("first", bindings.get(0).pointer);
        assertEquals("second", bindings.get(1).pointer);
        assertEquals(1, IdeJniRegistrations.inspect(source.replace("if (alternate)", "if (false)"))
            .localBindings(Collections.emptyList()).size());
    }

    @Test public void evaluatesBoundedLoopAndLocalTableHelper() {
        String source = "static void fill(JNINativeMethod* out, int i) {\n"
            + "  if (i == 0) out[i] = {\"first\", \"()V\", &one};\n"
            + "  else out[i] = {\"second\", \"()V\", &two};\n}\n"
            + "void install(JNIEnv* env) {\n"
            + "  JNINativeMethod methods[2]{};\n"
            + "  for (int i = 0; i < 2; ++i) fill(methods, i);\n"
            + "  env->RegisterNatives(env->FindClass(\"demo/Game\"), methods, 2);\n}\n";
        List<IdeJniRegistrations.Binding> bindings = IdeJniRegistrations.inspect(source).localBindings(Collections.emptyList());
        assertEquals(2, bindings.size());
        assertEquals("one", bindings.get(0).pointer);
        assertEquals("two", bindings.get(1).pointer);
        assertTrue(IdeJniRegistrations.inspect(source.replace("i < 2", "i < limit"))
            .localBindings(Collections.emptyList()).isEmpty());
    }

    @Test public void carriesExternalHelperAssignmentLocation() {
        String source = "void install(JNIEnv* env) {\n"
            + "  JNINativeMethod methods[1]{};\n"
            + "  put(methods, 0);\n"
            + "  env->RegisterNatives(env->FindClass(\"demo/Game\"), methods, 1);\n}\n";
        String implementation = "void put(JNINativeMethod* out, int slot) {\n"
            + "  out[slot] = {\"go\", \"()V\", &nativeGo};\n}\n";
        File file = new File("/project/helper.cpp");
        int use = source.indexOf("put(");
        assertEquals("put", IdeJniRegistrations.inspect(source).unresolvedHelpers.get(use));
        IdeJniTableFlow.Helper helper = IdeJniRegistrations.helperDefinition(file, implementation,
            implementation.indexOf("put("), "put");
        assertNotNull(helper);
        List<IdeJniRegistrations.Binding> bindings = IdeJniRegistrations.inspect(source, Collections.emptyMap(),
            Collections.singletonMap(use, helper)).localBindings(Collections.emptyList());
        assertEquals(1, bindings.size());
        assertEquals(file, bindings.get(0).rowFile);
        assertEquals(implementation.indexOf("nativeGo"), bindings.get(0).symbolOffset);
    }

    @Test public void ignoresRegistrationsInCommentsStringsAndMacroBodies() throws Exception {
        String call = "env->RegisterNatives(env->FindClass(\"demo/Game\"), table, 1);";
        String source = "static void run(JNIEnv*, jclass) {}\n"
            + "static JNINativeMethod table[] = {{\"run\", \"()V\", (void *)run}};\n"
            + "const char *text = R\"jni(" + call + ")jni\";\n"
            + "/* " + call + " */\n"
            + "#define REGISTER() \\\n" + call + "\n";
        assertTrue(IdeJniRegistrations.find(source, Collections.singletonList(function(source, "run"))).isEmpty());
    }

    private static IdeSymbolOutline.Symbol function(String source, String name) throws Exception {
        return new IdeSymbolOutline.Symbol(new JSONObject().put("name", name).put("kind", "function"),
            source.indexOf(name + '('));
    }
}
