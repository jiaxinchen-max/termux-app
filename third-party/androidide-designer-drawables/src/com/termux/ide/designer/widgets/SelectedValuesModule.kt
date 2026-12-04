package com.termux.ide.designer.widgets

import com.android.aaptcompiler.*
import com.itsaky.androidide.xml.res.*
import com.termux.ide.plugin.api.ResourcePlugin

/** Invocation-scoped facade over a real selected table; never a global project manager. */
class SelectedValuesModule(private val current: () -> ResourcePlugin.Snapshot?) {
    private fun resources():OriginalValues? = current() as? OriginalValues
    fun getAllResourceTables():List<IResourceTable> = resources()?.allTables() ?: emptyList()
    fun findResourceTableForPackage(name:String,type:AaptResourceType):IResourceTable? = resources()?.tableForPackage(name,type)
    fun rawReference(value:String):Value? = resources()?.rawReference(value)
    fun select(entry:IResourceEntry):Value? = resources()?.select(entry)
    fun resolveReference(reference:Reference,owner:String?=null):Value? {
        return if(owner==null)resources()?.rawReference(reference) else resources()?.rawReference(reference,owner)
    }
}
