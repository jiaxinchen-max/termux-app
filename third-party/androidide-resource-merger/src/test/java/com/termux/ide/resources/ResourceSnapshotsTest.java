package com.termux.ide.resources;
import com.google.gson.*;
import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class ResourceSnapshotsTest{
 static JsonObject root(String path,String text){JsonObject root=new JsonObject();root.addProperty(path,text);return root;}
 static JsonObject input(JsonObject... roots){JsonArray groups=new JsonArray();int i=0;for(JsonObject root:roots){JsonObject group=new JsonObject();group.addProperty("name","set"+(i++));JsonArray sources=new JsonArray();sources.add(root);group.add("roots",sources);groups.add(group);}JsonObject input=new JsonObject();input.add("groups",groups);return input;}
 @Test public void originalOverlayPreservesConfigurationsAndWholeStyles()throws Exception{
  JsonObject low=root("values/main.xml","<resources><string name='title'>main</string><style name='Card'><item name='android:textSize'>40sp</item><item name='android:textColor'>#ff0000</item></style></resources>");low.addProperty("values-land/a.xml","<resources><string name='title'>land</string></resources>");low.addProperty("layout/part.xml","<TextView/>");JsonObject high=root("values/debug.xml","<resources><string name='title'>debug</string><style name='Card'><item name='android:textColor'>#0000ff</item></style></resources>");high.addProperty("layout/part.xml","<Button/>");JsonObject result=ResourceSnapshots.merge(input(low,high)).getAsJsonObject("files");assertTrue(result.get("values/merged.xml").getAsString().contains("debug"));assertFalse(result.get("values/merged.xml").getAsString().contains("40sp"));assertTrue(result.get("values-land/merged.xml").getAsString().contains("land"));assertEquals("<Button/>",result.get("layout/part.xml").getAsString());
 }
 @Test public void rootsOfOneSourceSetHaveEqualPriorityAndRejectDuplicate()throws Exception{JsonObject input=input(root("values/a.xml","<resources><string name='same'>a</string></resources>"));input.getAsJsonArray("groups").get(0).getAsJsonObject().getAsJsonArray("roots").add(root("values/b.xml","<resources><string name='same'>b</string></resources>"));try{ResourceSnapshots.merge(input);fail();}catch(com.android.ide.common.resources.MergingException expected){}}
 @Test public void maliciousPathsDeclarationsAndSizeAreRejected()throws Exception{for(JsonObject source:new JsonObject[]{root("../outside.xml","<resources/>"),root("values/a.xml","<!DOCTYPE resources [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><resources/>"),root("values/a.xml","<resources>"+"x".repeat(65536)+"</resources>")})try{ResourceSnapshots.merge(input(source));fail();}catch(IOException expected){}}
 @Test public void drawableFilesRemainUnmodifiedAndInputIsImmutable()throws Exception{String xml="<shape xmlns:android='http://schemas.android.com/apk/res/android'><solid android:color='#aabbcc'/></shape>";JsonObject input=input(root("drawable-night/panel.xml",xml));String before=input.toString();assertEquals(xml,ResourceSnapshots.merge(input).getAsJsonObject("files").entrySet().stream().filter(e->e.getKey().startsWith("drawable-night")).findFirst().orElseThrow().getValue().getAsString());assertEquals(before,input.toString());}
 @Test public void previewKeepsLowerApiConfigurationsForOriginalMatcher()throws Exception{JsonObject root=root("values/a.xml","<resources><string name='title'>base</string></resources>");root.addProperty("values-v21/a.xml","<resources><string name='title'>v21</string></resources>");root.addProperty("values-v24/a.xml","<resources><string name='title'>v24</string></resources>");JsonObject files=ResourceSnapshots.merge(input(root)).getAsJsonObject("files");assertTrue(files.has("values/merged.xml"));assertTrue(files.has("values-v21/merged.xml"));assertTrue(files.has("values-v24/merged.xml"));}
 @Test public void mergedValuesAreChunkedWithinExistingHostFileBudget()throws Exception{StringBuilder a=new StringBuilder("<resources>"),b=new StringBuilder("<resources>");for(int i=0;i<100;i++){a.append("<string name='a"+i+"'>"+"a".repeat(400)+"</string>");b.append("<string name='b"+i+"'>"+"b".repeat(400)+"</string>");}a.append("</resources>");b.append("</resources>");JsonObject root=root("values/a.xml",a.toString());root.addProperty("values/b.xml",b.toString());JsonObject files=ResourceSnapshots.merge(input(root)).getAsJsonObject("files");assertEquals(2,files.size());for(var file:files.entrySet())assertTrue(file.getValue().getAsString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=65536);}
 @Test public void originalDeclareStyleableMergeUnionsAttributes()throws Exception{JsonObject a=root("values/a.xml","<resources><declare-styleable name='Card'><attr name='first' format='string'/></declare-styleable></resources>"),b=root("values/b.xml","<resources><declare-styleable name='Card'><attr name='second' format='integer'/></declare-styleable></resources>");String merged=ResourceSnapshots.merge(input(a,b)).getAsJsonObject("files").get("values/merged.xml").getAsString();assertTrue(merged.contains("first"));assertTrue(merged.contains("second"));}
 @Test public void valuesChunksRespectExistingHostNodeBudget()throws Exception{StringBuilder a=new StringBuilder("<resources>"),b=new StringBuilder("<resources>");for(int i=0;i<200;i++){a.append("<string name='a"+i+"'>a</string>");b.append("<string name='b"+i+"'>b</string>");}a.append("</resources>");b.append("</resources>");JsonObject root=root("values/a.xml",a.toString());root.addProperty("values/b.xml",b.toString());assertEquals(2,ResourceSnapshots.merge(input(root)).getAsJsonObject("files").size());}
 @Test public void deepXmlIsRejectedBeforeOriginalParser()throws Exception{try{ResourceSnapshots.merge(input(root("layout/part.xml","<FrameLayout>".repeat(26)+"</FrameLayout>".repeat(26))));fail();}catch(IOException expected){}}

 @Test public void stateColorXmlUsesOriginalSourceSetOverlayAndKeepsQualifiedSources()throws Exception{
  String main="<selector xmlns:android='http://schemas.android.com/apk/res/android'><item android:color='#ff112233'/></selector>",debug="<selector xmlns:android='http://schemas.android.com/apk/res/android'><item android:state_enabled='false' android:color='#ffbb2211'/><item android:color='#ff1255aa'/></selector>";
  JsonObject a=root("color/title.xml",main);a.addProperty("color-land/title.xml",main);JsonObject b=root("color/title.xml",debug),params=input(a,b);String before=params.toString();JsonObject files=ResourceSnapshots.merge(params).getAsJsonObject("files");
  assertEquals(debug,files.get("color/title.xml").getAsString());assertEquals(main,files.get("color-land/title.xml").getAsString());assertEquals(before,params.toString());
 }
 @Test public void stateColorEqualPriorityDuplicatesAreRejectedByOriginalMerger()throws Exception{
  JsonObject params=input(root("color/title.xml","<selector/>"));params.getAsJsonArray("groups").get(0).getAsJsonObject().getAsJsonArray("roots").add(root("color/title.xml","<selector/>"));
  try{ResourceSnapshots.merge(params);fail();}catch(com.android.ide.common.resources.MergingException expected){}
 }
 @Test public void colorXmlDoesNotAdmitOtherFileTypesOrEscapingPaths()throws Exception{
  for(String name:new String[]{"raw/title.xml","color/../title.xml","color/.hidden.xml","color/Bad.xml"})try{ResourceSnapshots.merge(input(root(name,"<selector/>")));fail(name);}catch(IOException expected){}
 }

 static JsonObject binary(byte... bytes){JsonObject result=new JsonObject();result.addProperty("base64",java.util.Base64.getEncoder().encodeToString(bytes));return result;}
 @Test public void binaryOverlayUsesOriginalMergerAndPreservesAllSelectedBytes()throws Exception{
  JsonObject a=new JsonObject(),b=new JsonObject();a.add("drawable-mdpi/tile.png",binary((byte)137,(byte)80,(byte)78,(byte)71,(byte)1));a.add("drawable-xhdpi/tile.png",binary((byte)137,(byte)80,(byte)78,(byte)71,(byte)2));b.add("drawable-mdpi/tile.png",binary((byte)137,(byte)80,(byte)78,(byte)71,(byte)3));
  JsonObject params=input(a,b);String before=params.toString();JsonObject selected=ResourceSnapshots.merge(params).getAsJsonObject("files");
  assertEquals(b.get("drawable-mdpi/tile.png"),selected.entrySet().stream().filter(e->e.getKey().startsWith("drawable-mdpi")).findFirst().orElseThrow().getValue());
  assertEquals(a.get("drawable-xhdpi/tile.png"),selected.entrySet().stream().filter(e->e.getKey().startsWith("drawable-xhdpi")).findFirst().orElseThrow().getValue());assertEquals(before,params.toString());
 }
 @Test public void binaryFormatsAndMipmapRemainOpaqueOriginalFileItems()throws Exception{
  JsonObject a=new JsonObject();for(String path:new String[]{"drawable/tile.9.png","drawable/photo.jpg","drawable/photo_two.jpeg","drawable/panel.webp","mipmap/icon.png"})a.add(path,binary((byte)1,(byte)2,(byte)3));
  a.addProperty("mipmap/adaptive.xml","<adaptive-icon/>");JsonObject selected=ResourceSnapshots.merge(input(a)).getAsJsonObject("files");assertEquals(6,selected.size());assertEquals(a.get("drawable/tile.9.png"),selected.get("drawable/tile.9.png"));assertEquals(a.get("mipmap/icon.png"),selected.get("mipmap/icon.png"));
 }
 @Test public void equalPriorityBinaryDuplicatesAreRejectedByOriginalMerger()throws Exception{
  JsonObject a=new JsonObject();a.add("drawable/tile.png",binary((byte)1));JsonObject params=input(a);params.getAsJsonArray("groups").get(0).getAsJsonObject().getAsJsonArray("roots").add(a.deepCopy());try{ResourceSnapshots.merge(params);fail();}catch(com.android.ide.common.resources.MergingException expected){}
 }
 @Test public void malformedBinaryTransportAndUnsupportedPathsAreRejected()throws Exception{
  for(String name:new String[]{"font/icon.png","drawable/tile.9.jpg","drawable/../tile.png","drawable/Upper.png"}){JsonObject a=new JsonObject();a.add(name,binary((byte)1));try{ResourceSnapshots.merge(input(a));fail(name);}catch(IOException expected){}}
  for(String content:new String[]{"1","{}","{\"base64\":1}","{\"base64\":\"??\"}","{\"base64\":\"AQ\"}","{\"base64\":\"AQ==\",\"extra\":true}"}){
   JsonObject a=new JsonObject();a.add("drawable/tile.png",com.google.gson.JsonParser.parseString(content));try{ResourceSnapshots.merge(input(a));fail(content);}catch(IOException expected){}
  }
 }
 @Test public void binaryPerFileAndAggregateBudgetsAreBounded()throws Exception{
  JsonObject a=new JsonObject();a.add("drawable/large.png",binary(new byte[1048577]));try{ResourceSnapshots.merge(input(a));fail();}catch(IOException expected){}
  a=new JsonObject();for(int i=0;i<5;i++)a.add("drawable/large_"+i+".png",binary(new byte[1048576]));try{ResourceSnapshots.merge(input(a));fail();}catch(IOException expected){}
 }
}
