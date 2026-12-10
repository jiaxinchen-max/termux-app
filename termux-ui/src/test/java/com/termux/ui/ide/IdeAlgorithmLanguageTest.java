package com.termux.ui.ide;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeAlgorithmLanguageTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private File project(String language) throws Exception {
        File root = temporary.newFolder(language).getCanonicalFile();
        Files.write(new File(root, IdeAlgorithmTemplate.MARKER).toPath(),
            ("{\"version\":2,\"language\":\"" + language + "\"}").getBytes(StandardCharsets.UTF_8));
        return root;
    }
    private File file(File project, String path) throws Exception {
        File file = new File(project, path); file.getParentFile().mkdirs();
        Files.write(file.toPath(), new byte[0]); return file;
    }
    @Test public void javaUsesOpenedChallengeRatherThanLastRunAndExcludesOtherBrokenSolutions() throws Exception {
        File root = project("java");
        File active = file(root, "src/main/java/challenges/p0049/Solution.java");
        file(root, "src/main/java/challenges/p0001/Solution.java");
        file(root, "src/main/java/practice/ListNode.java");
        file(root, ".practice/active");
        Files.write(new File(root, ".practice/active").toPath(), "p0001\n".getBytes(StandardCharsets.UTF_8));
        JSONObject module = IdeAlgorithmLanguage.javaModule(root, active);
        assertEquals("Java", module.getString("type"));
        assertEquals("17", module.getString("sourceVersion"));
        assertEquals(new JSONArray().put(active.getParent()).put(new File(root,"src/main/java/practice").getPath()).toString(), module.getJSONArray("sources").toString());
        assertEquals(0, module.getJSONArray("classpaths").length());
        assertEquals(0, module.getJSONArray("bootClasspaths").length());
        assertFalse(new File(root,"build").exists());
        File gson = file(root, "build/install/termux-app/lib/gson-2.11.0.jar");
        assertEquals(gson.getPath(), IdeAlgorithmLanguage.javaModule(root,active).getJSONArray("classpaths").getString(0));
    }
    @Test public void nativeRecipeTypesAreAvailableBeforeAnyBuildDatabaseExists() throws Exception {
        for (String language : new String[]{"c","cpp"}) {
            File root = project(language), active = file(root,"solutions/p0001." + language);
            JSONArray flags = IdeAlgorithmLanguage.nativeFallbackFlags(root, active);
            assertEquals("-x",flags.getString(0));
            assertEquals("c".equals(language)?"c":"c++",flags.getString(1));
            assertEquals("c".equals(language)?"-std=c11":"-std=c++17",flags.getString(2));
            assertEquals("-I" + new File(root,"practice").getPath(),flags.getString(3));
            assertFalse(new File(root,"build").exists());
            assertNull(IdeAlgorithmLanguage.javaModule(root,active));
        }
    }
    @Test public void ordinaryProjectsStillUseTheirSynchronizedInputsAndSourceEscapesAreRejected() throws Exception {
        File ordinary = temporary.newFolder("ordinary");
        assertNull(IdeAlgorithmLanguage.javaModule(ordinary,new File(ordinary,"Example.java")));
        assertNull(IdeAlgorithmLanguage.nativeFallbackFlags(ordinary,new File(ordinary,"example.cpp")));
        File root = project("java"), outside = temporary.newFile("Outside.java");
        assertThrows(java.io.IOException.class, () -> IdeAlgorithmLanguage.javaModule(root,outside));
    }
}
