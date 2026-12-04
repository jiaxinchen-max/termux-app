package com.termux.ide.designer.widgets

import android.content.res.Configuration
import com.android.aaptcompiler.ResourceTable
import com.android.aaptcompiler.android.OriginalResourceSelector
import com.termux.ide.xml.LinkedResourceTables
import java.io.*
import java.lang.ref.WeakReference
import java.security.MessageDigest

/** One weak, configuration-specific original framework table; never retains an Android Context. */
internal class OriginalLinkedResources(val table:ResourceTable) {
    val ids=LinkedResourceTables.index(table)
    companion object {
        private var key=""
        private var cached=WeakReference<OriginalLinkedResources>(null)
        @Synchronized fun load(configuration:Configuration,file:File):OriginalLinkedResources {
            if(!file.isFile||file.length()>24*1024*1024||file.absoluteFile!=file.canonicalFile)throw IOException("Invalid framework resource table")
            val hash=MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input -> val bytes=ByteArray(32768);while(true){check();val n=input.read(bytes);if(n<0)break;hash.update(bytes,0,n)} }
            val target=OriginalResourceSelector.configuration(configuration)
            val identity=hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}+":"+target.toString()
            if(key==identity)cached.get()?.let{return it}
            val table=file.inputStream().use { source ->
                LinkedResourceTables.decode(object:FilterInputStream(source){
                    var count=0
                    override fun read():Int {check();val n=super.read();if(n>=0)limit(1);return n}
                    override fun read(b:ByteArray,off:Int,len:Int):Int {check();val n=`in`.read(b,off,len);if(n>0)limit(n);return n}
                    private fun limit(n:Int){count+=n;if(count>24*1024*1024)throw IOException("Framework table byte limit")}
                },target,null)
            }
            if(table.packages.isEmpty()||table.packages.any{it.name!="android"||it.id?.toInt()!=1})throw IOException("Expected actual android framework package")
            val result=OriginalLinkedResources(table);key=identity;cached=WeakReference(result);return result
        }
        private fun check(){if(Thread.currentThread().isInterrupted)throw InterruptedIOException("Framework resources cancelled")}
    }
}
