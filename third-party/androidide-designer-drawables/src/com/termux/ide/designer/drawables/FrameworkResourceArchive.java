package com.termux.ide.designer.drawables;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.*;
import java.util.*;
import java.util.zip.*;

/** Native SDK conversion only. Never loads the classes contained in android.jar. */
final class FrameworkResourceArchive {
    private static final int LIMIT=24*1024*1024;
    static synchronized File prepare(File directory,File aapt,File platform,Map<String,String> environment)throws IOException {
        if(!aapt.canExecute()||!platform.isFile())throw new IOException("Prepare native AAPT2 and SDK platform first");
        if(!directory.isDirectory()&&!directory.mkdirs())throw new IOException("Cannot create framework table cache");
        if(!directory.getAbsoluteFile().equals(directory.getCanonicalFile()))throw new IOException("Symlinked framework cache");
        String identity=sha(platform)+sha(aapt);
        File receipt=new File(directory,identity+".sha256");
        if(receipt.isFile()&&receipt.length()==64&&receipt.getAbsoluteFile().equals(receipt.getCanonicalFile())) {
            String hash=new String(Files.readAllBytes(receipt.toPath()),StandardCharsets.US_ASCII);
            File table=new File(directory,"table-"+hash+".pb");
            if(hash.matches("[0-9a-f]{64}")&&table.isFile()&&table.length()<=LIMIT&&table.getAbsoluteFile().equals(table.getCanonicalFile())&&sha(table).equals(hash))return table;
        }
        File task=Files.createTempDirectory(directory.toPath(),"pending-").toFile();
        File archive=new File(task,"framework.zip"),partial=new File(task,"resources.pb");
        try {
            SystemLayoutArchive.run(task,environment,aapt.getPath(),"convert","--output-format","proto","-o",archive.getPath(),platform.getPath());
            try(ZipFile zip=new ZipFile(archive)) {
                ZipEntry entry=zip.getEntry("resources.pb");if(entry==null||entry.getSize()>LIMIT)throw new IOException("Framework resource table size limit");
                try(InputStream input=zip.getInputStream(entry);OutputStream output=new FileOutputStream(partial)) {
                    byte[] buffer=new byte[32768];int n,total=0;
                    while((n=input.read(buffer))!=-1){check();if((total+=n)>LIMIT)throw new IOException("Framework resource table size limit");output.write(buffer,0,n);}
                }
            }
            String hash=sha(partial);File table=new File(directory,"table-"+hash+".pb");
            if(table.exists()) {
                if(!table.isFile()||!table.getAbsoluteFile().equals(table.getCanonicalFile())||!sha(table).equals(hash))throw new IOException("Changed framework table cache");
            }else if(!partial.renameTo(table))throw new IOException("Cannot install framework table cache");
            File record=new File(task,"receipt");Files.write(record.toPath(),hash.getBytes(StandardCharsets.US_ASCII));
            if(!record.renameTo(receipt))throw new IOException("Cannot record framework table cache");
            return table;
        }finally{partial.delete();archive.delete();new File(task,"receipt").delete();task.delete();}
    }
    private static String sha(File file)throws IOException {
        try {
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream input=new FileInputStream(file)){byte[] buffer=new byte[32768];int n;while((n=input.read(buffer))!=-1){check();digest.update(buffer,0,n);}}
            StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",b&255));return hex.toString();
        }catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    private static void check()throws InterruptedIOException{if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Framework table preparation cancelled");}
    private FrameworkResourceArchive(){}
}
