package com.termux.ui.ide;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;
import org.json.*;

/** Reuses locally installed sources for the exact platform or resolved Maven artifact. */
final class IdeJavaSourceAttachments {
    private static final Pattern SDK_TARGET = Pattern.compile("android-(?:[0-9]+(?:\\.[0-9]+)?(?:-ext[0-9]+)?|[A-Z][A-Za-z0-9_]*)");
    private IdeJavaSourceAttachments() {}

    static JSONArray resolve(IdeModuleContexts.Module module, JSONObject model, File gradleCache) throws Exception {
        Map<File, File> attachments = new LinkedHashMap<>(module.sourceAttachments);
        for (File binary : module.bootClasspaths) {
            File sources = sdkSources(binary);
            if (sources != null) attachments.putIfAbsent(binary, sources);
        }

        Set<String> projects = new HashSet<>(module.dependencies);
        projects.add(module.path);
        Map<File, File> fallback = new LinkedHashMap<>();
        Set<File> ambiguous = new HashSet<>();
        JSONArray modules = model.getJSONArray("modules");
        for (int i = 0; i < modules.length(); i++) {
            JSONObject raw = modules.getJSONObject(i);
            if (!projects.contains(raw.getJSONObject("metadata").getString("projectPath"))) continue;
            JSONObject libraries = raw.optJSONObject("libraries");
            if (libraries == null) continue;
            for (Iterator<String> keys = libraries.keys(); keys.hasNext();) {
                JSONObject library = libraries.getJSONObject(keys.next());
                String type = IdeModuleContexts.libraryType(library.get("type"));
                boolean aar = type.equals("ANDROID_LIBRARY");
                if (!aar && !type.equals("JAVA_LIBRARY")) continue;
                File artifact = modelFile(library.optString("artifact"));
                if (artifact == null) continue;
                Set<File> binaries = aar ? aarBinaries(library, module.classpaths, artifact) : Collections.singleton(artifact);
                if (binaries.stream().noneMatch(binary -> module.classpaths.contains(binary)
                        && (!attachments.containsKey(binary) || !attachments.get(binary).exists()))) continue;
                File sources = mavenSources(library.optJSONObject("libraryInfo"), artifact, gradleCache, aar);
                if (sources == null) continue;
                for (File binary : binaries) {
                    File explicit = attachments.get(binary);
                    if (!module.classpaths.contains(binary) || explicit != null && explicit.exists()) continue;
                    File other = fallback.putIfAbsent(binary, sources);
                    if (other != null && !other.equals(sources)) ambiguous.add(binary);
                }
            }
        }
        for (File binary : ambiguous) fallback.remove(binary);
        attachments.putAll(fallback);
        JSONArray result = new JSONArray();
        for (Map.Entry<File, File> entry : attachments.entrySet())
            result.put(new JSONObject().put("binary", entry.getKey().getPath()).put("sources", entry.getValue().getPath()));
        return result;
    }

    private static File sdkSources(File binary) throws IOException {
        File platform = binary.getParentFile();
        if (platform == null) return null;
        if (platform.getName().equals("optional") && binary.getName().endsWith(".jar")) platform = platform.getParentFile();
        else if (!binary.getName().equals("android.jar")) return null;
        File platforms = platform == null ? null : platform.getParentFile();
        if (platforms == null || !platforms.getName().equals("platforms")) return null;
        String target = platform.getName();
        if (!SDK_TARGET.matcher(target).matches()) return null;
        File root = new File(platforms.getParentFile(), "sources");
        File exact = platformSources(root, target);
        if (exact != null) return exact;
        int extension = target.indexOf("-ext");
        return extension < 0 ? null : platformSources(root, target.substring(0, extension));
    }

    private static File platformSources(File root, String target) throws IOException {
        File directory = new File(root, target);
        boolean extracted = directory.isDirectory() && directory.equals(directory.getCanonicalFile());
        if (extracted && new File(directory, "android/app/Activity.java").isFile()) return directory;
        File archive = regularFile(new File(root, target + ".zip"));
        return archive == null && extracted ? directory : archive;
    }

    static boolean isSdkSource(File path) {
        File parent = path.getParentFile();
        if (parent == null || !parent.getName().equals("sources")) return false;
        String name = path.getName();
        if (name.endsWith(".zip")) name = name.substring(0, name.length() - 4);
        return SDK_TARGET.matcher(name).matches();
    }

    private static Set<File> aarBinaries(JSONObject library, Set<File> classpaths, File artifact) throws Exception {
        JSONObject android = library.optJSONObject("androidLibraryData");
        JSONArray compile = android == null ? null : android.optJSONArray("compileJarFiles");
        String filename = artifact.getName();
        if (compile == null || !filename.endsWith(".aar")) return Collections.emptySet();
        String api = filename.substring(0, filename.length() - 4) + "-api.jar";
        Set<File> main = new LinkedHashSet<>(), generic = new LinkedHashSet<>();
        for (int i = 0; i < compile.length(); i++) {
            File binary = modelFile(compile.getString(i));
            if (binary == null || !classpaths.contains(binary) || binary.getParentFile() == null
                    || binary.getParentFile().getName().equals("libs")) continue;
            String name = binary.getName();
            if (name.equals("classes.jar") || name.equals(api) || name.equals("jetified-" + api)) main.add(binary);
            else if (name.endsWith("-api.jar")) generic.add(binary);
        }
        return main.isEmpty() && generic.size() == 1 ? generic : main;
    }

    private static File mavenSources(JSONObject info, File artifact, File gradleCache, boolean aar) throws IOException {
        if (info == null) return null;
        String group = info.optString("group"), name = info.optString("name"), version = info.optString("version");
        if (!group.matches("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)*") || !coordinate(name) || !coordinate(version)
                || !artifact.isFile()) return null;
        String coordinate = name + "-" + version;
        String filename = artifact.getName(), extension = aar ? ".aar" : ".jar";
        if (!filename.endsWith(extension)) return null;
        String binaryName = filename.substring(0, filename.length() - extension.length());
        if (binaryName.equals(coordinate)) {
            if (info.optBoolean("isTestFixtures")) return null;
        } else if (!binaryName.startsWith(coordinate + "-") || !coordinate(binaryName.substring(coordinate.length() + 1))) {
            return null;
        }
        String sourceName = binaryName + "-sources.jar";
        File directory = artifact.getParentFile();
        if (directory.toPath().endsWith(group.replace('.', File.separatorChar) + File.separator + name + File.separator + version)) {
            return regularFile(new File(directory, sourceName));
        }

        File cache = new File(gradleCache.getCanonicalFile(), "modules-2/files-2.1/" + group + "/" + name + "/" + version);
        if (!hashDirectory(directory) || !cache.equals(directory.getParentFile()) || !cache.equals(cache.getCanonicalFile()))
            return null;
        File[] candidates = cache.listFiles(IdeJavaSourceAttachments::hashDirectory);
        if (candidates == null || candidates.length > 128) return null;
        File result = null;
        for (File hash : candidates) {
            File source = regularFile(new File(hash, sourceName));
            if (source == null) continue;
            if (result != null) return null;
            result = source;
        }
        return result;
    }

    private static boolean hashDirectory(File file) { return file.getName().matches("[0-9a-f]{40}"); }
    private static boolean coordinate(String value) { return value.matches("[A-Za-z0-9_][A-Za-z0-9_.+-]{0,127}"); }
    private static File regularFile(File file) throws IOException {
        return file.isFile() && file.equals(file.getCanonicalFile()) ? file : null;
    }
    private static File modelFile(String path) throws IOException {
        File file = new File(path);
        return file.isAbsolute() ? file.getCanonicalFile() : null;
    }
}
