package com.termux.ui.platform;

import android.app.Activity;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE)
public class ExternalStorageAccessTest {
    private final List<ActivityController<Activity>> owners = new ArrayList<>();

    private Activity owner() {
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class);
        controller.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        owners.add(controller);
        return controller.setup().get();
    }

    @After public void clearRequests() {
        ExternalStorageAccess.complete(false);
        for (ActivityController<Activity> owner : owners) owner.pause().stop().destroy();
    }

    @Test public void optionalDesktopContinuesExactlyOnceAfterDeniedAccess() {
        Activity owner = owner();
        AtomicInteger ready = new AtomicInteger(), unavailable = new AtomicInteger();
        ExternalStorageAccess.ensure(owner, ready::incrementAndGet, unavailable::incrementAndGet);
        ExternalStorageAccess.complete(false);
        ExternalStorageAccess.complete(false);
        assertEquals(0, ready.get()); assertEquals(1, unavailable.get());
    }

    @Test public void mandatoryExternalGameDoesNotContinueAfterDeniedAccess() {
        Activity owner = owner();
        AtomicInteger ready = new AtomicInteger();
        ExternalStorageAccess.ensure(owner, ready::incrementAndGet);
        ExternalStorageAccess.complete(false);
        assertEquals(0, ready.get());
    }

    @Test public void successfulPreparationDoesNotRunTheOptionalFailureCallback() {
        Activity owner = owner();
        AtomicInteger ready = new AtomicInteger(), unavailable = new AtomicInteger();
        ExternalStorageAccess.ensure(owner, ready::incrementAndGet, unavailable::incrementAndGet);
        ExternalStorageAccess.complete(true);
        ExternalStorageAccess.complete(true);
        assertEquals(1, ready.get()); assertEquals(0, unavailable.get());
    }

    @Test public void finishedOwnerCannotStartANewDesktopFromAnOldCallback() {
        Activity owner = owner();
        AtomicInteger callbacks = new AtomicInteger();
        ExternalStorageAccess.ensure(owner, callbacks::incrementAndGet, callbacks::incrementAndGet);
        owner.finish();
        ExternalStorageAccess.complete(false);
        assertEquals(0, callbacks.get());
    }
}
