package com.termux.ui.ide;

import android.content.Context;
import java.io.File;
import org.json.*;

/** Adapts the selected module's original AGP inputs/result; merging runs in the optional JVM. */
final class IdeMergedManifest {
    private IdeMergedManifest() { }
    static IdeLayoutManifest detect(Context context,File project,File layout){
        try{
            IdeProjectModelStore store=new IdeProjectModelStore(context.getFilesDir());
            if(store.read(project)==null)return null;
            return fromModel(project,layout,store.readForLanguage(project,new IdeToolchain(context).identity()));
        }catch(Exception error){return IdeLayoutManifest.unavailable("AGP", "Synchronize the project before reading the merged Manifest.");}
    }
    static IdeLayoutManifest detect(Context context,IdeDiagnosticsSnapshot receipt)throws java.io.InterruptedIOException{
        IdeManifestSources sources = null;
        File transformed = null;
        try{
            IdeProjectModelStore store=new IdeProjectModelStore(context.getFilesDir());if(store.read(receipt.project)==null)return null;
            IdeToolchain tools=new IdeToolchain(context);JSONObject model=store.readForLanguage(receipt.project,tools.identity());
            sources=IdeManifestSources.fromModel(receipt.project,receipt.file,model,new File(tools.home,".gradle/caches"));
            if(sources==null)return fromModel(receipt.project,receipt.file,model);
            transformed = sources.transformedOutput();
            if (transformed != null && !receipt.manifestDraftUnder(receipt.project)) {
                sources.assertCurrent(context);
                String label = "AGP " + sources.owner + " · " + sources.variant;
                IdeLayoutManifest selected = transformed.isFile()
                    ? IdeLayoutManifest.readFile(receipt.project, transformed, label)
                    : IdeLayoutManifest.unavailable(label, "Build the selected variant to generate its final Manifest.");
                sources.assertCurrent(context);
                return selected.withInputs(java.util.Collections.singletonList(transformed));
            }
            sources.assertCurrent(context);JSONObject snapshot=sources.snapshot(receipt),merged=new IdeNativeLanguageClient().mergeManifests(context,receipt,snapshot);sources.assertCurrent(context);
            if(!snapshot.toString().equals(sources.snapshot(receipt).toString()))throw new java.io.IOException("Manifest inputs changed during preview preparation");
            if(!"agp-helper-8.6.1-v1".equals(merged.optString("engine")))throw new java.io.IOException("Unsupported Manifest merge result");
            return IdeLayoutManifest.parse("AGP "+sources.owner+" · "+sources.variant,merged.getString("xml")).withInputs(watched(sources, transformed));
        }catch(java.io.InterruptedIOException cancelled){throw cancelled;}
        catch(InterruptedException cancelled){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException("Manifest source merge cancelled");}
        catch(Exception error){return IdeLayoutManifest.unavailable("AGP",error.getMessage()==null?"Manifest source inputs unavailable":error.getMessage()).withInputs(watched(sources, transformed));}
    }

    private static java.util.List<File> watched(IdeManifestSources sources, File transformed) {
        java.util.List<File> inputs = new java.util.ArrayList<>();
        if (sources != null) inputs.addAll(sources.inputFiles());
        if (transformed != null) inputs.add(transformed);
        return inputs;
    }
    static java.util.List<File> watchFiles(Context context,File project,File layout){
        java.util.List<File> files=new java.util.ArrayList<>();
        try{
            IdeProjectModelStore store=new IdeProjectModelStore(context.getFilesDir());if(store.read(project)==null)return files;
            JSONObject model=store.readForLanguage(project,new IdeToolchain(context).identity());IdeModuleContexts.Module owner=new IdeModuleContexts(model).forResourceFile(layout);if(owner==null)return files;
            JSONArray modules=model.getJSONArray("modules");File root=project.getCanonicalFile();
            for(int i=0;i<modules.length();i++){
                JSONObject module=modules.getJSONObject(i);if(!owner.path.equals(module.getJSONObject("metadata").getString("projectPath")))continue;
                JSONObject inputs=module.optJSONObject("gradleResourceInputs"),manifest=inputs==null?null:inputs.optJSONObject("manifestInput");
                if(manifest==null)continue;String path=manifest.optString("path");if(path.length()>4096||path.isEmpty())continue;
                File candidate=new File(path).getAbsoluteFile(),real=candidate.getCanonicalFile();if(candidate.equals(real)&&real.getPath().startsWith(root.getPath()+File.separator))files.add(real);
            }
        }catch(Exception ignored){} // Invalid models remain rejected by detect/fromModel on reload.
        return files;
    }
    static IdeLayoutManifest fromModel(File project,File layout,JSONObject model)throws Exception{
        IdeModuleContexts.Module owner=new IdeModuleContexts(model).forResourceFile(layout);
        if(owner==null||!owner.type.equals("Android"))return null;
        JSONArray modules=model.getJSONArray("modules");
        for(int i=0;i<modules.length();i++){
            JSONObject module=modules.getJSONObject(i);
            if(!owner.path.equals(module.getJSONObject("metadata").getString("projectPath")))continue;
            String source="AGP "+owner.path+" · "+owner.variant;
            JSONObject inputs=module.optJSONObject("gradleResourceInputs");
            // Older models/AGP versions keep the existing same-source Manifest behavior.
            if(inputs==null||!inputs.has("manifestInput"))return null;
            if(!"ok".equals(inputs.optString("status"))||!IdeGradleResourceInputs.supportsAgp(inputs.optString("agp"))||!owner.variant.equals(inputs.optString("variant")))
                return IdeLayoutManifest.unavailable(source,"Merged Manifest inputs unavailable. Synchronize with a supported AGP version.");
            JSONObject manifest=inputs.optJSONObject("manifestInput");
            if(manifest==null||!"ok".equals(manifest.optString("status"))||!"AGP SingleArtifact.MERGED_MANIFEST".equals(manifest.optString("engine"))||!owner.variant.equals(manifest.optString("variant")))
                return IdeLayoutManifest.unavailable(source,"Merged Manifest artifact unavailable; synchronize again.");
            String path=manifest.getString("path");if(path.length()>4096)return IdeLayoutManifest.unavailable(source,"Manifest path limit");
            File file=new File(path);if(!file.isFile())return IdeLayoutManifest.unavailable(source,"Build the selected variant before reading its merged Manifest.");
            return IdeLayoutManifest.readFile(project,file,source);
        }
        return null;
    }
}
