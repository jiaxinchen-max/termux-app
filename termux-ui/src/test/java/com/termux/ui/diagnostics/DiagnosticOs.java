package com.termux.ui.diagnostics;

import android.system.*;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Real host filesystem stat/open adapter: Robolectric's default fstat reports a zero mode. */
@Implements(Os.class)
public class DiagnosticOs {
    public static void configure() {
        // Robolectric 4.11 does not initialize these libcore flags/modes faithfully on this host.
        String[] names = {"S_IFMT", "S_IFDIR", "S_IFREG", "S_IFLNK", "S_IFIFO", "O_RDONLY", "O_WRONLY", "O_CREAT", "O_APPEND", "O_NOFOLLOW", "O_NONBLOCK", "ENOENT", "ELOOP", "EBADF"};
        int[] values = {0170000, 0040000, 0100000, 0120000, 0010000, 0, 1, 0x40, 0x400, 0x20000, 0x800, 2, 40, 9};
        for (int i = 0; i < names.length; i++) org.robolectric.util.ReflectionHelpers.setStaticField(OsConstants.class, names[i], values[i]);
    }
    private static final Map<FileDescriptor, File> OPEN = new IdentityHashMap<>();
    private static final List<Closeable> HANDLES = new ArrayList<>();
    @Implementation protected static StructStat lstat(String path) throws ErrnoException {
        try {
            Map<String, Object> a = Files.readAttributes(Paths.get(path), "unix:dev,ino,mode,size", LinkOption.NOFOLLOW_LINKS);
            int hostMode = (Integer)a.get("mode") & 0170000;
            int mode = hostMode == 0040000 ? OsConstants.S_IFDIR : hostMode == 0100000
                ? OsConstants.S_IFREG : hostMode == 0120000 ? OsConstants.S_IFLNK : OsConstants.S_IFIFO;
            return new StructStat((Long)a.get("dev"), (Long)a.get("ino"), mode, 1, 0, 0, 0,
                (Long)a.get("size"), 0, 0, 0, 0, 0);
        } catch (IOException error) { throw new ErrnoException("lstat", OsConstants.ENOENT); }
    }
    @Implementation protected static FileDescriptor open(String path, int flags, int mode) throws ErrnoException {
        if ((flags & OsConstants.O_NOFOLLOW) == 0 || (flags & OsConstants.O_NONBLOCK) == 0)
            throw new AssertionError("flags=" + flags + " nofollow=" + OsConstants.O_NOFOLLOW + " nonblock=" + OsConstants.O_NONBLOCK);
        if (Files.isSymbolicLink(Paths.get(path))) throw new ErrnoException("open", OsConstants.ELOOP);
        try {
            if ((flags & OsConstants.O_WRONLY) != 0) {
                RandomAccessFile output = new RandomAccessFile(path, "rw"); HANDLES.add(output);
                if ((flags & OsConstants.O_APPEND) != 0) output.seek(output.length());
                FileDescriptor fd = output.getFD(); OPEN.put(fd, new File(path)); return fd;
            }
            FileInputStream input = new FileInputStream(path); HANDLES.add(input);
            FileDescriptor fd = input.getFD(); OPEN.put(fd, new File(path)); return fd;
        } catch (IOException error) { throw new ErrnoException("open", OsConstants.ENOENT); }
    }
    @Implementation protected static StructStat fstat(FileDescriptor descriptor) throws ErrnoException {
        File file = OPEN.get(descriptor);
        if (file == null) throw new ErrnoException("fstat", OsConstants.EBADF);
        return lstat(file.getPath());
    }
}
