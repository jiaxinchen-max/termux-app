package com.termux.ui.ide;

import android.content.Context;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** Per-job init script. Does not edit project sources or affect non-debuggable builds. */
public final class IdeLogInjection {
    public static final String PREFERENCES="termux_ide",ENABLED="inject_runtime_logs";
    public static boolean enabled(Context context){return context.getSharedPreferences(PREFERENCES,0).getBoolean(ENABLED,false);}
    static File prepare(Context context,File job,DownloadControl control,IdeToolingRuntime.Progress progress)throws Exception {
        File component=IdeToolingRuntime.prepareLogSender(context,control,progress),aar=new File(job,"termux-ide-logsender.aar");
        try(InputStream in=new FileInputStream(component);OutputStream out=new FileOutputStream(aar)){byte[] buffer=new byte[16384];int n;while((n=in.read(buffer))!=-1){if(control.currentDecision()!=DownloadControl.Decision.CONTINUE)throw new InterruptedException();out.write(buffer,0,n);}}
        File init=new File(job,"logsender.init.gradle");Files.write(init.toPath(),script(aar.getAbsolutePath()).getBytes(StandardCharsets.UTF_8));return init;
    }
    static String script(String path){
        String quoted="'"+path.replace("\\","\\\\").replace("'","\\'")+"'";
        return "// Termux AndroidIDE LogSender: opt-in, debuggable application build types only.\n"+
            "gradle.beforeProject { p -> p.plugins.withId('com.android.application') {\n"+
            "  p.afterEvaluate { p.extensions.getByName('android').buildTypes.each { bt ->\n"+
            "    if (bt.debuggable) { p.dependencies.add(bt.name + 'RuntimeOnly', p.files("+quoted+")) }\n"+
            "  } }\n} }\n";
    }
    private IdeLogInjection(){}
}
