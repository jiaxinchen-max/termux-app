package com.termux.ui.ide;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeResourceWatchDeviceTest {
 @Test(timeout=30000) public void atomicFilesNewRootsManifestAndCloseAreObservedWithoutFollowingLinks()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File project=new File(app.getCacheDir(),"watch-"+UUID.randomUUID()),res=new File(project,"res"),folder=new File(res,"values"),layout=new File(res,"layout/main.xml"),manifest=new File(project,"AndroidManifest.xml");assertTrue(folder.mkdirs());assertTrue(layout.getParentFile().mkdirs());AtomicInteger changes=new AtomicInteger();
  IdeLayoutResourceWatch watch=null;
  try{
   watch=IdeLayoutResourceWatch.start(project,layout,Collections.singletonList(res),Collections.singletonList(manifest),changes::incrementAndGet);
   File staged=new File(folder,".staged");Files.write(staged.toPath(),"<resources/>".getBytes(StandardCharsets.UTF_8));assertTrue(staged.renameTo(new File(folder,"strings.xml")));await(changes,0);int before=changes.get();Files.write(new File(project,"unrelated.txt").toPath(),new byte[]{1});android.os.SystemClock.sleep(250);assertEquals(before,changes.get());
   Files.write(manifest.toPath(),"<manifest/>".getBytes(StandardCharsets.UTF_8));await(changes,before);before=changes.get();File newFolder=new File(res,"values-v1");assertTrue(newFolder.mkdir());await(changes,before);watch.close();
   watch=IdeLayoutResourceWatch.start(project,layout,Collections.singletonList(res),Collections.singletonList(manifest),changes::incrementAndGet);before=changes.get();Files.write(new File(newFolder,"strings.xml").toPath(),"<resources/>".getBytes(StandardCharsets.UTF_8));await(changes,before);watch.close();android.os.SystemClock.sleep(150);before=changes.get();Files.write(new File(newFolder,"strings.xml").toPath(),"<resources></resources>".getBytes(StandardCharsets.UTF_8));android.os.SystemClock.sleep(250);assertEquals(before,changes.get());
   File alias=new File(project,"alias");Files.createSymbolicLink(alias.toPath(),res.toPath());try{IdeLayoutResourceWatch.start(project,layout,Collections.singletonList(alias),Collections.emptyList(),changes::incrementAndGet);fail();}catch(IOException expected){}Files.delete(alias.toPath());
   Files.write(new File(app.getCacheDir(),"ide-resource-reload.json").toPath(),new org.json.JSONObject().put("status","passed").put("atomic_rename_and_manifest_events",true).put("new_folder_rearming",true).put("unrelated_files_ignored",true).put("close_stops_callbacks",true).put("symlink_roots_rejected",true).toString(2).getBytes(StandardCharsets.UTF_8));
  }finally{if(watch!=null)watch.close();delete(project);}
 }
 private static void await(AtomicInteger n,int previous){long end=android.os.SystemClock.uptimeMillis()+3000;while(n.get()<=previous&&android.os.SystemClock.uptimeMillis()<end)android.os.SystemClock.sleep(20);assertTrue(n.get()+" <= "+previous,n.get()>previous);}
 private static void delete(File file)throws IOException{if(file.isDirectory()&&!Files.isSymbolicLink(file.toPath()))for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))delete(child);Files.deleteIfExists(file.toPath());}
}
