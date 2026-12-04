package com.termux.ui.ide;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.termux.ide.plugin.api.DrawablePlugin;
import com.termux.ide.plugin.api.LayoutArchivePlugin;
import com.termux.ui.R;
import com.termux.ui.activity.FrostedDialogBuilder;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

/** Owns a read-only native rendering snapshot; the designer/editor retain all edit history. */
final class IdeSystemLayoutPreview {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Context context;
    private final IdeLayoutDesigner.Pending pending;
    private final String xml,theme;
    private final Configuration profile;
    private final FrameLayout surface;
    private final AlertDialog dialog;
    private final Thread worker;
    private volatile boolean closed;
    private DrawablePlugin rendererPlugin;

    IdeSystemLayoutPreview(Context context,IdeLayoutDesigner.Pending pending){
        this.context=context;this.pending=pending;xml=pending.model.xml();theme=pending.previewTheme;
        Configuration prepared=pending.resources.configuration();
        profile=prepared==null?pending.profile(context):prepared;
        surface=new FrameLayout(context);surface.setTag("ide-system-layout-preview");surface.setMinimumHeight((int)(240*context.getResources().getDisplayMetrics().density));TextView progress=new TextView(context);progress.setText(R.string.ide_designer_system_preparing);progress.setPadding(24,24,24,24);surface.addView(progress);
        dialog=new FrostedDialogBuilder(context,R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_designer_system_preview).setView(surface).setNegativeButton(android.R.string.cancel,(d,w)->close()).create();
        worker=new Thread(this::prepare,"ide-system-layout-preview");dialog.setOnDismissListener(d->close());dialog.show();worker.start();
    }
    void close(){if(closed)return;closed=true;worker.interrupt();main.removeCallbacksAndMessages(null);try{IdeLayoutPreview.clear(surface,rendererPlugin);}catch(RuntimeException cleanup){android.util.Log.w("IdeSystemLayoutPreview","Cannot release preview",cleanup);}dialog.dismiss();}
    private void prepare(){
        File task=null;
        try{
            IdeLayoutSourceSets sourceSets=pending.sourceSets;
            Context app=context.getApplicationContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,()->closed?DownloadControl.Decision.CANCEL:DownloadControl.Decision.CONTINUE,(a,b)->{});
            LayoutArchivePlugin engine=plugin.layouts();if(engine==null)throw new IOException("Update the verified designer plugin for system preview");
            if(sourceSets!=null)sourceSets.assertCurrent(app);
            JSONObject input=IdeLayoutSourceSets.resourceSnapshot(app,pending.receipt);
            if(sourceSets!=null)sourceSets.assertCurrent(app);
            JSONObject files=input;
            String relative=pending.receipt.file.getParentFile().getName()+"/"+pending.receipt.file.getName();files.put(relative,xml);
            for(Iterator<String> keys=files.keys();keys.hasNext();)if(keys.next().endsWith("/"+LayoutArchivePlugin.ROOT+".xml"))throw new IOException("Reserved native preview layout name");files.put("layout/"+LayoutArchivePlugin.ROOT+".xml",xml);
            if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");File root=new File(app.getCacheDir(),"ide-resource-previews");if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Cannot create resource preview storage");task=new File(root,UUID.randomUUID().toString());if(!task.mkdir())throw new IOException("Cannot create resource preview task");
            IdeToolchain tools=new IdeToolchain(app);File platform=new File(tools.sdk,"platforms/android-34/android.jar");
            IdeResourcePackageInputs packageInputs=null;JSONObject packageSnapshot=null;List<com.termux.ide.plugin.api.ResourcePlugin.PackageValues> packages=Collections.emptyList();
            boolean archiveFiles=engine instanceof LayoutArchivePlugin.FilePackageResources;
            if(engine instanceof LayoutArchivePlugin.PackageResources&&sourceSets!=null){
                JSONObject model=new IdeProjectModelStore(app.getFilesDir()).readForLanguage(pending.receipt.project,tools.identity());
                packageInputs=IdeResourcePackageInputs.fromModel(pending.receipt.project,pending.receipt.file,model,new File(tools.home,".gradle/caches"));packageSnapshot=packageInputs.snapshot(pending.receipt,archiveFiles);
                packages=packageInputs.compile(app,pending.receipt,packageSnapshot,plugin.resources(),profile,archiveFiles);
            }
            File apk=IdeResourceArchives.compile(engine,task,files,sourceSets==null?"":sourceSets.namespace,packages,
                sourceSets==null?null:sourceSets.linkedIds,tools.aapt2,platform,tools.environment(app));
            if(sourceSets!=null)sourceSets.assertCurrent(app);
            if(packageInputs!=null&&!packageSnapshot.toString().equals(packageInputs.snapshot(pending.receipt,archiveFiles).toString()))throw new IOException("Resource package inputs changed during system preview preparation");
            // The UI consumes resources before worker-side cleanup. No source or APK survives closing.
            java.util.concurrent.CountDownLatch inflated=new java.util.concurrent.CountDownLatch(1);
            main.post(()->{
                try{
                    if(closed)return;
                    if(!pending.model.xml().equals(xml)){
                        showError(new IOException("Designer draft changed; reopen system preview"));
                        return;
                    }
                    rendererPlugin=plugin;
                    View view=engine.inflate(app,apk,theme,profile);
                    IdeLayoutPreview.clear(surface,rendererPlugin);
                    surface.addView(view,new FrameLayout.LayoutParams(-1,-1));
                    if(!theme.isEmpty()){
                        android.graphics.drawable.Drawable background=IdeLayoutPreview.windowBackground(view.getContext());
                        if(background!=null)IdeLayoutPreview.setCanvasBackground(view,background);
                    }
                }catch(Exception|LinkageError error){if(!closed)showError(error);}
                finally{inflated.countDown();}
            });
            while(!inflated.await(100,java.util.concurrent.TimeUnit.MILLISECONDS))if(closed)break;
            // Keep the archive while native Resources may lazily load a drawable after initial inflation.
            while(!closed&&!Thread.currentThread().isInterrupted())Thread.sleep(100);
        }catch(InterruptedException ignored){Thread.currentThread().interrupt();}
        catch(Exception|LinkageError error){if(!closed)main.post(()->{if(!closed)showError(error);});}
        finally{if(task!=null)delete(task);}
    }
    private void showError(Throwable error){android.util.Log.w("IdeSystemLayoutPreview","Cannot render system preview",error);try{IdeLayoutPreview.clear(surface,rendererPlugin);}catch(RuntimeException cleanup){error.addSuppressed(cleanup);}TextView text=new TextView(context);text.setPadding(24,24,24,24);String message=error instanceof IdeProjectModelStore.StaleModelException?context.getString(R.string.ide_model_stale):error instanceof IdeLayoutSourceSets.MissingDependencyResourcesException?context.getString(R.string.ide_designer_dependency_build_required):error.getMessage();text.setText(context.getString(R.string.ide_designer_system_error,message==null?error.getClass().getSimpleName():message));surface.addView(text);}
    private static void delete(File file){try{if(file.getAbsoluteFile().equals(file.getCanonicalFile())&&file.isDirectory())for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))delete(child);file.delete();}catch(IOException ignored){}}
}
