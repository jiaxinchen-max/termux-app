package com.termux.ui.ide;

import android.content.Context;
import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeProjectStartupTest {
    @Test public void onlyReopensAVisitedProjectThatStillExistsInTheWorkspaceList() {
        Context context = RuntimeEnvironment.getApplication();
        File earlier = new File("/projects/earlier");
        File latest = new File("/projects/latest");
        File neverOpened = new File("/projects/new");
        context.getSharedPreferences("termux_ide_recent_projects", Context.MODE_PRIVATE).edit()
            .putLong(earlier.getPath(), 8).putLong(latest.getPath(), 10).putLong("/removed", 15).apply();
        assertNull(IdeProjectStartup.load(context).lastOpened(context, Arrays.asList(earlier, latest)));

        IdeProjectStartup.save(context, true, true);
        IdeProjectStartup startup = IdeProjectStartup.load(context);
        assertTrue(startup.confirm);
        assertEquals(latest, startup.lastOpened(context, Arrays.asList(neverOpened, earlier, latest)));
        assertEquals(earlier, startup.lastOpened(context, Arrays.asList(neverOpened, earlier)));
        assertNull(startup.lastOpened(context, Collections.singletonList(neverOpened)));
    }
}
