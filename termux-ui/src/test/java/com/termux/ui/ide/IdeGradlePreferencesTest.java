package com.termux.ui.ide;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeGradlePreferencesTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void savedOptionsAndDistributionAreAvailableWithoutChangingWrapperDefaults() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        IdeGradlePreferences preferences = IdeGradlePreferences.load(context);
        assertTrue(preferences.arguments().isEmpty());
        assertNull(preferences.installation());
        String wrapperIdentity = new IdeToolchain(context).identity();
        File installation = temporary.newFolder("Gradle distribution");
        assertTrue(new File(installation, "lib").mkdir());
        assertTrue(new File(installation, "bin").mkdir());
        File launcher = new File(installation, "bin/gradle");
        assertTrue(launcher.createNewFile());
        assertTrue(launcher.setExecutable(true));

        boolean[] options = new boolean[IdeGradlePreferences.Option.values().length];
        options[IdeGradlePreferences.Option.ALL_WARNINGS.ordinal()] = true;
        options[IdeGradlePreferences.Option.OFFLINE.ordinal()] = true;
        IdeGradlePreferences.save(context, options, installation.getPath());
        preferences = IdeGradlePreferences.load(context);
        assertEquals(Arrays.asList("--warning-mode", "all", "--offline"), preferences.arguments());
        assertEquals(installation.getCanonicalFile(), preferences.installation());
        assertNotEquals(wrapperIdentity, new IdeToolchain(context).identity());
        IdeGradlePreferences.save(context, options, "");
        assertEquals(wrapperIdentity, new IdeToolchain(context).identity());
    }

    @Test public void invalidInstallationDoesNotSaveChangedOptions() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        boolean[] options = new boolean[IdeGradlePreferences.Option.values().length];
        Arrays.fill(options, true);
        assertThrows(IOException.class, () -> IdeGradlePreferences.save(context, options, "relative/gradle"));
        assertThrows(IOException.class, () -> IdeGradlePreferences.save(context, options, temporary.newFolder().getPath()));
        assertTrue(IdeGradlePreferences.load(context).arguments().isEmpty());
    }

    @Test public void cacheCleanupDetachesOnlyTheCacheAndRejectsLinks() throws Exception {
        File home = temporary.newFolder("termux-home");
        File gradle = new File(home, ".gradle");
        File caches = new File(gradle, "caches");
        assertTrue(caches.mkdirs());
        File wrapper = new File(gradle, "wrapper");
        assertTrue(wrapper.mkdir());
        assertTrue(new File(caches, "dependency").createNewFile());
        File detached = IdeBuildService.detachGradleCache(home);
        assertNotNull(detached);
        assertTrue(new File(detached, "dependency").isFile());
        assertTrue(wrapper.isDirectory());
        assertNull(IdeBuildService.detachGradleCache(home));
        Files.createSymbolicLink(caches.toPath(), wrapper.toPath());
        assertThrows(IOException.class, () -> IdeBuildService.detachGradleCache(home));
        assertTrue(wrapper.isDirectory());
    }
}
