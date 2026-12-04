package com.termux.ide.xml

import com.android.aapt.Resources
import com.android.aaptcompiler.*
import com.android.aaptcompiler.proto.deserializeConfigFromPb
import com.android.aaptcompiler.proto.deserializeTableFromPb
import com.android.utils.ILogger
import com.itsaky.androidide.xml.res.IResourceEntry
import java.io.InputStream
import java.io.IOException
import java.io.InterruptedIOException

/** Selected original AAPT tables; the protobuf and configuration algorithms remain upstream. */
object LinkedResourceTables {
    @JvmStatic fun decode(input:InputStream, requested:ConfigDescription, logger:ILogger?):ResourceTable {
        checkCancelled()
        val original=Resources.ResourceTable.parseFrom(input)
        if(original.packageCount>32)throw IOException("Linked resource package limit")
        val configCache=HashMap<com.android.aapt.ConfigurationOuterClass.Configuration,ConfigDescription>()
        var count=0
        val selected=original.toBuilder().clearPackage()
        for(pack in original.packageList) {
            checkCancelled()
            val outPackage=pack.toBuilder().clearType()
            for(group in pack.typeList) {
                val outGroup=group.toBuilder().clearEntry()
                for(entry in group.entryList) {
                    checkCancelled()
                    val outEntry=entry.toBuilder().clearConfigValue()
                    for(value in entry.configValueList) {
                        if(++count>300000)throw IOException("Linked resource configuration limit")
                        val config=configCache[value.config] ?: (deserializeConfigFromPb(value.config,logger)
                            ?: throw IOException("Invalid linked resource configuration")).also {
                            if(configCache.size<8192)configCache[value.config]=it
                        }
                        // Keep all matching variants. The original decoder still rejects duplicate
                        // identities/configurations and original isBetterThan selects the value later.
                        if(value.config.product.isEmpty() && config.match(requested))outEntry.addConfigValue(value)
                    }
                    outGroup.addEntry(outEntry)
                }
                outPackage.addType(outGroup)
            }
            selected.addPackage(outPackage)
        }
        val table=ResourceTable()
        if(!deserializeTableFromPb(selected.build(),table,logger))throw IOException("Original linked table decoder rejected selected resources")
        checkCancelled();return table
    }
    @JvmStatic fun index(table:ResourceTable):Map<Int,ResourceTable.SearchResult> {
        val result=HashMap<Int,ResourceTable.SearchResult>()
        for(pack in table.packages)for(group in pack.groups)for(entries in group.entries.values)for(entry in entries.values) {
            checkCancelled()
            val p=pack.id ?: continue;val g=group.id ?: continue;val e=entry.id ?: continue
            val id=resourceIdFromParts(p,g,e)
            if(!id.isValidId())continue
            val found=ResourceTable.SearchResult(pack,group,entry)
            val old=result.put(id,found)
            if(old!=null && old.entry !== entry)throw IOException("Ambiguous linked resource identity")
        }
        return result
    }
    private fun checkCancelled(){if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Linked resource decode cancelled")}
}
