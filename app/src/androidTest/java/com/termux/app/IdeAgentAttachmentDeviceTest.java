package com.termux.app;

import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.*;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.ide.agent.*;
import com.termux.ui.platform.IdePreference;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.zip.*;
import static org.junit.Assert.*;

/** Installed-candidate test: Android PDF/image codecs, native SDK wire and actual IDE composer. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentAttachmentDeviceTest {
    @Rule public final IdeAgentUiStateRule state=new IdeAgentUiStateRule();
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test(timeout=210000) public void documentAttachmentsReachModelAndRestoreHistory()throws Exception{
        boolean real="true".equals(InstrumentationRegistry.getArguments().getString("attachment-real-model"));
        boolean advanced="true".equals(InstrumentationRegistry.getArguments().getString("attachment-advanced-documents"));int expectedImages=advanced?3:2;
        File files=Files.createTempDirectory(app.getCacheDir().toPath(),"attachment-verify-").toFile();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentAttachments-"+UUID.randomUUID());assertTrue(project.mkdir());workspace.markCreated(project);
        IdeAgentClient client=null;try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            files(files);if(advanced)advancedFiles(files);model.reply=request->{assertTrue(IdeAgentMemoryDeviceTest.lastUser(request).contains("DOCX_KNOWN"));String payload=request.toString();assertTrue(payload.contains("TEXT_KNOWN"));assertTrue(payload.contains("XLSX_KNOWN"));assertTrue(payload.contains("PPTX_KNOWN"));int pictures=0;JSONArray messages=request.getJSONArray("messages");for(int i=0;i<messages.length();i++){JSONArray content=messages.getJSONObject(i).optJSONArray("content");if(content!=null)for(int j=0;j<content.length();j++)if(content.getJSONObject(j).optString("type").equals("image_url"))pictures++;}assertEquals(expectedImages,pictures);return IdeAgentMemoryDeviceTest.answer("ATTACHMENTS_OK");};
            IdeAgentSettings settings=real?IdeAgentSettings.load(app):new IdeAgentSettings(model.url(),"fixture-model","fixture",0);assertTrue(settings.configured());settings=settings.withChoices(settings.models,Collections.emptyList()).withMode("plan");
            client=new IdeAgentClient(app,project,true,settings,new File(files,"private"));IdeAgentClient owner=client;
            IdeAgentAttachments.Draft draft=IdeAgentAttachments.draft(client.transcriptDirectory());
            List<Uri> selected=new ArrayList<>();for(String name:new String[]{"picture.png","sample.pdf","note.txt","sample.docx","sample.xlsx","sample.pptx"})selected.add(Uri.fromFile(new File(files,name)));
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->draft.add(app,selected));
            AtomicReference<List<IdeAgentAttachments.Entry>> imported=new AtomicReference<>();long importDeadline=SystemClock.uptimeMillis()+30000;
            while(imported.get()==null&&SystemClock.uptimeMillis()<importDeadline){InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{if(draft.pdf!=null)draft.pages(app,"1");assertTrue(draft.error,draft.error.isEmpty());if(!draft.busy&&draft.entries().size()==selected.size())imported.set(draft.entries());});if(imported.get()==null)SystemClock.sleep(50);}
            List<IdeAgentAttachments.Entry> attachments=imported.get();assertNotNull("Queued attachment import timed out",attachments);
            IdeAgentAttachments.Message message=IdeAgentAttachments.message(client.transcriptDirectory(),advanced?"Reply ATTACHMENTS_OK. Identify both image background colors (the standalone image and the image embedded in DOCX), read the scanned PDF page code, and list the unique marker from the text file and from each Office document. Also report both Word table cell values, all workbook sheet names and formula/cache values, and each slide marker in presentation order. Do not use tools.":"Reply ATTACHMENTS_OK, identify the image background color and the code on the PDF page, and list the four document markers. Do not use tools.",attachments);
            assertEquals(expectedImages,message.images.length());assertTrue(message.text.contains("DOCX_KNOWN"));
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,15000);
                scenario.onActivity(a->{try{Field sessionField=IdeActivity.class.getDeclaredField("session");sessionField.setAccessible(true);Object session=sessionField.get(a);Field agent=session.getClass().getDeclaredField("agent");agent.setAccessible(true);IdeAgentClient previous=(IdeAgentClient)agent.get(session);if(previous!=null)previous.close();agent.set(session,owner);description(a.getWindow().getDecorView(),"Agent").performClick();}catch(Exception error){throw new RuntimeException(error);}});
                owner.prompt(message);await(scenario,a->!owner.running&&owner.transcript().contains("ATTACHMENTS_OK"),150000);if(!real)model.check();
                await(scenario,a->contains(a.findViewById(R.id.ide_agent_transcript),"sample.docx"),15000);
                List<IdeAgentChat.Message> history=new IdeAgentChat.Source(client.transcriptDirectory(),"",null,project).read();IdeAgentChat.Message user=history.stream().filter(m->m.role.equals(IdeAgentChat.USER)).findFirst().orElseThrow(AssertionError::new);assertEquals(expectedImages,user.images.size());assertTrue(user.text.contains("sample.pdf"));assertFalse(user.text.contains("TEXT_KNOWN"));
                String reply=owner.chatMessages().stream().filter(m->m.role.equals(IdeAgentChat.ASSISTANT)).map(m->m.text).collect(java.util.stream.Collectors.joining("\n"));
                JSONObject proof=new JSONObject().put("assistantReply",reply).put("realModel",real).put("convertedFormats",new JSONArray(Arrays.asList("PNG","PDF","TXT","DOCX","XLSX","PPTX"))).put("advancedDocuments",advanced).put("nativeImages",expectedImages).put("historyUserImages",user.images.size()).put("reply",owner.transcript().contains("ATTACHMENTS_OK"));
                Files.write(new File(app.getExternalFilesDir(null),"agent-attachment-proof.json").toPath(),proof.toString(2).getBytes(StandardCharsets.UTF_8));
                if(real){assertTrue("Image color missing: "+reply,reply.toLowerCase(Locale.ROOT).contains("blue")||reply.contains("蓝"));for(String marker:new String[]{advanced?"RASTER_PDF_73":"PDF_KNOWN_42","TEXT_KNOWN","DOCX_KNOWN","XLSX_KNOWN","PPTX_KNOWN"})assertTrue("Missing "+marker+": "+reply,reply.contains(marker));if(advanced){assertTrue("Office image color missing: "+reply,reply.toLowerCase(Locale.ROOT).contains("red")||reply.contains("红"));for(String marker:new String[]{"DOCX_CELL_A","DOCX_CELL_B","Budget","Summary","42","SECOND_SLIDE","FIRST_SLIDE"})assertTrue("Missing "+marker+": "+reply,reply.contains(marker));assertTrue("Wrong slide order: "+reply,reply.indexOf("SECOND_SLIDE")<reply.indexOf("FIRST_SLIDE"));}}
            }
        }finally{if(client!=null){client.close();client.awaitClosed(12000);IdeAgentAttachments.forget(client.transcriptDirectory());}workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(files.toPath());}
    }
    @Test(timeout=120000) public void attachmentOnlySendUsesComposerAndClearsDraft()throws Exception{
        File files=Files.createTempDirectory(app.getCacheDir().toPath(),"attachment-send-").toFile();IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentAttachmentSend-"+UUID.randomUUID());assertTrue(project.mkdir());workspace.markCreated(project);
        IdeAgentClient client=null;
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            files(files);model.reply=request->{assertTrue(IdeAgentMemoryDeviceTest.lastUser(request).contains("请分析以下附件"));assertTrue(request.toString().contains("image_url"));return IdeAgentMemoryDeviceTest.answer("ATTACHMENT_ONLY_OK");};
            client=new IdeAgentClient(app,project,true,new IdeAgentSettings(model.url(),"fixture-model","fixture",0).withChoices(Collections.emptyList(),Collections.emptyList()).withMode("plan"),new File(files,"private"));IdeAgentClient owner=client;
            IdeAgentAttachments.Draft draft=IdeAgentAttachments.draft(client.transcriptDirectory());IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                await(scenario,a->description(a.getWindow().getDecorView(),"Agent")!=null,15000);
                scenario.onActivity(a->{try{Object session=field(a,IdeActivity.class,"session");IdeAgentClient previous=(IdeAgentClient)field(session,session.getClass(),"agent");if(previous!=null)previous.close();setField(session,session.getClass(),"agent",owner);description(a.getWindow().getDecorView(),"Agent").performClick();draft.add(app,Collections.singletonList(Uri.fromFile(new File(files,"picture.png"))));}catch(Exception error){throw new RuntimeException(error);}});
                await(scenario,a->!draft.busy&&!draft.entries().isEmpty()&&contains(a.getWindow().getDecorView(),"picture.png"),15000);
                scenario.onActivity(a->{assertEquals("",((EditText)a.findViewById(R.id.ide_agent_prompt)).getText().toString());a.findViewById(R.id.ide_agent_send).performClick();});
                await(scenario,a->!owner.running&&owner.transcript().contains("ATTACHMENT_ONLY_OK"),45000);model.check();assertTrue(draft.entries().isEmpty());
                assertEquals("请分析以下附件。",owner.store.load(owner.conversationId).title);assertEquals("请分析以下附件。",owner.title);
                scenario.onActivity(a->assertFalse("Internal attachment marker is visible",contains(a.getWindow().getDecorView(),"[附件消息")));
                await(scenario,a->{androidx.core.view.WindowInsetsCompat insets=androidx.core.view.ViewCompat.getRootWindowInsets(a.getWindow().getDecorView());return insets!=null&&!insets.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime());},10000);
                screenshot("ide-attachment-only-sent.png");
            }
        }finally{if(client!=null){client.close();client.awaitClosed(12000);IdeAgentAttachments.forget(client.transcriptDirectory());}workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(files.toPath());}
    }
    @Test(timeout=180000) public void queuedImagesSurviveStartupStreamingAndReopen()throws Exception{
        File base=Files.createTempDirectory(app.getCacheDir().toPath(),"attachment-queue-").toFile(),project=new File(base,"project"),storage=new File(base,"private");assertTrue(project.mkdir());
        IdeAgentClient client=null;java.util.concurrent.CountDownLatch release=new java.util.concurrent.CountDownLatch(1);
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            files(base);Set<String> seen=Collections.synchronizedSet(new HashSet<>());java.util.concurrent.CountDownLatch streamed=new java.util.concurrent.CountDownLatch(1),done=new java.util.concurrent.CountDownLatch(1);AtomicBoolean recovered=new AtomicBoolean();
            model.tokenDelayMillis=1;model.onStream=(channel,text)->{if(text.equals("HOLD")){streamed.countDown();try{assertTrue(release.await(20,java.util.concurrent.TimeUnit.SECONDS));}catch(InterruptedException e){throw new RuntimeException(e);}}};
            model.reply=request->{Set<String> requestMarkers=new HashSet<>();JSONArray messages=request.getJSONArray("messages");for(int i=0;i<messages.length();i++){JSONObject message=messages.getJSONObject(i);if(!"user".equals(message.optString("role")))continue;JSONArray blocks=message.optJSONArray("content");if(blocks==null)continue;StringBuilder text=new StringBuilder();int images=0;for(int j=0;j<blocks.length();j++){JSONObject block=blocks.getJSONObject(j);if("text".equals(block.optString("type")))text.append(block.optString("text"));if("image_url".equals(block.optString("type")))images++;}for(String marker:new String[]{"INITIAL_ATTACHMENT","EARLY_ATTACHMENT","LATE_ATTACHMENT"})if(text.toString().contains(marker)){assertEquals(marker,1,images);assertTrue("Duplicate user image message: "+marker,requestMarkers.add(marker));seen.add(marker);}}
                String user=IdeAgentMemoryDeviceTest.lastUser(request);if(user.equals("REOPEN_CHECK")){assertEquals(3,requestMarkers.size());assertEquals(3,seen.size());recovered.set(true);return IdeAgentMemoryDeviceTest.answer("REOPEN_ATTACHMENTS_OK");}
                if(model.requests.get()==1)return IdeAgentMemoryDeviceTest.answer("HOLD "+String.join(" ",Collections.nCopies(60,"streaming")));
                model.tokenDelayMillis=0;return IdeAgentMemoryDeviceTest.answer("QUEUED_ATTACHMENTS_OK");};
            IdeAgentSettings config=new IdeAgentSettings(model.url(),"fixture-model","fixture",0).withChoices(Collections.emptyList(),Collections.emptyList()).withMode("plan");
            client=new IdeAgentClient(app,project,true,config,storage);IdeAgentAttachments.Draft draft=IdeAgentAttachments.draft(client.transcriptDirectory());InstrumentationRegistry.getInstrumentation().runOnMainSync(()->draft.add(app,Collections.singletonList(Uri.fromFile(new File(base,"picture.png")))));
            AtomicReference<List<IdeAgentAttachments.Entry>> ready=new AtomicReference<>();long until=SystemClock.uptimeMillis()+15000;while(ready.get()==null&&SystemClock.uptimeMillis()<until){InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{assertTrue(draft.error,draft.error.isEmpty());if(!draft.busy&&draft.entries().size()==1)ready.set(draft.entries());});if(ready.get()==null)SystemClock.sleep(50);}assertNotNull(ready.get());
            IdeAgentAttachments.Message initial=IdeAgentAttachments.message(client.transcriptDirectory(),"INITIAL_ATTACHMENT",ready.get()),early=IdeAgentAttachments.message(client.transcriptDirectory(),"EARLY_ATTACHMENT",ready.get()),late=IdeAgentAttachments.message(client.transcriptDirectory(),"LATE_ATTACHMENT",ready.get());
            client.listen(new IdeAgentClient.Listener(){public void changed(){}public void approval(JSONObject r){fail("No tools expected");}public void finished(){done.countDown();}});
            client.prompt(initial);client.steer(early);assertTrue("Initial image request never streamed",streamed.await(45,java.util.concurrent.TimeUnit.SECONDS));client.steer(late);release.countDown();assertTrue("Queued images never completed",done.await(35,java.util.concurrent.TimeUnit.SECONDS));model.check();assertEquals(3,seen.size());assertEquals(0,client.pendingMessages());assertFalse(client.running);
            String id=client.conversationId;File conversation=client.transcriptDirectory();client.close();assertTrue(client.awaitClosed(12000));client=new IdeAgentClient(app,project,false,config,storage);assertEquals(id,client.conversationId);
            List<IdeAgentChat.Message> history=new IdeAgentChat.Source(conversation,"",null,project).read();int imageUsers=0;for(IdeAgentChat.Message m:history)if(m.role.equals(IdeAgentChat.USER)){assertEquals(1,m.images.size());imageUsers++;}assertEquals(3,imageUsers);
            java.util.concurrent.CountDownLatch resumed=new java.util.concurrent.CountDownLatch(1);client.listen(new IdeAgentClient.Listener(){public void changed(){}public void approval(JSONObject r){fail("No tools expected");}public void finished(){resumed.countDown();}});client.prompt("REOPEN_CHECK");assertTrue(resumed.await(35,java.util.concurrent.TimeUnit.SECONDS));model.check();assertTrue(recovered.get());assertTrue(client.transcript().contains("REOPEN_ATTACHMENTS_OK"));
            client.close();assertTrue(client.awaitClosed(12000));client.store.delete(id);assertFalse(conversation.exists());assertTrue(new File(base,"picture.png").isFile());
            Files.write(new File(app.getExternalFilesDir(null),"agent-attachment-queue-proof.json").toPath(),new JSONObject().put("startupAndStreamingImageMessages",3).put("historyUserImageMessages",imageUsers).put("reopenedSdkContextImages",true).put("conversationDeleteCleanedAttachments",true).put("originalFilePreserved",true).toString(2).getBytes(StandardCharsets.UTF_8));
        }finally{release.countDown();if(client!=null){client.close();client.awaitClosed(12000);}IdeAgentMemoryDeviceTest.remove(base.toPath());}
    }
    @Test(timeout=120000) public void globalPickerCancelAndSelectionPreserveDraft()throws Exception{
        File storage=Files.createTempDirectory(app.getCacheDir().toPath(),"attachment-picker-").toFile();
        String name="AgentAttachment-"+UUID.randomUUID()+".txt", path="/sdcard/Download/"+name;
        Object singleton=field(null,UiAgent.class,"instance");File previous=(File)field(singleton,UiAgent.class,"storeRoot");
        ContentValues values=new ContentValues();values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME,name);values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE,"text/plain");values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,android.os.Environment.DIRECTORY_DOWNLOADS);
        Uri download=app.getContentResolver().insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);assertNotNull(download);try(OutputStream out=app.getContentResolver().openOutputStream(download)){out.write("PICKER_DEVICE_TEXT".getBytes(StandardCharsets.UTF_8));}
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{setField(singleton,UiAgent.class,"storeRoot",storage);UiAgent.setEnabled(app,true);}catch(Exception error){throw new RuntimeException(error);}});
        try(ActivityScenario<LocalGamesActivity> scenario=ActivityScenario.launch(LocalGamesActivity.class)){
            awaitGlobal(scenario,a->a.findViewById(R.id.ui_agent_robot)!=null,15000);
            scenario.onActivity(a->a.findViewById(R.id.ui_agent_robot).performClick());
            awaitGlobal(scenario,a->a.findViewById(R.id.ide_agent_prompt)!=null,10000);
            scenario.onActivity(a->{((EditText)a.findViewById(R.id.ide_agent_prompt)).setText("KEEP_PICKER_DRAFT");a.findViewById(R.id.ide_agent_context).performClick();});
            clickNode("选择文件");awaitPicker();screenshot("global-system-picker.png");
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
            awaitGlobal(scenario,a->a.findViewById(R.id.ide_agent_prompt)!=null,15000);
            scenario.onActivity(a->{assertEquals("KEEP_PICKER_DRAFT",((EditText)a.findViewById(R.id.ide_agent_prompt)).getText().toString());a.findViewById(R.id.ide_agent_context).performClick();});
            clickNode("选择文件");awaitPicker();
            clickNode("Show roots");clickNode("Downloads");clickNode(name);
            awaitGlobal(scenario,a->a.findViewById(R.id.ide_agent_prompt)!=null&&contains(a.getWindow().getDecorView(),name),20000);
            IdeAgentClient owner=(IdeAgentClient)field(singleton,UiAgent.class,"client");IdeAgentAttachments.Draft draft=IdeAgentAttachments.draft(owner.transcriptDirectory());
            assertEquals(1,draft.entries().size());assertEquals("PICKER_DEVICE_TEXT",draft.entries().get(0).text);assertFalse(owner.running);assertEquals("KEEP_PICKER_DRAFT",draft.prompt);
            screenshot("global-imported-attachment.png");
            scenario.onActivity(a->{View remove=description(a.getWindow().getDecorView(),"移除附件 "+name);assertNotNull(remove);remove.performClick();});assertTrue(draft.entries().isEmpty());
            scenario.recreate();awaitGlobal(scenario,a->a.findViewById(R.id.ui_agent_robot)!=null,15000);
            scenario.onActivity(a->a.findViewById(R.id.ui_agent_robot).performClick());awaitGlobal(scenario,a->a.findViewById(R.id.ide_agent_prompt)!=null,10000);
            scenario.onActivity(a->assertEquals("KEEP_PICKER_DRAFT",((EditText)a.findViewById(R.id.ide_agent_prompt)).getText().toString()));
        }finally{
            InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{UiAgent.setEnabled(app,false);IdeAgentClient client=(IdeAgentClient)field(singleton,UiAgent.class,"client");if(client!=null)client.close();setField(singleton,UiAgent.class,"client",null);setField(singleton,UiAgent.class,"scope",null);setField(singleton,UiAgent.class,"tools",null);setField(singleton,UiAgent.class,"storeRoot",previous);}catch(Exception error){throw new RuntimeException(error);}});
            app.getContentResolver().delete(download,null,null);IdeAgentMemoryDeviceTest.remove(storage.toPath());
        }
    }
    private interface GlobalCheck{boolean get(LocalGamesActivity activity);}
    private static void awaitGlobal(ActivityScenario<LocalGamesActivity> scenario,GlobalCheck check,long timeout){long until=SystemClock.uptimeMillis()+timeout;AtomicBoolean ready=new AtomicBoolean();while(!ready.get()&&SystemClock.uptimeMillis()<until){scenario.onActivity(a->ready.set(check.get(a)));if(!ready.get())SystemClock.sleep(100);}assertTrue("Global attachment UI timed out",ready.get());}
    private static Object field(Object owner,Class<?> type,String name)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);return f.get(owner);}
    private static void setField(Object owner,Class<?> type,String name,Object value)throws Exception{Field f=type.getDeclaredField(name);f.setAccessible(true);f.set(owner,value);}
    private static void shell(String command)throws Exception{try(android.os.ParcelFileDescriptor fd=InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);InputStream in=new android.os.ParcelFileDescriptor.AutoCloseInputStream(fd)){byte[] buffer=new byte[1024];while(in.read(buffer)!=-1){}}}
    private static void awaitPicker(){long until=SystemClock.uptimeMillis()+10000;while(SystemClock.uptimeMillis()<until){android.view.accessibility.AccessibilityNodeInfo root=InstrumentationRegistry.getInstrumentation().getUiAutomation().getRootInActiveWindow();if(root!=null&&root.getPackageName()!=null&&root.getPackageName().toString().contains("documentsui"))return;SystemClock.sleep(100);}fail("System document picker missing");}
    private static void clickNode(String label){long until=SystemClock.uptimeMillis()+10000;while(SystemClock.uptimeMillis()<until){android.view.accessibility.AccessibilityNodeInfo root=InstrumentationRegistry.getInstrumentation().getUiAutomation().getRootInActiveWindow();android.view.accessibility.AccessibilityNodeInfo node=node(root,label);if(node!=null){while(node!=null&&!node.isClickable())node=node.getParent();if(node!=null&&node.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))return;}SystemClock.sleep(100);}throw new AssertionError("Picker control missing: "+label);}
    private static android.view.accessibility.AccessibilityNodeInfo node(android.view.accessibility.AccessibilityNodeInfo root,String label){if(root==null)return null;if(label.contentEquals(root.getText()==null?"":root.getText())||label.contentEquals(root.getContentDescription()==null?"":root.getContentDescription()))return root;for(int i=0;i<root.getChildCount();i++){android.view.accessibility.AccessibilityNodeInfo found=node(root.getChild(i),label);if(found!=null)return found;}return null;}
    private static void screenshot(String name)throws Exception{Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();assertNotNull(bitmap);try(OutputStream out=new FileOutputStream(new File(InstrumentationRegistry.getInstrumentation().getTargetContext().getExternalFilesDir(null),name))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}}
    private static void files(File directory)throws Exception{
        Bitmap bitmap=Bitmap.createBitmap(400,300,Bitmap.Config.ARGB_8888);bitmap.eraseColor(Color.BLUE);try(OutputStream out=new FileOutputStream(new File(directory,"picture.png"))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}finally{bitmap.recycle();}
        PdfDocument pdf=new PdfDocument();try{PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(600,400,1).create());page.getCanvas().drawColor(Color.WHITE);Paint paint=new Paint();paint.setTextSize(48);paint.setColor(Color.BLACK);page.getCanvas().drawText("PDF_KNOWN_42",40,120,paint);pdf.finishPage(page);try(OutputStream out=new FileOutputStream(new File(directory,"sample.pdf"))){pdf.writeTo(out);}}finally{pdf.close();}
        Files.write(new File(directory,"note.txt").toPath(),"TEXT_KNOWN".getBytes(StandardCharsets.UTF_8));
        zip(new File(directory,"sample.docx"),"word/document.xml","<document><p><t>DOCX_KNOWN</t></p></document>");
        zip(new File(directory,"sample.xlsx"),"xl/workbook.xml","<workbook><sheets><sheet name='Test' id='r1'/></sheets></workbook>","xl/_rels/workbook.xml.rels","<Relationships><Relationship Id='r1' Target='worksheets/sheet1.xml'/></Relationships>","xl/worksheets/sheet1.xml","<worksheet><row><c r='A1' t='inlineStr'><is><t>XLSX_KNOWN</t></is></c></row></worksheet>");
        zip(new File(directory,"sample.pptx"),"ppt/presentation.xml","<presentation><sldIdLst><sldId id='r1'/></sldIdLst></presentation>","ppt/_rels/presentation.xml.rels","<Relationships><Relationship Id='r1' Target='slides/slide1.xml'/></Relationships>","ppt/slides/slide1.xml","<sld><p><t>PPTX_KNOWN</t></p></sld>");
    }
    private static void advancedFiles(File directory)throws Exception{
        Bitmap scan=Bitmap.createBitmap(1000,600,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(scan);canvas.drawColor(Color.WHITE);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setColor(Color.BLACK);paint.setTextSize(72);canvas.drawText("RASTER_PDF_73",60,200,paint);
        PdfDocument pdf=new PdfDocument();try{PdfDocument.Page page=pdf.startPage(new PdfDocument.PageInfo.Builder(600,400,1).create());page.getCanvas().drawBitmap(scan,null,new Rect(0,0,600,400),null);pdf.finishPage(page);try(OutputStream out=new FileOutputStream(new File(directory,"sample.pdf"))){pdf.writeTo(out);}}finally{pdf.close();scan.recycle();}
        Bitmap embedded=Bitmap.createBitmap(300,240,Bitmap.Config.ARGB_8888);embedded.eraseColor(Color.RED);ByteArrayOutputStream png=new ByteArrayOutputStream();embedded.compress(Bitmap.CompressFormat.PNG,100,png);embedded.recycle();
        zip(new File(directory,"sample.docx"),"word/document.xml","<w:document xmlns:w='http://schemas.openxmlformats.org/wordprocessingml/2006/main'><w:body><w:p><w:r><w:t>DOCX_KNOWN</w:t></w:r></w:p><w:tbl><w:tr><w:tc><w:p><w:r><w:t>DOCX_CELL_A</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>DOCX_CELL_B</w:t></w:r></w:p></w:tc></w:tr></w:tbl></w:body></w:document>","word/_rels/document.xml.rels","<Relationships><Relationship Id='image1' Target='media/image1.png'/></Relationships>","word/media/image1.png",Base64.getEncoder().encodeToString(png.toByteArray()));
        zip(new File(directory,"sample.xlsx"),"xl/workbook.xml","<workbook xmlns:r='http://schemas.openxmlformats.org/officeDocument/2006/relationships'><sheets><sheet name='Budget' r:id='r1'/><sheet name='Summary' r:id='r2'/></sheets></workbook>","xl/_rels/workbook.xml.rels","<Relationships><Relationship Id='r1' Target='worksheets/sheet1.xml'/><Relationship Id='r2' Target='worksheets/sheet2.xml'/></Relationships>","xl/sharedStrings.xml","<sst><si><t>XLSX_KNOWN</t></si></sst>","xl/worksheets/sheet1.xml","<worksheet><sheetData><row><c r='A1' t='s'><v>0</v></c><c r='B1'><f>SUM(20,22)</f><v>42</v></c></row></sheetData></worksheet>","xl/worksheets/sheet2.xml","<worksheet><sheetData><row><c r='A1' t='inlineStr'><is><t>SUMMARY_CELL</t></is></c></row></sheetData></worksheet>");
        zip(new File(directory,"sample.pptx"),"ppt/presentation.xml","<presentation xmlns:r='http://schemas.openxmlformats.org/officeDocument/2006/relationships'><sldIdLst><sldId id='256' r:id='second'/><sldId id='257' r:id='first'/></sldIdLst></presentation>","ppt/_rels/presentation.xml.rels","<Relationships><Relationship Id='first' Target='slides/slide1.xml'/><Relationship Id='second' Target='slides/slide2.xml'/></Relationships>","ppt/slides/slide1.xml","<sld><p><t>FIRST_SLIDE PPTX_KNOWN</t></p></sld>","ppt/slides/slide2.xml","<sld><p><t>SECOND_SLIDE</t></p></sld>");
    }
    private static void zip(File file,String... values)throws Exception{try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(file))){for(int i=0;i<values.length;i+=2){out.putNextEntry(new ZipEntry(values[i]));out.write(values[i].endsWith(".png")?Base64.getDecoder().decode(values[i+1]):values[i+1].getBytes(StandardCharsets.UTF_8));out.closeEntry();}}}
    private interface Check{boolean get(IdeWorkspaceActivity activity);}
    private static void await(ActivityScenario<IdeWorkspaceActivity> scenario,Check check,long timeout){long until=SystemClock.uptimeMillis()+timeout;AtomicBoolean ready=new AtomicBoolean();while(!ready.get()&&SystemClock.uptimeMillis()<until){scenario.onActivity(a->ready.set(check.get(a)));if(!ready.get())SystemClock.sleep(100);}assertTrue("Attachment UI/model condition timed out",ready.get());}
    private static View description(View view,String text){if(text.equals(view.getContentDescription()))return view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View found=description(((ViewGroup)view).getChildAt(i),text);if(found!=null)return found;}return null;}
    private static boolean contains(View view,String text){if(view instanceof TextView&&((TextView)view).getText().toString().contains(text))return true;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(contains(((ViewGroup)view).getChildAt(i),text))return true;return false;}
}
