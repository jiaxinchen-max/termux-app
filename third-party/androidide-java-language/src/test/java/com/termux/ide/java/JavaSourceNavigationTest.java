package com.termux.ide.java;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.zip.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaSourceNavigationTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private static final String API = "package dep; public class Api<T extends Number> { public int field; public Api(int n) {} public int value(int n){return n;} public String value(String s){return s;} public T generic(T n){return n;} public void many(String... names){} public static class Inner { public int nested(){return 1;} } }";
    private File binary(String source) throws Exception {
        File root = temporary.newFolder(), input = new File(root, "src/dep/Api.java"), output = new File(root, "classes");
        assertTrue(input.getParentFile().mkdirs()); assertTrue(output.mkdir()); Files.writeString(input.toPath(), source);
        assertEquals(0, javax.tools.ToolProvider.getSystemJavaCompiler().run(null, null, null, "-proc:none", "-d", output.getPath(), input.getPath()));
        File jar = new File(root, "api.jar");
        try (JarOutputStream zip = new JarOutputStream(new FileOutputStream(jar)); java.util.stream.Stream<Path> paths = Files.walk(output.toPath())) {
            for (Path path : (Iterable<Path>) paths.filter(Files::isRegularFile)::iterator) {
                zip.putNextEntry(new JarEntry(output.toPath().relativize(path).toString())); zip.write(Files.readAllBytes(path)); zip.closeEntry();
            }
        }
        return jar;
    }
    private File sources(String entry, String source) throws Exception {
        File zip = temporary.newFile();
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            out.putNextEntry(new ZipEntry(entry)); out.write(source.getBytes(StandardCharsets.UTF_8)); out.closeEntry();
        }
        return zip;
    }
    private List<JavaAnalysis.Location> definition(List<File> binaries, List<JavaSourceNavigation.Attachment> attachments, String expression, String symbol) throws Exception {
        File app = new File(temporary.newFolder(), "Use.java");
        String text = "class Use { void run(){ " + expression + "; } }";
        try (JavaAnalysis service = new JavaAnalysis(List.of(new JavaAnalysis.Input(app, text)), binaries, List.of(), "17", false)) {
            return service.definition(app, text.indexOf(symbol) + 1, attachments);
        }
    }
    private JavaAnalysis.Location find(String expression, String symbol, String expected) throws Exception {
        File jar = binary(API), zip = sources("dep/Api.java", "/* 😀 source */\r\n" + API);
        List<JavaAnalysis.Location> found = definition(List.of(jar), List.of(new JavaSourceNavigation.Attachment(jar, zip)), expression, symbol);
        assertEquals(1, found.size()); JavaAnalysis.Location location = found.get(0);
        assertEquals(zip.getCanonicalPath(), location.source.archive); assertEquals("dep/Api.java", location.source.entry);
        assertTrue(location.source.text.substring((int) location.start, (int) location.end),
            location.source.text.substring((int) location.start, (int) location.end).matches("(?s)(public |static )*" + java.util.regex.Pattern.quote(expected) + ".*"));
        assertEquals(1, Objects.requireNonNull(zip.getParentFile().listFiles(f -> f.equals(zip))).length);
        return location;
    }
    @Test public void overloadsUseErasedParameterTypes() throws Exception { find("new dep.Api(1).value(42)", "value", "int value(int n)"); find("new dep.Api(1).value(\"s\")", "value", "String value(String s)"); }
    @Test public void constructorsAndFieldsNavigate() throws Exception { find("new dep.Api(1)", "Api", "Api(int n)"); find("int n=new dep.Api(1).field", "field", "int field"); }
    @Test public void nestedTypesAndTheirMembersUseTopLevelSourceEntry() throws Exception { find("new dep.Api.Inner().nested()", "nested", "int nested()"); find("new dep.Api.Inner()", "Inner", "class Inner"); }
    @Test public void inheritedMembersUseTheirDeclaringBinary() throws Exception { find("class Sub extends dep.Api<Integer>{Sub(){super(1);}} new Sub().value(1)", "value", "int value(int n)"); }
    @Test public void typeVariablesAndVarargsMatchErasure() throws Exception { find("new dep.Api<Integer>(1).generic(1)", "generic", "T generic(T n)"); find("new dep.Api(1).many(\"a\",\"b\")", "many", "void many(String... names)"); }
    @Test public void sameClassInAnotherJarCannotSupplySources() throws Exception {
        File selected = binary(API), other = binary(API), zip = sources("dep/Api.java", API);
        assertTrue(definition(List.of(selected, other), List.of(new JavaSourceNavigation.Attachment(other, zip)), "new dep.Api(1).value(1)", "value").isEmpty());
    }
    @Test public void unrelatedEarlierAttachmentDoesNotShadowSelectedSource() throws Exception {
        File selected = binary(API), other = binary(API), wrong = sources("dep/Api.java", API.replace("return n;", "return 999;")), zip = sources("dep/Api.java", API);
        List<JavaAnalysis.Location> found = definition(List.of(selected, other), List.of(new JavaSourceNavigation.Attachment(other, wrong), new JavaSourceNavigation.Attachment(selected, zip)), "new dep.Api(1).value(1)", "value");
        assertEquals(1, found.size()); assertEquals(zip.getCanonicalPath(), found.get(0).source.archive);
    }
    @Test public void dependencySourcesMayBeUnderSourceSetOrModuleDirectory() throws Exception {
        File jar = binary(API), zip = sources("artifact/src/main/java/dep/Api.java", API);
        List<JavaAnalysis.Location> found = definition(List.of(jar), List.of(new JavaSourceNavigation.Attachment(jar, zip)),
            "new dep.Api(1).value(1)", "value");
        assertEquals(1, found.size());
        JavaAnalysis.Location location = found.get(0);
        assertEquals("artifact/src/main/java/dep/Api.java", location.source.entry);
        assertTrue(location.source.text.substring((int)location.start, (int)location.end).startsWith("public int value(int"));
    }

    @Test public void directoryAttachmentsUseTheExactOriginalSourcePath() throws Exception {
        File jar = binary(API), root = temporary.newFolder();
        Path entry = root.toPath().resolve("dep/Api.java");
        Files.createDirectories(entry.getParent());
        Files.writeString(entry, API);
        List<JavaSourceNavigation.Attachment> attachments = List.of(new JavaSourceNavigation.Attachment(jar, root));
        List<JavaAnalysis.Location> found = definition(List.of(jar), attachments, "new dep.Api(1).value(42)", "value");
        assertEquals(1, found.size());
        assertEquals(root.getCanonicalPath(), found.get(0).source.archive);
        assertEquals("dep/Api.java", found.get(0).source.entry);
        Files.delete(entry);
        Path external = temporary.newFile().toPath();
        Files.writeString(external, API);
        Files.createSymbolicLink(entry, external);
        assertTrue(definition(List.of(jar), attachments, "new dep.Api(1).value(42)", "value").isEmpty());
    }

    @Test public void competingOrUnsafeSourcePrefixesAreNotUsed() throws Exception {
        File jar = binary(API), zip = temporary.newFile();
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            for (String name : List.of("module-one/dep/Api.java", "module-two/dep/Api.java")) {
                out.putNextEntry(new ZipEntry(name)); out.write(API.getBytes(StandardCharsets.UTF_8)); out.closeEntry();
            }
        }
        File unsafe = sources("../dep/Api.java", API);
        for (File attachment : List.of(zip, unsafe))
            assertTrue(definition(List.of(jar), List.of(new JavaSourceNavigation.Attachment(jar, attachment)),
                "new dep.Api(1).value(1)", "value").isEmpty());
    }

    @Test public void missingArchivesAndMissingEntriesReturnNoDefinition() throws Exception {
        File jar = binary(API), missing = new File(temporary.newFolder(), "missing.jar"), zip = sources("another/Api.java", API);
        for (File source : List.of(missing, zip)) assertTrue(definition(List.of(jar), List.of(new JavaSourceNavigation.Attachment(jar, source)), "new dep.Api(1).value(1)", "value").isEmpty());
    }
    @Test public void mismatchingSourceVersionCannotSelectAnotherOverload() throws Exception {
        File jar = binary(API), zip = sources("dep/Api.java", API.replace("public int value(int n){return n;}", ""));
        assertTrue(definition(List.of(jar), List.of(new JavaSourceNavigation.Attachment(jar, zip)), "new dep.Api(1).value(1)", "value").isEmpty());
    }
    @Test public void largeSdkSourcesRetainFullTextAndExactMethodDeclaration() throws Exception {
        File sdk = temporary.newFolder();
        File jar = new File(sdk, "platforms/android-34-ext8/android.jar");
        assertTrue(jar.getParentFile().mkdirs());
        Files.copy(binary(API).toPath(), jar.toPath());
        String fullText = "/*" + " documentation ".repeat(30000) + "*/\n" + API;
        File directory = new File(sdk, "sources/android-34");
        Path member = new File(directory, "dep/Api.java").toPath();
        Files.createDirectories(member.getParent());
        Files.writeString(member, fullText);
        File zip = new File(sdk, "sources/android-34.zip");
        Files.copy(sources("src/dep/Api.java", fullText).toPath(), zip.toPath());
        for (File attachment : List.of(directory, zip)) {
            List<JavaAnalysis.Location> matches = definition(List.of(jar),
                List.of(new JavaSourceNavigation.Attachment(jar, attachment)), "new dep.Api(1).value(42)", "value");
            assertEquals(1, matches.size());
            JavaAnalysis.Location location = matches.get(0);
            assertEquals(fullText, location.source.text);
            assertEquals(fullText.indexOf("public int value(int"), location.start);
        }
    }

    @Test public void oversizedCompressedSourceIsRejected() throws Exception {
        File jar = binary(API), zip = sources("dep/Api.java", "/*" + "x".repeat(JavaSourceNavigation.MAX_TEXT) + "*/" + API);
        try { definition(List.of(jar), List.of(new JavaSourceNavigation.Attachment(jar, zip)), "new dep.Api(1).value(1)", "value"); fail(); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("source")); }
    }
    @Test public void projectDeclarationWinsWithoutReadingMalformedAttachment() throws Exception {
        File jar = binary(API), broken = temporary.newFile(), app = new File(temporary.newFolder(), "Use.java");
        String text = "class Use { int value(){return 1;} int run(){return value();} }";
        try (JavaAnalysis service = new JavaAnalysis(List.of(new JavaAnalysis.Input(app,text)), List.of(jar), List.of(),"17",false)) {
            List<JavaAnalysis.Location> found = service.definition(app,text.lastIndexOf("value")+1,List.of(new JavaSourceNavigation.Attachment(jar,broken)));
            assertEquals(1,found.size()); assertNull(found.get(0).source); assertEquals(app.getCanonicalPath(),found.get(0).file);
        }
    }
}
