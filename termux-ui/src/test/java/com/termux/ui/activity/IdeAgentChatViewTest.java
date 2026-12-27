package com.termux.ui.activity;

import android.content.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.appcompat.view.menu.MenuBuilder;
import androidx.recyclerview.widget.*;
import com.termux.ui.R;
import com.termux.ui.ide.agent.IdeAgentChat;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowLooper;
import java.util.*;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeAgentChatViewTest {
    @Rule public org.junit.rules.TemporaryFolder temporary=new org.junit.rules.TemporaryFolder();
    private IdeAgentChatView chat;
    @Before public void create(){Context context=new ContextThemeWrapper(RuntimeEnvironment.getApplication(),R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);chat=new IdeAgentChatView(context,()->{});}
    @After public void close(){chat.close();}
    private IdeAgentChat.Source history(boolean imageOnly)throws Exception {
        java.io.File project=temporary.newFolder(),dir=new java.io.File(temporary.newFolder(),UUID.randomUUID().toString()),sdk=new java.io.File(dir,"sdk");assertTrue(sdk.mkdirs());
        org.json.JSONObject content=new org.json.JSONObject().put("role","user").put("content","selected user text");
        if(imageOnly){byte[] image={(byte)255,(byte)216,0,0,0,0,0,0};String name="images/"+"a".repeat(64)+".jpg";assertTrue(new java.io.File(dir,"images").mkdir());java.nio.file.Files.write(new java.io.File(dir,name).toPath(),image);content.put("content",new org.json.JSONArray().put(new org.json.JSONObject().put("type","image").put("mimeType","image/jpeg").put("data","").put("termuxImage",name)));}
        String journal=new org.json.JSONObject().put("type","session").put("version",3).put("id",UUID.randomUUID().toString()).put("cwd",project.getPath())+"\n"+
            new org.json.JSONObject().put("type","message").put("id","selected").put("parentId",org.json.JSONObject.NULL).put("message",content)+"\n";
        java.nio.file.Files.write(new java.io.File(sdk,"history.jsonl").toPath(),journal.getBytes(java.nio.charset.StandardCharsets.UTF_8));return new IdeAgentChat.Source(dir,"",null,project);
    }
    @Test public void messageSelectionOffersForkWithExactIdentityAndPreservesCopy()throws Exception {
        IdeAgentChat.Source source=history(false);java.util.concurrent.atomic.AtomicReference<IdeAgentChat.ForkPoint> selected=new java.util.concurrent.atomic.AtomicReference<>();boolean[] enabled={true};chat.forks(()->enabled[0],selected::set);
        chat.show(source,Collections.emptyList());await(()->chat.getAdapter().getItemCount()==1&&chat.getChildCount()>0);
        TextView body=chat.getChildAt(0).findViewById(R.id.ide_agent_message_body);ActionMode.Callback actions=body.getCustomSelectionActionModeCallback();MenuBuilder menu=new MenuBuilder(chat.getContext());actions.onCreateActionMode(new EmptyActionMode(),menu);
        assertNotNull(menu.findItem(0x6167656e));MenuItem fork=menu.findItem(0x6167656f);assertNotNull(fork);assertEquals("从这里新建会话",fork.getTitle());assertTrue(actions.onActionItemClicked(new EmptyActionMode(),fork));
        assertEquals("selected",selected.get().entryId);assertEquals(source.conversation.getName(),selected.get().conversationId);
        actions.onActionItemClicked(new EmptyActionMode(),menu.findItem(0x6167656e));ClipboardManager copy=(ClipboardManager)chat.getContext().getSystemService(Context.CLIPBOARD_SERVICE);assertEquals("selected user text",copy.getPrimaryClip().getItemAt(0).getText().toString());
        enabled[0]=false;actions.onPrepareActionMode(new EmptyActionMode(),menu);assertNull(menu.findItem(0x6167656f));assertNotNull(menu.findItem(0x6167656e));
    }
    @Test public void imageOnlyMessagesHaveForkActionWithoutLosingInteractivePreview()throws Exception {
        IdeAgentChat.Source source=history(true);java.util.concurrent.atomic.AtomicReference<IdeAgentChat.ForkPoint> selected=new java.util.concurrent.atomic.AtomicReference<>();chat.forks(()->true,selected::set);chat.show(source,Collections.emptyList());await(()->chat.getAdapter().getItemCount()==1&&chat.getChildCount()>0);
        TextView body=chat.getChildAt(0).findViewById(R.id.ide_agent_message_body),preview=chat.getChildAt(0).findViewById(R.id.ide_agent_message_images);assertEquals(View.GONE,body.getVisibility());assertTrue(preview.isLongClickable());assertTrue(((View)preview.getParent()).isLongClickable());
        assertTrue(preview.getMovementMethod() instanceof android.text.method.LinkMovementMethod);assertTrue(((android.text.Spanned)preview.getText()).getSpans(0,preview.length(),android.text.style.ClickableSpan.class).length>0);
        MenuBuilder menu=new MenuBuilder(chat.getContext());body.getCustomSelectionActionModeCallback().onCreateActionMode(new EmptyActionMode(),menu);MenuItem fork=menu.findItem(0x6167656f);assertNotNull(fork);body.getCustomSelectionActionModeCallback().onActionItemClicked(new EmptyActionMode(),fork);assertEquals("selected",selected.get().entryId);
    }
    @Test public void refreshingSameConversationKeepsHistoryAnchorAndRemovesLiveDuplicate()throws Exception {
        IdeAgentChat.Source initial=history(false);java.io.File journal=new java.io.File(initial.conversation,"sdk/history.jsonl");StringBuilder rows=new StringBuilder();String parent="selected";
        for(int i=0;i<99;i++){String id="h"+i;rows.append(new org.json.JSONObject().put("type","message").put("id",id).put("parentId",parent).put("message",new org.json.JSONObject().put("role","user").put("content","history "+i))).append('\n');parent=id;}
        java.nio.file.Files.write(journal.toPath(),rows.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8),java.nio.file.StandardOpenOption.APPEND);
        IdeAgentChat.Source source=new IdeAgentChat.Source(initial.conversation,"",null,initial.project);chat.show(source,Collections.singletonList(new IdeAgentChat.Message("live",IdeAgentChat.ASSISTANT,"","new answer",false)));await(()->chat.getAdapter().getItemCount()==101);
        chat.following(false);LinearLayoutManager manager=(LinearLayoutManager)chat.getLayoutManager();manager.scrollToPositionWithOffset(40,chat.getPaddingTop());layout();View anchor=manager.findViewByPosition(40);int top=anchor.getTop();
        String answer=new org.json.JSONObject().put("type","message").put("id","new").put("parentId",parent).put("message",new org.json.JSONObject().put("role","assistant").put("stopReason","stop").put("content",new org.json.JSONArray().put(new org.json.JSONObject().put("type","text").put("text","new answer"))))+"\n";
        java.nio.file.Files.write(journal.toPath(),answer.getBytes(java.nio.charset.StandardCharsets.UTF_8),java.nio.file.StandardOpenOption.APPEND);chat.show(new IdeAgentChat.Source(initial.conversation,"",null,initial.project),Collections.emptyList());
        java.lang.reflect.Field current=chat.getClass().getDeclaredField("currentMessages");current.setAccessible(true);await(()->((Map<?,?>)unchecked(current,chat)).containsKey("sdk:new:0"));
        assertEquals(101,chat.getAdapter().getItemCount());assertSame(anchor,manager.findViewByPosition(40));assertEquals(top,anchor.getTop());
    }
    @Test public void actualToolCodeViewKeepsHighlightingAndExpansionAfterStreamingCompletes()throws Exception {
        IdeAgentChat.Buffer buffer=new IdeAgentChat.Buffer();buffer.toolCode(new org.json.JSONObject().put("id","code").put("tool","write").put("path","Demo.java").put("field","content").put("text","public class Demo {\n int value = 42;\n}"));
        chat.show(null,buffer.snapshot(true));await(()->{TextView body=chat.findViewById(R.id.ide_agent_message_body);return body!=null&&body.getText().toString().contains("value = 42");});
        TextView body=chat.findViewById(R.id.ide_agent_message_body);android.text.Spanned text=(android.text.Spanned)body.getText();
        assertEquals(1,text.getSpans(0,text.length(),io.noties.markwon.core.spans.CodeBlockSpan.class).length);assertTrue(text.getSpans(0,text.length(),android.text.style.ForegroundColorSpan.class).length>0);
        View bubble=(View)body.getParent();bubble.performClick();await(()->body.getVisibility()==View.GONE);bubble.performClick();await(()->body.getVisibility()==View.VISIBLE);
        buffer.finish();chat.show(null,buffer.snapshot(false));await(()->((TextView)chat.findViewById(R.id.ide_agent_message_body)).getVisibility()==View.VISIBLE);
        assertSame(body,chat.findViewById(R.id.ide_agent_message_body));assertEquals(1,chat.getAdapter().getItemCount());assertTrue(buffer.snapshot(false).get(0).text.endsWith("int value = 42;\n}"));
    }
    private void layout(){chat.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(700,View.MeasureSpec.EXACTLY));chat.layout(0,0,600,700);}
    private void await(BooleanSupplier condition)throws Exception{long end=System.nanoTime()+15_000_000_000L;do{ShadowLooper.idleMainLooper();layout();if(condition.getAsBoolean())return;Thread.sleep(10);}while(System.nanoTime()<end);fail("Chat snapshot did not complete");}
    @Test public void virtualizesHistoryKeepsNearbyViewsAndRecomputesWarmWindow()throws Exception {
        List<IdeAgentChat.Message> messages=new ArrayList<>();
        for(int i=0;i<200;i++)messages.add(new IdeAgentChat.Message("m"+i,IdeAgentChat.ASSISTANT,"",i+" ordinary text ".repeat(50),false));
        chat.show(null,messages);await(()->chat.getAdapter().getItemCount()==200);
        LinearLayoutManager manager=(LinearLayoutManager)chat.getLayoutManager();manager.scrollToPositionWithOffset(100,0);layout();
        assertTrue(chat.getChildCount()>1);assertTrue("Entire history inflated",chat.getChildCount()<60);
        View anchor=manager.findViewByPosition(100);assertNotNull(anchor);
        chat.scrollBy(0,1400);layout();chat.scrollBy(0,-1400);layout();
        assertSame("Nearby history recreated its view",anchor,manager.findViewByPosition(100));
        int anchorTop=anchor.getTop();
        for(int i=200;i<205;i++)messages.add(new IdeAgentChat.Message("m"+i,IdeAgentChat.ASSISTANT,"",i+" ordinary text ".repeat(50),false));
        chat.show(null,messages);
        java.lang.reflect.Field current=chat.getClass().getDeclaredField("currentMessages");current.setAccessible(true);
        await(()->((Map<?,?>)unchecked(current,chat)).containsKey("m204"));
        assertSame(anchor,manager.findViewByPosition(95));assertEquals("Front eviction moved reading anchor",anchorTop,anchor.getTop());
        int[] space=new int[2];java.lang.reflect.Method method=manager.getClass().getDeclaredMethod("calculateExtraLayoutSpace",RecyclerView.State.class,int[].class);method.setAccessible(true);
        method.invoke(manager,new RecyclerView.State(),space);assertEquals((700-chat.getPaddingTop()-chat.getPaddingBottom())*2,space[0]);assertEquals(space[0],space[1]);
        java.lang.reflect.Field memory=chat.getClass().getDeclaredField("memory");memory.setAccessible(true);((ComponentCallbacks2)memory.get(chat)).onLowMemory();
        method.invoke(manager,new RecyclerView.State(),space);assertArrayEquals(new int[]{0,0},space);
    }
    @Test public void transientParentMeasurementKeepsTheVisibleReadingAnchor()throws Exception {
        List<IdeAgentChat.Message> messages=new ArrayList<>();for(int i=0;i<40;i++)messages.add(new IdeAgentChat.Message("measure"+i,IdeAgentChat.USER,"","paragraph ".repeat(45),false));
        chat.show(null,messages);await(()->chat.getAdapter().getItemCount()==40);
        LinearLayoutManager manager=(LinearLayoutManager)chat.getLayoutManager();manager.scrollToPositionWithOffset(20,40);layout();
        View anchor=manager.findViewByPosition(20);assertNotNull(anchor);int top=anchor.getTop();
        chat.requestLayout();chat.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1200,View.MeasureSpec.AT_MOST));
        layout();assertSame(anchor,manager.findViewByPosition(20));assertEquals("Temporary parent height changed the reading position",top,anchor.getTop());
    }
    @Test public void toolCodeStreamsOpenAndHonorsManualExpansionAcrossCompletion()throws Exception {
        IdeAgentChat.Message live=new IdeAgentChat.Message("code",IdeAgentChat.TOOL_CODE,"工具 · write","ti84.cpp\n\nint value = 1;",false,true);
        chat.show(null,Collections.singletonList(live));await(()->chat.findViewById(R.id.ide_agent_message_body)!=null&&((TextView)chat.findViewById(R.id.ide_agent_message_body)).getText().toString().contains("value = 1"));
        TextView body=chat.findViewById(R.id.ide_agent_message_body);View bubble=(View)body.getParent();bubble.performClick();
        await(()->body.getVisibility()==View.GONE);
        chat.show(null,Collections.singletonList(new IdeAgentChat.Message("code",IdeAgentChat.TOOL_CODE,"工具 · write",live.text+"\nvalue++;",false,true)));await(()->body.getVisibility()==View.GONE);
        bubble.performClick();await(()->body.getVisibility()==View.VISIBLE&&body.getText().toString().contains("value++"));
        chat.show(null,Collections.singletonList(new IdeAgentChat.Message("code",IdeAgentChat.TOOL_CODE,"工具 · write",live.text+"\nvalue++;",false,false)));await(()->body.getVisibility()==View.VISIBLE);
        chat.show(null,Collections.singletonList(new IdeAgentChat.Message("history",IdeAgentChat.TOOL_CODE,"工具 · edit","ti84.cpp\n\n修改后\nvalue = 2;",false,false)));
        await(()->{TextView row=chat.findViewById(R.id.ide_agent_message_body);return row!=null&&row.getVisibility()==View.GONE;});
    }
    @Test public void batchedEditContentIsVisibleBeforeExecutionAndSurvivesManualExpansion()throws Exception {
        IdeAgentChat.Buffer buffer=new IdeAgentChat.Buffer();
        for(int i=0;i<2;i++)for(String field:new String[]{"oldText","newText"})buffer.toolCode(new org.json.JSONObject().put("id","edit-array").put("tool","edit").put("path","a.cpp").put("editCount",2).put("editIndex",i).put("field",field).put("text",field+"_"+i));
        chat.show(null,buffer.snapshot(true));await(()->chat.findViewById(R.id.ide_agent_message_body)!=null&&((TextView)chat.findViewById(R.id.ide_agent_message_body)).getText().toString().contains("newText_1"));
        assertEquals(1,chat.getAdapter().getItemCount());TextView body=chat.findViewById(R.id.ide_agent_message_body);assertTrue(body.getText().toString().contains("oldText_0"));
        ((View)body.getParent()).performClick();await(()->body.getVisibility()==View.GONE);
        buffer.toolCode(new org.json.JSONObject().put("id","edit-array").put("tool","edit").put("done",true).put("editCount",2));chat.show(null,buffer.snapshot(false));await(()->body.getVisibility()==View.GONE);
        ((View)body.getParent()).performClick();await(()->body.getVisibility()==View.VISIBLE&&body.getText().toString().contains("newText_1"));assertTrue(body.getText().toString().contains("oldText_1"));assertEquals(1,chat.getAdapter().getItemCount());
    }
    @Test public void firstPaintPrecedesBackgroundHistoryPreparation()throws Exception {
        List<Integer> publishedCounts=new ArrayList<>();
        chat.getAdapter().registerAdapterDataObserver(new RecyclerView.AdapterDataObserver(){@Override public void onItemRangeInserted(int position,int count){publishedCounts.add(chat.getAdapter().getItemCount());}});
        List<IdeAgentChat.Message> messages=new ArrayList<>();for(int i=0;i<200;i++)messages.add(new IdeAgentChat.Message("p"+i,IdeAgentChat.ASSISTANT,"",i+" text ".repeat(100),false));
        chat.show(null,messages);await(()->chat.getAdapter().getItemCount()==200);
        assertTrue(publishedCounts.toString(),publishedCounts.stream().anyMatch(n->n>1&&n<200));
    }
    @Test public void toolAndUserImagePreviewsKeepTheirInteractiveImageBinding()throws Exception {
        List<IdeAgentChat.Message> messages=new ArrayList<>();
        for(String role:Arrays.asList(IdeAgentChat.TOOL,IdeAgentChat.USER))messages.add(new IdeAgentChat.Message(role,role,"image","",false,false,Collections.singletonList("data:image/png;base64,AAAA")));
        chat.show(null,messages);await(()->chat.getAdapter().getItemCount()==2);
        int previews=0;
        for(int i=0;i<chat.getChildCount();i++){
            TextView image=chat.getChildAt(i).findViewById(R.id.ide_agent_message_images);if(image==null)continue;
            previews++;assertTrue(image.getText() instanceof android.text.Spanned);
            android.text.Spanned text=(android.text.Spanned)image.getText();
            assertTrue("Image previews must support opening the viewer regardless of message role",text.getSpans(0,text.length(),android.text.style.ClickableSpan.class).length>0);
            assertTrue(image.getMovementMethod() instanceof android.text.method.LinkMovementMethod);
        }
        assertEquals(2,previews);
    }
    @Test public void longMessageStaysInOneBubbleAndCopiesLatestOriginal()throws Exception {
        String prefix="**Original paragraph**\n\n";String source=prefix+"普通文本。".repeat(32000);
        chat.show(null,Collections.singletonList(new IdeAgentChat.Message("long",IdeAgentChat.ASSISTANT,"",source,false)));
        await(()->chat.getAdapter().getItemCount()==1&&chat.getChildCount()>0&&((TextView)chat.getChildAt(0).findViewById(R.id.ide_agent_message_body)).length()>4096);
        TextView first=chat.getChildAt(0).findViewById(R.id.ide_agent_message_body);assertNotNull(first);
        String next=source+" appended";
        chat.show(null,Collections.singletonList(new IdeAgentChat.Message("long",IdeAgentChat.ASSISTANT,"",next,false)));
        java.lang.reflect.Field messages=chat.getClass().getDeclaredField("currentMessages");messages.setAccessible(true);
        await(()->next.equals(((Map<String,IdeAgentChat.Message>)unchecked(messages,chat)).get("long").text));
        assertEquals(1,chat.getAdapter().getItemCount());assertTrue(first.length()>4096);
        MenuBuilder menu=new MenuBuilder(chat.getContext());MenuItem copy=menu.add(0,0x6167656e,0,"Copy");
        assertTrue(first.getCustomSelectionActionModeCallback().onActionItemClicked(new EmptyActionMode(),copy));
        ClipboardManager clipboard=(ClipboardManager)chat.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
        assertEquals(next,clipboard.getPrimaryClip().getItemAt(0).getText().toString());
    }
    @Test public void streamingParagraphsAndListsKeepOneRowAcrossNaturalBoundaries()throws Exception {
        IdeAgentChat.Buffer buffer=new IdeAgentChat.Buffer();buffer.thinking("检查一下");buffer.delta("First paragraph\n\n");
        String answer="First paragraph\n\n1. one\n\n2. two\n\n3. three";
        for(String part:Arrays.asList("1", ". one\n\n2", ". two\n\n3. three")){
            buffer.delta(part);String received=buffer.snapshot(true).get(1).text;chat.show(null,buffer.snapshot(true));
            java.lang.reflect.Field current=chat.getClass().getDeclaredField("currentMessages");current.setAccessible(true);
            await(()->chat.getAdapter().getItemCount()==2&&((Map<String,IdeAgentChat.Message>)unchecked(current,chat)).values().stream().anyMatch(m->received.equals(m.text)));
        }
        buffer.append("工具 · read","tool result");buffer.delta("After tool");buffer.finish();
        chat.show(null,buffer.snapshot(false));await(()->chat.getAdapter().getItemCount()==4);
        assertEquals(answer,buffer.snapshot(false).get(1).text);
    }
    @Test public void growingReplyDoesNotReparseCompletedHistory()throws Exception {
        List<IdeAgentChat.Message> messages=new ArrayList<>();for(int i=0;i<20;i++)messages.add(new IdeAgentChat.Message("history"+i,IdeAgentChat.ASSISTANT,"","Completed history "+i+" text".repeat(40),false));
        String first="Streaming answer\n\n"+"内容。".repeat(2000);
        messages.add(new IdeAgentChat.Message("active",IdeAgentChat.ASSISTANT,"",first,false,true));
        chat.show(null,messages);await(()->chat.getAdapter().getItemCount()==21);
        java.lang.reflect.Field field=chat.getClass().getDeclaredField("markdown");field.setAccessible(true);IdeAgentMarkdown renderer=(IdeAgentMarkdown)field.get(chat);long parsed=renderer.statistics()[0];
        String next=first+" more";messages.set(20,new IdeAgentChat.Message("active",IdeAgentChat.ASSISTANT,"",next,false,true));chat.show(null,messages);
        java.lang.reflect.Field current=chat.getClass().getDeclaredField("currentMessages");current.setAccessible(true);
        await(()->next.equals(((Map<String,IdeAgentChat.Message>)unchecked(current,chat)).get("active").text));
        assertEquals("Only the growing message should be parsed",next.length(),renderer.statistics()[0]-parsed);assertEquals(21,chat.getAdapter().getItemCount());
    }
    @Test public void unfinishedCodeIsVisibleBeforeCompletion()throws Exception {
        String source="```python\nprint('already received')\n";
        chat.show(null,Collections.singletonList(new IdeAgentChat.Message("code",IdeAgentChat.ASSISTANT,"",source,false,true)));
        await(()->{TextView body=chat.getChildCount()==0?null:chat.getChildAt(0).findViewById(R.id.ide_agent_message_body);return body!=null&&body.getText().toString().contains("already received");});
        assertEquals(1,chat.getAdapter().getItemCount());
    }
    @Test public void growingThoughtNeverClearsTextOrRebindsUnchangedImages()throws Exception {
        List<String> images=Collections.singletonList("data:image/png;base64,AAAA");
        chat.show(null,Collections.singletonList(new IdeAgentChat.Message("thought",IdeAgentChat.THINKING,"思考","Initial thought",false,true,images)));
        await(()->chat.getAdapter().getItemCount()==1&&chat.getChildCount()>0);
        TextView body=chat.getChildAt(0).findViewById(R.id.ide_agent_message_body),preview=chat.getChildAt(0).findViewById(R.id.ide_agent_message_images);
        CharSequence boundImage=preview.getText();List<String> observed=new ArrayList<>();
        body.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){observed.add(s.toString());}public void afterTextChanged(android.text.Editable e){}});
        for(int i=1;i<=5;i++){String text="Initial thought "+"growing ".repeat(i);chat.show(null,Collections.singletonList(new IdeAgentChat.Message("thought",IdeAgentChat.THINKING,"思考",text,false,true,images)));await(()->body.getText().toString().contains(text.trim()));assertSame(boundImage,preview.getText());}
        assertFalse("Update temporarily cleared the visible thought: "+observed,observed.contains(""));assertEquals(5,observed.size());
    }
    @Test public void scrollEdgesMoveWindowBothWaysAndPreserveVisibleAnchor()throws Exception {
        List<IdeAgentChat.Message> messages=new ArrayList<>();for(int i=0;i<650;i++)messages.add(new IdeAgentChat.Message("w"+i,IdeAgentChat.ASSISTANT,"",i+" short text",false));
        chat.show(null,messages);await(()->chat.getAdapter().getItemCount()==200);
        LinearLayoutManager lm=(LinearLayoutManager)chat.getLayoutManager();lm.scrollToPositionWithOffset(2,chat.getPaddingTop());layout();
        View old=lm.findViewByPosition(2);int oldTop=old.getTop();
        java.lang.reflect.Method edge=chat.getClass().getDeclaredMethod("edge",int.class);edge.setAccessible(true);edge.invoke(chat,-1);
        java.lang.reflect.Field first=chat.getClass().getDeclaredField("windowStart");first.setAccessible(true);
        await(()->(int)unchecked(first,chat)==400);assertFalse(chat.atLatestWindow());assertEquals(200,chat.getAdapter().getItemCount());
        assertEquals(oldTop,lm.findViewByPosition(52).getTop());
        chat.following(false);messages.add(new IdeAgentChat.Message("w650",IdeAgentChat.ASSISTANT,"","new output",false));chat.show(null,messages);
        Thread.sleep(30);ShadowLooper.idleMainLooper();layout();assertEquals(400,(int)first.get(chat));
        lm.scrollToPositionWithOffset(198,0);layout();edge.invoke(chat,1);await(()->(int)unchecked(first,chat)==450);assertFalse(chat.atLatestWindow());
        lm.scrollToPositionWithOffset(198,0);layout();edge.invoke(chat,1);await(chat::atLatestWindow);assertEquals(451,(int)first.get(chat));
    }
    @Test public void explicitLatestLeavesHistoricalWindowAndIncludesNewPrompt()throws Exception {
        List<IdeAgentChat.Message> messages=new ArrayList<>();for(int i=0;i<450;i++)messages.add(new IdeAgentChat.Message("p"+i,IdeAgentChat.USER,"","question "+i,false));
        chat.show(null,messages);await(()->chat.getAdapter().getItemCount()==200);
        ((LinearLayoutManager)chat.getLayoutManager()).scrollToPositionWithOffset(0,0);layout();
        java.lang.reflect.Method edge=chat.getClass().getDeclaredMethod("edge",int.class);edge.setAccessible(true);edge.invoke(chat,-1);await(()->!chat.atLatestWindow());
        chat.following(false);messages.add(new IdeAgentChat.Message("new",IdeAgentChat.USER,"","new prompt",false));chat.show(null,messages);chat.following(true);chat.latest();
        java.lang.reflect.Field current=chat.getClass().getDeclaredField("currentMessages");current.setAccessible(true);
        await(()->chat.atLatestWindow()&&((Map<?,?>)unchecked(current,chat)).containsKey("new"));assertEquals(200,chat.getAdapter().getItemCount());
    }
    @Test public void explicitLatestSupersedesAnOlderPageStillQueued()throws Exception {
        List<IdeAgentChat.Message> messages=new ArrayList<>();for(int i=0;i<450;i++)messages.add(new IdeAgentChat.Message("q"+i,IdeAgentChat.USER,"","question "+i,false));chat.show(null,messages);await(()->chat.getAdapter().getItemCount()==200);
        java.lang.reflect.Field worker=chat.getClass().getDeclaredField("documents");worker.setAccessible(true);java.util.concurrent.CountDownLatch entered=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
        ((java.util.concurrent.ExecutorService)worker.get(chat)).submit(()->{entered.countDown();try{release.await();}catch(InterruptedException ignored){Thread.currentThread().interrupt();}});assertTrue(entered.await(2,java.util.concurrent.TimeUnit.SECONDS));
        try{((LinearLayoutManager)chat.getLayoutManager()).scrollToPositionWithOffset(0,0);layout();java.lang.reflect.Method edge=chat.getClass().getDeclaredMethod("edge",int.class);edge.setAccessible(true);edge.invoke(chat,-1);chat.latest();}finally{release.countDown();}
        java.lang.reflect.Field paging=chat.getClass().getDeclaredField("paging"),start=chat.getClass().getDeclaredField("windowStart");paging.setAccessible(true);start.setAccessible(true);
        await(()->!(boolean)unchecked(paging,chat)&&chat.atLatestWindow()&&(int)unchecked(start,chat)==250);
    }
    private static Object unchecked(java.lang.reflect.Field field,Object value){try{return field.get(value);}catch(Exception error){throw new RuntimeException(error);}}
    private static final class EmptyActionMode extends ActionMode {
        public void setTitle(CharSequence value){}public void setTitle(int value){}public void setSubtitle(CharSequence value){}public void setSubtitle(int value){}
        public void setCustomView(View value){}public void invalidate(){}public void finish(){}public Menu getMenu(){return null;}
        public CharSequence getTitle(){return "";}public CharSequence getSubtitle(){return "";}public View getCustomView(){return null;}public MenuInflater getMenuInflater(){return null;}
    }
}
