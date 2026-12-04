package com.termux.ide.designer.widgets

import com.android.aaptcompiler.XmlProcessor
import com.itsaky.androidide.xml.widgets.WidgetTable
import java.io.File
import java.io.IOException

/** Explicit selected resource snapshots; original include lookup never reads a filesystem path. */
class SnapshotModule(processors: Map<File,XmlProcessor>, references: Map<String,File>, private val table: WidgetTable) {
    private val processors = processors.toMap()
    private val references = references.toMap()
    fun getWidgetTable(): WidgetTable = table
    fun processXmlFile(request: File): XmlProcessor = processors[request]
        ?: throw IOException("Layout is outside the selected resource snapshots")
    fun resolveLayout(reference: String): File? = references[reference]
    fun contains(request: File): Boolean = processors.containsKey(request)
}
