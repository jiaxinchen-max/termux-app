package com.termux.ide.apiversions
import java.io.*
object ApiLog { fun warn(vararg ignored:Any?){}; fun info(vararg ignored:Any?){} }
object ApiStreams {
  private const val LIMIT=16*1024*1024
  @JvmStatic fun open(file:File):InputStream {
    if(Thread.currentThread().isInterrupted)throw InterruptedIOException("API read cancelled")
    if(file.length()<1 || file.length()>LIMIT)throw IOException("Invalid API XML size")
    return object:FilterInputStream(FileInputStream(file)) {
      private var count=0
      private fun check(n:Int){
        if(Thread.currentThread().isInterrupted)throw InterruptedIOException("API read cancelled")
        if(n>0){count+=n;if(count>LIMIT)throw IOException("API XML exceeds limit")}
      }
      override fun read():Int {check(0);val next=`in`.read();check(if(next<0)0 else 1);return next}
      override fun read(bytes:ByteArray,offset:Int,length:Int):Int {check(0);val n=`in`.read(bytes,offset,length);check(n);return n}
    }
  }
}
