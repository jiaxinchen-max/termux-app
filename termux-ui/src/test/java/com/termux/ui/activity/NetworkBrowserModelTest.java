package com.termux.ui.activity;

import static org.junit.Assert.*;

import android.app.Application;
import android.os.Looper;

import com.termux.ui.files.network.*;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;

import java.util.function.Predicate;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = 28)
@LooperMode(LooperMode.Mode.PAUSED)
public class NetworkBrowserModelTest {
    @Test
    public void firstAndChangedHostKeysRequireExplicitConfirmationAndStaleRequestsDoNotWin()
            throws Exception {
        Assume.assumeNotNull(System.getenv("NETWORK_BROWSER_TEST_ROOT"));
        Application app = RuntimeEnvironment.getApplication();
        RemoteConnection c = new RemoteConnection();
        c.host = "127.0.0.1";
        c.port = 12222;
        c.user = "netbrowser_test";
        c.root = "/tmp/network-browser-protocols/data";
        new ConnectionStore(app).save(c);
        try (Secrets auth =
                new Secrets(
                        "NetworkBrowser-LocalTest-Only".toCharArray(), new byte[0], new char[0])) {
            new SecretStore(app).save(c.id, auth, false);
        }
        NetworkBrowserModel model = new NetworkBrowserModel(app);
        try {
            model.browse(c, c.root, false);
            NetworkBrowserModel.State first = await(model, s -> s.challenge != null);
            assertFalse(first.challenge.changed);
            first.challenge.answer.complete(false);
            assertEquals(
                    "host_key_confirmation_required", await(model, s -> s.error != null).error);
            assertTrue(new ConnectionStore(app).get(c.id).hostKey.isEmpty());
            model.browse(c, c.root, false);
            await(model, s -> s.challenge != null).challenge.answer.complete(true);
            assertFalse(await(model, s -> !s.busy && s.error == null).entries.isEmpty());
            assertFalse(new ConnectionStore(app).get(c.id).hostKey.isEmpty());
            model.cancel();
            c.hostKey = "changed-key";
            model.browse(c, c.root, false);
            NetworkBrowserModel.State changed = await(model, s -> s.challenge != null);
            assertTrue(changed.challenge.changed);
            changed.challenge.answer.complete(false);
            await(model, s -> s.error != null);
            model.cancel();
            c.hostKey = "";
            model.browse(c, c.root, false);
            model.browse(c, c.root + "/空目录", false);
            await(model, s -> s.challenge != null).challenge.answer.complete(true);
            NetworkBrowserModel.State last = await(model, s -> !s.busy && s.error == null);
            assertEquals(c.root + "/空目录", last.path);
            assertTrue(last.entries.isEmpty());
        } finally {
            model.onCleared();
            new SecretStore(app).delete(c.id);
        }
    }

    private NetworkBrowserModel.State await(
            NetworkBrowserModel model, Predicate<NetworkBrowserModel.State> done) throws Exception {
        long end = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < end) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            NetworkBrowserModel.State s = model.state.getValue();
            if (s != null && done.test(s)) return s;
            Thread.sleep(10);
        }
        fail("model did not reach expected state");
        return null;
    }
}
