package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeGitCloneTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private IdeWorkspace workspace;
    @Before public void setup() throws Exception { workspace = new IdeWorkspace(temporary.newFolder("projects")); }
    @Test public void acceptsHttpAndSshWithoutChangingScpRelativePathSemantics() throws Exception {
        for (String value : Arrays.asList("https://example.test/org/repo.git", "http://127.0.0.1:8080/repo.git", "ssh://git@example.test:2222/path/repo.git",
            "git@example.test:relative/repo.git", "server:repo.git", "ssh://git@[::1]:2222/repo.git")) assertEquals(value, IdeGitClone.remote(value));
        assertEquals("https://example.test/repo.git", IdeGitClone.remote("HTTPS://example.test/repo.git"));
    }
    @Test public void rejectsUnsupportedHelpersCredentialsControlsAndMalformedAddressesWithoutEchoingSecrets() throws Exception {
        for (String value : Arrays.asList("", " /tmp/repo", "/tmp/repo", "file:///tmp/repo", "ext::sh -c evil", "git://example.test/repo", "--upload-pack=evil",
            "https://user:password@example.test/repo", "ssh://git:password@example.test/repo", "git:password@example.test:repo", "path/https://example.test/repo", "https://example.test/repo?token=secret", "https://example.test/repo#ref",
            "https://example.test/", "https:///repo.git", "https://example.test:0/repo", "https://example.test:65536/repo", "https://example.test/a%0Ab", "git@example.test:a\nb", "https://example.test/\ud800")) {
            try { IdeGitClone.remote(value); fail(value); } catch (IOException expected) {
                assertFalse(String.valueOf(expected.getMessage()).contains("password")); assertFalse(String.valueOf(expected.getMessage()).contains("secret"));
            }
        }
    }
    @Test public void shellRunnerPreservesEveryArgumentAndCannotExecuteRepositoryText() throws Exception {
        File marker = new File(temporary.getRoot(), "injected"), output = temporary.newFile("arguments");
        String remote = "git@example.test:repo'; touch " + marker.getPath() + "; echo '.git";
        IdeGitClone.Plan plan = IdeGitClone.begin(workspace, "Repo", remote);
        File bin = temporary.newFolder("bin's space"), git = new File(bin, "git"), script = temporary.newFile("runner.sh");
        Files.write(git.toPath(), "#!/bin/sh\nprintf '%s\\000' \"$@\" > \"$CAPTURE_ARGS\"\n".getBytes(StandardCharsets.UTF_8)); assertTrue(git.setExecutable(true));
        Files.write(script.toPath(), IdeGitClone.script(git).getBytes(StandardCharsets.UTF_8));
        List<String> args = plan.command(git, temporary.getRoot());
        List<String> command = new ArrayList<>(Arrays.asList("/bin/bash", script.getPath())); command.addAll(args.subList(1, args.size()));
        ProcessBuilder builder = new ProcessBuilder(command); builder.environment().put("CAPTURE_ARGS", output.getPath());
        assertEquals(0, builder.start().waitFor());
        List<String> received = Arrays.asList(new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8).split("\u0000"));
        assertEquals(args.subList(1, args.size()), received); assertFalse(marker.exists()); plan.cleanup();
    }
    @Test public void incompleteCheckoutIsHiddenAndPublicationNeverReplacesAnExistingProject() throws Exception {
        IdeGitClone.Plan plan = IdeGitClone.begin(workspace, "Repo", "https://example.test/repo");
        assertTrue(workspace.projects().isEmpty());
        try { plan.publish(); fail(); } catch (IOException expected) { }
        checkout(plan); Files.write(new File(plan.checkout, "Readme.txt").toPath(), "clone".getBytes(StandardCharsets.UTF_8));
        assertTrue(plan.target.mkdir()); File keep = new File(plan.target, "keep"); Files.write(keep.toPath(), "existing".getBytes(StandardCharsets.UTF_8));
        try { plan.publish(); fail(); } catch (IOException expected) { }
        plan.cleanup(); assertEquals("existing", new String(Files.readAllBytes(keep.toPath()), StandardCharsets.UTF_8));
    }
    @Test public void successfulPublishSurvivesCleanupAndHasNoPartialVisibleProject() throws Exception {
        IdeGitClone.Plan plan = IdeGitClone.begin(workspace, "Repo", "https://example.test/repo"); checkout(plan);
        assertFalse(plan.target.exists()); assertEquals(plan.target, plan.publish()); plan.cleanup(); plan.cleanup();
        assertTrue(new File(plan.target, ".git/HEAD").isFile()); assertFalse(plan.staging.exists());
        assertEquals(Collections.singletonList(plan.target), workspace.projects());
        try { IdeGitClone.begin(workspace, "Repo", "https://example.test/repo"); fail(); } catch (IOException expected) { }
    }
    @Test public void cleanupNeverTraversesLinksOrAcceptsAnUnreservedName() throws Exception {
        File outside = temporary.newFolder("outside"), keep = new File(outside, "keep"); Files.write(keep.toPath(), new byte[] {1});
        IdeGitClone.Plan plan = IdeGitClone.begin(workspace, "Repo", "https://example.test/repo");
        Files.createSymbolicLink(plan.checkout.toPath(), outside.toPath()); plan.cleanup(); assertTrue(keep.isFile());
        for (String name : Arrays.asList("..", "Repo", ".clone-../../outside", ".clone-not-a-uuid")) {
            try { IdeGitClone.discard(workspace, name); fail(name); } catch (IOException expected) { }
        }
        File link = new File(workspace.root, "Link"); Files.createSymbolicLink(link.toPath(), outside.toPath());
        try { IdeGitClone.begin(workspace, "Link", "https://example.test/repo"); fail(); } catch (IOException expected) { }
        assertTrue(keep.isFile());
    }
    @Test public void nativeEnvironmentDisablesPromptsUnexpectedHelpersAndInheritedSshCommands() {
        Map<String,String> environment = new HashMap<>(); environment.put("HOME", "/private/home"); environment.put("PATH", "/bin");
        environment.put("GIT_CONFIG_COUNT", "1"); environment.put("GIT_SSH_COMMAND", "evil"); environment.put("GCM_INTERACTIVE", "always");
        IdeGitClone.environment(environment, new File("/native/bin/ssh"));
        assertEquals("/private/home", environment.get("HOME")); assertEquals("/bin", environment.get("PATH"));
        assertFalse(environment.containsKey("GIT_CONFIG_COUNT")); assertFalse(environment.containsKey("GCM_INTERACTIVE"));
        assertEquals("0", environment.get("GIT_TERMINAL_PROMPT")); assertEquals("http:https:ssh", environment.get("GIT_ALLOW_PROTOCOL"));
        assertEquals("/dev/null", environment.get("GIT_CONFIG_GLOBAL"));
        assertTrue(environment.get("GIT_SSH_COMMAND").contains("BatchMode=yes")); assertTrue(environment.get("GIT_SSH_COMMAND").contains("ControlMaster=no"));
    }
    @Test public void systemDnsOverridesOnlyCurlAddressWhilePreservingUrlAndTlsHost() throws Exception {
        java.net.InetAddress ipv4 = java.net.InetAddress.getByAddress(new byte[] {127, 0, 0, 1});
        byte[] bytes = new byte[16]; bytes[15] = 1; java.net.InetAddress ipv6 = java.net.InetAddress.getByAddress(bytes);
        String mapping = IdeGitClone.curlResolve("https://example.test/repo.git", new java.net.InetAddress[] {ipv4, ipv6});
        assertEquals("example.test:443:127.0.0.1,[" + ipv6.getHostAddress() + "]", mapping);
        assertEquals("example.test:8080:127.0.0.1", IdeGitClone.curlResolve("http://example.test:8080/repo", new java.net.InetAddress[] {ipv4}));
        assertEquals("https://example.test/repo.git", IdeGitClone.remote("https://example.test/repo.git"));
    }
    @Test public void dnsMappingLeavesSshAliasesAndLiteralIpv6AndEmptyLookupsToNativeTools() throws Exception {
        java.net.InetAddress[] addresses = {java.net.InetAddress.getByAddress(new byte[] {127, 0, 0, 1})};
        assertNull(IdeGitClone.curlResolve("git@alias:repo", addresses));
        assertNull(IdeGitClone.curlResolve("ssh://git@example.test/repo", addresses));
        assertNull(IdeGitClone.curlResolve("https://[::1]/repo", addresses));
        assertNull(IdeGitClone.curlResolve("https://example.test/repo", new java.net.InetAddress[0]));
    }
    private static void checkout(IdeGitClone.Plan plan) throws Exception {
        File metadata = new File(plan.checkout, ".git"); assertTrue(metadata.mkdirs());
        Files.write(new File(metadata, "HEAD").toPath(), "ref: refs/heads/main\n".getBytes(StandardCharsets.UTF_8));
    }
}
