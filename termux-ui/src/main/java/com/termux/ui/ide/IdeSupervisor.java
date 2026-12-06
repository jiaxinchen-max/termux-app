package com.termux.ui.ide;

import android.content.Context;
import android.os.Build;
import android.os.Process;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** IDE-local native process owner. Signals never target a remembered bare PID. */
public final class IdeSupervisor {
    private IdeSupervisor() { }
    @androidx.annotation.RequiresApi(26)
    public static synchronized File executable(Context context) throws Exception {
        for (String abi : Build.SUPPORTED_ABIS) {
            if (abi.contains("64") != Process.is64Bit()) continue;
            String asset = "ide/native/" + abi + "/supervisor";
            String expected;
            try (InputStream in = context.getAssets().open(asset + ".sha256")) {
                expected = new String(read(in, 128), java.nio.charset.StandardCharsets.US_ASCII).trim();
            } catch (FileNotFoundException absent) { continue; }
            if (!expected.matches("[0-9a-f]{64}")) throw new IOException("Invalid supervisor digest.");
            File directory = new File(context.getFilesDir(), "ide-native/" + expected);
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot prepare process supervisor.");
            File target = new File(directory, "supervisor");
            if (!target.isFile() || !expected.equals(hash(Files.readAllBytes(target.toPath())))) {
                byte[] bytes;
                try (InputStream in = context.getAssets().open(asset)) { bytes = read(in, 1024 * 1024); }
                if (!expected.equals(hash(bytes))) throw new IOException("Supervisor checksum mismatch.");
                File temporary = new File(directory, "supervisor.tmp");
                Files.write(temporary.toPath(), bytes);
                if (!temporary.setExecutable(true, true)) throw new IOException("Cannot enable process supervisor.");
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            if (!target.canExecute()) throw new IOException("Process supervisor is not executable.");
            return target;
        }
        throw new IOException("No process supervisor for this ABI. Rebuild the APK for this device.");
    }
    private static byte[] read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buffer = new byte[8192];
        for (int n; (n=in.read(buffer))!=-1;) {
            if(out.size()+n>limit)throw new IOException("Supervisor asset is too large.");
            out.write(buffer,0,n);
        }
        return out.toByteArray();
    }
    private static String hash(byte[] bytes) throws Exception {
        StringBuilder out = new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))out.append(String.format(Locale.ROOT,"%02x",b&255));
        return out.toString();
    }
    static String birth(int pid) throws IOException {
        String stat=IdeLinuxProject.read(new File("/proc/"+pid+"/stat"),16384);
        String[] fields=stat.substring(stat.lastIndexOf(')')+2).trim().split(" +");
        if(fields.length<20||!fields[19].matches("[0-9]+"))throw new IOException("Cannot identify process owner.");
        return fields[19];
    }
    @androidx.annotation.RequiresApi(26)
    public static List<String> command(Context context, File directory, List<String> program) throws Exception {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create supervisor receipt directory.");
        for(String name:Arrays.asList("supervisor.properties","supervisor.result","supervisor.phase","supervisor.cancel"))
            Files.deleteIfExists(new File(directory,name).toPath());
        List<String> command=new ArrayList<>(Arrays.asList(executable(context).getPath(),Integer.toString(Process.myPid()),
            birth(Process.myPid()),directory.getCanonicalPath(),"--"));
        command.addAll(program);return command;
    }
    private static Properties properties(File file) throws IOException {
        Properties value=new Properties();
        if(file.isFile())try(InputStream input=new FileInputStream(file)){value.load(input);}
        return value;
    }
    public static boolean running(File directory) throws IOException {
        Properties owner=properties(new File(directory,"supervisor.properties"));
        try {
            int pid=Integer.parseInt(owner.getProperty("pid","0"));
            if(pid<=1||!Objects.equals(owner.getProperty("birth"),birth(pid)))return false;
            String[] command=IdeLinuxProject.read(new File("/proc/"+pid+"/cmdline"),16384).split("\u0000");
            return command.length>4&&new File(command[0]).getName().equals("supervisor")
                &&command[3].equals(directory.getCanonicalPath())&&command[4].equals("--");
        } catch(FileNotFoundException gone){return false;}
        catch(NumberFormatException invalid){return false;}
    }
    public static void stop(File directory) {
        try {
            // A persistent request also covers cancellation before native readiness.
            // The owner signals its own children; Java never signals a stale PID.
            if(directory.isDirectory())new File(directory,"supervisor.cancel").createNewFile();
        } catch(Exception ignored){ }
    }
    public static boolean complete(File directory) throws IOException {
        Properties owner=properties(new File(directory,"supervisor.properties"));
        Properties result=properties(new File(directory,"supervisor.result"));
        return owner.containsKey("pid")&&owner.containsKey("birth")&&"complete".equals(result.getProperty("cleanup"))
            &&owner.getProperty("pid").equals(result.getProperty("pid"))&&owner.getProperty("birth").equals(result.getProperty("birth"));
    }
    public static boolean awaitCleanup(File directory, long timeout) throws Exception {
        stop(directory);
        long deadline=android.os.SystemClock.elapsedRealtime()+timeout;
        do {
            if(complete(directory)&&!running(directory))return true;
            Thread.sleep(50);
        }while(android.os.SystemClock.elapsedRealtime()<deadline);
        return complete(directory)&&!running(directory);
    }
}
