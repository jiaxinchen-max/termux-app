package com.termux.ui.ide;

import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdePracticeTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void startingAndSwitchingChallengesPreservesExistingSolutions() throws Exception {
        IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder());
        File root = workspace.project("Practice");
        root.mkdir();
        workspace.write(new File(root, IdeAlgorithmTemplate.MARKER), "{\"version\":1,\"language\":\"java\"}");
        JSONArray catalog = new JSONArray();
        for (int id : new int[]{1, 49}) {
            catalog.put(new JSONObject().put("id", id).put("slug", "problem-" + id)
                .put("source", new JSONObject().put("java", "class Solution {}")));
            workspace.write(new File(root, String.format("problems/%04d-problem-%d.md", id, id)), "Problem");
        }
        workspace.write(new File(root, "practice/problems.json"), catalog.toString());
        File document = new File(root, "problems/0001-problem-1.md");
        assertTrue(IdePractice.isProblem(root, document));
        File source = IdePractice.start(workspace, root, document);
        assertEquals("p0001", IdePractice.active(root));
        workspace.write(source, "my solution");
        assertEquals(source, IdePractice.start(workspace, root, document));
        assertEquals("my solution", new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
        File other = IdePractice.start(workspace, root, new File(root, "problems/0049-problem-49.md"));
        assertEquals("p0049", IdePractice.active(root));
        IdePractice.selectSource(root, source);
        assertEquals("p0001", IdePractice.active(root));
        IdePractice.selectSource(root, new File(root, "src/main/java/Main.java"));
        assertEquals("p0001", IdePractice.active(root));
        assertTrue(other.isFile());
        workspace.write(new File(root, "unrelated.md"), "Ordinary document");
        assertFalse(IdePractice.isProblem(root, new File(root, "unrelated.md")));
        assertThrows(IOException.class, () -> IdePractice.start(workspace, root, new File(root, "unrelated.md")));
    }

    @Test public void algorithmTemplatesKeepLanguagesAndSolutionsIndependent() throws Exception {
        IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder());
        for (String language : new String[]{"java", "c", "cpp"}) {
            File root = IdeAlgorithmTemplate.create(workspace, language, "algorithm-" + language,
                path -> org.robolectric.RuntimeEnvironment.getApplication().getAssets().open(path));
            JSONArray catalog = new JSONArray(IdeLinuxProject.read(
                new File(root, "practice/problems.json"), IdePractice.CATALOG_MAX_BYTES));
            assertEquals(100, catalog.length());
            assertEquals(100, new File(root, "problems").listFiles().length);
            java.util.Set<Integer> ids = new java.util.HashSet<>();
            for (int i = 0; i < catalog.length(); i++) {
                JSONObject problem = catalog.getJSONObject(i);
                assertTrue(ids.add(problem.getInt("id")));
                assertTrue(problem.getInt("id") + " needs at least eight cases",
                    problem.getJSONArray("cases").length() >= 8);
                assertFalse(problem.getJSONObject("source").getString(language).isEmpty());
                assertEquals(1, problem.getJSONObject("source").length());
            }
            assertNull(IdePractice.active(root));
            File solution = IdePractice.start(workspace, root, new File(root, "problems/0001-two-sum.md"));
            assertEquals("p0001", IdePractice.active(root));
            assertTrue(solution.isFile());
            String student = IdeLinuxProject.read(solution, 65536);
            assertTrue(student, student.contains("twoSum("));
            assertFalse(student, student.contains("JSON"));
            assertFalse(student, student.contains("solve("));
            if (!"java".equals(language)) {
                File adapter = new File(root,".practice/generated/p0001." + language);
                assertTrue(adapter.isFile());
                assertTrue(IdeLinuxProject.read(adapter,65536).contains("run_case"));
                long before=adapter.lastModified();
                IdePractice.start(workspace,root,new File(root,"problems/0001-two-sum.md"));
                assertEquals(before,adapter.lastModified());
            }
            assertEquals(language, IdePractice.language(root));
            assertEquals("java".equals(language), new File(root, "build.gradle").isFile());
            assertEquals("c".equals(language), new File(root, "practice/cJSON.c").isFile());
            assertEquals("cpp".equals(language), new File(root, "practice/json.hpp").isFile());
        }
        File ordinary = IdeLinuxTemplate.create(workspace, "Ordinary Java", "java-console",
            path -> org.robolectric.RuntimeEnvironment.getApplication().getAssets().open(path));
        assertFalse(IdePractice.isAlgorithm(ordinary));
        assertFalse(new File(ordinary, "problems").exists());
    }
}
