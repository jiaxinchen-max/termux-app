package com.termux.ide.designer.widgets

import android.content.Context
import android.view.View
import com.termux.ide.plugin.api.WidgetPlugin

/** Only invocation binding and the SDK popup extension remain; parsing is the original base. */
open class AdapterValues : com.itsaky.androidide.inflater.AbstractParser() {
  var values: WidgetPlugin.Values
    get() = parserRuntime.values
    set(value) { parserRuntime.values = value }
  protected fun parsePopupDimension(context: Context,value: String): Int = when(parserRuntime.scalarLiteral(value)) {
    "match_parent", "fill_parent" -> -1
    "wrap_content" -> -2
    else -> parseDimension(context,value)
  }
}

inline fun View.updatePadding(left: Int = paddingLeft, top: Int = paddingTop, right: Int = paddingRight, bottom: Int = paddingBottom) = setPadding(left, top, right, bottom)
inline fun View.updatePaddingRelative(start: Int = paddingStart, top: Int = paddingTop, end: Int = paddingEnd, bottom: Int = paddingBottom) = setPaddingRelative(start, top, end, bottom)
