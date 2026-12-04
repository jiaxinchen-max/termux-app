package com.termux.ide.plugin.api;

import android.content.Context;
import android.content.res.Configuration;
import android.view.View;
import java.io.File;
import java.io.IOException;
import java.util.Map;

/** Optional SDK resource compiler/inflater. All inputs are host-owned, private snapshots. */
public interface LayoutArchivePlugin {
    String PACKAGE="com.termux.ide.preview.resources";
    String ROOT="ide_preview_root";
    /** IO worker only. Interrupt cancels and reaps the direct native AAPT2 process. */
    File compile(File directory,Map<String,String> files,File aapt2,File androidJar,Map<String,String> environment)throws IOException;
    /** XML strings and {base64: canonical bytes} image/font entries; no project paths or classes. */
    default File compileSnapshot(File directory,org.json.JSONObject files,File aapt2,File androidJar,Map<String,String> environment)throws IOException {
        throw new IOException("Designer plugin does not support binary resource snapshots");
    }
    /** UI thread only. No project classes, package installation, or host theme/resource IDs. */
    View inflate(Context application,File archive,String theme,Configuration profile)throws IOException;
    /** IO worker: open an already validated private archive, without constructing any View. */
    default Images openImages(Context application,File archive,String theme,Configuration profile)throws IOException {
        throw new IOException("Designer plugin does not support editable image archives");
    }
    /** Explicit module-resource capability, keeping the Manifest package private. */
    interface ModuleResources extends LayoutArchivePlugin {
        File compileModuleSnapshot(File directory,org.json.JSONObject files,String namespace,File aapt2,File androidJar,Map<String,String> environment)throws IOException;
    }
    interface FrameworkResources extends ModuleResources {
        /** IO worker only. Converts the selected SDK table with native AAPT2; no platform classes are loaded. */
        File prepareFramework(File privateCache,File aapt2,File androidJar,Map<String,String> environment)throws IOException;
    }
    /** Separate private preview packages; visibility is still checked by native AAPT2. */
    interface PackageResources extends FrameworkResources {
        File compilePackageSnapshot(File directory,org.json.JSONObject files,String namespace,
            java.util.List<ResourcePlugin.PackageValues> packages,File aapt2,File androidJar,Map<String,String> environment)throws IOException;
    }
    /** Receives actual package-owned XML and binary files in addition to the selected values table. */
    interface FilePackageResources extends PackageResources { }
    /** Keeps the selected application's built IDs when linking the private preview archive. */
    interface LinkedResourceIds extends FilePackageResources {
        int MAX_SYMBOL_BYTES = 2 * 1024 * 1024;
        File compileLinkedPackageSnapshot(File directory, org.json.JSONObject files, String namespace,
            java.util.List<ResourcePlugin.PackageValues> packages, String applicationId, String stableIds,
            File aapt2, File androidJar, Map<String,String> environment) throws IOException;
    }
    interface Images extends AutoCloseable {
        /** UI thread: fresh, unshared drawable/mipmap selected by the archive's SDK configuration. */
        android.graphics.drawable.Drawable drawable(String reference)throws IOException;
        /** Bounded local array resolved by Android Resources with the archive configuration. */
        default String[] stringArray(String reference)throws IOException {
            throw new IOException("Designer plugin does not support array snapshots");
        }
        /** Releases this facade; existing Android drawable objects follow their normal SDK lifetime. */
        @Override void close();
    }
    /** Native, resource-only theme scopes. Implementations never expose project classes. */
    interface ThemedImages extends Images {
        Context themedContext(String[] overlays)throws IOException;
        ResourcePlugin.Value attribute(String[] overlays,String reference)throws IOException;
        android.content.res.ColorStateList color(String[] overlays,String reference)throws IOException;
        android.graphics.drawable.Drawable drawable(String[] overlays,String reference)throws IOException;
    }
    interface TextResources extends ThemedImages {
        void textAppearance(android.widget.TextView view,String[] overlays,String reference)throws IOException;
        android.graphics.Typeface font(String[] overlays,String reference)throws IOException;
    }
    /** SDK constructor attributes come only from binary XML in the validated private archive. */
    interface WidgetResources extends TextResources {
        View widget(String[] overlays,String tag,Map<String,String> attributes)throws IOException;
    }
    /** Layout parameters are owned by the actual parent Context, including include fallback. */
    interface LayoutParameters extends WidgetResources {
        android.view.ViewGroup.LayoutParams parameters(android.view.ViewGroup parent,Map<String,String> attributes)throws IOException;
    }
    /** Actual IDs from the same validated private resource archive as the widget constructors. */
    interface ResourceIdentifiers extends LayoutParameters {
        int identifier(String reference)throws IOException;
        int widgetIdentifier(String[] overlays,Map<String,String> attributes)throws IOException;
    }
    interface PackageImages extends ResourceIdentifiers {
        int FIRST_PRIVATE_DEPENDENCY_ID=0x5f;
        int LAST_PRIVATE_DEPENDENCY_ID=0x7e;
        boolean ownsNamespace(String namespace);
    }
    interface PackageWidgetResources extends PackageImages {
        View widget(String namespace,String[] overlays,String tag,Map<String,String> attributes)throws IOException;
        android.view.ViewGroup.LayoutParams parameters(String namespace,android.view.ViewGroup parent,Map<String,String> attributes)throws IOException;
        int widgetIdentifier(String namespace,String[] overlays,Map<String,String> attributes)throws IOException;
    }
    /** Resolves a layout reference to the selected archive file's resource identity. */
    interface LayoutReferences extends PackageWidgetResources {
        String layoutReference(String reference) throws IOException;
    }
    /** Resolves an include's attribute in its render scope using the archive's theme and configuration. */
    interface ThemedLayoutReferences extends LayoutReferences {
        String layoutReference(String[] overlays, String attribute) throws IOException;
    }
    interface LayoutOwnership extends ThemedLayoutReferences {
        /** IO worker. Checks the selected include tree under an independent theme, without creating views. */
        boolean containsLayout(String root, String target, String theme) throws IOException;
    }
    interface ElementThemes extends LayoutOwnership {
        /** Resolves View_theme from the binary XML and the inherited theme. */
        String elementTheme(String namespace, String[] overlays, Map<String,String> attributes) throws IOException;
    }
    /** Stable attribute identity shared by the SDK compiler and the render-only host binding. */
    final class WidgetKey {
        private WidgetKey(){}
        public static String name(Map<String,String> attributes)throws IOException{
            if(attributes==null||attributes.size()>64)throw new IOException("Widget attribute limit");
            try{
                java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
                for(Map.Entry<String,String> entry:new java.util.TreeMap<>(attributes).entrySet()){
                    String name=entry.getKey(),value=entry.getValue();
                    if(!name.matches("(?:android:[A-Za-z_][A-Za-z0-9_]*|style)")||value==null||value.length()>4096)throw new IOException("Invalid widget attribute");
                    digest.update(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));digest.update((byte)0);digest.update(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));digest.update((byte)0);
                }
                StringBuilder name=new StringBuilder("ide_widget_");for(byte value:digest.digest())name.append(String.format(java.util.Locale.ROOT,"%02x",value&255));return name.toString();
            }catch(java.security.NoSuchAlgorithmException missing){throw new IOException(missing);}
        }
    }

}
