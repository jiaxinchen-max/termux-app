package com.termux.ui.ide;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Typeface;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.DrawablePlugin;
import com.termux.ide.plugin.api.LayoutArchivePlugin;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=31)
public class IdeDesignerAarParityDeviceTest {
    private static final String PACKAGE = "test.designer.parity";
    private static final String FIXTURE = "designer-aar-parity/app/res/";

    @Test(timeout=180000) public void styledAarResourcesAndLayoutPropertiesMatchTheBuiltApk() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Context test = InstrumentationRegistry.getInstrumentation().getContext();
        assumeTrue("Build and include the AGP reference fixtures",
            java.util.Arrays.asList(test.getAssets().list("")).contains("designer-parity.apk"));
        File task = new File(app.getCacheDir(), "designer-aar-parity-" + UUID.randomUUID());
        assertTrue(task.mkdir());
        try {
            File apk = new File(task, "reference.apk");
            try (InputStream input = test.getAssets().open("designer-parity.apk")) {
                Files.copy(input, apk.toPath());
            }
            PackageInfo info = app.getPackageManager().getPackageArchiveInfo(apk.getPath(), 0);
            assertNotNull(info);
            assertEquals(PACKAGE, info.packageName);
            ApplicationInfo referenceInfo = info.applicationInfo;
            referenceInfo.sourceDir = apk.getPath();
            referenceInfo.publicSourceDir = apk.getPath();

            String xml;
            try (InputStream layout = test.getAssets().open(FIXTURE + "layout/parity.xml")) {
                xml = read(layout);
            }
            JSONObject files = aarResources(test);
            files.put("layout/parity.xml", xml);
            try (InputStream styles = test.getAssets().open(FIXTURE + "values/preview_styles.xml")) {
                files.put("values/preview_styles.xml", read(styles));
            }
            files.put("layout/" + LayoutArchivePlugin.ROOT + ".xml", xml);
            IdeLayoutDocument draft = new IdeLayoutDocument(xml);
            draft.setAttribute("2", "android:textColor", "@color/aar_palette");
            files.put("layout/parity_saved.xml", draft.xml());
            DrawablePlugin plugin = IdeDrawablePlugins.prepare(app, DownloadControl.CONTINUE, (a,b) -> {});
            IdeToolchain tools = new IdeToolchain(app);
            File previewDir = new File(task, "preview");
            assertTrue(previewDir.mkdir());
            File compiled = IdeResourceArchives.compile(plugin.layouts(), previewDir, files, PACKAGE, tools.aapt2,
                new File(tools.sdk, "platforms/android-34/android.jar"), tools.environment(app));
            for (IdeLayoutConfigurations.Appearance appearance : new IdeLayoutConfigurations.Appearance[]{
                    IdeLayoutConfigurations.Appearance.LIGHT, IdeLayoutConfigurations.Appearance.DARK}) {
                Configuration profile = IdeLayoutConfigurations.profile(app, appearance, IdeLayoutConfigurations.Direction.LTR);
                Resources reference = app.getPackageManager().getResourcesForApplication(referenceInfo, profile);
                IdeLayoutResources resources = IdeLayoutResources.merged(new IdeLayoutResources(Collections.emptyMap(),
                    Collections.emptyMap(), "@layout/parity"), files, plugin.resources(), profile, PACKAGE);
                assertTrue(resources.colorChoices(false).contains("@color/aar_palette"));
                assertTrue(resources.colorChoices(true).contains("@drawable/aar_separator"));
                try (LayoutArchivePlugin.Images images = plugin.layouts().openImages(app, compiled, "", profile)) {
                    boolean night = appearance == IdeLayoutConfigurations.Appearance.DARK;
                    compare(app, plugin, images, resources, xml, reference, night);
                    compare(app, plugin, images, resources, draft.xml(), reference, night);
                }
            }
            Files.write(new File(app.getCacheDir(), "ide-designer-aar-output.xml").toPath(),
                draft.xml().getBytes(StandardCharsets.UTF_8));
        } finally {
            IdeStyleBagDeviceTest.delete(task);
        }
    }

    private static void compare(Context app, DrawablePlugin plugin, LayoutArchivePlugin.Images images,
                                IdeLayoutResources resources, String xml, Resources reference, boolean night) throws Exception {
        AtomicReference<Throwable> error = new AtomicReference<>();
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            FrameLayout parent = new FrameLayout(app);
            try {
                IdeLayoutDocument document = new IdeLayoutDocument(xml);
                IdeLayoutPreview preview = new IdeLayoutPreview(app, resources, "", plugin, images,
                    path -> {}, (path,view) -> {}, (path,index) -> {});
                LinearLayout actual = (LinearLayout) preview.render(document);
                parent.addView(actual);
                Context context = referenceContext(app, reference);
                int layout = reference.getIdentifier("parity", "layout", PACKAGE);
                assertNotEquals(0, layout);
                LinearLayout expected = (LinearLayout) LayoutInflater.from(context).inflate(layout, null);
                assertEquals(expected.getForeground().getClass(), actual.getForeground().getClass());
                assertEquals(expected.getForegroundGravity(), actual.getForegroundGravity());
                assertEquals(expected.getShowDividers(), actual.getShowDividers());
                assertEquals(expected.getDividerPadding(), actual.getDividerPadding());
                assertEquals(expected.getDividerDrawable().getIntrinsicHeight(), actual.getDividerDrawable().getIntrinsicHeight());
                Spinner actualSpinner = (Spinner) actual.getChildAt(0), expectedSpinner = (Spinner) expected.getChildAt(0);
                ListView actualList = (ListView) actual.getChildAt(1), expectedList = (ListView) expected.getChildAt(1);
                assertEquals(expectedList.getDividerHeight(), actualList.getDividerHeight());
                assertEquals(expectedSpinner.getPopupBackground().getIntrinsicHeight(), actualSpinner.getPopupBackground().getIntrinsicHeight());
                compareStyledRows(expectedSpinner, actualSpinner);
                compareStyledRows(expectedList, actualList);
                TextView actualText = (TextView) actual.getChildAt(2), expectedText = (TextView) expected.getChildAt(2);
                for (boolean selected : new boolean[]{false,true}) {
                    actualText.setSelected(selected);
                    expectedText.setSelected(selected);
                    int color = night ? selected ? 0xffac634f : 0xff337c72 : selected ? 0xff782d73 : 0xff285582;
                    assertEquals(color, expectedText.getCurrentTextColor());
                    assertEquals(color, actualText.getCurrentTextColor());
                    int[] state = selected ? new int[]{android.R.attr.state_selected} : new int[0];
                    assertEquals(color, expectedSpinner.getBackgroundTintList().getColorForState(state, 0));
                    assertEquals(color, actualSpinner.getBackgroundTintList().getColorForState(state, 0));
                }
                assertTrue(preview.warnings.toString(), preview.warnings.isEmpty());
                assertEquals(xml, document.xml());
            } catch (Throwable failure) {
                error.set(failure);
            } finally {
                IdeLayoutPreview.clear(parent, plugin);
            }
        });
        if (error.get()!=null) throw new AssertionError(error.get());
    }

    private static void compareStyledRows(AdapterView<?> expected, AdapterView<?> actual) {
        assertEquals(2, expected.getCount());
        assertEquals(expected.getCount(), actual.getCount());
        for (int i = 0; i < expected.getCount(); i++) {
            Object expectedRow = expected.getItemAtPosition(i), actualRow = actual.getItemAtPosition(i);
            assertEquals(expectedRow.toString(), actualRow.toString());
            assertEquals(i == 0 ? Typeface.BOLD : Typeface.ITALIC, rowStyle(expectedRow));
            assertEquals(rowStyle(expectedRow), rowStyle(actualRow));
        }
    }

    private static int rowStyle(Object value) {
        assertTrue("Expected a styled list item: " + value, value instanceof Spanned);
        Spanned row = (Spanned) value;
        StyleSpan[] styles = row.getSpans(0, row.length(), StyleSpan.class);
        assertEquals(1, styles.length);
        return styles[0].getStyle();
    }

    private static JSONObject aarResources(Context test) throws Exception {
        JSONObject files = new JSONObject();
        boolean night = false;
        try (ZipInputStream input = new ZipInputStream(test.getAssets().open("designer-parity.aar"))) {
            for (ZipEntry entry; (entry=input.getNextEntry())!=null;) {
                String name = entry.getName();
                if (name.matches("res/(?:values|color|drawable)(?:-[A-Za-z0-9_+.-]+)?/[a-z_][a-z0-9_]*\\.xml"))
                    files.put(name.substring(4), read(input));
                night |= name.matches("res/color-night(?:-v[0-9]+)?/aar_palette\\.xml");
                input.closeEntry();
            }
        }
        assertTrue(files.has("color/aar_palette.xml"));
        assertTrue(night);
        return files;
    }

    private static String read(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        for (int count; (count=input.read(buffer))!=-1;) {
            if (bytes.size()+count>65536) throw new IOException("Fixture resource size limit");
            bytes.write(buffer,0,count);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }

    private static Context referenceContext(Context app, Resources resources) {
        return new ContextWrapper(app) {
            private final Resources.Theme theme = resources.newTheme();
            { theme.applyStyle(android.R.style.Theme_Material_Light_NoActionBar,true); }
            @Override public Resources getResources() { return resources; }
            @Override public Resources.Theme getTheme() { return theme; }
            @Override public Object getSystemService(String name) {
                if (LAYOUT_INFLATER_SERVICE.equals(name)) return LayoutInflater.from(app).cloneInContext(this);
                return super.getSystemService(name);
            }
        };
    }
}
