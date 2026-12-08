package com.termux.ide.java;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import jdkx.tools.*;
import openjdk.tools.javac.api.JavacTool;

/** A bounded name-to-binary-owner index. It retains no javac symbols or open classpath files. */
final class JavaStaticMemberIndex implements AutoCloseable {
    private static final int MAX_CLASSES = 60000;
    private static final int MAX_MEMBERS = 100000;
    private final FutureTask<NavigableMap<String, Set<String>>> scan;
    private final Thread thread;

    JavaStaticMemberIndex(List<File> classpath, List<File> bootClasspath, boolean android) {
        this(scanner(List.copyOf(classpath), List.copyOf(bootClasspath), android));
    }

    private static Callable<NavigableMap<String, Set<String>>> scanner(List<File> classes, List<File> platform, boolean android) {
        return () -> {
            // Scanner-owned manager: never share a request's javac context across threads.
            try (StandardJavaFileManager files = JavacTool.create().getStandardFileManager(null, Locale.ROOT, null)) {
                files.setLocation(StandardLocation.CLASS_PATH, existing(classes));
                Set<JavaFileManager.Location> locations = new LinkedHashSet<>();
                locations.add(StandardLocation.CLASS_PATH);
                if (android) {
                    files.setLocation(StandardLocation.PLATFORM_CLASS_PATH, existing(platform));
                    locations.add(StandardLocation.PLATFORM_CLASS_PATH);
                } else if (files.hasLocation(StandardLocation.SYSTEM_MODULES)) {
                    for (Set<JavaFileManager.Location> group : files.listLocationsForModules(StandardLocation.SYSTEM_MODULES))
                        locations.addAll(group);
                } else locations.add(StandardLocation.PLATFORM_CLASS_PATH);
                return build(files, locations);
            }
        };
    }

    JavaStaticMemberIndex(Callable<NavigableMap<String, Set<String>>> source) {
        scan = new FutureTask<>(source);
        thread = new Thread(scan, "java-static-member-index");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        thread.start();
    }

    private static List<File> existing(List<File> entries) {
        List<File> result = new ArrayList<>();
        for (File file : entries) if (file.exists()) result.add(file);
        return result;
    }

    boolean pending() { return !scan.isDone(); }

    // Test hook; interactive requests never await the scanner.
    void awaitReady(long timeout, TimeUnit unit) throws Exception { scan.get(timeout, unit); }

    NavigableMap<String, Set<String>> candidates(StandardJavaFileManager files,
            Collection<JavaFileManager.Location> locations, String prefix) throws IOException {
        if (!scan.isDone()) return Collections.emptyNavigableMap();
        try { return scan.get().tailMap(prefix, true); }
        catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Static completion cancelled");
        } catch (ExecutionException | CancellationException unavailable) {
            return Collections.emptyNavigableMap();
        }
    }

    @Override public void close() throws IOException {
        scan.cancel(true);
        try { thread.join(2000); }
        catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Static index cleanup interrupted");
        }
        if (thread.isAlive()) throw new IOException("Static index cleanup is pending");
    }

    boolean stopped() { return !thread.isAlive(); }

    private static NavigableMap<String, Set<String>> build(StandardJavaFileManager files,
            Collection<JavaFileManager.Location> locations) throws IOException {
        NavigableMap<String, Set<String>> names = new TreeMap<>();
        Set<String> seen = new HashSet<>();
        int members = 0;
        for (JavaFileManager.Location location : locations) {
            if (!files.hasLocation(location)) continue;
            for (JavaFileObject file : files.list(location, "", Set.of(JavaFileObject.Kind.CLASS), true)) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Static completion cancelled");
                String binary = files.inferBinaryName(location, file);
                if (binary == null || !seen.add(binary)) continue;
                if (seen.size() > MAX_CLASSES) return names;
                for (String name : staticNames(file)) {
                    if (names.computeIfAbsent(name, key -> new LinkedHashSet<>()).add(binary)
                            && ++members >= MAX_MEMBERS) return names;
                }
            }
        }
        return names;
    }

    private static Set<String> staticNames(JavaFileObject file) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(file.openInputStream()))) {
            if (in.readInt() != 0xCAFEBABE) return Set.of();
            in.skipNBytes(4);
            String[] utf = new String[in.readUnsignedShort()];
            for (int i = 1; i < utf.length; i++) {
                switch (in.readUnsignedByte()) {
                    case 1: utf[i] = in.readUTF(); break;
                    case 3: case 4: case 9: case 10: case 11: case 12: case 17: case 18: in.skipNBytes(4); break;
                    case 5: case 6: in.skipNBytes(8); i++; break;
                    case 7: case 8: case 16: case 19: case 20: in.skipNBytes(2); break;
                    case 15: in.skipNBytes(3); break;
                    default: return Set.of();
                }
            }
            in.skipNBytes(6); // access_flags, this_class, super_class
            in.skipNBytes(2L * in.readUnsignedShort());
            Set<String> names = new LinkedHashSet<>();
            readMembers(in, utf, names);
            readMembers(in, utf, names);
            return names;
        } catch (EOFException | UTFDataFormatException malformed) {
            return Set.of();
        }
    }

    private static void readMembers(DataInputStream in, String[] pool, Set<String> names) throws IOException {
        int count = in.readUnsignedShort();
        for (int i = 0; i < count; i++) {
            int flags = in.readUnsignedShort(), index = in.readUnsignedShort();
            String name = index < pool.length ? pool[index] : null;
            if ((flags & 0x100A) == 0x0008 && name != null && name.length() >= 2
                    && name.length() <= 128 && Character.isJavaIdentifierStart(name.codePointAt(0))) names.add(name);
            in.skipNBytes(2); // descriptor_index
            int attributes = in.readUnsignedShort();
            for (int j = 0; j < attributes; j++) {
                in.skipNBytes(2);
                long length = Integer.toUnsignedLong(in.readInt());
                if (length > 16 * 1024 * 1024) throw new EOFException("Class attribute exceeds index limit");
                in.skipNBytes(length);
            }
        }
    }
}
