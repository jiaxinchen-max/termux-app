package com.termux.ui.ide;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.system.Os;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.DrawablePlugin;
import com.termux.ui.components.*;
import dalvik.system.DexClassLoader;
import java.io.*;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.jar.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeDrawablePluginDeviceTest {
    @Test(timeout=120000) public void publishedPinDownloadsWithoutPrivateCandidateAndLoadsComposite()throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeToolingRuntime.Pin pin;try(InputStream in=app.getAssets().open("ide/drawables/component.properties")){pin=new IdeToolingRuntime.Pin(in,IdeDrawablePlugins.COMPONENT,IdeDrawablePlugins.ATTRIBUTE);}
        assertTrue(pin.version>=3);
        File root=new File(app.getFilesDir(),"ide-components"),installed=new File(root,"install/"+pin.component+"-"+pin.sha256+".jar"),code=new File(app.getCodeCacheDir(),"ide-drawable-plugins/"+pin.sha256+".jar"),download=new File(root,"downloads/ide-designer-drawables-"+pin.version+".archive");
        assertFalse("No private download candidate",download.exists());
        File backup=new File(app.getCacheDir(),"public-drawable-check-"+UUID.randomUUID());assertTrue(backup.mkdir());File oldInstall=new File(backup,"install.jar"),oldCode=new File(backup,"code.jar");
        if(installed.exists()){assertTrue(IdeToolingRuntime.valid(installed,pin));assertTrue(installed.renameTo(oldInstall));}
        if(code.exists()){assertTrue(IdeToolingRuntime.valid(code,pin));assertTrue(code.renameTo(oldCode));}
        try {
            assertFalse(installed.exists());assertFalse(code.exists());long[] progress={0};
            DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(n,t)->progress[0]=Math.max(progress[0],n));
            assertTrue(IdeToolingRuntime.valid(installed,pin));assertTrue(IdeToolingRuntime.valid(code,pin));assertEquals(0,Os.stat(code.getPath()).st_mode&0222);assertTrue(plugin.getClass().getClassLoader() instanceof DexClassLoader);
            String ns=" xmlns:android='http://schemas.android.com/apk/res/android'";
            Map<String,String> resources=Collections.singletonMap("@drawable/sample","<shape"+ns+"><solid android:color='#2468ac'/></shape>");
            Drawable composite=plugin.drawable(app,"<inset"+ns+" android:drawable='@drawable/sample' android:insetLeft='2px'/>",resources);assertTrue(composite instanceof android.graphics.drawable.InsetDrawable);
            assertEquals(0xff2468ac,pixels(composite)[24*48+24]);
            Files.write(new File(app.getCacheDir(),"ide-drawable-public-metrics.json").toPath(),("{\"version\":"+pin.version+",\"sha256\":\""+pin.sha256+"\",\"no_private_install_code_or_archive\":true,\"production_https_download\":true,\"readonly_external_dex\":true,\"composite_rendered\":true,\"progress\":"+progress[0]+"}").getBytes(StandardCharsets.UTF_8));
        }finally {
            if(!IdeToolingRuntime.valid(installed,pin)&&oldInstall.exists()){if(installed.exists())assertTrue(installed.delete());assertTrue(oldInstall.renameTo(installed));}
            if(!IdeToolingRuntime.valid(code,pin)&&oldCode.exists()){if(code.exists())assertTrue(code.delete());assertTrue(oldCode.renameTo(code));}
            if(oldInstall.exists())assertTrue(oldInstall.delete());if(oldCode.exists())assertTrue(oldCode.delete());assertTrue(backup.delete());
        }
    }
    private final List<IdeToolingRuntime.Pin> pins = new ArrayList<>();
    private static final String HEAD = "<vector xmlns:android='http://schemas.android.com/apk/res/android' android:width='24dp' android:height='24dp' android:viewportWidth='24' android:viewportHeight='24'>";
    private static final String PATH = "<path android:fillColor='#2468ac' android:pathData='M2,2h12v12H2z'/>";

    @Test(timeout=60000) public void externalDexApiReadonlyCacheNativePixelsAndFailureBoundaries() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Context test = InstrumentationRegistry.getInstrumentation().getContext();
        byte[] payload;
        try (InputStream in = test.getAssets().open("designer-drawables.jar")) { payload = read(in); }
        IdeToolingRuntime.Pin pin;
        try (InputStream in = test.getAssets().open("component.properties")) {
            pin = new IdeToolingRuntime.Pin(in, IdeDrawablePlugins.COMPONENT, IdeDrawablePlugins.ATTRIBUTE);
        }
        pins.add(pin);
        File root = new File(app.getFilesDir(), "ide-components");
        File installed = new File(root, "install/" + pin.component + "-" + pin.sha256 + ".jar");
        File code = new File(app.getCodeCacheDir(), "ide-drawable-plugins/" + pin.sha256 + ".jar");
        org.junit.Assume.assumeFalse("Preserve the user's existing plugin install", installed.exists());
        org.junit.Assume.assumeFalse("Preserve the user's existing plugin code cache", code.exists());
        File downloads = new File(root, "downloads");
        File[] previousDownloads = downloads.listFiles((dir, name) -> name.startsWith("ide-designer-drawables-"));
        org.junit.Assume.assumeTrue("Preserve previous plugin downloads", previousDownloads == null || previousDownloads.length == 0);
        int[] requests = {0};
        try {
            try { app.getClassLoader().loadClass("com.itsaky.androidide.inflater.vectormaster.VectorMasterDrawable"); fail("Engine in host"); }
            catch (ClassNotFoundException expected) { }
            DrawablePlugin plugin = IdeDrawablePlugins.prepare(app, pin, DownloadControl.CONTINUE, (n,t) -> {}, connection(payload, requests));
            assertEquals(1, requests[0]); assertEquals(1, plugin.protocol());
            assertTrue(plugin.getClass().getClassLoader() instanceof DexClassLoader);
            assertSame(DrawablePlugin.class, plugin.getClass().getClassLoader().loadClass(DrawablePlugin.class.getName()));
            assertEquals(0, Os.stat(code.getPath()).st_mode & 0222);
            assertTrue(IdeToolingRuntime.valid(installed, pin)); assertTrue(IdeToolingRuntime.valid(code, pin));

            for (String name : new String[]{"plugin_rect", "plugin_group", "plugin_even_odd"}) {
                String xml;
                try (InputStream in = test.getAssets().open("drawable-plugin/res/drawable/" + name + ".xml")) {
                    xml = new String(read(in), StandardCharsets.UTF_8);
                }
                Drawable actual = plugin.vector(xml);
                int resource = test.getResources().getIdentifier(name, "drawable", test.getPackageName());
                assertNotEquals(0, resource);
                Drawable nativeVector = test.getDrawable(resource);
                assertEquals(nativeVector.getIntrinsicWidth(), actual.getIntrinsicWidth());
                assertEquals(nativeVector.getIntrinsicHeight(), actual.getIntrinsicHeight());
                assertArrayEquals("Native Canvas pixels", pixels(nativeVector), pixels(actual));
                assertNotSame(actual, plugin.vector(xml));
            }
            String[] unsupported = { HEAD.replace("24dp", "24.5dp") + PATH + "</vector>",
                HEAD.replace("24dp", "24px") + PATH + "</vector>",
                HEAD.replace("<vector ", "<vector android:tint='#ffffff' ") + PATH + "</vector>",
                HEAD + PATH.replace("#2468ac", "?attr/colorAccent") + "</vector>",
                HEAD + PATH.replace("#2468ac", "@color/accent") + "</vector>",
                HEAD + PATH + "<group>" + PATH + "</group></vector>",
                HEAD + "<clip-path android:pathData='M0,0h24v24z'/>" + PATH + "</vector>",
                "<!DOCTYPE vector [<!ENTITY probe SYSTEM 'file:///etc/passwd'>]>" + HEAD + PATH + "</vector>",
                HEAD.replace("viewportWidth='24'", "viewportWidth='NaN'") + PATH + "</vector>" };
            for (String xml : unsupported) {
                try { plugin.vector(xml); fail("Unsupported vector accepted: " + xml); } catch (IOException expected) { }
            }
            HttpConnectionFactory offline = url -> { throw new IOException("Unexpected network access"); };
            assertSame(plugin, IdeDrawablePlugins.prepare(app, pin, DownloadControl.CONTINUE, (n,t) -> {}, offline));
            Files.write(installed.toPath(), new byte[]{0});
            assertSame(plugin, IdeDrawablePlugins.prepare(app, pin, DownloadControl.CONTINUE, (n,t) -> {}, offline));
            assertTrue(IdeToolingRuntime.valid(installed, pin));
            try { IdeDrawablePlugins.prepare(app, pin, () -> DownloadControl.Decision.CANCEL, (n,t) -> {}, offline); fail(); }
            catch (InterruptedException expected) { }

            byte[] jvmOnly = jarWithoutDex(); IdeToolingRuntime.Pin jvmPin = pin(jvmOnly);
            try { IdeDrawablePlugins.prepare(app, jvmPin, DownloadControl.CONTINUE, (n,t) -> {}, connection(jvmOnly, new int[1])); fail("JVM JAR loaded as ART plugin"); }
            catch (IOException expected) { assertTrue(expected.getMessage(), expected.getMessage().contains("no DEX")); }
            byte[] corrupt = payload.clone(); corrupt[corrupt.length / 2] ^= 1;
            IdeToolingRuntime.Pin badHash = pin(payload); // Cache for the valid payload was already used; validate direct corruption too.
            File damaged = new File(app.getCacheDir(), "drawable-damaged.jar");
            try { Files.write(damaged.toPath(), corrupt); assertFalse(IdeToolingRuntime.valid(damaged, badHash)); }
            finally { assertTrue(damaged.delete()); }
            Files.write(new File(app.getCacheDir(), "ide-drawable-plugin-metrics.json").toPath(),
                ("{\"native_pixel_samples\":3,\"unsupported_inputs\":9,\"external_dex\":true,\"host_api_identity\":true,\"readonly_code\":true,\"offline_reuse\":true,\"corrupt_install_repair\":true,\"cancelled_load\":true,\"jvm_jar_rejected\":true,\"sha_corruption_rejected\":true,\"real_network_requests\":0}").getBytes(StandardCharsets.UTF_8));
        } finally {
            Set<String> hashes = new HashSet<>(); for (IdeToolingRuntime.Pin p : pins) hashes.add(p.sha256);
            cleanup(root, hashes); cleanup(new File(app.getCodeCacheDir(), "ide-drawable-plugins"), hashes);
            File[] testDownloads = downloads.listFiles((dir, name) -> name.startsWith("ide-designer-drawables-"));
            if (testDownloads != null) for (File file : testDownloads) assertTrue("Delete " + file, file.delete());
        }
    }

    private IdeToolingRuntime.Pin pin(byte[] bytes) throws Exception {
        StringBuilder sha = new StringBuilder(); for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) sha.append(String.format(Locale.ROOT, "%02x", b & 255));
        String value = "schemaVersion=1\nprotocol=1\nversion=1\nsize=" + bytes.length + "\nsha256=" + sha +
            "\nurl=https://github.com/jiaxinchen-max/termux-app-packages/releases/download/ide-components/drawable-device-probe.jar\n";
        IdeToolingRuntime.Pin pin = new IdeToolingRuntime.Pin(new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8)), IdeDrawablePlugins.COMPONENT, IdeDrawablePlugins.ATTRIBUTE);
        pins.add(pin); return pin;
    }
    private static byte[] jarWithoutDex() throws IOException {
        Manifest manifest = new Manifest(); manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        manifest.getMainAttributes().putValue(IdeDrawablePlugins.ATTRIBUTE, "1");
        ByteArrayOutputStream out = new ByteArrayOutputStream(); try (JarOutputStream jar = new JarOutputStream(out, manifest)) { }
        return out.toByteArray();
    }
    private static int[] pixels(Drawable drawable) {
        Bitmap bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
        drawable.setBounds(0, 0, 48, 48); drawable.draw(new Canvas(bitmap)); int[] pixels = new int[48 * 48];
        bitmap.getPixels(pixels, 0, 48, 0, 0, 48, 48); bitmap.recycle(); return pixels;
    }
    private static byte[] read(InputStream input) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buffer = new byte[8192]; int n;
        while ((n = input.read(buffer)) != -1) out.write(buffer, 0, n); return out.toByteArray();
    }
    private static HttpConnectionFactory connection(byte[] bytes, int[] requests) {
        return url -> { requests[0]++; return new HttpURLConnection(url) {
            public void connect() { } public void disconnect() { } public boolean usingProxy() { return false; }
            public int getResponseCode() { return 200; }
            public String getHeaderField(String name) { return "Content-Length".equals(name) ? Integer.toString(bytes.length) : null; }
            public InputStream getInputStream() { return new ByteArrayInputStream(bytes); }
        }; };
    }
    private static void cleanup(File directory, Set<String> hashes) {
        File[] files = directory.listFiles(); if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) cleanup(file, hashes);
            else for (String hash : hashes) if (file.getName().contains(hash)) { assertTrue("Delete " + file, file.delete()); break; }
        }
    }
}
