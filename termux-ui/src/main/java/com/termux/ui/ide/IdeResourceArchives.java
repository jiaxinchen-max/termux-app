package com.termux.ui.ide;

import com.termux.ide.plugin.api.LayoutArchivePlugin;
import com.termux.ide.plugin.api.DrawablePlugin;
import com.termux.ide.plugin.api.ResourcePlugin;
import android.content.Context;
import android.content.res.Configuration;
import java.io.*;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** Shared capability dispatch; all resource compilation stays in the optional SDK engine. */
final class IdeResourceArchives {
    static ResourcePlugin selector(Context app,DrawablePlugin plugin)throws IOException {
        return selector(app, plugin, null, null);
    }

    static ResourcePlugin selector(Context app, DrawablePlugin plugin, ResourcePlugin.TableRegistry registry,
                                   String modelIdentity) throws IOException {
        ResourcePlugin compiler = plugin.resources();
        File framework = framework(app, plugin, compiler);
        if (registry == null && framework == null) return compiler;
        if (registry != null || compiler instanceof ResourcePlugin.LinkedPackageCompiler) {
            return new ResourcePlugin.PackageCompiler() {
                @Override public ResourcePlugin.Selection order(Configuration requested, String[] qualifiers) {
                    return compiler.order(requested, qualifiers);
                }
                @Override public ResourcePlugin.Snapshot compile(Configuration requested, Map<String,String> files) throws IOException {
                    return compileModule(requested, "", files);
                }
                @Override public ResourcePlugin.ModuleSnapshot compileModule(Configuration requested, String namespace,
                    Map<String,String> files) throws IOException {
                    return compilePackages(requested, namespace, files, Collections.emptyList());
                }
                @Override public ResourcePlugin.ModuleSnapshot compilePackages(Configuration requested, String namespace,
                    Map<String,String> files, List<ResourcePlugin.PackageValues> packages) throws IOException {
                    if (registry != null)
                        return registry.compile(modelIdentity, requested, namespace, files, packages, framework);
                    return ((ResourcePlugin.LinkedPackageCompiler) compiler)
                        .compileLinkedPackages(requested, namespace, files, packages, framework);
                }
            };
        }
        return new ResourcePlugin.ModuleCompiler() {
            @Override public ResourcePlugin.Selection order(Configuration requested, String[] qualifiers) {
                return compiler.order(requested, qualifiers);
            }
            @Override public ResourcePlugin.Snapshot compile(Configuration requested, Map<String,String> files) throws IOException {
                return compileModule(requested, "", files);
            }
            @Override public ResourcePlugin.ModuleSnapshot compileModule(Configuration requested, String namespace,
                Map<String,String> files) throws IOException {
                return ((ResourcePlugin.LinkedCompiler)compiler).compileLinked(requested, namespace, files, framework);
            }
        };
    }

    private static File framework(Context app, DrawablePlugin plugin, ResourcePlugin compiler) throws IOException {
        if (!(compiler instanceof ResourcePlugin.LinkedCompiler) ||
            !(plugin.layouts() instanceof LayoutArchivePlugin.FrameworkResources)) return null;
        IdeToolchain tools = new IdeToolchain(app);
        File platform = new File(tools.sdk, "platforms/android-34/android.jar");
        if (!tools.aapt2.canExecute() || !platform.isFile()) return null;
        return ((LayoutArchivePlugin.FrameworkResources)plugin.layouts()).prepareFramework(
            new File(app.getCodeCacheDir(), "ide-framework-tables"), tools.aapt2, platform, tools.environment(app));
    }
    static ResourcePlugin withPackages(ResourcePlugin compiler,java.util.List<ResourcePlugin.PackageValues> packages)throws IOException{
        if(packages.isEmpty())return compiler;
        if(!(compiler instanceof ResourcePlugin.PackageCompiler))throw new IOException("Update designer plugin for independent resource package tables");
        java.util.List<ResourcePlugin.PackageValues> snapshot=java.util.Collections.unmodifiableList(new java.util.ArrayList<>(packages));
        return new ResourcePlugin.ModuleCompiler(){
            @Override public ResourcePlugin.Selection order(Configuration requested,String[] qualifiers){return compiler.order(requested,qualifiers);}
            @Override public ResourcePlugin.Snapshot compile(Configuration requested,Map<String,String> files)throws IOException{return compileModule(requested,"",files);}
            @Override public ResourcePlugin.ModuleSnapshot compileModule(Configuration requested,String namespace,Map<String,String> files)throws IOException{return ((ResourcePlugin.PackageCompiler)compiler).compilePackages(requested,namespace,files,snapshot);}
        };
    }
    static File compile(LayoutArchivePlugin engine,File task,JSONObject files,String namespace,File aapt,File android,Map<String,String> environment)throws IOException{
        if(namespace.isEmpty())return engine.compileSnapshot(task,files,aapt,android,environment);
        if(!(engine instanceof LayoutArchivePlugin.ModuleResources))throw new IOException("Update designer plugin for module resource namespaces");
        return ((LayoutArchivePlugin.ModuleResources)engine).compileModuleSnapshot(task,files,namespace,aapt,android,environment);
    }

    static File compile(LayoutArchivePlugin engine, File task, JSONObject files, String namespace,
        List<ResourcePlugin.PackageValues> packages, IdeLinkedResourceIds linkedIds,
        File aapt, File platform, Map<String,String> environment) throws IOException {
        if (linkedIds != null && !namespace.isEmpty() && engine instanceof LayoutArchivePlugin.LinkedResourceIds) {
            String ids = linkedIds.snapshot();
            File archive = ((LayoutArchivePlugin.LinkedResourceIds) engine).compileLinkedPackageSnapshot(
                task, files, namespace, packages, linkedIds.applicationId, ids, aapt, platform, environment);
            linkedIds.assertUnchanged(ids);
            return archive;
        }
        if (!packages.isEmpty() && engine instanceof LayoutArchivePlugin.PackageResources) {
            return ((LayoutArchivePlugin.PackageResources) engine)
                .compilePackageSnapshot(task, files, namespace, packages, aapt, platform, environment);
        }
        return compile(engine, task, files, namespace, aapt, platform, environment);
    }
    private IdeResourceArchives(){}
}
