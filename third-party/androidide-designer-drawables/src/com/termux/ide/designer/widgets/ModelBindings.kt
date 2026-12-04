package com.itsaky.androidide.inflater

import com.itsaky.androidide.inflater.internal.ViewImpl
import com.itsaky.androidide.inflater.internal.NamespaceImpl
import com.termux.ide.designer.widgets.UpstreamWidgets

/** Explicit SDK bindings for the original models; no global project manager or View cache. */
val IView.viewAdapter: IViewAdapter<*>?
  get() = (this as? ViewImpl)?.previewAdapter ?: UpstreamWidgets.adapterFor(view)

fun declarePreviewNamespace(view: ViewImpl, prefix: String, uri: String) {
  view.namespaces[uri] = NamespaceImpl(prefix, uri)
}
