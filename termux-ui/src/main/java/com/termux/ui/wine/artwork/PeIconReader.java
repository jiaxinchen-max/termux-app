package com.termux.ui.wine.artwork;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads only bounded PE resource ranges. No executable code or whole-file allocation. */
public final class PeIconReader {
    public interface Source {
        long length() throws IOException;
        void read(long offset, byte[] bytes) throws IOException;
    }
    public static final int MAX_ICON_BYTES = 4 * 1024 * 1024;
    private final Source source;
    private long remaining = 16L * 1024 * 1024;
    private int reads;
    private long length, resourceRva, resourceSize, resourceOffset;
    private final List<long[]> sections = new ArrayList<>();

    public PeIconReader(Source source) { this.source = source; }

    /** Ordered by resolution/depth, at most sixteen decode attempts; malformed input throws. */
    public List<byte[]> read() throws IOException {
        length = source.length();
        byte[] dos = read(0, 64);
        if (u16(dos, 0) != 0x5a4d) throw invalid();
        long pe = u32(dos, 60);
        if (pe < 64 || pe > 1024 * 1024) throw invalid();
        byte[] coff = read(pe, 24);
        if (u32(coff, 0) != 0x4550) throw invalid();
        int count = u16(coff, 6), optionalSize = u16(coff, 20);
        if (count < 1 || count > 96 || optionalSize > 4096) throw invalid();
        byte[] optional = read(pe + 24, optionalSize);
        if (optional.length < 2) throw invalid();
        int magic = u16(optional, 0), directories = magic == 0x10b ? 96 : magic == 0x20b ? 112 : -1;
        if (directories < 0 || optional.length < directories + 24) throw invalid();
        if (u32(optional, directories - 4) < 3) return new ArrayList<>();
        resourceRva = u32(optional, directories + 16);
        resourceSize = u32(optional, directories + 20);
        if (resourceRva == 0 || resourceSize == 0) return new ArrayList<>();
        if (resourceSize > 64L * 1024 * 1024) throw invalid();
        byte[] table = read(pe + 24 + optionalSize, count * 40);
        for (int i = 0; i < count; i++) {
            int at = i * 40;
            sections.add(new long[]{u32(table, at + 12), u32(table, at + 16), u32(table, at + 20)});
        }
        resourceOffset = offset(resourceRva, resourceSize);
        Long icons = null, groups = null;
        for (Entry entry : directory(0)) {
            if (entry.id == 3 && entry.directory) icons = entry.value;
            if (entry.id == 14 && entry.directory) groups = entry.value;
        }
        List<byte[]> result = new ArrayList<>();
        if (icons == null || groups == null) return result;
        Map<Integer, long[]> images = new LinkedHashMap<>();
        for (Entry name : directory(icons)) {
            if (images.size() >= 512) break;
            long[] data = languageData(name);
            if (data != null) images.put(name.id, data);
        }
        List<long[]> candidates = new ArrayList<>();
        int groupCount = 0;
        for (Entry group : directory(groups)) {
            if (++groupCount > 16) break;
            long[] data = languageData(group);
            if (data == null || data[1] < 6 || data[1] > 6 + 256 * 14) continue;
            byte[] bytes = read(data[0], (int)data[1]);
            int entries = u16(bytes, 4);
            if (u16(bytes, 0) != 0 || u16(bytes, 2) != 1 || entries > 256
                    || 6L + entries * 14L > bytes.length) continue;
            for (int i = 0; i < entries; i++) {
                int at = 6 + i * 14;
                long[] image = images.get(u16(bytes, at + 12));
                if (image == null || image[1] == 0 || image[1] > MAX_ICON_BYTES
                        || image[1] != u32(bytes, at + 8)) continue;
                int width = bytes[at] == 0 ? 256 : bytes[at] & 255;
                int height = bytes[at+1] == 0 ? 256 : bytes[at+1] & 255;
                candidates.add(new long[]{image[0], image[1], (long)width * height, u16(bytes, at + 6)});
            }
        }
        candidates.sort(Comparator.<long[]>comparingLong(c -> c[2]).thenComparingLong(c -> c[3]).reversed());
        for (long[] candidate : candidates) {
            if (result.size() == 16) break;
            result.add(read(candidate[0], (int)candidate[1]));
        }
        return result;
    }

    private long[] languageData(Entry name) throws IOException {
        if (!name.directory) return null;
        List<Entry> languages = directory(name.value);
        if (languages.isEmpty()) return null;
        Entry first = languages.get(0);
        for (Entry language : languages) if (language.id == 0 && !language.directory) first = language;
        if (first.directory) return null;
        byte[] data = resource(first.value, 16);
        long size = u32(data, 4);
        if (size > MAX_ICON_BYTES) return null;
        long rva = u32(data, 0);
        if (rva < resourceRva || size > resourceSize || rva - resourceRva > resourceSize - size) throw invalid();
        return new long[]{offset(rva, size), size};
    }

    private List<Entry> directory(long relative) throws IOException {
        byte[] header = resource(relative, 16);
        int names = u16(header, 12), ids = u16(header, 14), count = names + ids;
        if (count > 1024) throw invalid();
        byte[] entries = resource(relative + 16, count * 8);
        List<Entry> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            long id = u32(entries, i * 8), value = u32(entries, i * 8 + 4);
            // Group names can be strings (e.g. MAINICON). We only need their data,
            // while RT_ICON references and resource types still match numeric IDs.
            int numericId = (id & 0x80000000L) == 0 ? (int)id : -1;
            result.add(new Entry(numericId, value & 0x7fffffffL, (value & 0x80000000L) != 0));
        }
        return result;
    }

    private byte[] resource(long relative, int size) throws IOException {
        if (relative < 0 || size < 0 || relative > resourceSize - size) throw invalid();
        return read(resourceOffset + relative, size);
    }

    private long offset(long rva, long size) throws IOException {
        for (long[] section : sections) {
            if (rva >= section[0] && size <= section[1] && rva - section[0] <= section[1] - size) {
                long file = section[2] + rva - section[0];
                if (file > length - size) throw invalid();
                return file;
            }
        }
        throw invalid();
    }

    private byte[] read(long at, int size) throws IOException {
        if (size < 0 || size > remaining || at < 0 || at > length - size || ++reads > 4096) throw invalid();
        remaining -= size;
        byte[] bytes = new byte[size];
        source.read(at, bytes);
        return bytes;
    }
    static int u16(byte[] b, int at) { return (b[at] & 255) | ((b[at+1] & 255) << 8); }
    static long u32(byte[] b, int at) { return Integer.toUnsignedLong(u16(b, at) | (u16(b, at+2) << 16)); }
    private static IOException invalid() { return new IOException("invalid_or_oversized_pe_icon"); }
    private static final class Entry {
        final int id; final long value; final boolean directory;
        Entry(int id, long value, boolean directory) { this.id=id; this.value=value; this.directory=directory; }
    }
}
