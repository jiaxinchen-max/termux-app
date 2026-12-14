package com.termux.ui.ide.agent;

import org.json.*;
import org.junit.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.Assert.*;

public class IdeAgentImagesTest {
    @Rule public org.junit.rules.TemporaryFolder temporary=new org.junit.rules.TemporaryFolder();
    private static final String PNG="iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a5V0AAAAASUVORK5CYII=";
    private JSONObject image()throws Exception{return new JSONObject().put("type","image").put("mimeType","image/png").put("data",PNG);}
    @Test public void typedImagesPersistDeduplicateAndRestoreWithoutChangingTheJournal()throws Exception {
        File conversation=temporary.newFolder("conversation"),sdk=new File(conversation,"sdk");assertTrue(sdk.mkdir());
        JSONArray blocks=new JSONArray().put(new JSONObject().put("type","text").put("text","frame metadata")).put(image());
        JSONObject entry=new JSONObject().put("id","frame").put("parentId",JSONObject.NULL).put("type","message").put("message",new JSONObject().put("role","toolResult").put("toolName","ide_screenshot").put("content",blocks));
        File journal=new File(sdk,"frame.jsonl");byte[] original=(entry+"\n").getBytes(StandardCharsets.UTF_8);Files.write(journal.toPath(),original);
        List<IdeAgentChat.Message> rows=new IdeAgentChat.Source(conversation,"",null,temporary.getRoot()).read();assertEquals(1,rows.size());assertEquals(1,rows.get(0).images.size());assertFalse(rows.get(0).text.contains(PNG));
        File preview=new File(java.net.URI.create(rows.get(0).images.get(0)));assertArrayEquals(Base64.getDecoder().decode(PNG),Files.readAllBytes(preview.toPath()));
        assertEquals(rows.get(0).images,IdeAgentImages.save(conversation,blocks));assertEquals(1,preview.getParentFile().listFiles().length);assertTrue(preview.delete());
        assertEquals(rows.get(0).images,new IdeAgentChat.Source(conversation,"",null).read().get(0).images);assertTrue(preview.isFile());assertArrayEquals(original,Files.readAllBytes(journal.toPath()));
        IdeAgentChat.Buffer live=new IdeAgentChat.Buffer();live.append("工具 · ide_screenshot","");live.attachImages(rows.get(0).images);assertEquals(1,live.snapshot(false).size());assertEquals(rows.get(0).images,live.snapshot(false).get(0).images);
    }
    @Test public void malformedOrMismatchedImagePayloadsAreNotStored()throws Exception {
        File root=temporary.newFolder();assertTrue(IdeAgentImages.save(root,new JSONArray().put(image().put("mimeType","image/jpeg"))).isEmpty());assertTrue(IdeAgentImages.save(root,new JSONArray().put(image().put("data","not base64"))).isEmpty());assertEquals(0,root.listFiles().length);
    }
}
