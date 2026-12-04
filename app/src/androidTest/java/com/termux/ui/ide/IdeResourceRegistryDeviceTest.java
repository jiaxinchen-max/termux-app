package com.termux.ui.ide;

import android.content.Context;
import android.content.res.Configuration;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.DrawablePlugin;
import com.termux.ide.plugin.api.ResourcePlugin;
import com.termux.ui.components.DownloadControl;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeResourceRegistryDeviceTest {
    @Test(timeout = 120000)
    public void retainsUnchangedAaptTablesAndReplacesOnlyChangedPackageOrScope() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        DrawablePlugin plugin = IdeDrawablePlugins.prepare(app, DownloadControl.CONTINUE, (done, total) -> {});
        ResourcePlugin.RegistryCompiler engine = (ResourcePlugin.RegistryCompiler)plugin.resources();
        Configuration english = new Configuration(app.getResources().getConfiguration());
        english.setLocale(Locale.US);
        Configuration french = new Configuration(english);
        french.setLocale(Locale.FRANCE);
        Map<String,String> main = new java.util.LinkedHashMap<>(values("<resources><string name='title'>English</string>"
            + "<string name='forward'>@dep.code:string/value</string></resources>"));
        main.put("values-fr/title.xml", "<resources><string name='title'>Français</string></resources>");
        List<ResourcePlugin.PackageValues> before = dependency("Before");
        List<ResourcePlugin.PackageValues> after = dependency("After");
        ResourcePlugin.TableRegistry registry = engine.openRegistry();
        ResourcePlugin.ModuleSnapshot changed;
        try (ResourcePlugin.TableRegistry otherProject = engine.openRegistry()) {
            ResourcePlugin.ModuleSnapshot first = registry.compile("project:debug", english, "app.code", main, before, null);
            ResourcePlugin.ModuleSnapshot localized = registry.compile("project:debug", french, "app.code", main, before, null);
            assertSame(table(first, "app.code"), table(localized, "app.code"));
            assertSame(table(first, "dep.code"), table(localized, "dep.code"));
            assertEquals("English", first.resolve("@string/title").text);
            assertEquals("Français", localized.resolve("@string/title").text);

            changed = registry.compile("project:debug", english, "app.code", main, after, null);
            assertSame(table(first, "app.code"), table(changed, "app.code"));
            assertNotSame(table(first, "dep.code"), table(changed, "dep.code"));
            assertEquals("After", changed.resolve("@string/forward").text);
            assertEquals("Before", first.resolve("@string/forward").text);

            assertThrows(IOException.class, () -> registry.compile("project:debug", english, "app.code",
                values("<wrong/>"), before, null));
            ResourcePlugin.ModuleSnapshot recovered = registry.compile("project:debug", english, "app.code", main, after, null);
            assertSame(table(changed, "app.code"), table(recovered, "app.code"));
            assertSame(table(changed, "dep.code"), table(recovered, "dep.code"));
            ResourcePlugin.ModuleSnapshot removed = registry.compile("project:debug", english, "app.code",
                main, Collections.emptyList(), null);
            assertNull(table(removed, "dep.code"));
            assertNull(removed.resolve("@string/forward"));
            ResourcePlugin.ModuleSnapshot restored = registry.compile("project:debug", english, "app.code", main, after, null);
            assertNotSame(table(changed, "dep.code"), table(restored, "dep.code"));
            ResourcePlugin.ModuleSnapshot release = registry.compile("project:release", english, "app.code", main, after, null);
            assertNotSame(table(restored, "app.code"), table(release, "app.code"));
            assertNotSame(table(restored, "dep.code"), table(release, "dep.code"));

            ResourcePlugin.ModuleSnapshot isolated = otherProject.compile("project:release", english, "app.code", main, after, null);
            assertNotSame(table(release, "app.code"), table(isolated, "app.code"));
        } finally {
            registry.close();
        }
        assertThrows(IOException.class, () -> registry.compile("project:release", english, "app.code", main, after, null));
        assertEquals("After", changed.resolve("@string/forward").text);
        IdeManifestSourcesUiTest.cache(app, "ide-designer-resource-registry.json", new JSONObject().put("status", "passed")
            .put("original_table_identity_reused", true).put("configuration_selection_isolated", true)
            .put("changed_and_removed_packages_invalidated", true).put("failed_refresh_kept_registry", true)
            .put("project_and_variant_isolated", true).put("close_disables_registry_keeps_existing_snapshot", true).toString(2));
    }

    private static Object table(ResourcePlugin.ModuleSnapshot snapshot, String namespace) throws Exception {
        List<?> tables = (List<?>)snapshot.getClass().getMethod("allTables").invoke(snapshot);
        for (Object table : tables) {
            List<?> packages = (List<?>)table.getClass().getMethod("getPackages").invoke(table);
            for (Object entry : packages) if (namespace.equals(entry.getClass().getMethod("getName").invoke(entry))) return table;
        }
        return null;
    }

    private static Map<String,String> values(String xml) {
        return Collections.singletonMap("values/data.xml", xml);
    }

    private static List<ResourcePlugin.PackageValues> dependency(String value) {
        return Collections.singletonList(new ResourcePlugin.PackageValues("project:dep", "dep.code", true,
            values("<resources><string name='value'>" + value + "</string></resources>")));
    }
}
