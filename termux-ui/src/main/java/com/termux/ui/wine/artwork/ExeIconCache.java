package com.termux.ui.wine.artwork;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.importer.GameImportValidation;
import com.termux.ui.wine.importer.SafGameRootUri;
import com.termux.ui.wine.importer.SafPermissionManager;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.Set;

/** Background-only, read-only EXE access. Generated artwork is disposable, never a manual cover. */
final class ExeIconCache {
    private static final Object LOCK = new Object();
    private static final long MAX_STREAM_BYTES=64L*1024*1024, MAX_CACHE_BYTES=64L*1024*1024;
    private final ContentResolver resolver;
    private final File directory;
    private volatile long refresh = System.nanoTime();
    private final Set<String> negativeKeys = new LinkedHashSet<>();

    ExeIconCache(Context context) {
        resolver=context.getContentResolver();
        directory=new File(context.getCacheDir(),"game-exe-icons-v1");
    }
    void refreshUnknownMetadata() {
        synchronized (LOCK) { refresh=System.nanoTime(); negativeKeys.clear(); }
    }

    Bitmap load(Game game,int target) {
        if (game.isNativeDesktop() || game.isWineFileBrowser()
                || !GameImportValidation.isSafeRelativeFile(game.getExecutable())) return null;
        // Serializes identical requests across screens and bounds concurrent decoder memory.
        synchronized (LOCK) {
            File temporary=null;
            try {
                if (!directory.isDirectory() && !directory.mkdirs()) return null;
                File[] abandoned=directory.listFiles((dir,name)->name.endsWith(".tmp"));
                if (abandoned!=null) for (File file:abandoned) file.delete();
                Location location=locate(game);
                String identity=game.getId()+"\n"+game.getRootUri()+"\n"+game.getExecutable()+"\n"+location.uri
                    +"\n"+location.size+"\n"+location.modified;
                if (location.modified<=0 || location.size<0) identity+="\n"+refresh;
                String key=hash(identity);
                File image=new File(directory,key+".png"), none=new File(directory,key+".none");
                if (image.isFile()) {
                    Bitmap cached=cached(image,target);
                    if (cached!=null) { image.setLastModified(System.currentTimeMillis()); return cached; }
                    image.delete();
                }
                if (none.isFile()) {
                    if (negativeKeys.contains(key)
                            && System.currentTimeMillis()-none.lastModified() < 5*60*1000L) return null;
                    none.delete();
                }
                Bitmap icon;
                try (ParcelFileDescriptor fd=resolver.openFileDescriptor(location.uri,"r")) {
                    if (fd==null) return null;
                    try (FileInputStream input=new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
                        FileChannel channel=input.getChannel();
                        boolean seekable;
                        try { channel.position(0); channel.size(); seekable=true; }
                        catch (IOException notSeekable) { seekable=false; }
                        if (seekable) icon=extract(channel,512);
                        else {
                            temporary=File.createTempFile("stream-",".tmp",directory);
                            copy(input,temporary);
                            try (FileInputStream copy=new FileInputStream(temporary)) { icon=extract(copy.getChannel(),512); }
                        }
                    }
                } catch (IOException unavailable) { icon=null; }
                if (icon==null) {
                    try (FileOutputStream marker=new FileOutputStream(none)) { /* negative cache */ }
                    if (negativeKeys.size()>=128) negativeKeys.remove(negativeKeys.iterator().next());
                    negativeKeys.add(key);
                } else {
                    File pending=File.createTempFile("icon-",".tmp",directory);
                    try {
                        try (FileOutputStream output=new FileOutputStream(pending)) {
                            if (!icon.compress(Bitmap.CompressFormat.PNG,100,output)) throw new IOException("icon_encode_failed");
                        }
                        if (!pending.renameTo(image)) throw new IOException("icon_cache_publish_failed");
                    } finally { pending.delete(); }
                    Bitmap sampled=cached(image,target);
                    if (sampled!=null) { icon.recycle(); icon=sampled; }
                }
                prune();
                return icon;
            } catch (IOException | RuntimeException | OutOfMemoryError unavailable) { return null; }
            finally { if (temporary!=null) temporary.delete(); }
        }
    }

    private Bitmap extract(FileChannel channel,int target) throws IOException {
        try {
            for (byte[] bytes:new PeIconReader(new PeIconReader.Source() {
                public long length() throws IOException { return channel.size(); }
                public void read(long offset,byte[] bytes) throws IOException {
                    ByteBuffer buffer=ByteBuffer.wrap(bytes);
                    while (buffer.hasRemaining()) {
                        int read=channel.read(buffer,offset+buffer.position());
                        if (read<=0) throw new EOFException("icon_source_truncated");
                    }
                }
            }).read()) {
                Bitmap bitmap=PeIconDecoder.decode(bytes,target);
                if (bitmap!=null) return bitmap;
            }
            return null;
        } catch (IOException malformed) { return null; }
    }

    private Location locate(Game game) throws IOException {
        Uri root=Uri.parse(game.getRootUri());
        if ("file".equals(root.getScheme())) {
            if (root.getPath()==null) throw new IOException("icon_root_missing");
            File base=new File(root.getPath()).getCanonicalFile();
            File exe=new File(base,game.getExecutable()).getCanonicalFile();
            if (!exe.getPath().startsWith(base.getPath()+File.separator) || !exe.isFile() || !exe.canRead())
                throw new IOException("icon_path_unreadable");
            return new Location(Uri.fromFile(exe),exe.length(),exe.lastModified());
        }
        if (!"content".equals(root.getScheme()) || !SafPermissionManager.hasPersistedReadPermission(resolver,root))
            throw new IOException("icon_permission_missing");
        Uri tree=SafGameRootUri.treeUri(root);
        String id=SafGameRootUri.rootDocumentId(root);
        String[] segments=game.getExecutable().split("/");
        if (segments.length>64) throw new IOException("icon_path_too_deep");
        int visited=0;
        for (int i=0;i<segments.length;i++) {
            String found=null;
            long size=-1,modified=0;
            try (Cursor cursor=resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree,id),
                    new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,DocumentsContract.Document.COLUMN_SIZE,
                        DocumentsContract.Document.COLUMN_LAST_MODIFIED},null,null,null)) {
                if (cursor==null) throw new IOException("icon_provider_unavailable");
                while (cursor.moveToNext()) {
                    if (++visited>4096) throw new IOException("icon_directory_limit");
                    if (!segments[i].equals(cursor.getString(1))) continue;
                    boolean dir=DocumentsContract.Document.MIME_TYPE_DIR.equals(cursor.getString(2));
                    if (dir!=(i<segments.length-1) || found!=null) throw new IOException("icon_path_ambiguous");
                    found=cursor.getString(0);
                    size=cursor.isNull(3)?-1:cursor.getLong(3); modified=cursor.isNull(4)?0:cursor.getLong(4);
                }
            }
            if (found==null || found.isEmpty()) throw new IOException("icon_executable_missing");
            id=found;
            if (i==segments.length-1) return new Location(DocumentsContract.buildDocumentUriUsingTree(tree,id),size,modified);
        }
        throw new IOException("icon_executable_missing");
    }

    private static void copy(InputStream input,File file) throws IOException {
        try (FileOutputStream output=new FileOutputStream(file)) {
            byte[] buffer=new byte[32768]; long total=0;
            for (int n;(n=input.read(buffer))!=-1;) {
                if (n==0) { int b=input.read(); if (b<0) break; buffer[0]=(byte)b; n=1; }
                total+=n;
                if (total>MAX_STREAM_BYTES) throw new IOException("icon_stream_limit");
                output.write(buffer,0,n);
            }
        }
    }
    private static Bitmap cached(File file,int target) {
        if (file.length()>8L*1024*1024) return null;
        BitmapFactory.Options options=new BitmapFactory.Options(); options.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(file.getPath(),options);
        if (options.outWidth<=0 || options.outHeight<=0 || options.outWidth>1024 || options.outHeight>1024) return null;
        options.inJustDecodeBounds=false; options.inSampleSize=1;
        while (Math.max(options.outWidth,options.outHeight)/(options.inSampleSize*2)>=target) options.inSampleSize*=2;
        return BitmapFactory.decodeFile(file.getPath(),options);
    }
    private void prune() {
        File[] files=directory.listFiles((dir,name)->name.endsWith(".png") || name.endsWith(".none"));
        if (files==null) return;
        Arrays.sort(files,Comparator.comparingLong(File::lastModified).reversed());
        long total=0;
        for (int i=0;i<files.length;i++) { total+=files[i].length(); if (i>=128 || total>MAX_CACHE_BYTES) files[i].delete(); }
    }
    private static String hash(String value) throws IOException {
        try {
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder result=new StringBuilder();
            for (byte b:digest) result.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
            return result.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IOException(impossible); }
    }
    private static final class Location {
        final Uri uri; final long size,modified;
        Location(Uri uri,long size,long modified) { this.uri=uri; this.size=size; this.modified=modified; }
    }
}
