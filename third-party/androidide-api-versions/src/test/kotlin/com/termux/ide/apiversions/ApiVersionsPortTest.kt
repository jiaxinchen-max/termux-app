package com.termux.ide.apiversions
import com.itsaky.androidide.xml.internal.versions.DefaultApiVersionsRegistry
import java.io.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
class ApiVersionsPortTest {
  @get:Rule val temporary=TemporaryFolder()
  private fun xml(text:String):File {val p=temporary.newFolder();val f=File(p,"data/api-versions.xml");f.parentFile.mkdirs();f.writeText(text);return p}
  @Test fun classNestedNamesFieldAndErasedOverloads(){
    val name="android/view/Outer"+36.toChar()+"Nested"
    val table=DefaultApiVersionsRegistry().forPlatformDir(xml("<api version='3'><class name='"+name+"' since='3'><method name='move([I[Ljava/lang/String;)V' since='19' deprecated='28'/><method name='move(I)V' since='4'/><field name='VALUE' since='2' removed='30'/></class></api>"))!!
    val dotted="android.view.Outer"+36.toChar()+"Nested"
    assertEquals(3,table.classInfo(dotted)!!.since)
    assertEquals(19,table.memberInfo(dotted,"move([I[Ljava/lang/String;)")!!.since)
    assertEquals(28,table.memberInfo(dotted,"move([I[Ljava/lang/String;)")!!.deprecatedIn)
    assertEquals(4,table.memberInfo(dotted,"move(I)")!!.since)
    assertEquals(30,table.memberInfo(dotted,"VALUE")!!.removedIn)
    assertNull(table.memberInfo(dotted,"move(J)"))
  }
  @Test fun absentAndInceptionInfoRemainAbsent(){
    val table=DefaultApiVersionsRegistry().forPlatformDir(xml("<api version='3'><class name='p/C'><method name='x()V'/></class></api>"))!!
    assertNull(table.classInfo("p.C"));assertNull(table.memberInfo("p.C","x()"));assertNull(DefaultApiVersionsRegistry().forPlatformDir(temporary.newFolder()))
  }
  @Test fun duplicateAndBadVersionReject(){
    for(value in listOf("<class name='p/C' since='2'/><class name='p/C' since='3'/>","<class name='p/C' since='256'/>")){
      try{DefaultApiVersionsRegistry().forPlatformDir(xml("<api version='3'>"+value+"</api>"));fail(value)}catch(expected:IllegalStateException){}
    }
  }
  @Test fun externalEntitiesAreRejected(){
    val secret=temporary.newFile();secret.writeText("PRIVATE")
    val value="<!DOCTYPE api [<!ENTITY x SYSTEM '"+secret.toURI()+"'>]><api version='3'><class name='p/C' since='2'/>&x;</api>"
    try{DefaultApiVersionsRegistry().forPlatformDir(xml(value));fail("DTD accepted")}catch(expected:javax.xml.stream.XMLStreamException){}
  }
  @Test fun emptyOversizeAndCancellationAreBounded(){
    for(size in listOf(0L,16L*1024*1024+1)){
      val p=xml("x");RandomAccessFile(File(p,"data/api-versions.xml"),"rw").use{it.setLength(size)}
      try{DefaultApiVersionsRegistry().forPlatformDir(p);fail("size="+size)}catch(expected:IOException){}
    }
    Thread.currentThread().interrupt()
    try{DefaultApiVersionsRegistry().forPlatformDir(xml("<api version='3'/>"));fail("cancelled")}catch(expected:InterruptedIOException){}finally{Thread.interrupted()}
  }
}
