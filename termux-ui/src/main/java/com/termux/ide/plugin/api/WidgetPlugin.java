package com.termux.ide.plugin.api;

import android.content.Context;
import android.view.View;

/** Optional SDK widget adapters. Project classes and resource IDs never cross this ABI. */
public interface WidgetPlugin {
    /** Fixed upstream metadata; old plugins retain the host fallback catalog. */
    default PaletteItem[] palette(Context context){return new PaletteItem[0];}
    /** Fresh template attributes from the original UiWidget; no native View escapes. */
    default java.util.Map<String,String> template(Context context,String key){return java.util.Collections.emptyMap();}
    final class PaletteItem {
        public final String key,tag,label,group;
        public final android.graphics.drawable.Drawable icon;
        public PaletteItem(String key,String tag,String label,String group,android.graphics.drawable.Drawable icon){this.key=key;this.tag=tag;this.label=label;this.group=group;this.icon=icon;}
    }
    /** Original parsers accept raw selected resource references; older engines receive literals. */
    default boolean rawValues(){return false;}
    String[] attributes(String tag);
    View create(Context context, String tag);
    /** Optional named SDK constructor styles. No project resource IDs cross this boundary. */
    default String[] styles(String tag) { return new String[0]; }
    default View create(Context context,String tag,String style) { return create(context,tag); }
    /** UI thread: release a detached preview tree. Idempotent; must not clear shared user data. */
    default void release(View tree) {}
    /** UI thread, render-only source metadata; implementations must copy and never retain the DOM. */
    default boolean bindModel(View view, String sourcePath, String resourceName, org.w3c.dom.Element source) { return false; }
    /** A real SDK constructor already supplied defaults; palette defaults must not overwrite them. */
    interface NativeDefaults extends WidgetPlugin {
        boolean bindNativeModel(View view,String sourcePath,String resourceName,org.w3c.dom.Element source);
    }
    /** Returns true only when the original model performs the actual native hierarchy insertion. */
    default boolean attachModel(android.view.ViewGroup parent, View child, android.view.ViewGroup.LayoutParams params) { return false; }
    /** Generated preview IDs only, never linked project resource IDs. */
    default Ids ids(){return null;}
    interface Ids {
        int allocate(String scope,String name);
        void bind(String scope,String name,int id);
        int resolve(String scope,String reference,int fallback);
        boolean apply(View view,String attribute,String reference,String scope,Values values);
    }
    /** Explicit native-resource binding; generated-only bind() remains restricted. */
    interface LinkedIds extends Ids {
        void bindResource(String scope,String name,int id);
    }
    boolean apply(View view, String name, String value, Values values);

    /** One immutable XML compound-drawable group, after layout direction is resolved. */
    default boolean applyDrawables(View view, java.util.Map<String,String> attributes, Values values) {
        return false;
    }

    /** Per-source typed attribute information. Older callbacks need not implement it. */
    interface TypedValues extends Values { boolean literal(String attribute); }
    /** SDK invocation wrapper; never inferred from an arbitrary String. */
    interface LiteralInput extends Values { boolean literalInput(); }
    interface Values {
        default ResourcePlugin.Snapshot snapshot(){return null;}
        default boolean nativeLiterals(){return false;}
        default int identifier(String reference,int fallback){throw new UnsupportedOperationException("No active preview ID scope");}
        float dimension(String value);
        int gravity(String value);
        /** Bounded SDK string-array snapshot; no project resource IDs or Adapter code. */
        default String[] stringArray(String value) {
            throw new UnsupportedOperationException("Widget array snapshots are unavailable");
        }
        /** Fresh snapshot-owned SDK drawable, or null for @null. No project resource IDs. */
        default android.graphics.drawable.Drawable drawable(String value) {
            throw new UnsupportedOperationException("Widget drawable snapshots are unavailable");
        }
    }
}
