package com.termux.ide.resources;
import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;
public class ProtocolTest{
 @Test public void metadataMergeShutdownUseExistingBoundedFrames()throws Exception{
  JsonObject metadata=new JsonObject();metadata.addProperty("jsonrpc","2.0");metadata.addProperty("id",1);metadata.addProperty("method","resources/metadata");JsonObject merge=metadata.deepCopy();merge.addProperty("id",2);merge.addProperty("method","resources/merge");merge.add("params",ResourceSnapshotsTest.input(ResourceSnapshotsTest.root("layout/part.xml","<TextView/>")));JsonObject shutdown=metadata.deepCopy();shutdown.addProperty("id",3);shutdown.addProperty("method","resources/shutdown");ByteArrayOutputStream requests=new ByteArrayOutputStream();String[] frames={metadata.toString(),merge.toString(),shutdown.toString()};for(String frame:frames)Main.writeFrame(requests,frame.getBytes(StandardCharsets.UTF_8));ByteArrayOutputStream replies=new ByteArrayOutputStream();Main.serve(new ByteArrayInputStream(requests.toByteArray()),replies);InputStream in=new ByteArrayInputStream(replies.toByteArray());JsonObject capabilities=JsonParser.parseString(new String(Main.readFrame(in),StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("result");assertEquals("agp31.6.1-sourcesets-v1",capabilities.get("resources").getAsString());assertEquals("source-set-v1",capabilities.get("colorXml").getAsString());assertEquals("source-set-v1",capabilities.get("binaryImages").getAsString());assertEquals("source-set-v1",capabilities.get("fontResources").getAsString());assertEquals("<TextView/>",JsonParser.parseString(new String(Main.readFrame(in),StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("result").getAsJsonObject("files").get("layout/part.xml").getAsString());assertTrue(new String(Main.readFrame(in),StandardCharsets.UTF_8).contains("null"));assertNull(Main.readFrame(in));
 }
}
