package com.termux.ide.designer.widgets

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.*

/** Base-class fallback uses public SDK constructors/params only; primary path uses host callbacks. */
object SnapshotViewFactory {
    fun createViewInstance(name: String, context: Context): View {
        if(name == "com.itsaky.androidide.inflater.internal.ui.DesignerTextureView") return requireNotNull(UpstreamWidgets().create(context,"TextureView"))
        require(name.startsWith("android.widget.") || name in setOf("android.view.View", "android.view.SurfaceView", "android.view.TextureView", "android.webkit.WebView", "android.gesture.GestureOverlayView"))
        UpstreamWidgets().create(context, name.substringAfterLast('.'))?.let { return it }
        val type = Class.forName(name, false, View::class.java.classLoader)
        require(type.classLoader == View::class.java.classLoader && View::class.java.isAssignableFrom(type))
        return type.getConstructor(Context::class.java).newInstance(context) as View
    }
    fun generateLayoutParams(parent: ViewGroup): ViewGroup.LayoutParams = when(parent) {
        is LinearLayout -> LinearLayout.LayoutParams(-2,-2)
        is RelativeLayout -> RelativeLayout.LayoutParams(-2,-2)
        is GridLayout -> GridLayout.LayoutParams()
        is AbsoluteLayout -> AbsoluteLayout.LayoutParams(-2,-2,0,0)
        is FrameLayout -> FrameLayout.LayoutParams(-2,-2)
        else -> ViewGroup.LayoutParams(-2,-2)
    }
}
