package com.termux.ui.activity;

import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.*;
import com.termux.ui.R;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeLinuxProjectWizardTest {
    public static class Host extends AppCompatActivity implements IdeLinuxProjectWizard.Listener {
        String type,name;int creates;
        @Override public void onCreate(Bundle saved){setTheme(R.style.Theme_TermuxLocalGames_LinuxRun);super.onCreate(saved);}
        @Override public void createNativeProject(String name,String type){this.name=name;this.type=type;creates++;}
    }
    private View find(View root,String text) {
        if(root instanceof TextView&&text.contentEquals(((TextView)root).getText()))return root;
        if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){View result=find(((ViewGroup)root).getChildAt(i),text);if(result!=null)return result;}
        return null;
    }
    private EditText name(View root) {
        if(root instanceof EditText)return (EditText)root;
        if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){EditText result=name(((ViewGroup)root).getChildAt(i));if(result!=null)return result;}
        return null;
    }
    @Test public void creationBranchesPublishOnlyOneFixedType() throws Exception {
        for(String type:new String[]{"java-console","c-console","cpp-console","gtk3","qt6"}) {
            try(ActivityController<Host> controller=Robolectric.buildActivity(Host.class).setup()) {
                Host host=controller.get();IdeLinuxProjectWizard wizard=new IdeLinuxProjectWizard();wizard.showNow(host.getSupportFragmentManager(),"wizard");
                AlertDialog dialog=(AlertDialog)wizard.requireDialog();View root=dialog.getWindow().getDecorView();
                assertEquals(View.GONE,dialog.getButton(AlertDialog.BUTTON_POSITIVE).getVisibility());
                if(type.equals("java-console"))find(root,"Gradle Java → CMD").performClick();
                else {
                    find(root,"C / C++").performClick();
                    if(type.equals("gtk3")||type.equals("qt6"))find(root,host.getString(type.equals("gtk3")?R.string.ide_linux_gtk:R.string.ide_linux_qt)).performClick();
                    else {find(root,"CMD").performClick();find(root,type.equals("c-console")?"C → CMD":"C++ → CMD").performClick();}
                }
                assertEquals(0,dialog.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                EditText input=name(root);assertTrue(input.onCheckIsTextEditor());assertTrue(input.getShowSoftInputOnFocus());
                TextView summary=(TextView)find(root,com.termux.ui.ide.IdeLinuxProfile.require(type).summary());
                assertNotNull(summary);assertNotNull(summary.getTooltipText());assertFalse(summary.getText().toString().contains("\n"));
                assertNull(input.getTooltipText());
                input.performClick();assertTrue(input.hasFocus());assertNotNull(input.getTag(R.id.ide_ime_request));
                name(root).setText("My app");Button create=dialog.getButton(AlertDialog.BUTTON_POSITIVE);create.performClick();create.performClick();
                assertEquals(type,host.type);assertEquals("My app",host.name);assertEquals(1,host.creates);
            }
        }
    }
    @Test public void draftSurvivesBackAndRecreationWithoutPublishing() {
        try(ActivityController<Host> controller=Robolectric.buildActivity(Host.class).setup()) {
            Host host=controller.get();IdeLinuxProjectWizard wizard=new IdeLinuxProjectWizard();wizard.showNow(host.getSupportFragmentManager(),"wizard");
            AlertDialog dialog=(AlertDialog)wizard.requireDialog();View root=dialog.getWindow().getDecorView();
            find(root,"Gradle Java → CMD").performClick();name(root).setText("Draft");
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();find(root,"Gradle Java → CMD").performClick();assertEquals("Draft",name(root).getText().toString());
            controller.configurationChange();host=controller.get();wizard=(IdeLinuxProjectWizard)host.getSupportFragmentManager().findFragmentByTag("wizard");
            dialog=(AlertDialog)wizard.requireDialog();assertEquals("Draft",name(dialog.getWindow().getDecorView()).getText().toString());
            assertEquals(0,dialog.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();assertEquals(0,host.creates);
        }
    }

    @Test public void windowsWizardCreatesTheWin32X64Template() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup()) {
            Host host = controller.get();
            IdeLinuxProjectWizard wizard = IdeLinuxProjectWizard.windows();
            wizard.showNow(host.getSupportFragmentManager(), "windows");
            AlertDialog dialog = (AlertDialog) wizard.requireDialog();
            assertEquals(View.GONE, dialog.getButton(AlertDialog.BUTTON_NEGATIVE).getVisibility());
            name(dialog.getWindow().getDecorView()).setText("Win32 Test");
            controller.configurationChange();
            host = controller.get();
            wizard = (IdeLinuxProjectWizard) host.getSupportFragmentManager().findFragmentByTag("windows");
            dialog = (AlertDialog) wizard.requireDialog();
            assertEquals("Win32 Test", name(dialog.getWindow().getDecorView()).getText().toString());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertEquals("windows-x64", host.type);
            assertEquals("Win32 Test", host.name);
            assertEquals(1, host.creates);
        }
    }

    @Test public void algorithmOffersOnlyJavaCAndCppAndKeepsItsOwnProjectType() {
        for (String language : new String[]{"Java", "C", "C++"}) {
            try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup()) {
                Host host = controller.get();
                IdeLinuxProjectWizard wizard = IdeLinuxProjectWizard.algorithm();
                wizard.showNow(host.getSupportFragmentManager(), "algorithm");
                AlertDialog dialog = (AlertDialog) wizard.requireDialog();
                View root = dialog.getWindow().getDecorView();
                assertNull(find(root, "Gradle Java → CMD"));
                assertNull(find(root, "C / C++"));
                find(root, language).performClick();
                name(root).setText("Practice " + language);
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                assertEquals("algorithm-" + (language.equals("Java") ? "java" : language.equals("C") ? "c" : "cpp"), host.type);
                assertEquals(1, host.creates);
            }
        }
    }
}
