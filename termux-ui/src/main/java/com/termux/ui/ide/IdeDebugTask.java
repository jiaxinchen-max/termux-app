package com.termux.ui.ide;

import android.content.Context;
import android.os.*;
import com.termux.ui.components.DownloadControl;
import com.termux.ui.wine.service.NativePrefixAssets;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;
import java.util.regex.*;

/** Service-side launch orchestration. One native supervisor owns adapter, inferior and GUI children. */
@androidx.annotation.RequiresApi(26)
final class IdeDebugTask {
    private IdeDebugTask(){}
    static void copy(Context context,String asset,File file)throws IOException {
        try(InputStream in=context.getAssets().open(asset)){Files.copy(in,file.toPath(),StandardCopyOption.REPLACE_EXISTING);}
    }
    static File javaInit(File directory,File build)throws IOException {
        File init=new File(directory,"debug-java.init.gradle");
        String path=build.getPath().replace("\\","\\\\").replace("'","\\'");
        Files.write(init.toPath(),("allprojects { p ->\n p.buildDir = p == rootProject ? new File('"+path+"') : new File('"+path+"', 'modules' + p.path.replace(':', '/'))\n p.tasks.withType(JavaCompile).configureEach { options.debug = true; options.debugOptions.debugLevel = 'source,lines,vars' }\n}\n").getBytes(StandardCharsets.UTF_8));return init;
    }
    private static String digest(File file)throws Exception {
        java.security.MessageDigest hash=java.security.MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){byte[] bytes=new byte[65536];for(int n;(n=in.read(bytes))>=0;)hash.update(bytes,0,n);}
        StringBuilder hex=new StringBuilder();for(byte value:hash.digest())hex.append(String.format(Locale.ROOT,"%02x",value&255));return hex.toString();
    }
    static String artifact(File executable,boolean java)throws Exception {
        if(!java)return digest(executable);
        File root=executable.getParentFile().getParentFile().getCanonicalFile();Map<String,String> files=new TreeMap<>();long total=0;
        try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())) {
            Iterator<Path> iterator=paths.iterator();
            while(iterator.hasNext()) {
                Path path=iterator.next();if(Files.isSymbolicLink(path))throw new IOException("Debug distribution contains a symbolic link");
                if(!Files.isRegularFile(path))continue;
                if(files.size()>=2048||(total+=Files.size(path))>512L*1024*1024)throw new IOException("Debug distribution snapshot exceeds limit");
                files.put(root.toPath().relativize(path).toString(),digest(path.toFile()));
            }
        }
        StringBuilder snapshot=new StringBuilder();files.forEach((path,hash)->snapshot.append(path).append('\0').append(hash).append('\n'));return IdeBreakpointStore.hash(snapshot.toString());
    }
    private static String artifact(IdeLinuxProject project, File executable)throws Exception {
        if(project.profile!=IdeLinuxProfile.WINDOWS)return artifact(executable,project.profile==IdeLinuxProfile.JAVA);
        String name=executable.getName();
        File symbols=IdeLinuxProject.inside(project.build,new File(executable.getParentFile(),name.substring(0,name.length()-4)+".pdb"));
        if(!symbols.isFile())throw new IOException("The Windows Debug build did not produce "+symbols.getName());
        return IdeBreakpointStore.hash(digest(executable)+digest(symbols));
    }
    private static void unchanged(IdeLinuxProject project,IdeDebugSources sources,File executable,String digest)throws Exception {
        if(!sources.fingerprint().equals(IdeDebugSources.capture(project.root).fingerprint())||!digest.equals(artifact(project,executable)))throw new IOException("Source or debug artifact changed during setup. Save and debug again.");
    }
    interface Ready { void ready() throws Exception; }
    static int linux(Context context,IdeLinuxProject project,IdeToolchain tools,String request,File directory,
                     IdeLinuxProject.Target target,IdeLinuxBuild.Runner runner,IdeDebugSources sources,
                     BooleanSupplier cancelled,Runnable terminalStarted,Ready programReady)throws Exception {
        if(!sources.fingerprint().equals(IdeDebugSources.capture(project.root).fingerprint()))throw new IOException("Source changed during debug build. Save and debug again.");
        boolean java=project.profile==IdeLinuxProfile.JAVA;
        boolean wine=project.profile==IdeLinuxProfile.WINDOWS;
        List<String> required=java?Arrays.asList("mkfifo","bash"):wine?Arrays.asList("mkfifo","bash","python"):Arrays.asList("mkfifo","gdb","bash");
        for(String tool:required)
            if(!new File(tools.prefix,"bin/"+tool).canExecute())throw new IOException("Debug requires Termux "+tool+". Prepare the matching tools first.");
        File executable=project.requireTarget(target.name,true).executable;
        if(java&&!IdeLinuxProject.read(executable,1024*1024).contains("JAVA_OPTS"))throw new IOException("The application launcher does not support target-only JVM debug options.");
        String artifactDigest=artifact(project,executable);
        Properties snapshot=new Properties();snapshot.setProperty("executable",executable.getCanonicalPath());snapshot.setProperty("source",sources.fingerprint());snapshot.setProperty("artifact",artifactDigest);
        try(OutputStream out=new FileOutputStream(new File(directory,"debug-snapshot.properties"))){snapshot.store(out,null);}
        File helper=null;
        if(java) {
            int code=runner.run(Arrays.asList(new File(tools.javaHome,"bin/java").getPath(),"--add-modules","jdk.jdi","-version"));
            if(code!=0)throw new IOException("The selected JDK does not provide jdk.jdi.");
            helper=IdeToolingRuntime.prepareDebugAgent(context,
                ()->cancelled.getAsBoolean()?DownloadControl.Decision.CANCEL:DownloadControl.Decision.CONTINUE,
                (done,total)->{});
        }
        if(runner.run(Arrays.asList(new File(tools.prefix,"bin/mkfifo").getPath(),"-m","600",new File(directory,"debug.events").getPath(),new File(directory,"debug.commands").getPath()))!=0)
            throw new IOException("Cannot create private debug channels");
        String launcher=wine?"wine-debug.sh":"debug-program.sh";
        File program=new File(directory,launcher);copy(context,"ide/"+launcher,program);
        if(!program.setExecutable(true,true))throw new IOException("Cannot prepare debugger launcher");
        File wineAssets=null;
        String wineIdentity=null;
        if(wine) {
            try {
                wineAssets=NativePrefixAssets.requireInstalled(context,"glibc_wine_10.0");
                wineIdentity=NativePrefixAssets.bundleSha256(context,"glibc_wine_10.0");
            } catch(IOException missing) {
                throw new IOException(context.getString(com.termux.ui.R.string.ide_wine_debug_runtime_missing),missing);
            }
            for(String asset:Arrays.asList("restore_wine_prefix.py","wine_font_registry.py","zink_runtime.sh","native_runtime_components.sh"))
                copy(context,"local-games/"+asset,new File(directory,asset));
        }
        if(project.profile.graphics) {
            File source=new File(directory,"linux-window.c");copy(context,"ide/linux-window.c",source);
            if(runner.run(Arrays.asList(new File(tools.prefix,"bin/clang").getPath(),"-std=c11","-O2",source.getPath(),"-lX11","-o",new File(directory,"linux-window").getPath()))!=0)
                throw new IOException("Cannot prepare the graphical debug window");
            copy(context,"ide/linux-run.sh",new File(directory,"linux-run.sh"));
        }
        IdeDebugSession debug=IdeDebugSession.begin(context,project.root,request,java,sources);
        CompletableFuture<IdeLinuxConsole.Result> ended=new CompletableFuture<>();
        Exception failure=null;
        try {
            debug.phase("connecting","");
            IdeDebugBackend backend=java?new IdeJdiBackend(directory,ended::isDone,debug::event)
                :wine?new IdeWineDbgBackend(directory,ended::isDone,debug::event):new IdeGdbBackend(directory,ended::isDone,debug::event);
            debug.backend(backend);
            Map<String,String> env=new HashMap<>(tools.environment(context));
            env.put("IDE_JOB_DIR",directory.getPath());env.put("TERM","xterm-256color");env.put("PREFIX",tools.prefix.getPath());
            env.put("IDE_DEBUG_KIND",java?"java":"native");env.put("IDE_DEBUG_EXECUTABLE",executable.getPath());
            if(helper!=null)env.put("IDE_DEBUG_HELPER",helper.getPath());
            if(wine) {
                IdeProjectCapabilities.WINDOWS_NATIVE.configureEnvironment(env);
                Path drive=context.getFilesDir().getCanonicalFile().toPath();
                Path executablePath=executable.toPath();
                if(!executablePath.startsWith(drive))throw new IOException("Windows debug executable is outside the Wine project drive.");
                env.put("IDE_WINE_TARGET",drive.relativize(executablePath).toString());
                env.put("IDE_WINE_PREFIX_ASSETS",wineAssets.getPath());
                env.put("IDE_WINE_PREFIX_IDENTITY",wineIdentity);
            }
            env.remove("JAVA_TOOL_OPTIONS");env.remove("JDK_JAVA_OPTIONS");env.remove("_JAVA_OPTIONS");
            env.put("IDE_LINUX_DISPLAY",IdeLinuxWindow.DEFAULT_SIZE);
            env.put("IDE_X_SERVER",com.termux.ui.runtime.XServerBackendSelection.read(new com.termux.ui.data.GameStoragePaths(context.getFilesDir())).getStorageValue());
            if(java){env.remove("ANDROID_HOME");env.remove("ANDROID_SDK_ROOT");env.remove("IDE_AAPT2");}
            if(!project.profile.graphics){env.remove("DISPLAY");env.remove("WAYLAND_DISPLAY");}
            List<String> programArgs=new ArrayList<>(Arrays.asList(new File(tools.prefix,"bin/bash").getPath()));
            if(project.profile.graphics)programArgs.add(new File(directory,"linux-run.sh").getPath());programArgs.add(program.getPath());
            if(!java&&!wine)programArgs.add(0,"--debug-tty");
            List<String> command=IdeSupervisor.command(context,directory,programArgs);
            CompletableFuture<IdeLinuxConsole.Session> started=new CompletableFuture<>();
            new Handler(Looper.getMainLooper()).post(()->{
                try {if(cancelled.getAsBoolean())throw new InterruptedException();
                    IdeLinuxConsole.Session s=IdeLinuxConsole.start(context,request,new File(command.get(0)),project.root,command.toArray(new String[0]),env);
                    terminalStarted.run();s.completion.whenComplete((r,e)->{if(e==null)ended.complete(r);else ended.completeExceptionally(e);});started.complete(s);
                }catch(Exception|LinkageError error){started.completeExceptionally(error);}
            });
            IdeLinuxConsole.Session console=started.get(5,TimeUnit.SECONDS);
            if(java) {
                int port=port(console,cancelled);backend.call("attach",Integer.toString(port),"waiting");
                long epoch=debug.awaitEntry();unchanged(project,sources,executable,artifactDigest);debug.synchronizeBreakpoints();backend.call("continue",Long.toString(epoch));
            } else if(wine) {
                backend.call("attach");
                unchanged(project,sources,executable,artifactDigest);
                debug.synchronizeBreakpoints();
                backend.call("start");
            } else {
                File tty=new File(directory,"debug.tty");waitFile(tty,ended,cancelled,45);
                String device=IdeLinuxProject.read(tty,256).trim();
                if(!device.matches("/dev/pts/[0-9]+"))throw new IOException("Invalid inferior PTY");
                backend.call("attach",executable.getPath(),device);unchanged(project,sources,executable,artifactDigest);debug.synchronizeBreakpoints();backend.call("start");
            }
            debug.ready();programReady.ready();
            for(;;) {
                if(cancelled.getAsBoolean()||debug.isStopping()) {
                    try{debug.requestStop().get(3,TimeUnit.SECONDS);}catch(Exception ignored){}
                    IdeSupervisor.stop(directory);
                }
                if(debug.failure()!=null&&!ended.isDone())throw new IOException(debug.failure());
                try{
                    IdeLinuxConsole.Result result=ended.get(200,TimeUnit.MILLISECONDS);IdeLinuxConsole.save(directory,result.output);return result.exit;
                }catch(TimeoutException waiting){}
            }
        }catch(Exception error){
            failure=error;
            File diagnostic=new File(directory,"debug-agent.log");
            if(ended.isDone()&&!ended.isCompletedExceptionally()) {
                IdeLinuxConsole.Result result=ended.getNow(null);
                if(result!=null)try{IdeLinuxConsole.save(directory,result.output);}catch(IOException ignored){}
            }
            if(diagnostic.isFile()&&diagnostic.length()>0&&diagnostic.length()<=65536){
                String detail=IdeLinuxProject.read(diagnostic,65536).trim();
                if(!detail.isEmpty()){failure=new IOException(error.getMessage()+"\n"+detail,error);throw failure;}
            }
            throw error;
        }
        finally {debug.finish(failure);}
    }
    private static int port(IdeLinuxConsole.Session session,BooleanSupplier cancelled)throws Exception {
        Pattern listening=Pattern.compile("Listening for transport dt_socket at address: (?:127\\.0\\.0\\.1:)?([0-9]+)");
        long deadline=SystemClock.elapsedRealtime()+20000;
        while(SystemClock.elapsedRealtime()<deadline) {
            if(cancelled.getAsBoolean())throw new InterruptedException();
            CompletableFuture<String> text=new CompletableFuture<>();
            new Handler(Looper.getMainLooper()).post(()->{try{text.complete(session.terminal==null?session.result==null?"":session.result.output:session.terminal.getEmulator().getScreen().getTranscriptText());}catch(Exception e){text.completeExceptionally(e);}});
            Matcher match=listening.matcher(text.get(2,TimeUnit.SECONDS));
            if(match.find())return Integer.parseInt(match.group(1));
            if(session.completion.isDone())throw new IOException("Debug JVM exited before listening. Check the console output.");
            Thread.sleep(50);
        }
        throw new IOException("Debug JVM did not start a JDWP listener within 20 seconds");
    }
    static void waitFile(File file,CompletableFuture<?> ended,BooleanSupplier cancelled,int seconds)throws Exception {
        long deadline=SystemClock.elapsedRealtime()+seconds*1000L;
        while(!file.isFile()||file.length()==0) {
            if(cancelled.getAsBoolean())throw new InterruptedException();
            if(ended.isDone()||SystemClock.elapsedRealtime()>deadline)throw new IOException("Debugger startup did not complete; check task output");Thread.sleep(50);
        }
    }
}
