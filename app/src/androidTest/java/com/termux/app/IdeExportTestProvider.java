package com.termux.app;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.Binder;
import android.os.Process;
import java.io.*;

/** Test-APK-only SAF destination, exercising actual ContentResolver IPC and file descriptors. */
public final class IdeExportTestProvider extends ContentProvider {
    private int hostUid;
    private File file(Uri uri) throws FileNotFoundException {
        if (Binder.getCallingUid() != hostUid && Binder.getCallingUid() != Process.myUid()) throw new SecurityException();
        String name = uri.getLastPathSegment();
        if (name == null || !name.matches("[0-9a-f-]{36}\\.txt")) throw new FileNotFoundException();
        return new File(getContext().getCacheDir(), "ide-export-" + name);
    }
    @Override public boolean onCreate() {
        try { hostUid = getContext().getPackageManager().getApplicationInfo("com.termux", 0).uid; return true; }
        catch (android.content.pm.PackageManager.NameNotFoundException error) { return false; }
    }
    @Override public String getType(Uri uri) { return "text/plain"; }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        return ParcelFileDescriptor.open(file(uri), ParcelFileDescriptor.parseMode(mode));
    }
    @Override public int delete(Uri uri, String selection, String[] args) {
        try { return file(uri).delete() ? 1 : 0; } catch (FileNotFoundException error) { return 0; }
    }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
