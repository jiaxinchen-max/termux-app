package com.termux.ide.xml

import com.android.aapt.Resources
import com.android.aaptcompiler.*
import com.android.aaptcompiler.proto.deserializeTableFromPb
import com.android.aaptcompiler.proto.serializeTableToPb
import org.junit.Assert.*
import org.junit.Test

class LinkedResourceIdsTest {
 private val same=ResourceName("android",AaptResourceType.STRING,"same")
 private fun packet():Resources.ResourceTable {
  val source=ResourceTable()
  assertTrue(source.addResourceWithId(same,0x01040001,ConfigDescription(),"",BasicString(source.stringPool.makeRef("first"))))
  assertTrue(source.addResourceWithId(same,0x01040002,ConfigDescription(),"",BasicString(source.stringPool.makeRef("second"))))
  return serializeTableToPb(source)
 }
 private fun assertBoth(input:Resources.ResourceTable) {
  val output=ResourceTable();assertTrue(deserializeTableFromPb(input,output,null));val group=output.findResource(same)!!.group
  for((id,text) in listOf(1.toShort() to "first",2.toShort() to "second")){
   val entry=group.findEntry("same",id)!!;assertEquals(id,entry.id);assertEquals(text,(entry.values.single().value as BasicString).ref.value())
  }
 }
 @Test fun sameNamedDifferentLinkedIdsStayDistinct(){assertBoth(packet())}
 @Test fun repeatedPackageChunksKeepEveryDistinctLinkedIdentity(){
  val input=packet();val p=input.getPackage(0);val type=p.getType(0);assertEquals(2,type.entryCount)
  val first=p.toBuilder().clearType().addType(type.toBuilder().clearEntry().addEntry(type.getEntry(0))).build()
  val second=p.toBuilder().clearType().addType(type.toBuilder().clearEntry().addEntry(type.getEntry(1))).build()
  assertBoth(input.toBuilder().clearPackage().addPackage(first).addPackage(second).build())
 }
 @Test fun sameTypeNameWithDifferentLinkedTypeIdsStaysDistinct(){
  val source=ResourceTable()
  assertTrue(source.addResourceWithId(same,0x01040001,ConfigDescription(),"",BasicString(source.stringPool.makeRef("type-four"))))
  assertTrue(source.addResourceWithId(same,0x01050001,ConfigDescription(),"",BasicString(source.stringPool.makeRef("type-five"))))
  val out=ResourceTable();assertTrue(deserializeTableFromPb(serializeTableToPb(source),out,null));val p=out.findPackage("android")!!
  for((id,text) in listOf(4.toByte() to "type-four",5.toByte() to "type-five")){
   val group=p.findGroup(AaptResourceType.STRING,id)!!;assertEquals(id,group.id);val entry=group.findEntry("same",1.toShort())!!
   assertEquals(text,(entry.values.single().value as BasicString).ref.value())
  }
 }
 @Test fun actualDuplicateIdAndConfigurationStillFailClosed(){
  val input=packet();val p=input.getPackage(0);val type=p.getType(0);val first=type.getEntry(0)
  val duplicate=type.toBuilder().clearEntry().addEntry(first).addEntry(first)
  val malformed=input.toBuilder().clearPackage().addPackage(p.toBuilder().clearType().addType(duplicate)).build()
  assertFalse(deserializeTableFromPb(malformed,ResourceTable(),null))
 }
 private fun referencePacket(missing:Boolean):Resources.ResourceTable {
  val source=ResourceTable()
  assertTrue(source.addResourceWithId(ResourceName("android",AaptResourceType.STRING,"target"),0x01040000,ConfigDescription(),"",BasicString(source.stringPool.makeRef("target"))))
  assertTrue(source.addResourceWithId(ResourceName("android",AaptResourceType.STRING,"alias"),0x01040001,ConfigDescription(),"",Reference().also { it.id=0x01040000 }))
  val original=serializeTableToPb(source);if(!missing)return original
  val p=original.getPackage(0);val type=p.getType(0);val replacement=type.toBuilder().clearEntry()
  for(entry in type.entryList)replacement.addEntry(if(entry.name=="target")entry.toBuilder().clearEntryId().build() else entry)
  return original.toBuilder().clearPackage().addPackage(p.toBuilder().clearType().addType(replacement)).build()
 }
 @Test fun absentEntryIdDoesNotInventTheValidZeroId(){
  val out=ResourceTable();assertTrue(deserializeTableFromPb(referencePacket(true),out,null));val target=out.findResource(ResourceName("android",AaptResourceType.STRING,"target"))!!.entry
  assertNull(target.id);val alias=out.findResource(ResourceName("android",AaptResourceType.STRING,"alias"))!!.entry.values.single().value as Reference
  assertEquals(0x01040000,alias.id);assertEquals(ResourceName.EMPTY,alias.name)
 }
 @Test fun explicitZeroEntryIdRemainsAValidLinkedIdentity(){
  val out=ResourceTable();assertTrue(deserializeTableFromPb(referencePacket(false),out,null));assertEquals(0.toShort(),out.findResource(ResourceName("android",AaptResourceType.STRING,"target"))!!.entry.id)
  val alias=out.findResource(ResourceName("android",AaptResourceType.STRING,"alias"))!!.entry.values.single().value as Reference;assertEquals("target",alias.name.entry)
 }

 private fun selectedProjection(input:Resources.ResourceTable,qualifiers:String=""):ResourceTable =
  LinkedResourceTables.decode(input.toByteArray().inputStream(),com.android.aaptcompiler.parse(qualifiers),null)
 @Test fun selectedProjectionPreservesDistinctEntryAndTypeIdentities(){
  val out=selectedProjection(packet());val index=LinkedResourceTables.index(out)
  assertEquals("first",(index[0x01040001]!!.entry.values.single().value as BasicString).ref.value())
  assertEquals("second",(index[0x01040002]!!.entry.values.single().value as BasicString).ref.value())
 }
 @Test fun selectedProjectionRetainsOriginalConfigurationSelection(){
  val source=ResourceTable()
  for((qualifier,text) in listOf("" to "base","land" to "land","night" to "night","fr" to "french"))
   assertTrue(source.addResourceWithId(same,0x01040000,com.android.aaptcompiler.parse(qualifier),"",BasicString(source.stringPool.makeRef(text))))
  val out=selectedProjection(serializeTableToPb(source),"en-rUS-land-notnight-v35")
  val values=out.findResource(same)!!.entry.values
  assertEquals(2,values.size)
  assertEquals(setOf("base","land"),values.map{(it.value as BasicString).ref.value()}.toSet())
 }
 @Test fun selectedProjectionStillRejectsMatchingDuplicateConfigurations(){
  val input=packet();val p=input.getPackage(0);val type=p.getType(0);val first=type.getEntry(0)
  val duplicate=type.toBuilder().clearEntry().addEntry(first).addEntry(first)
  val malformed=input.toBuilder().clearPackage().addPackage(p.toBuilder().clearType().addType(duplicate)).build()
  try{selectedProjection(malformed);fail("duplicate selected config")}catch(expected:java.io.IOException){}
 }
 @Test fun selectedIndexNeverInventsMissingZeroIdentity(){
  assertFalse(LinkedResourceTables.index(selectedProjection(referencePacket(true))).containsKey(0x01040000))
  assertTrue(LinkedResourceTables.index(selectedProjection(referencePacket(false))).containsKey(0x01040000))
 }
}
