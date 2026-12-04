package com.termux.ide.java;

import java.io.*;
import java.util.*;
import java.util.stream.Collectors;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaSignaturesTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private List<JavaAnalysis.Signature> signatures(String marked, String... others) throws Exception {
        int offset = marked.indexOf('¦'); assertTrue(offset >= 0);
        List<JavaAnalysis.Input> inputs = new ArrayList<>(); File file = new File(temporary.getRoot(), "Demo.java");
        inputs.add(new JavaAnalysis.Input(file, marked.replace("¦", "")));
        for (int i = 0; i < others.length; i++) inputs.add(new JavaAnalysis.Input(new File(temporary.getRoot(), "Other" + i + ".java"), others[i]));
        try (JavaAnalysis analysis = new JavaAnalysis(inputs, Collections.emptyList(), Collections.emptyList(), "17", false)) {
            return analysis.signatures(file, offset);
        }
    }
    private static List<String> labels(List<JavaAnalysis.Signature> values) { return values.stream().map(v -> v.label).collect(Collectors.toList()); }
    @Test public void membersListAccessibleOverloadsWithResolvedOneFirst() throws Exception {
        List<JavaAnalysis.Signature> values = signatures("class Demo {void run(){new Api().call(1¦);}}", "class Api { public void call(int i){} public void call(String s){} private void call(boolean b){} }");
        assertEquals(2, values.size()); assertEquals("call(int)void", values.get(0).label); assertTrue(values.get(0).active);
        assertEquals("call(java.lang.String)void", values.get(1).label); assertFalse(values.get(1).active);
        assertEquals(Collections.singletonList("int"), values.get(0).parameters);
    }
    @Test public void constructorsUseClassNameAndNeverInheritedConstructors() throws Exception {
        List<JavaAnalysis.Signature> values = signatures("class Demo {void run(){new Api(1¦);}}", "class Parent {Parent(boolean b){}} class Api extends Parent {Api(){super(true);} Api(int i){super(true);} private Api(String s){super(true);}}");
        assertEquals(Arrays.asList("Api(int)", "Api()"), labels(values)); assertTrue(values.get(0).active); assertEquals(-1, values.get(1).activeParameter);
    }
    @Test public void genericReceiverAndInheritedMemberTypesAreSubstituted() throws Exception {
        List<JavaAnalysis.Signature> values = signatures("class Demo extends Base<String> {void run(){put(\"x¦\");}}", "class Base<T> {T put(T v){return v;} T put(int i){return null;}}");
        assertEquals(2, values.size()); assertEquals("put(java.lang.String)java.lang.String", values.get(0).label);
        assertTrue(labels(values).toString(), labels(values).contains("put(int)java.lang.String"));
    }
    @Test public void staticReceiversAndStaticScopesExcludeInstanceMethods() throws Exception {
        List<JavaAnalysis.Signature> qualified = signatures("class Demo {void run(){Api.call(1¦);}}", "class Api { static void call(int i){} void call(String s){} }");
        assertEquals(Collections.singletonList("call(int)void"), labels(qualified));
        List<JavaAnalysis.Signature> local = signatures("class Demo {static void call(int i){} void call(String s){} static void run(){call(1¦);}}");
        assertEquals(Collections.singletonList("call(int)void"), labels(local));
        assertEquals(Collections.singletonList("call(int)int"), labels(signatures("class Demo {static int call(int i){return i;} int call(String s){return 0;} static int value=call(1¦);}")));
    }
    @Test public void staticImportsProvideAllImportedOverloads() throws Exception {
        List<JavaAnalysis.Signature> values = signatures("import static java.lang.Math.max; class Demo {void run(){max(1,2¦);}}");
        assertEquals(4, values.size()); assertEquals("max(int,int)int", values.get(0).label); assertTrue(values.get(0).active);
    }
    @Test public void nestedCallsChooseInnermostAndOuterWhitespaceAdvancesParameter() throws Exception {
        String head = "class Demo {int inner(int a,int b){return 0;} void outer(int a,String b){} void run(){";
        List<JavaAnalysis.Signature> inner = signatures(head + "outer(inner(1,2¦),\"x\");}}");
        assertEquals("inner(int,int)int", inner.get(0).label); assertEquals(1, inner.get(0).activeParameter);
        List<JavaAnalysis.Signature> outer = signatures(head + "outer(inner(1,2), /* comment, */ ¦\"x\");}}");
        assertEquals("outer(int,java.lang.String)void", outer.get(0).label); assertEquals(1, outer.get(0).activeParameter);
    }
    @Test public void lambdaGenericArrayStringAndUnicodeCommasDoNotInflateParameter() throws Exception {
        String declaration = "class Demo {void call(Object a,int b){} void run(){";
        for (String value : Arrays.asList("\"x,y\"", "\"\"\"\nx,y\n\"\"\"", "new int[]{1,2}", "new java.util.HashMap<String,Integer>()", "(java.util.function.BiFunction<Integer,Integer,Integer>)((a,b)->a+b)")) {
            List<JavaAnalysis.Signature> values = signatures(declaration + "call(" + value + ",¦ 3);}}");
            assertEquals(value, 1, values.get(0).activeParameter);
        }
        String unicodeComma = "\\" + "u002c";
        assertEquals(1, signatures(declaration + "call(\"x,y\"" + unicodeComma + "¦ 3);}}").get(0).activeParameter);
    }
    @Test public void varargsClampToTheLastParameterAndKeepEllipsis() throws Exception {
        List<JavaAnalysis.Signature> values = signatures("class Demo {void call(int i,String... text){} void run(){call(1,\"x\",¦ \"y\");}}");
        assertEquals("call(int,java.lang.String...)void", values.get(0).label); assertEquals(1, values.get(0).activeParameter);
    }
    @Test public void emptyAndIncompleteCallsStillOfferOverloads() throws Exception {
        List<JavaAnalysis.Signature> empty = signatures("class Demo {void call(){} void call(int i){} void run(){call(¦);}}");
        assertEquals(2, empty.size()); assertEquals("call()void", empty.get(0).label); assertEquals(-1, empty.get(0).activeParameter);
        assertEquals(1, signatures("class Demo {void call(int a,String b){} void run(){call(1,¦").get(0).activeParameter);
    }
    @Test public void outsideCallsAndDeclarationParametersReturnNothing() throws Exception {
        assertTrue(signatures("class Demo {void call(int ¦a){} }").isEmpty());
        assertTrue(signatures("class Demo {void call(){} void run(){call()¦;}}").isEmpty());
        assertTrue(signatures("class Demo {void call(){} void run(){call¦ ();}}").isEmpty());
    }
    @Test public void genericConstructorsThisAndSuperAreSupported() throws Exception {
        List<JavaAnalysis.Signature> generic = signatures("class Demo {void run(){new Box<String>(\"x¦\");}}", "class Box<T> {Box(T t){} Box(int i){}}");
        assertEquals("Box(java.lang.String)", generic.get(0).label); assertEquals(2, generic.size());
        assertEquals("Demo(int)", signatures("class Demo {Demo(){this(1¦);} Demo(int i){}}").get(0).label);
        assertEquals("Parent(java.lang.String)", signatures("class Demo extends Parent<String> {Demo(){super(\"x¦\");}}", "class Parent<T> {Parent(T v){} Parent(int v){}}").get(0).label);
    }
    @Test public void typeVariableReceiverAndOverriddenMethodsDoNotDuplicateSignatures() throws Exception {
        List<JavaAnalysis.Signature> values = signatures("class Demo<T extends Base> {void run(T value){value.call(1¦);}}", "class Parent {void call(int i){}} class Base extends Parent {@Override void call(int i){} void call(String s){}}");
        assertEquals(2, values.size()); assertEquals("call(int)void", values.get(0).label);
    }
    @Test public void ambiguousOrErroneousCallsDoNotClaimResolvedSignatures() throws Exception {
        List<JavaAnalysis.Signature> ambiguous = signatures("class Demo {void call(String s){} void call(Integer i){} void run(){call(null¦);}}");
        assertEquals(2, ambiguous.size()); assertTrue(ambiguous.stream().noneMatch(v -> v.active));
        List<JavaAnalysis.Signature> erroneous = signatures("class Demo {void call(int i){} void run(){call(unknown¦);}}");
        assertEquals(1, erroneous.size()); assertFalse(erroneous.get(0).active);
    }
    @Test public void genericMethodBoundsArePreservedInLabels() throws Exception {
        List<JavaAnalysis.Signature> values = signatures("class Demo {<T extends CharSequence> T pick(T t){return t;} void run(){pick(\"x¦\");}}");
        assertEquals("<T extends java.lang.CharSequence>pick(T)T", values.get(0).label);
    }
    @Test public void enclosingClassScopesRespectStaticBoundaries() throws Exception {
        assertEquals(2, signatures("class Demo {void pick(int i){} void pick(String s){} class Inner {void run(){pick(1¦);}}}").size());
        List<JavaAnalysis.Signature> values = signatures("class Demo {void pick(int i){} static void pick(String s){} static class Inner {void run(){pick(\"x¦\");}}}");
        assertEquals(Collections.singletonList("pick(java.lang.String)void"), labels(values)); assertTrue(values.get(0).active);
    }
    @Test public void lexicalMethodsShadowOuterClassesAndStaticImports() throws Exception {
        assertEquals(Collections.singletonList("pick(int)void"), labels(signatures("class Demo {void pick(String s){} class Inner {void pick(int i){} void run(){pick(1¦);}}}")));
        assertEquals(Collections.singletonList("max(java.lang.String)void"), labels(signatures("import static java.lang.Math.max; class Demo {void max(String s){} void run(){max(\"x¦\");}}")));
    }
    @Test public void arrayCloneKeepsItsResolvedSyntheticSignature() throws Exception {
        List<JavaAnalysis.Signature> values = signatures("class Demo {void run(String[] names){names.clone(¦);}}");
        assertEquals(1, values.size()); assertTrue(values.get(0).label.startsWith("clone()")); assertTrue(values.get(0).active); assertEquals(-1, values.get(0).activeParameter);
    }
}
