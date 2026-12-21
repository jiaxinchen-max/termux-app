package com.termux.ui.activity;

import static org.junit.Assert.*;

import android.content.Intent;
import android.os.*;
import android.view.*;
import android.widget.*;

import com.termux.ui.R;
import com.termux.ui.files.network.*;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

import java.lang.reflect.*;
import java.util.*;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "w393dp-h800dp-port")
@LooperMode(LooperMode.Mode.PAUSED)
public class NetworkFileBrowserUiTest {
    private Object field(Object object, String name) throws Exception {
        Field f = object.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(object);
    }

    private void set(Object object, String name, Object value) throws Exception {
        Field f = object.getClass().getDeclaredField(name);
        f.setAccessible(true);
        f.set(object, value);
    }

    private void call(Object o, String method, Class<?>[] types, Object... args) throws Exception {
        Method m = o.getClass().getDeclaredMethod(method, types);
        m.setAccessible(true);
        m.invoke(o, args);
    }

    @Test
    public void protocolToolbarSurvivesSelectionAndNeverUsesConnectionNickname() throws Exception {
        try (ActivityController<NetworkFileBrowserActivity> controller =
                Robolectric.buildActivity(NetworkFileBrowserActivity.class).setup().visible()) {
            NetworkFileBrowserActivity a = controller.get();
            RemoteConnection c = new RemoteConnection();
            c.host = "127.0.0.1";
            c.label = "nickname must not be title";
            set(a, "current", c);
            set(a, "path", "/");
            set(
                    a,
                    "entries",
                    Arrays.asList(
                            new RemoteEntry("/", "中文 文件.exe", false, false, 1234, 0),
                            new RemoteEntry("/", "目录", true, false, -1, -1)));
            set(a, "page", "remote");
            set(a, "selecting", true);
            ((Set<String>) field(a, "selected")).add("/中文 文件.exe");
            call(a, "renderRemote", new Class<?>[0]);
            androidx.appcompat.widget.Toolbar toolbar =
                    a.findViewById(R.id.local_game_file_manager_toolbar);
            assertEquals("SFTP", toolbar.getTitle());
            TextView location = a.findViewById(R.id.local_game_file_manager_location);
            assertTrue(location.getText().toString().contains("127.0.0.1"));
            assertNotNull(toolbar.getMenu().findItem(R.id.browser_new_file));
            assertNotNull(toolbar.getMenu().findItem(R.id.browser_select));
            a.onConfigurationChanged(
                    new android.content.res.Configuration(a.getResources().getConfiguration()));
            assertEquals("SFTP", toolbar.getTitle());
        }
    }

    @Test
    public void privateFieldsAreNotSavedAndProtocolChangesDefaultPorts() throws Exception {
        try (ActivityController<NetworkFileBrowserActivity> controller =
                Robolectric.buildActivity(NetworkFileBrowserActivity.class).setup().visible()) {
            NetworkFileBrowserActivity a = controller.get();
            RemoteConnection c = new RemoteConnection();
            c.host = "127.0.0.1";
            call(a, "edit", new Class<?>[] {RemoteConnection.class}, c);
            assertFalse(((EditText) field(a, "password")).isSaveEnabled());
            assertFalse(((EditText) field(a, "passphrase")).isSaveEnabled());
            assertEquals("22", ((EditText) field(a, "port")).getText().toString());
            GridLayout items = a.findViewById(R.id.local_game_file_manager_items);
            LinearLayout form = (LinearLayout) items.getChildAt(0);
            Spinner protocol = (Spinner) form.getChildAt(0);
            protocol.setSelection(2);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals("445", ((EditText) field(a, "port")).getText().toString());
            assertEquals(View.VISIBLE, ((EditText) field(a, "share")).getVisibility());
            assertEquals(View.GONE, ((CheckBox) field(a, "keyAuth")).getVisibility());
        }
    }

    @Test
    public void localHomeIncludesNetworkAndFileDetailsSemanticsRemainSeparate() throws Exception {
        try (ActivityController<GameFileManagerActivity> controller =
                Robolectric.buildActivity(GameFileManagerActivity.class).setup().visible()) {
            GridLayout entries = controller.get().findViewById(R.id.local_game_file_manager_items);
            assertEquals(4, entries.getChildCount());
            entries.getChildAt(3).performClick();
            Intent started = Shadows.shadowOf(controller.get()).getNextStartedActivity();
            assertEquals(
                    NetworkFileBrowserActivity.class.getName(),
                    started.getComponent().getClassName());
        }
    }
}
