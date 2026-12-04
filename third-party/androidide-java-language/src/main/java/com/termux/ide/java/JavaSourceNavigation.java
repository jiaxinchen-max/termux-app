package com.termux.ide.java;

import java.io.*;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import jdkx.lang.model.element.*;
import jdkx.lang.model.type.*;
import openjdk.source.util.JavacTask;
import openjdk.tools.javac.code.Symbol;

/** Resolve only the source attachment of the actual binary javac selected, then match erased symbols. */
final class JavaSourceNavigation {
    static final int MAX_TEXT = 128 * 1024;
    private static final int MAX_SDK_TEXT = 2 * 1024 * 1024;
    static final class Attachment {
        final File binary, sources;
        Attachment(File binary, File sources) { this.binary = binary; this.sources = sources; }
    }
    static final class Source {
        final String archive, entry, text;
        Source(File archive, String entry, String text) throws IOException {
            this.archive = archive.getCanonicalPath(); this.entry = entry; this.text = text;
        }
    }
    static JavaAnalysis.Location find(Element element, JavacTask task, List<Attachment> attachments,
            Collection<File> classpath, Collection<File> boot, String version, boolean android) throws Exception {
        String key=key(element,task);if(key==null)return null;Source loaded=loadSource(element,task,attachments);if(loaded==null)return null;
        File virtual=new File("/__ide_dependency_source__/"+loaded.entry);
        try(JavaAnalysis analysis=new JavaAnalysis(Collections.singletonList(new JavaAnalysis.Input(virtual,loaded.text)),classpath,boot,version,android)){
            JavaAnalysis.Location location=analysis.declaration(key);if(location==null)return null;
            return new JavaAnalysis.Location(loaded.archive+"!/"+loaded.entry,location.start,location.end,loaded);
        }
    }
    /** Reuses the same binary-owner binding and bounded ZIP/UTF8 reader as definition navigation. */
    static JavaSignatureDocs.Info signatureInfo(Element element,JavacTask task,List<Attachment> attachments,
            Collection<File> classpath,Collection<File> boot,String version,boolean android,
            Map<String,Map<String,JavaSignatureDocs.Info>> cache)throws Exception {
        String key=key(element,task);if(key==null||attachments.isEmpty())return null;
        Source source=loadSource(element,task,attachments);if(source==null)return null;
        String name=source.archive+"!/"+source.entry;Map<String,JavaSignatureDocs.Info> infos=cache.get(name);
        if(infos==null){
            if(cache.size()>=16)return null;
            File virtual=new File("/__ide_dependency_source__/"+source.entry);
            // Only immutable strings survive; no compiler/file manager is retained across lookups.
            try(JavaAnalysis analysis=new JavaAnalysis(Collections.singletonList(new JavaAnalysis.Input(virtual,source.text)),classpath,boot,version,android)){
                infos=analysis.sourceSignatureInfos();
            }
            cache.put(name,infos);
        }
        return infos.get(key);
    }
    private static Source loadSource(Element element,JavacTask task,List<Attachment> attachments)throws Exception {
        Element owner = element;
        while (owner != null && !(owner instanceof TypeElement)) owner = owner.getEnclosingElement();
        if (!(owner instanceof Symbol.ClassSymbol)) return null;
        Symbol.ClassSymbol binary = (Symbol.ClassSymbol) owner;
        if (binary.classfile == null) return null;
        URI origin = binary.classfile.toUri();
        TypeElement top = (TypeElement) owner;
        while (top.getEnclosingElement() instanceof TypeElement) top = (TypeElement) top.getEnclosingElement();
        String entry = top.getQualifiedName().toString().replace('.', '/') + ".java";
        for (Attachment attachment : attachments) {
            check();
            if (!contains(attachment.binary, origin)) continue;
            int maxText = sdkSource(attachment) ? MAX_SDK_TEXT : MAX_TEXT;
            if (attachment.sources.isDirectory()) {
                File file = new File(attachment.sources, entry).getAbsoluteFile();
                if (!file.toPath().startsWith(attachment.sources.toPath()) || !file.equals(file.getCanonicalFile())
                        || !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) continue;
                if (file.length() > maxText * 4L) throw new IOException("Dependency source exceeds editor limit");
                try (InputStream input = Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    return readSource(attachment.sources, entry, input, maxText);
                }
            }
            if (!attachment.sources.isFile()) continue;
            try (ZipFile zip = new ZipFile(attachment.sources)) {
                ZipEntry member = sourceEntry(zip, entry);
                if (member == null || member.isDirectory()) continue;
                if (member.getSize() > maxText * 4L) throw new IOException("Dependency source exceeds editor limit");
                try (InputStream input = zip.getInputStream(member)) {
                    return readSource(attachment.sources, member.getName(), input, maxText);
                }
            }
        }
        return null;
    }
    private static boolean sdkSource(Attachment attachment) {
        File platform = attachment.binary.getParentFile();
        if (platform == null) return false;
        String binaryName = attachment.binary.getName();
        if (platform.getName().equals("optional") && binaryName.endsWith(".jar"))
            platform = platform.getParentFile();
        else if (!binaryName.equals("android.jar")) return false;
        File platforms = platform == null ? null : platform.getParentFile();
        if (platforms == null || !platforms.getName().equals("platforms")
                || !new File(platforms.getParentFile(), "sources").equals(attachment.sources.getParentFile()))
            return false;
        String target = platform.getName();
        if (!target.matches("android-(?:[0-9]+(?:\\.[0-9]+)?(?:-ext[0-9]+)?|[A-Z][A-Za-z0-9_]*)")) return false;
        String name = attachment.sources.getName();
        if (name.equals(target) || name.equals(target + ".zip")) return true;
        int extension = target.indexOf("-ext");
        if (extension < 0) return false;
        String base = target.substring(0, extension);
        return name.equals(base) || name.equals(base + ".zip");
    }

    private static Source readSource(File root, String entry, InputStream input, int maxText) throws IOException {
        byte[] bytes = input.readNBytes(maxText * 4 + 1);
        if (bytes.length > maxText * 4) throw new IOException("Dependency source exceeds editor limit");
        String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        if (text.length() > maxText || text.indexOf('\0') >= 0) throw new IOException("Invalid dependency source text");
        check();
        return new Source(root, entry, text);
    }
    private static ZipEntry sourceEntry(ZipFile zip, String entry) throws InterruptedIOException {
        ZipEntry direct = zip.getEntry(entry);
        if (direct != null && !direct.isDirectory()) return direct;
        if (zip.size() > 100000) return null;
        ZipEntry match = null;
        String suffix = "/" + entry;
        Enumeration<? extends ZipEntry> members = zip.entries();
        while (members.hasMoreElements()) {
            check();
            ZipEntry candidate = members.nextElement();
            String name = candidate.getName();
            if (candidate.isDirectory() || name.length() > 2048 || !name.endsWith(suffix)
                    || name.startsWith("/") || name.indexOf('\\') >= 0 || name.indexOf('\0') >= 0) continue;
            boolean safe = Arrays.stream(name.split("/", -1))
                .noneMatch(part -> part.isEmpty() || part.equals(".") || part.equals(".."));
            if (!safe) continue;
            if (match != null) return null;
            match = candidate;
        }
        return match;
    }
    static boolean contains(File binary, URI origin) throws IOException {
        if ("jar".equals(origin.getScheme())) {
            String part = origin.getRawSchemeSpecificPart(); int end = part.indexOf("!/");
            if (end < 0) return false;
            URI archive = URI.create(part.substring(0, end));
            return "file".equals(archive.getScheme()) && binary.getCanonicalFile().equals(new File(archive).getCanonicalFile());
        }
        return "file".equals(origin.getScheme()) && binary.isDirectory()
            && new File(origin).getCanonicalFile().toPath().startsWith(binary.getCanonicalFile().toPath());
    }
    static String key(Element element, JavacTask task) {
        if (element instanceof TypeElement) return "T:" + ((TypeElement) element).getQualifiedName();
        if (!(element.getEnclosingElement() instanceof TypeElement)) return null;
        String owner = ((TypeElement) element.getEnclosingElement()).getQualifiedName().toString();
        if (element instanceof ExecutableElement) {
            StringBuilder key = new StringBuilder(owner).append('#').append(element.getSimpleName()).append('(');
            for (VariableElement parameter : ((ExecutableElement) element).getParameters()) {
                String type = erased(parameter.asType(), task);
                if (type == null) return null;
                key.append(type).append(';');
            }
            return key.append(')').toString();
        }
        if (element instanceof VariableElement) return owner + "#" + element.getKind() + ":" + element.getSimpleName();
        return null;
    }
    private static String erased(TypeMirror mirror, JavacTask task) {
        TypeMirror type = task.getTypes().erasure(mirror);
        if (type.getKind() == TypeKind.ARRAY) {
            String item = erased(((ArrayType) type).getComponentType(), task);
            return item == null ? null : item + "[]";
        }
        if (type.getKind() == TypeKind.DECLARED) return ((TypeElement) ((DeclaredType) type).asElement()).getQualifiedName().toString();
        return type.getKind().isPrimitive() ? type.toString() : null;
    }
    private static void check() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Dependency source navigation cancelled");
    }
}
