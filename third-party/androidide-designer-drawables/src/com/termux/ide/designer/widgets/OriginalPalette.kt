package com.termux.ide.designer.widgets

import android.content.Context
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import android.widget.*
import com.itsaky.androidide.inflater.models.UiWidget
import com.itsaky.androidide.inflater.internal.LayoutFile
import com.termux.ide.plugin.api.WidgetPlugin
import java.io.File
import java.util.Collections

/** Original adapter metadata/templates; only resource handles and ownership are adapted. */
object OriginalPalette {
    private data class Entry(val tag: String, val widget: UiWidget) {
        val key: String get() = if (widget.label == "widget_linear_layout_horz") "LinearLayout.horizontal" else tag
    }
    private fun entries(): List<Entry> = PaletteData.TAGS.flatMap { tag ->
        UpstreamWidgets.adapterForTag(tag).getUiWidgets().map { Entry(tag, it) }
    }
    @JvmStatic fun palette(context: Context): Array<WidgetPlugin.PaletteItem> {
        val zh = context.resources.configuration.locales[0].language == "zh"
        return entries().map { entry ->
            WidgetPlugin.PaletteItem(entry.key, entry.tag, PaletteData.label(entry.widget.label, zh), PaletteData.group(entry.tag), icon(context, entry.widget.icon))
        }.toTypedArray()
    }
    private fun icon(context: Context, key: String): Drawable {
        val original = requireNotNull(PaletteData.icon(key)) { "Missing pinned palette icon: $key" }
        val colors = context.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary))
        val color = try { colors.getColor(0, android.graphics.Color.BLACK) } finally { colors.recycle() }
        val xml = original.replace("@color/primaryIconColor", String.format(java.util.Locale.ROOT, "#%08x", color))
        return com.termux.ide.designer.drawables.VectorDrawablePlugin().vector(xml)
    }
    @JvmStatic fun template(context: Context, key: String): Map<String,String> {
        check(android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) { "Templates require the UI thread" }
        val entry = entries().singleOrNull { it.key == key } ?: throw IllegalArgumentException("Unknown original widget template")
        val parent = FrameLayout(context)
        val model = entry.widget.createView(context, parent, LayoutFile(File("palette.xml"), "palette")) as com.itsaky.androidide.inflater.internal.ViewImpl
        try {
            val result = linkedMapOf<String,String>()
            model.attributes.forEach {
                require(it.namespace?.uri == "http://schemas.android.com/apk/res/android")
                result[it.name] = it.value
            }
            val view = model.view
            if (view is TextView) result["text"] = view.text.toString()
            if (view is CompoundButton) result["checked"] = view.isChecked.toString()
            if (model is com.itsaky.androidide.inflater.IViewGroup) {
                val density = context.resources.displayMetrics.density
                // UiWidget sets one uniform 8dp group inset. Keep that as one
                // XML padding attribute, matching the host/native XML precedence.
                require(view.paddingLeft == view.paddingTop && view.paddingLeft == view.paddingRight && view.paddingLeft == view.paddingBottom)
                result["padding"] = (view.paddingLeft / density).toString() + "dp"

            }
            return Collections.unmodifiableMap(result)
        } finally {
            model.previewAdapter?.values = PreviewModelTree.NO_VALUES
            UpstreamWidgets.releaseTree(model.view)
        }
    }
}
