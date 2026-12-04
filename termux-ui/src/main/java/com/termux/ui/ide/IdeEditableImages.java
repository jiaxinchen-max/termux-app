package com.termux.ui.ide;

import android.content.Context;
import android.content.res.Configuration;
import com.termux.ide.plugin.api.LayoutArchivePlugin;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** Owns one optional SDK image archive. No decoding or resource selection in the host. */
final class IdeEditableImages implements AutoCloseable {
    @FunctionalInterface
    interface ThemeSelection {
        String select(LayoutArchivePlugin.Images images) throws IOException;
    }

    final LayoutArchivePlugin.Images images;
    private final File directory;
    private final String theme,editedXml;
    private final Configuration profile;
    private final AtomicBoolean closed=new AtomicBoolean();
    private IdeEditableImages(File directory,LayoutArchivePlugin.Images images,String theme,Configuration profile,String editedXml){
        this.directory=directory;this.images=images;this.theme=theme;this.editedXml=editedXml;this.profile=new Configuration(profile);
    }
    static IdeEditableImages prepare(Context app,IdeDiagnosticsSnapshot receipt,LayoutArchivePlugin engine,JSONObject source,String theme,Configuration profile)throws Exception{return prepare(app,receipt,engine,source,theme,profile,"");}
    static IdeEditableImages prepare(Context app,IdeDiagnosticsSnapshot receipt,LayoutArchivePlugin engine,JSONObject source,String theme,Configuration profile,String namespace)throws Exception{
        return prepare(app,receipt,engine,source,theme,profile,namespace,"");
    }
    static IdeEditableImages prepare(Context app,IdeDiagnosticsSnapshot receipt,LayoutArchivePlugin engine,JSONObject source,String theme,Configuration profile,String namespace,String editedXml)throws Exception{
        return prepare(app,receipt,engine,source,theme,profile,namespace,editedXml,Collections.emptyList(),null);
    }
    static IdeEditableImages prepare(Context app,IdeDiagnosticsSnapshot receipt,LayoutArchivePlugin engine,JSONObject source,String theme,Configuration profile,String namespace,String editedXml,List<com.termux.ide.plugin.api.ResourcePlugin.PackageValues> packages,IdeLinkedResourceIds linkedIds)throws Exception{
        return prepare(app, receipt, engine, source, theme, profile, namespace, editedXml, packages, linkedIds, null);
    }
    static IdeEditableImages prepare(Context app,IdeDiagnosticsSnapshot receipt,LayoutArchivePlugin engine,JSONObject source,String theme,Configuration profile,String namespace,String editedXml,List<com.termux.ide.plugin.api.ResourcePlugin.PackageValues> packages,IdeLinkedResourceIds linkedIds,ThemeSelection selection)throws Exception{
        if(engine==null)throw new IOException("Update the designer plugin for editable images");
        JSONObject files=source==null?IdeLayoutSourceSets.resourceSnapshot(app,receipt):new JSONObject(source.toString());
        for(Iterator<String> keys=files.keys();keys.hasNext();)if(keys.next().matches(".*/(?:"+LayoutArchivePlugin.ROOT+"|ide_preview_editable)\\.xml"))throw new IOException("Reserved native preview resource name");
        if(!editedXml.isEmpty())files.put("layout/ide_preview_editable.xml",editedXml);
        files.put("layout/"+LayoutArchivePlugin.ROOT+".xml","<View xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='1px' android:layout_height='1px'/>");
        File root=new File(app.getCacheDir(),"ide-editable-images");if(!root.isDirectory()&&!root.mkdirs())throw new IOException("Cannot create editable image storage");
        File directory=new File(root,UUID.randomUUID().toString());if(!directory.mkdir())throw new IOException("Cannot create editable image task");
        boolean success=false;LayoutArchivePlugin.Images images=null;
        try{
            check();IdeToolchain tools=new IdeToolchain(app);
            File platform=new File(tools.sdk,"platforms/android-34/android.jar");
            File archive=IdeResourceArchives.compile(engine,directory,files,namespace,packages,linkedIds,tools.aapt2,platform,tools.environment(app));
            check();images=engine.openImages(app,archive,theme,profile);check();
            if(images==null)throw new IOException("Missing editable image archive implementation");
            if (selection != null) {
                String selected = selection.select(images);
                check();
                if (!theme.equals(selected)) {
                    LayoutArchivePlugin.Images previous = images;
                    LayoutArchivePlugin.Images replacement = engine.openImages(app, archive, selected, profile);
                    if (replacement == null) throw new IOException("Missing editable image archive implementation");
                    images = replacement;
                    previous.close();
                    theme = selected;
                }
            }
            check();
            IdeEditableImages result=new IdeEditableImages(directory,images,theme,profile,editedXml);success=true;return result;
        }finally{if(!success){if(images!=null)images.close();delete(directory);}}
    }
    boolean matches(String selected,Configuration requested){return !closed.get()&&theme.equals(selected)&&profile.equals(requested);}
    String theme() { return theme; }
    boolean matchesXml(String xml){return editedXml.equals(xml);}
    @Override public void close(){
        if(!closed.compareAndSet(false,true))return;
        try{images.close();}finally{Thread cleanup=new Thread(()->delete(directory),"ide-image-cleanup");cleanup.setDaemon(true);cleanup.start();}
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Editable image preparation cancelled");}
    private static void delete(File file){try{if(file.isDirectory()&&!java.nio.file.Files.isSymbolicLink(file.toPath()))for(File child:Optional.ofNullable(file.listFiles()).orElse(new File[0]))delete(child);java.nio.file.Files.deleteIfExists(file.toPath());}catch(IOException ignored){}}
}
