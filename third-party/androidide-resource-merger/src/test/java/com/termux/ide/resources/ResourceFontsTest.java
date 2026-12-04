package com.termux.ide.resources;
import com.google.gson.*;
import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ResourceFontsTest {
 static JsonObject binary(int marker){return ResourceSnapshotsTest.binary((byte)0,(byte)1,(byte)0,(byte)0,(byte)marker);}
 @Test public void originalMergerSelectsOpaqueFontsAndKeepsFamilyXmlAndConfigurations()throws Exception{
  JsonObject low=new JsonObject(),high=new JsonObject();low.add("font/body.ttf",binary(1));low.add("font-v26/body.ttf",binary(2));low.add("font/display.otf",binary(3));high.add("font/body.ttf",binary(4));
  String family="<font-family xmlns:android='http://schemas.android.com/apk/res/android'><font android:font='@font/body' android:fontWeight='400'/></font-family>";low.addProperty("font/family.xml",family);
  JsonObject params=ResourceSnapshotsTest.input(low,high);String before=params.toString();JsonObject selected=ResourceSnapshots.merge(params).getAsJsonObject("files");
  assertEquals(high.get("font/body.ttf"),selected.get("font/body.ttf"));assertEquals(low.get("font-v26/body.ttf"),selected.get("font-v26/body.ttf"));assertEquals(low.get("font/display.otf"),selected.get("font/display.otf"));assertEquals(family,selected.get("font/family.xml").getAsString());assertEquals(before,params.toString());
 }
 @Test public void originalEqualPriorityAndSameNameDifferentExtensionConflict()throws Exception{
  JsonObject first=new JsonObject(),second=new JsonObject();first.add("font/body.ttf",binary(1));second.add("font/body.otf",binary(2));JsonObject params=ResourceSnapshotsTest.input(first);params.getAsJsonArray("groups").get(0).getAsJsonObject().getAsJsonArray("roots").add(second);
  try{ResourceSnapshots.merge(params);fail();}catch(com.android.ide.common.resources.MergingException expected){}
 }
 @Test public void fontTransportRetainsPathAndSizeBounds()throws Exception{
  for(String path:new String[]{"font/Upper.ttf","font/body.ttc","font/../body.ttf","raw/body.ttf","font/body.ttf/evil"}){JsonObject root=new JsonObject();root.add(path,binary(1));try{ResourceSnapshots.merge(ResourceSnapshotsTest.input(root));fail(path);}catch(IOException expected){}}
  JsonObject root=new JsonObject();root.add("font/body.ttf",ResourceSnapshotsTest.binary(new byte[1048577]));try{ResourceSnapshots.merge(ResourceSnapshotsTest.input(root));fail();}catch(IOException expected){}
 }
 @Test public void fontFamilyDeclarationsUseExistingXmlProtection()throws Exception{
  for(String text:new String[]{"<!DOCTYPE font-family [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><font-family/>","<font-family>","<font-family>"+"x".repeat(65537)+"</font-family>"})try{ResourceSnapshots.merge(ResourceSnapshotsTest.input(ResourceSnapshotsTest.root("font/family.xml",text)));fail();}catch(IOException|org.xml.sax.SAXException expected){}
 }
}
