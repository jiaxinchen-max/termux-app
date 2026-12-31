package com.termux.ui.activity;

import android.app.Dialog;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import com.termux.ui.R;
import com.termux.ui.ide.IdeLinuxProfile;
import com.termux.ui.ide.IdeHelp;
import com.termux.ui.ide.IdeAlgorithmTemplate;

/** A small creation wizard; all routing choices precede publishing the project. */
public final class IdeLinuxProjectWizard extends DialogFragment {
    public interface Listener {void createNativeProject(String name,String type) throws Exception;}
    private boolean submitted;
    private int step;
    private String name="LinuxApp", type="c-console";
    private LinearLayout body;
    private EditText nameField;
    private boolean algorithm, windows;

    public static IdeLinuxProjectWizard algorithm() {
        IdeLinuxProjectWizard wizard = new IdeLinuxProjectWizard();
        Bundle arguments = new Bundle();
        arguments.putBoolean("algorithm", true);
        wizard.setArguments(arguments);
        return wizard;
    }
    public static IdeLinuxProjectWizard windows() {
        IdeLinuxProjectWizard wizard = new IdeLinuxProjectWizard();
        Bundle arguments = new Bundle();
        arguments.putBoolean("windows", true);
        wizard.setArguments(arguments);
        return wizard;
    }
    @NonNull @Override public Dialog onCreateDialog(@Nullable Bundle saved) {
        algorithm = getArguments() != null && getArguments().getBoolean("algorithm");
        windows = getArguments() != null && getArguments().getBoolean("windows");
        if (algorithm) { name = "AlgorithmApp"; type = "algorithm-java"; }
        if (windows) { name = "Win32App"; type = IdeLinuxProfile.WINDOWS.type; step = 3; }
        if(saved!=null){submitted=saved.getBoolean("submitted");step=saved.getInt("step",step);name=saved.getString("name",name);type=saved.getString("type",type);}
        body=new LinearLayout(requireContext());body.setOrientation(LinearLayout.VERTICAL);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);body.setPadding(pad,pad,pad,pad);
        return new FrostedDialogBuilder(requireContext(),R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(windows ? R.string.ide_windows_project : algorithm ? R.string.ide_algorithm_project : R.string.ide_linux_project).setView(body)
            .setNegativeButton(R.string.ide_linux_previous,null).setNeutralButton(android.R.string.cancel,(d,w)->dismiss())
            .setPositiveButton(R.string.ide_linux_create,null).create();
    }
    @Override public void onStart() {
        super.onStart();if(submitted){dismiss();return;}AlertDialog dialog=(AlertDialog)requireDialog();
        // AlertDialog initially sees only choices and disables IME support; later steps add an editor.
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            | WindowManager.LayoutParams.SOFT_INPUT_STATE_UNCHANGED);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{
            step=algorithm?0:step==3?(type.equals("java-console")?0:type.endsWith("-console")?2:1):step==2?1:0;render();
        });
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(submitted)return;
            try {((Listener)requireActivity()).createNativeProject(name.trim(),type);submitted=true;dismiss();}
            catch(Exception error){if(nameField!=null)nameField.setError(error.getMessage());}
        });
        render();
    }
    private void choice(String label,Runnable select) {
        TextView row=new TextView(requireContext());row.setText(label);row.setTextSize(16);
        int pad=Math.round(16*getResources().getDisplayMetrics().density);row.setPadding(pad,pad,pad,pad);
        row.setTextColor(androidx.core.content.ContextCompat.getColor(requireContext(),R.color.local_games_on_surface));
        row.setBackgroundResource(R.drawable.ide_bg_sidebar_button);row.setFocusable(true);row.setOnClickListener(v->select.run());
        body.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    private void render() {
        body.removeAllViews();nameField=null;AlertDialog dialog=(AlertDialog)requireDialog();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setVisibility(windows||step==0?View.GONE:View.VISIBLE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setVisibility(step==3?View.VISIBLE:View.GONE);
        if(step==0) {
            if (algorithm) {
                for (String language : new String[]{"Java", "C", "C++"}) {
                    String id = language.equals("Java") ? "java" : language.equals("C") ? "c" : "cpp";
                    choice(language, () -> { type = "algorithm-" + id; step = 3; render(); });
                }
            } else {
                choice("Gradle Java → CMD",()->{type="java-console";step=3;render();});
                choice("C / C++",()->{step=1;render();});
            }
        } else if(step==1) {
            choice("CMD",()->{step=2;render();});
            choice(getString(R.string.ide_linux_gtk),()->{type="gtk3";step=3;render();});
            choice(getString(R.string.ide_linux_qt),()->{type="qt6";step=3;render();});
        } else if(step==2) {
            choice("C → CMD",()->{type="c-console";step=3;render();});
            choice("C++ → CMD",()->{type="cpp-console";step=3;render();});
        } else {
            nameField=new EditText(requireContext());nameField.setSingleLine(true);
            nameField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            nameField.setShowSoftInputOnFocus(true);nameField.setOnClickListener(IdeKeyboard::show);
            nameField.setHint(R.string.ide_project_name);nameField.setText(name);body.addView(nameField);
            nameField.addTextChangedListener(new TextWatcher(){
                public void beforeTextChanged(CharSequence s,int start,int count,int after){ }
                public void onTextChanged(CharSequence s,int start,int before,int count){name=s.toString();}
                public void afterTextChanged(Editable text){ }
            });
            TextView summary=new TextView(requireContext());
            try {summary.setText(algorithm ? IdeAlgorithmTemplate.summary(type) : IdeLinuxProfile.require(type).summary());
                IdeHelp.label(summary, getString(windows ? R.string.ide_windows_dependencies : algorithm ? R.string.ide_algorithm_summary : type.equals("java-console")
                ?R.string.ide_linux_java_dependencies:type.endsWith("-console")?R.string.ide_linux_cmd_dependencies:R.string.ide_linux_dependencies));}
            catch(Exception invalid){throw new IllegalStateException(invalid);}
            body.addView(summary,new LinearLayout.LayoutParams(-1,-2));
        }
    }
    @Override public void onSaveInstanceState(@NonNull Bundle out) {
        out.putBoolean("submitted",submitted);out.putInt("step",step);out.putString("name",name);out.putString("type",type);super.onSaveInstanceState(out);
    }
}
