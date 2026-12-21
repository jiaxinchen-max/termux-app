package com.termux.ui.files.network;

import static org.junit.Assert.*;

import android.content.*;

import com.termux.ui.service.NetworkTransferService;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.*;

import java.io.*;
import java.nio.file.Files;
import java.util.*;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = 28)
@LooperMode(LooperMode.Mode.PAUSED)
public class NetworkTransferServiceTest {
    @Test
    public void foregroundOwnerDeduplicatesAndReportsPartialBatchWithoutReplaying()
            throws Exception {
        Assume.assumeNotNull(System.getenv("NETWORK_BROWSER_TEST_ROOT"));
        Context context = RuntimeEnvironment.getApplication();
        RemoteConnection c = new RemoteConnection();
        c.protocol = RemoteConnection.Protocol.FTP;
        c.host = "127.0.0.1";
        c.port = 12121;
        c.user = "netbrowser_test";
        c.root = "/";
        try (Secrets auth =
                new Secrets(
                        "NetworkBrowser-LocalTest-Only".toCharArray(), new byte[0], new char[0])) {
            new SecretStore(context).save(c.id, auth, false);
        }
        File source = new File(context.getFilesDir(), "service-" + UUID.randomUUID());
        Files.write(source.toPath(), new byte[] {1, 2, 3});
        TransferJob job =
                new TransferJob(
                        c,
                        TransferJob.Action.UPLOAD,
                        Arrays.asList(source.getPath(), source.getPath()),
                        "/",
                        true);
        TransferStore store = new TransferStore(context);
        ServiceController<NetworkTransferService> controller =
                Robolectric.buildService(NetworkTransferService.class).create();
        try {
            NetworkTransferService.submit(context, job);
            NetworkTransferService.submit(context, job);
            controller
                    .get()
                    .onStartCommand(
                            new Intent(context, NetworkTransferService.class)
                                    .putExtra("task", job.id),
                            0,
                            1);
            controller
                    .get()
                    .onStartCommand(
                            new Intent(context, NetworkTransferService.class)
                                    .putExtra("task", job.id),
                            0,
                            2);
            TransferRecord done = await(store, job.id);
            assertEquals("FAILED", done.state);
            assertEquals(1, done.completed);
            assertEquals(2, done.total);
            assertEquals("destination_exists", done.message);
            NetworkTransferService.submit(context, job);
            assertEquals(1, store.list().stream().filter(r -> r.id.equals(job.id)).count());
            NetworkTransferService.recover(context);
            assertEquals("FAILED", store.list().get(0).state);
        } finally {
            controller.destroy();
        }
    }

    private TransferRecord await(TransferStore store, String id) throws Exception {
        long end = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < end) {
            for (TransferRecord r : store.list()) if (r.id.equals(id) && !r.active()) return r;
            Thread.sleep(10);
        }
        fail("task timed out");
        return null;
    }
}
