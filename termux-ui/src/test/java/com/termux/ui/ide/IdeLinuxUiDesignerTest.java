package com.termux.ui.ide;

import android.app.Activity;
import android.app.Dialog;
import android.view.*;
import android.widget.*;
import com.termux.ui.R;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;
import java.io.File;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeLinuxUiDesignerTest {
    private IdeLinuxUiDesigner designer;
    private IdeLinuxUiDesigner.Pending pending;
    private final List<String> applied=new ArrayList<>();
    private boolean cancelled;
    private IdeLinuxUiDesigner.Pending pending(String framework)throws Exception {
        File root=new File("/tmp/linux-ui-test"),file=new File(root,"main.ui");
        IdeEditorSession session=new IdeEditorSession();String xml=IdeLinuxUiDocumentTest.fixture(framework);
        session.documents.put(file.getAbsolutePath(),new IdeEditorSession.Document(xml,xml));
        return new IdeLinuxUiDesigner.Pending(new IdeDiagnosticsSnapshot(root,file,session));
    }
    private void open(Activity activity,IdeLinuxUiDesigner.Pending state){designer=new IdeLinuxUiDesigner(activity,state,applied::add,()->cancelled=true);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();}
    private View root(){Dialog dialog=ReflectionHelpers.getField(designer,"dialog");return dialog.getWindow().getDecorView();}
    private View described(View view,String description){
        if(view.getContentDescription()!=null&&description.contentEquals(view.getContentDescription()))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View found=described(((ViewGroup)view).getChildAt(i),description);if(found!=null)return found;}return null;
    }
    private View text(View view,String text){
        if(view instanceof Button&&text.contentEquals(((TextView)view).getText()))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View found=text(((ViewGroup)view).getChildAt(i),text);if(found!=null)return found;}return null;
    }
    private void click(Activity context,int string){View view=described(root(),context.getString(string));if(view==null)view=text(root(),context.getString(string));assertNotNull(context.getString(string),view);view.performClick();}
    @After public void cleanup(){if(designer!=null)designer.dismiss();}
    @Test public void nativeCanvasAddsUndoesAndAppliesWithoutStartingAService()throws Exception {
        for(String framework:Arrays.asList("qt6","gtk3"))try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);pending=pending(framework);open(activity,pending);
            assertNotNull(described(root(),"ui:button"));
            pending.model.select(IdeLinuxUiDocumentTest.path(pending.model,"layout"));click(activity,R.string.ide_designer_add);assertEquals(5,pending.model.items().size());
            click(activity,R.string.ide_undo);assertEquals(4,pending.model.items().size());click(activity,R.string.ide_redo);assertEquals(5,pending.model.items().size());
            click(activity,R.string.ide_designer_apply);assertFalse(applied.isEmpty());assertEquals(pending.model.xml(),applied.get(applied.size()-1));assertFalse(cancelled);
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());assertNull(Shadows.shadowOf(activity.getApplication()).getNextStartedService());designer.dismiss();
        }
    }
    @Test public void sourceSyntaxFailureStaysEditableAndCannotApply()throws Exception {
        try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);pending=pending("qt6");open(activity,pending);
            TextView status=ReflectionHelpers.getField(designer,"status");assertEquals(View.GONE,status.getVisibility());
            click(activity,R.string.ide_designer_code_mode);EditText code=(EditText)described(root(),activity.getString(R.string.ide_linux_ui_source));code.setText("<ui>");
            click(activity,R.string.ide_designer_apply);assertTrue(applied.isEmpty());assertEquals("<ui>",pending.sourceDraft);
            assertEquals(View.VISIBLE,status.getVisibility());assertTrue(status.length()>0);
            click(activity,R.string.ide_designer_preview_mode);assertEquals(1,pending.tab);assertNotNull(described(root(),activity.getString(R.string.ide_linux_ui_source)));
            code.setText(pending.model.xml().replace("Click me","Edited source"));click(activity,R.string.ide_designer_preview_mode);assertEquals(0,pending.tab);
            assertEquals(View.GONE,status.getVisibility());
            click(activity,R.string.ide_designer_apply);assertTrue(applied.get(0).contains("Edited source"));
        }
    }
    @Test public void detachedViewsCanRebindTheSameDraftAndUndoHistory()throws Exception {
        try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);pending=pending("gtk3");open(activity,pending);
            pending.model.properties(IdeLinuxUiDocumentTest.path(pending.model,"button"),Collections.singletonMap("text","Retained"));
            click(activity,R.string.ide_designer_code_mode);((EditText)described(root(),activity.getString(R.string.ide_linux_ui_source))).setText("<unfinished");
            designer.dismiss();open(activity,pending);assertEquals("<unfinished",((EditText)described(root(),activity.getString(R.string.ide_linux_ui_source))).getText().toString());assertTrue(pending.model.canUndo());
            ((EditText)described(root(),activity.getString(R.string.ide_linux_ui_source))).setText(pending.model.xml());click(activity,R.string.ide_designer_preview_mode);click(activity,R.string.ide_undo);
            assertEquals("Click me",pending.model.properties(IdeLinuxUiDocumentTest.path(pending.model,"button")).get("text"));
        }
    }
    private DragEvent dropEvent(Object payload){
        DragEvent event=ReflectionHelpers.callConstructor(DragEvent.class);
        ReflectionHelpers.setField(event,"mAction",DragEvent.ACTION_DROP);ReflectionHelpers.setField(event,"mLocalState",payload);return event;
    }
    private boolean drop(View view,Object payload){
        Object info=ReflectionHelpers.callInstanceMethod(view,"getListenerInfo");View.OnDragListener listener=ReflectionHelpers.getField(info,"mOnDragListener");
        DragEvent event=dropEvent(payload);try{return listener.onDrag(view,event);}finally{ReflectionHelpers.callInstanceMethod(event,"recycle");}
    }
    @Test public void nativeDropMovesControlsAddsPaletteItemsAndRejectsForeignDrags()throws Exception {
        try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);pending=pending("qt6");open(activity,pending);
            Class<?> payload=Class.forName("com.termux.ui.ide.IdeLinuxUiDesigner$Drag");java.lang.reflect.Constructor<?> constructor=payload.getDeclaredConstructor(String.class,String.class);constructor.setAccessible(true);
            assertTrue(drop(described(root(),"ui:button"),constructor.newInstance(null,IdeLinuxUiDocumentTest.path(pending.model,"label"))));assertEquals("0/1",IdeLinuxUiDocumentTest.path(pending.model,"label"));
            assertTrue(drop(described(root(),"ui:layout"),constructor.newInstance("Entry",null)));assertEquals(5,pending.model.items().size());
            String before=pending.model.xml();assertFalse(drop(described(root(),"ui:layout"),"foreign payload"));assertEquals(before,pending.model.xml());
        }
    }
    @Test public void propertiesValidateBeforeApplyingAndDirtyCancelRequiresDiscard()throws Exception {
        try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);pending=pending("gtk3");open(activity,pending);
            described(root(),"ui:button").performClick();click(activity,R.string.ide_designer_properties);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            androidx.appcompat.app.AlertDialog properties=ReflectionHelpers.getField(designer,"child");
            View fields=properties.getWindow().getDecorView();
            ((EditText)described(fields,activity.getString(R.string.ide_linux_ui_property_text))).setText("Property edited");
            EditText width=(EditText)described(fields,activity.getString(R.string.ide_linux_ui_property_width));width.setText("-99");
            properties.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick();assertTrue(properties.isShowing());assertEquals("Click me",pending.model.properties(pending.model.selected()).get("text"));
            width.setText("120");properties.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick();assertFalse(properties.isShowing());assertEquals("Property edited",pending.model.properties(pending.model.selected()).get("text"));
            click(activity,android.R.string.cancel);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertFalse(cancelled);
            androidx.appcompat.app.AlertDialog discard=ReflectionHelpers.getField(designer,"child");discard.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).performClick();assertFalse(cancelled);
            click(activity,android.R.string.cancel);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();discard=ReflectionHelpers.getField(designer,"child");discard.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertTrue(cancelled);assertTrue(applied.isEmpty());
        }
    }
    @Test public void propertyInputsSurviveViewRecreationAndOversizedSourceEditsAreRejected()throws Exception {
        try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);pending=pending("gtk3");open(activity,pending);
            described(root(),"ui:button").performClick();click(activity,R.string.ide_designer_properties);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            androidx.appcompat.app.AlertDialog properties=ReflectionHelpers.getField(designer,"child");
            ((EditText)described(properties.getWindow().getDecorView(),activity.getString(R.string.ide_linux_ui_property_text))).setText("Retain property input");
            designer.dismiss();open(activity,pending);properties=ReflectionHelpers.getField(designer,"child");assertTrue(properties.isShowing());
            assertEquals("Retain property input",((EditText)described(properties.getWindow().getDecorView(),activity.getString(R.string.ide_linux_ui_property_text))).getText().toString());
            properties.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).performClick();assertEquals("Retain property input",pending.model.properties(pending.model.selected()).get("text"));
            click(activity,R.string.ide_designer_code_mode);EditText source=(EditText)described(root(),activity.getString(R.string.ide_linux_ui_source));
            String before=source.getText().toString();source.getText().replace(0,source.length(),String.join("",Collections.nCopies(IdeLinuxUiDocument.LIMIT+1,"x")));assertEquals(before,source.getText().toString());
        }
    }
    @Test public void closeWithoutChangesCancelsAndNeverApplies()throws Exception {
        try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);open(activity,pending("qt6"));click(activity,android.R.string.cancel);assertTrue(cancelled);assertTrue(applied.isEmpty());
        }
    }
    @Test public void splitAndCollapsibleHierarchySurviveRebindingAndAdaptToWidth()throws Exception {
        for(String framework:Arrays.asList("gtk3","qt6"))try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);pending=pending(framework);open(activity,pending);
            click(activity,R.string.ide_designer_split_mode);assertEquals(2,pending.tab);
            LinearLayout panes=ReflectionHelpers.getField(designer,"page");
            View preview=ReflectionHelpers.getField(designer,"previewPane");
            View source=described(root(),activity.getString(R.string.ide_linux_ui_source));
            ScrollView tree=ReflectionHelpers.getField(designer,"tree");
            assertEquals(View.VISIBLE,source.getVisibility());assertEquals(View.VISIBLE,preview.getVisibility());assertEquals(View.GONE,tree.getVisibility());
            click(activity,R.string.ide_designer_hierarchy);assertTrue(pending.showHierarchy);assertEquals(View.VISIBLE,tree.getVisibility());
            int narrow=Math.round(360*activity.getResources().getDisplayMetrics().density),wide=Math.round(800*activity.getResources().getDisplayMetrics().density);
            ReflectionHelpers.callInstanceMethod(designer,"layoutPanes",ReflectionHelpers.ClassParameter.from(int.class,narrow));assertEquals(LinearLayout.VERTICAL,panes.getOrientation());
            ReflectionHelpers.callInstanceMethod(designer,"layoutPanes",ReflectionHelpers.ClassParameter.from(int.class,wide));assertEquals(LinearLayout.HORIZONTAL,panes.getOrientation());
            designer.dismiss();open(activity,pending);assertEquals(2,pending.tab);assertTrue(pending.showHierarchy);
            tree=ReflectionHelpers.getField(designer,"tree");assertEquals(View.VISIBLE,tree.getVisibility());
            click(activity,R.string.ide_designer_code_mode);preview=ReflectionHelpers.getField(designer,"previewPane");assertEquals(View.GONE,preview.getVisibility());
            click(activity,R.string.ide_designer_preview_mode);assertEquals(View.VISIBLE,preview.getVisibility());assertEquals(View.GONE,described(root(),activity.getString(R.string.ide_linux_ui_source)).getVisibility());designer.dismiss();
        }
    }
    @Test public void splitSourceUpdatesPreviewAndInvalidDraftCannotBeDiscardedByModeChanges()throws Exception {
        try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);pending=pending("qt6");open(activity,pending);
            click(activity,R.string.ide_designer_split_mode);EditText source=(EditText)described(root(),activity.getString(R.string.ide_linux_ui_source));
            source.setText(pending.model.xml().replace("Click me","Split edit"));Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(350,java.util.concurrent.TimeUnit.MILLISECONDS);
            assertEquals("Split edit",pending.model.properties(IdeLinuxUiDocumentTest.path(pending.model,"button")).get("text"));
            source.setText("<unfinished");Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(350,java.util.concurrent.TimeUnit.MILLISECONDS);
            click(activity,R.string.ide_designer_preview_mode);assertEquals(2,pending.tab);assertEquals("<unfinished",pending.sourceDraft);assertTrue(applied.isEmpty());
            click(activity,R.string.ide_designer_code_mode);assertEquals(1,pending.tab);designer.dismiss();open(activity,pending);
            assertEquals("<unfinished",((EditText)described(root(),activity.getString(R.string.ide_linux_ui_source))).getText().toString());
            click(activity,R.string.ide_undo);assertNull(pending.sourceDraft);
            assertTrue(((EditText)described(root(),activity.getString(R.string.ide_linux_ui_source))).getText().toString().contains("Split edit"));
        }
    }
    @Test public void narrowToolbarKeepsUndoAndRedoAvailableInTheOverflow()throws Exception {
        try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).setup()){
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);pending=pending("gtk3");open(activity,pending);
            int narrow=Math.round(360*activity.getResources().getDisplayMetrics().density);
            ReflectionHelpers.callInstanceMethod(designer,"layoutPanes",ReflectionHelpers.ClassParameter.from(int.class,narrow));
            assertEquals(View.GONE,described(root(),activity.getString(R.string.ide_undo)).getVisibility());
            pending.model.select(IdeLinuxUiDocumentTest.path(pending.model,"layout"));click(activity,R.string.ide_designer_add);assertEquals(5,pending.model.items().size());
            click(activity,R.string.ide_designer_options);androidx.appcompat.widget.PopupMenu menu=ReflectionHelpers.getField(designer,"optionsMenu");
            assertEquals(activity.getString(R.string.ide_undo),menu.getMenu().getItem(0).getTitle());assertTrue(menu.getMenu().getItem(0).isEnabled());
            ((androidx.appcompat.view.menu.MenuBuilder)menu.getMenu()).performItemAction(menu.getMenu().getItem(0),0);assertEquals(4,pending.model.items().size());
            click(activity,R.string.ide_designer_options);menu=ReflectionHelpers.getField(designer,"optionsMenu");assertTrue(menu.getMenu().getItem(1).isEnabled());
            ((androidx.appcompat.view.menu.MenuBuilder)menu.getMenu()).performItemAction(menu.getMenu().getItem(1),0);assertEquals(5,pending.model.items().size());
        }
    }
}
