package com.termux.ui.wine.domain;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/** Relocate reviewed ELF64 clients without changing their code, strings or archive bytes. */
public final class ClientElfSearchPath {
    private ClientElfSearchPath() { }

    /** DT_RPATH precedes --library-path. DT_RUNPATH lets the selected private libs win. */
    public static void relocate(File library) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(library, "rw")) {
            long offset = legacyRpath(file);
            if (offset >= 0) {
                file.seek(offset);
                file.writeLong(Long.reverseBytes(29)); // DT_RUNPATH, retaining the string offset.
                file.getFD().sync();
            }
        }
    }

    public static void validate(File library) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(library, "r")) {
            if (legacyRpath(file) >= 0) throw new IOException("virgl_client_rpath_requires_reinstall");
        }
    }

    private static long legacyRpath(RandomAccessFile file) throws IOException {
        long length = file.length();
        range(0, 64, length);
        file.seek(0);
        if (file.readInt() != 0x7f454c46 || file.readUnsignedByte() != 2 || file.readUnsignedByte() != 1)
            throw invalid();
        file.seek(18);
        if (Short.toUnsignedInt(Short.reverseBytes(file.readShort())) != 183) throw invalid();
        file.seek(32);
        long programOffset = Long.reverseBytes(file.readLong());
        file.seek(54);
        int entrySize = Short.toUnsignedInt(Short.reverseBytes(file.readShort()));
        int count = Short.toUnsignedInt(Short.reverseBytes(file.readShort()));
        if (entrySize < 56 || entrySize > 4096 || count < 1 || count > 512) throw invalid();
        range(programOffset, (long) entrySize * count, length);
        long dynamicOffset = -1, dynamicSize = 0;
        for (int index = 0; index < count; index++) {
            long header = programOffset + (long) entrySize * index;
            file.seek(header);
            if (Integer.reverseBytes(file.readInt()) != 2) continue; // PT_DYNAMIC
            if (dynamicOffset >= 0) throw invalid();
            file.seek(header + 8);
            dynamicOffset = Long.reverseBytes(file.readLong());
            file.seek(header + 32);
            dynamicSize = Long.reverseBytes(file.readLong());
            range(dynamicOffset, dynamicSize, length);
            if (dynamicSize < 16 || dynamicSize > 1024 * 1024 || dynamicSize % 16 != 0) throw invalid();
        }
        if (dynamicOffset < 0) throw invalid();
        long rpath = -1;
        boolean runpath = false, terminated = false;
        for (long offset = dynamicOffset; offset < dynamicOffset + dynamicSize; offset += 16) {
            file.seek(offset);
            long tag = Long.reverseBytes(file.readLong());
            if (tag == 0) { terminated = true; break; }
            if (tag == 15) {
                if (rpath >= 0) throw invalid();
                rpath = offset;
            }
            if (tag == 29) runpath = true;
        }
        if (!terminated) throw invalid();
        return runpath ? -1 : rpath;
    }

    private static void range(long offset, long size, long length) throws IOException {
        if (offset < 0 || size < 0 || offset > length || size > length - offset) throw invalid();
    }

    private static IOException invalid() { return new IOException("virgl_client_elf_dynamic_invalid"); }
}
