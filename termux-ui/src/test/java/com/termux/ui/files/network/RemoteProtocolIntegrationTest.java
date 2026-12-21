package com.termux.ui.files.network;

import static org.junit.Assert.*;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Opt-in real loopback OpenSSH, pyftpdlib and Samba. Never points at user server data. */
@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = 28)
public class RemoteProtocolIntegrationTest {
    private String fixture;

    @Before
    public void fixtures() {
        fixture = System.getenv("NETWORK_BROWSER_TEST_ROOT");
        Assume.assumeNotNull(fixture);
        assertEquals("/tmp/network-browser-protocols", fixture);
    }

    private RemoteConnection config(RemoteConnection.Protocol protocol) throws Exception {
        RemoteConnection c = new RemoteConnection();
        c.protocol = protocol;
        c.host = "127.0.0.1";
        c.user = "netbrowser_test";
        c.port =
                protocol == RemoteConnection.Protocol.SFTP
                        ? 12222
                        : protocol == RemoteConnection.Protocol.FTP ? 12121 : 1445;
        c.root = protocol == RemoteConnection.Protocol.SFTP ? fixture + "/data" : "/";
        c.share = "files";
        c.validate();
        return c;
    }

    private Secrets password() {
        return new Secrets("NetworkBrowser-LocalTest-Only".toCharArray(), new byte[0], new char[0]);
    }

    private void exercise(RemoteConnection c, Secrets auth) throws Exception {
        try (RemoteFileClient client = RemoteClients.create(c);
                Secrets owned = auth) {
            client.connect(
                    c,
                    owned,
                    (key, fingerprint) -> {
                        assertTrue(fingerprint.startsWith("SHA256:"));
                    });
            assertTrue(client.list(c.root).stream().anyMatch(e -> e.name.equals("中文 空格")));
            assertTrue(client.list(RemotePath.child(c.root, "空目录")).isEmpty());
            assertNotNull(client.stat(c.root));
            String dir = RemotePath.child(c.root, "测试 " + UUID.randomUUID());
            client.mkdir(dir);
            assertTrue(client.stat(dir).directory);
            assertNull(client.stat(RemotePath.child(dir, "absent")));
            String file = RemotePath.child(dir, "hello 世界.txt"),
                    renamed = RemotePath.child(dir, "renamed 中文.txt");
            byte[] bytes = new byte[2 * 1024 * 1024 + 31];
            new Random(42).nextBytes(bytes);
            final long[] progress = {0};
            client.upload(file, new ByteArrayInputStream(bytes), true, n -> progress[0] += n);
            assertEquals(bytes.length, progress[0]);
            try {
                client.upload(file, new ByteArrayInputStream(new byte[] {1}), true, n -> {});
                fail("must not overwrite");
            } catch (IOException expected) {
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            client.download(file, out, n -> {});
            assertArrayEquals(bytes, out.toByteArray());
            client.rename(file, renamed, true);
            assertNull(client.stat(file));
            assertNotNull(client.stat(renamed));
            try {
                client.delete(c.root, true);
                fail("must protect root");
            } catch (IOException expected) {
            }
            try {
                client.list(RemotePath.child(c.root, "不跟随链接"));
                fail("must reject links");
            } catch (IOException expected) {
            }
            client.delete(renamed, false);
            client.delete(dir, true);
            assertNull(client.stat(dir));
        }
    }

    @Test
    public void sftpPasswordRoundTripAndHostPinRejection() throws Exception {
        exercise(config(RemoteConnection.Protocol.SFTP), password());
        RemoteConnection c = config(RemoteConnection.Protocol.SFTP);
        try (RemoteFileClient client = RemoteClients.create(c);
                Secrets auth = password()) {
            try {
                client.connect(
                        c,
                        auth,
                        (key, fp) -> {
                            throw new IOException("host_key_confirmation_required");
                        });
                fail();
            } catch (IOException expected) {
                assertEquals("host_key_confirmation_required", expected.getMessage());
            }
        }
    }

    @Test
    public void sftpEncryptedPrivateKeyRoundTrip() throws Exception {
        RemoteConnection c = config(RemoteConnection.Protocol.SFTP);
        c.privateKey = true;
        exercise(
                c,
                new Secrets(
                        new char[0],
                        Files.readAllBytes(Paths.get(fixture, "id_key")),
                        "test-passphrase".toCharArray()));
    }

    @Test
    public void ftpPasswordRoundTripAndAnonymousReadOnly() throws Exception {
        exercise(config(RemoteConnection.Protocol.FTP), password());
        RemoteConnection c = config(RemoteConnection.Protocol.FTP);
        c.anonymous = true;
        try (RemoteFileClient client = RemoteClients.create(c);
                Secrets auth = password()) {
            client.connect(c, auth, (a, b) -> {});
            assertFalse(client.list("/").isEmpty());
            try {
                client.mkdir("/denied-" + UUID.randomUUID());
                fail();
            } catch (IOException expected) {
            }
        }
    }

    @Test
    public void sambaNegotiatesAndRejectsReadOnlyWrites() throws Exception {
        exercise(config(RemoteConnection.Protocol.SMB), password());
        RemoteConnection c = config(RemoteConnection.Protocol.SMB);
        c.share = "readonly";
        try (RemoteFileClient client = RemoteClients.create(c);
                Secrets auth = password()) {
            client.connect(c, auth, (a, b) -> {});
            assertTrue(client.status().startsWith("SMB_3"));
            try {
                client.upload(
                        "/denied-" + UUID.randomUUID(),
                        new ByteArrayInputStream(new byte[0]),
                        false,
                        n -> {});
                fail();
            } catch (IOException expected) {
            }
        }
    }

    @Test
    public void recursiveTransferAndConflictsNeverMerge() throws Exception {
        RemoteConnection c = config(RemoteConnection.Protocol.SFTP);
        Path temp = Files.createTempDirectory("net-browser-test");
        File tree = temp.resolve("树").toFile();
        assertTrue(tree.mkdir());
        assertTrue(new File(tree, "空目录").mkdir());
        byte[] data = "中文文件内容".getBytes("UTF-8");
        Files.write(new File(tree, "文件").toPath(), data);
        RemoteTransfers.LocalGuard guard =
                new RemoteTransfers.LocalGuard() {
                    public void check(File f) throws IOException {
                        if (!f.getCanonicalPath().startsWith(temp.toString() + "/"))
                            throw new IOException();
                    }

                    public boolean link(File f) {
                        return Files.isSymbolicLink(f.toPath());
                    }
                };
        try (RemoteFileClient client = RemoteClients.create(c);
                Secrets auth = password()) {
            client.connect(c, auth, (a, b) -> {});
            RemoteTransfers transfers =
                    new RemoteTransfers(client, guard, n -> {}, true, UUID.randomUUID().toString());
            String remote = RemotePath.child(c.root, "tree-" + UUID.randomUUID());
            transfers.upload(tree, remote);
            try {
                transfers.upload(tree, remote);
                fail();
            } catch (IOException expected) {
            }
            File target = temp.resolve("download").toFile();
            transfers.download(remote, target);
            assertArrayEquals(data, Files.readAllBytes(new File(target, "文件").toPath()));
            assertTrue(new File(target, "空目录").isDirectory());
            try {
                transfers.download(remote, target);
                fail();
            } catch (IOException expected) {
            }
            transfers.delete(remote);
            assertNull(client.stat(remote));
        }
    }

    @Test
    public void downloadCancellationRemovesOwnedTemporaryFileAndDoesNotTouchExistingDestination()
            throws Exception {
        RemoteConnection c = config(RemoteConnection.Protocol.FTP);
        Path temp = Files.createTempDirectory("net-cancel");
        RemoteTransfers.LocalGuard guard =
                new RemoteTransfers.LocalGuard() {
                    public void check(File f) throws IOException {
                        if (!f.getCanonicalPath().startsWith(temp.toString() + "/"))
                            throw new IOException();
                    }

                    public boolean link(File f) {
                        return Files.isSymbolicLink(f.toPath());
                    }
                };
        try (RemoteFileClient client = RemoteClients.create(c);
                Secrets auth = password()) {
            client.connect(c, auth, (a, b) -> {});
            String remote = RemotePath.child(c.root, "cancel-" + UUID.randomUUID());
            client.upload(
                    remote, new ByteArrayInputStream(new byte[2 * 1024 * 1024]), true, n -> {});
            File destination = temp.resolve("destination").toFile();
            RemoteTransfers cancelled =
                    new RemoteTransfers(
                            client,
                            guard,
                            n -> {
                                throw new InterruptedIOException("test-cancel");
                            },
                            true,
                            UUID.randomUUID().toString());
            try {
                cancelled.download(remote, destination);
                fail();
            } catch (IOException expected) {
            }
            assertFalse(destination.exists());
            assertEquals(0, temp.toFile().listFiles().length);
        }
        // A failed FTP data transfer invalidates that session. Use a fresh session for further
        // operations.
        try (RemoteFileClient client = RemoteClients.create(c);
                Secrets auth = password()) {
            client.connect(c, auth, (a, b) -> {});
            RemoteTransfers transfers =
                    new RemoteTransfers(client, guard, n -> {}, true, UUID.randomUUID().toString());
            try {
                transfers.delete(c.root);
                fail();
            } catch (IOException expected) {
                assertEquals("protected_root", expected.getMessage());
            }
            assertNotNull(client.stat(RemotePath.child(c.root, "源文件.txt")));
        }
    }

    @Test
    public void failedAuthenticationAndUnreadableDirectoryAreNotEmptyListings() throws Exception {
        for (RemoteConnection.Protocol protocol : RemoteConnection.Protocol.values()) {
            RemoteConnection c = config(protocol);
            try (RemoteFileClient client = RemoteClients.create(c);
                    Secrets bad =
                            new Secrets("wrong-password".toCharArray(), new byte[0], new char[0])) {
                try {
                    client.connect(c, bad, (a, b) -> {});
                    fail(protocol.name());
                } catch (IOException expected) {
                }
            }
            try (RemoteFileClient client = RemoteClients.create(c);
                    Secrets auth = password()) {
                client.connect(c, auth, (a, b) -> {});
                try {
                    client.list(RemotePath.child(c.root, "missing-" + UUID.randomUUID()));
                    fail(protocol.name());
                } catch (IOException expected) {
                }
            }
        }
    }
}
