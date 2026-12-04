package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeMissingMethodFixTest {
 @Rule public TemporaryFolder temporary=new TemporaryFolder();
 @Test public void currentMissingCallOnlyAndDetachedReceipt()throws Exception {
  File file=new File(temporary.newFolder(),"Demo.java");String text="class Demo {void f(){missing(1);}}";
  JSONObject problem=new JSONObject().put("file",file.getCanonicalPath()).put("start",21).put("end",28).put("severity","ERROR").put("code","compiler.err.cant.resolve.location.args").put("message","missing call");
  JSONObject copy=IdeMissingMethodFix.forDiagnostic(problem,file,text);assertNotNull(copy);problem.put("message","changed");assertEquals("missing call",copy.getString("message"));
  for(String code:new String[]{"compiler.err.cant.resolve.location","ide.java.unused.method"})assertNull(IdeMissingMethodFix.forDiagnostic(new JSONObject(copy.toString()).put("code",code),file,text));
  assertNull(IdeMissingMethodFix.forDiagnostic(new JSONObject(copy.toString()).put("severity","INFO"),file,text));assertNull(IdeMissingMethodFix.forDiagnostic(new JSONObject(copy.toString()).put("file",file.getParent()+"/Other.java"),file,text));assertNull(IdeMissingMethodFix.forDiagnostic(new JSONObject(copy.toString()).put("end",text.length()+1),file,text));
 }
 @Test public void crossSourcePlanUsesCurrentDraftAndRejectsDiskChangeWithoutWriting()throws Exception {
  File project=temporary.newFolder().getCanonicalFile(),target=new File(project,"Peer.java");String disk="class Peer {}",before="class Peer {int draft;}",after="class Peer {int draft;void created(){}}";
  Files.write(target.toPath(),disk.getBytes(StandardCharsets.UTF_8));Map<File,IdeProjectReplacement.Draft> drafts=new LinkedHashMap<>();drafts.put(target,new IdeProjectReplacement.Draft(before,disk,7));
  IdeProjectReplacement.Plan plan=IdeProjectReplacement.prepareSourceEdit(project,target,before,after,drafts);assertEquals(1,plan.entries.size());assertEquals(before,plan.entries.get(0).before);assertEquals(after,plan.entries.get(0).after);plan.validateFiles();
  IdeEditorSession session=new IdeEditorSession();IdeEditorSession.Document document=new IdeEditorSession.Document(before,disk);document.version=7;session.documents.put(target.getPath(),document);session.active=target.getPath();session.requireProjectReplacement(plan);session.applyProjectReplacement(plan);assertEquals(after,document.buffer.toString());document.buffer.undo();assertEquals(before,document.buffer.toString());assertEquals(disk,new String(Files.readAllBytes(target.toPath()),StandardCharsets.UTF_8));
  Files.write(target.toPath(),"class Changed {}".getBytes(StandardCharsets.UTF_8));assertThrows(IdeProjectReplacement.ChangedException.class,plan::validateFiles);
  assertThrows(IdeProjectReplacement.ChangedException.class,()->IdeProjectReplacement.prepareSourceEdit(project,target,before,after,drafts));
  File outside=new File(temporary.newFolder(),"External.java");Files.write(outside.toPath(),disk.getBytes(StandardCharsets.UTF_8));assertThrows(IdeProjectReplacement.ChangedException.class,()->IdeProjectReplacement.prepareSourceEdit(project,outside,disk,after,Collections.emptyMap()));
 }
}
