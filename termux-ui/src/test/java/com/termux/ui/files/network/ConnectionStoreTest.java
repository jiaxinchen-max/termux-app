package com.termux.ui.files.network;

import static org.junit.Assert.*;

import android.content.Context;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = {21, 23, 28})
public class ConnectionStoreTest {
    @Test
    public void metadataPersistsButTemporaryCredentialsNeverGoToDisk() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        ConnectionStore store = new ConnectionStore(context);
        SecretStore secret = new SecretStore(context);
        RemoteConnection c = new RemoteConnection();
        c.host = "127.0.0.1";
        c.user = "test";
        store.save(c);
        try (Secrets auth =
                new Secrets("test-secret-not-metadata".toCharArray(), new byte[0], new char[0])) {
            secret.save(c.id, auth, false);
        }
        assertEquals(c.id, new ConnectionStore(context).list().get(0).id);
        String json =
                new String(
                        Files.readAllBytes(
                                new File(context.getNoBackupFilesDir(), "network-connections.json")
                                        .toPath()),
                        "UTF-8");
        assertFalse(json.contains("test-secret-not-metadata"));
        assertFalse(
                new File(context.getNoBackupFilesDir(), "network-secrets/" + c.id + ".enc")
                        .exists());
        try (Secrets auth = secret.load(c.id)) {
            assertArrayEquals("test-secret-not-metadata".toCharArray(), auth.password);
        }
        secret.delete(c.id);
        assertNull(secret.load(c.id));
        store.delete(c.id);
        assertTrue(store.list().isEmpty());
    }

    @Config(sdk = 21)
    @Test
    public void api21ExplicitlyRefusesPersistentSecrets() throws Exception {
        SecretStore store = new SecretStore(RuntimeEnvironment.getApplication());
        assertFalse(store.canPersist());
        try (Secrets auth = new Secrets("secret".toCharArray(), new byte[0], new char[0])) {
            try {
                store.save(UUID.randomUUID().toString(), auth, true);
                fail();
            } catch (IOException expected) {
                assertEquals("secure_storage_unavailable", expected.getMessage());
            }
        }
    }

    @Test
    public void validatesMetadataAndDoesNotAcceptUriWithEmbeddedPassword() throws Exception {
        RemoteConnection c = new RemoteConnection();
        c.host = "user:secret@host";
        try {
            c.validate();
            fail();
        } catch (IOException expected) {
        }
        c.host = "host";
        c.protocol = RemoteConnection.Protocol.SMB;
        c.share = "../other";
        try {
            c.validate();
            fail();
        } catch (IOException expected) {
        }
    }

    @Test
    public void recoversInterruptedTasksWithoutReplayAndPreservesLiveOnes() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        TransferStore store = new TransferStore(context);
        RemoteConnection c = new RemoteConnection();
        c.host = "host";
        TransferRecord r =
                new TransferRecord(
                        new TransferJob(
                                c,
                                TransferJob.Action.UPLOAD,
                                Collections.singletonList("source"),
                                "/",
                                false));
        store.save(r);
        store.recover(Collections.singleton(r.id));
        assertEquals("QUEUED", store.list().get(0).state);
        store.recover(Collections.emptySet());
        assertEquals("INTERRUPTED", store.list().get(0).state);
        store.recover(Collections.emptySet());
        assertEquals("INTERRUPTED", store.list().get(0).state);
    }

    @Test
    public void atomicBackupIsRecoveredInsteadOfTreatingInterruptedWriteAsEmpty() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        ConnectionStore store = new ConnectionStore(context);
        RemoteConnection c = new RemoteConnection();
        c.host = "127.0.0.1";
        store.save(c);
        File base = new File(context.getNoBackupFilesDir(), "network-connections.json");
        assertTrue(base.renameTo(new File(base.getPath() + ".bak")));
        assertEquals(c.id, new ConnectionStore(context).list().get(0).id);
    }
}
