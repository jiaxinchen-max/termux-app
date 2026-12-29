package com.termux.app;

import android.content.*;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.os.SystemClock;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.*;
import com.termux.ui.ide.*;
import com.termux.ui.ide.agent.*;
import com.termux.ui.platform.IdePreference;
import io.noties.markwon.image.AsyncDrawableSpan;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import java.nio.file.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

/** Captured-frame fixture at the native boundary, real pi SDK transport and actual chat widgets. */
@RunWith(AndroidJUnit4.class)
public class IdeAgentImagesDeviceTest {
    @Rule public final IdeAgentUiStateRule state=new IdeAgentUiStateRule();
    private final Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
    @Test(timeout=90000) public void localMarkdownAndToolImagesRenderEnlargeAndRestore()throws Exception {
        IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=ws.project("AgentImages-"+UUID.randomUUID());assertTrue(project.mkdir());ws.markCreated(project);IdeAgentClient client=null;
        File directory=new File(project,"pictures");assertTrue(directory.mkdir());File local=new File(directory,"local image.png");
        Bitmap fixture=Bitmap.createBitmap(640,360,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(fixture);canvas.drawColor(Color.RED);Paint paint=new Paint();paint.setColor(Color.BLUE);canvas.drawRect(320,0,640,360,paint);
        ByteArrayOutputStream jpeg=new ByteArrayOutputStream();fixture.compress(Bitmap.CompressFormat.JPEG,90,jpeg);try(OutputStream out=new FileOutputStream(local)){fixture.compress(Bitmap.CompressFormat.PNG,100,out);}fixture.recycle();String data=android.util.Base64.encodeToString(jpeg.toByteArray(),android.util.Base64.NO_WRAP);
        try(IdeAgentMemoryDeviceTest.Model model=new IdeAgentMemoryDeviceTest.Model()){
            model.reply=request->{if(model.requests.get()==1)return new JSONObject().put("tool_calls",new JSONArray().put(new JSONObject().put("id","capture").put("type","function").put("function",new JSONObject().put("name","ui_screenshot").put("arguments",new JSONObject().put("target_id","image-fixture").toString()))));
                String received=null;JSONArray messages=request.getJSONArray("messages");for(int i=0;i<messages.length();i++){JSONArray blocks=messages.getJSONObject(i).optJSONArray("content");if(blocks!=null)for(int j=0;j<blocks.length();j++){JSONObject block=blocks.getJSONObject(j);if(block.optString("type").equals("image_url"))received=block.getJSONObject("image_url").getString("url");}}
                assertNotNull("Model did not receive the typed screenshot",received);assertTrue(received.startsWith("data:image/jpeg;base64,"));return IdeAgentMemoryDeviceTest.answer("IMAGE_TOOL_OK\n\n![Local](<pictures/local%20image.png>)");};
            IdeAgentClient.HostTools nativeImages=new IdeAgentClient.HostTools(){public String guide(){return "Read-only image fixture";}public String pageKind(){return "wine";}public List<String> tools(){return Collections.singletonList("ui_screenshot");}public JSONObject execute(String tool,JSONObject args,java.util.function.BooleanSupplier cancelled)throws Exception{assertEquals("ui_screenshot",tool);return new JSONObject().put("mime_type","image/jpeg").put("data",data).put("width",640).put("height",360).put("target_id","image-fixture");}};
            client=new IdeAgentClient(app,project,false,new IdeAgentSettings(model.url(),"fixture-model","image-fixture-key",0).withChoices(Collections.singletonList("fixture-model"),Collections.singletonList("ui_screenshot")).withMode("plan"),null,nativeImages);IdeAgentClient owner=client;
            IdePreference.setEnabled(app,true);app.getSharedPreferences("termux_ide",0).edit().putString("workspace_shortcuts","FILES,AGENT").commit();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                scenario.onActivity(a->{try{IdeAgentUiStateRule.attach(a,owner);}catch(Exception error){throw new RuntimeException(error);}UiAgent.setEnabled(a,true);});await(scenario,a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot)!=null);
                scenario.onActivity(a->a.getWindow().getDecorView().findViewById(R.id.ui_agent_robot).performClick());client.prompt("SHOW_IMAGES");
                AtomicReference<String> diagnostic=new AtomicReference<>("");
                try{await(scenario,a->{model.check();int count=loaded(a.findViewById(R.id.ide_agent_transcript),new ArrayList<>());diagnostic.set("status="+owner.status+", running="+owner.running+", requests="+model.requests.get()+", loaded="+count+", panel="+(get(a,IdeActivity.class,"agentPanel")!=null)+", spans="+imageState(a.findViewById(R.id.ide_agent_transcript))+", images="+owner.chatMessages().stream().mapToInt(m->m.images.size()).sum()+", text="+owner.transcript());return !owner.running&&owner.transcript().contains("IMAGE_TOOL_OK")&&count>=2;});}catch(AssertionError failure){throw new AssertionError(diagnostic.get(),failure);}model.check();assertEquals(2,model.requests.get());
                scenario.onActivity(a->{List<TextView> images=new ArrayList<>();assertTrue(loaded(a.findViewById(R.id.ide_agent_transcript),images)>=2);TextView preview=images.stream().filter(v->v.getId()==R.id.ide_agent_message_images).findFirst().get();assertTrue(preview.isShown());Spanned text=(Spanned)preview.getText();AsyncDrawableSpan image=text.getSpans(0,text.length(),AsyncDrawableSpan.class)[0];Bitmap bitmap=((BitmapDrawable)image.getDrawable().getResult()).getBitmap();assertTrue(Color.red(bitmap.getPixel(20,20))>200);assertTrue(Color.blue(bitmap.getPixel(bitmap.getWidth()-20,20))>200);
                    text.getSpans(0,text.length(),ClickableSpan.class)[0].onClick(preview);Object chat=a.findViewById(R.id.ide_agent_transcript),markdown=get(chat,chat.getClass(),"markdown");AlertDialog viewer=(AlertDialog)get(markdown,markdown.getClass(),"viewer");assertTrue(viewer.isShowing());assertNotNull(((ImageView)viewer.findViewById(R.id.ide_agent_image_viewer)).getDrawable());viewer.getButton(AlertDialog.BUTTON_POSITIVE).performClick();});
                IdeAgentChat.Message tool=client.chatMessages().stream().filter(m->!m.images.isEmpty()).findFirst().get();assertFalse(tool.text.contains(data));File cached=new File(java.net.URI.create(tool.images.get(0)));assertTrue(cached.isFile());assertTrue(cached.delete());
                List<IdeAgentChat.Message> history=new IdeAgentChat.Source(client.transcriptDirectory(),"",null,project).read();assertEquals(tool.images,history.stream().filter(m->!m.images.isEmpty()).findFirst().get().images);assertTrue(cached.isFile());assertEquals(2,model.requests.get());
            }
        }finally{if(client!=null){client.close();client.awaitClosed(10000);}ws.deleteTree(project);IdeAgentMemoryDeviceTest.remove(new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project).projectDirectory.toPath());}
    }
    private interface Check{boolean get(IdeWorkspaceActivity a);}
    private static void await(ActivityScenario<IdeWorkspaceActivity> scenario,Check check){AtomicBoolean ready=new AtomicBoolean();long end=SystemClock.uptimeMillis()+30000;while(!ready.get()&&SystemClock.uptimeMillis()<end){scenario.onActivity(a->ready.set(check.get(a)));if(!ready.get())SystemClock.sleep(60);}assertTrue("Image UI condition timed out",ready.get());}
    private static String imageState(View root){StringBuilder out=new StringBuilder();if(root instanceof TextView&&((TextView)root).getText() instanceof Spanned){Spanned text=(Spanned)((TextView)root).getText();for(AsyncDrawableSpan span:text.getSpans(0,text.length(),AsyncDrawableSpan.class))out.append(span.getDrawable().getDestination()).append(":").append(span.getDrawable().hasResult()?span.getDrawable().getResult().getClass().getName():"waiting").append(";");}if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++)out.append(imageState(((ViewGroup)root).getChildAt(i)));return out.toString();}
    private static int loaded(View root,List<TextView> out){int count=0;if(root instanceof TextView&&((TextView)root).getText() instanceof Spanned){Spanned text=(Spanned)((TextView)root).getText();for(AsyncDrawableSpan span:text.getSpans(0,text.length(),AsyncDrawableSpan.class))if(span.getDrawable().hasResult()&&span.getDrawable().getResult() instanceof BitmapDrawable){count++;out.add((TextView)root);}}if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++)count+=loaded(((ViewGroup)root).getChildAt(i),out);return count;}
    private static Object get(Object value,Class<?> type,String name){try{Field field=type.getDeclaredField(name);field.setAccessible(true);return field.get(value);}catch(Exception e){throw new RuntimeException(e);}}
}
