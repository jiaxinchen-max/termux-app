package com.termux.ui.ide;

import java.io.File;
import java.io.IOException;
import java.util.*;
import org.json.*;

/** Adapts the pinned AndroidIDE Gradle model to language-service inputs, never guesses build scripts.
 * Adapts AndroidIDE's ModuleProject/AndroidModule/JavaModule classpath rules (GPL-3.0-or-later),
 * with visited sets to terminate cyclic module/library graphs. Missing generated outputs are retained.
 */
public final class IdeModuleContexts {
    public static final class Module {
        public final String path, type, variant, sourceVersion, namespace;
        public final String testFixturesComponent;
        public final File directory;
        public final Set<File> sources, classpaths, bootClasspaths, resources;
        /** Direct model declarations only; dependency roots do not establish ownership. */
        final Set<File> ownedResourceRoots, ownedSourceRoots;
        public final Set<String> dependencies;
        public final Map<File, File> sourceAttachments;
        private Module(JSONObject raw, Map<String,JSONObject> all, JSONObject fixtures) throws Exception {
            JSONObject metadata = raw.getJSONObject("metadata");
            path = metadata.getString("projectPath"); type = raw.getString("type");
            directory = absolute(metadata.getString("projectDir"));
            variant = raw.optString("variant", "");
            testFixturesComponent = fixtures == null ? "" : fixtures.getString("component");
            namespace=type.equals("Android")?metadata.optString("namespace",""):"";
            if(!com.termux.ide.plugin.api.ResourcePlugin.Namespace.valid(namespace))throw new IOException("Invalid Android resource namespace");
            JSONObject compiler = metadata.optJSONObject("javaCompileOptions");
            if (compiler == null) compiler = metadata.optJSONObject("compilerSettings");
            sourceVersion = compiler == null ? "" : compiler.optString("javaSourceVersion", "");
            LinkedHashSet<File> sourceFiles = new LinkedHashSet<>(), jars = new LinkedHashSet<>(),
                boot = new LinkedHashSet<>(), res = new LinkedHashSet<>();
            LinkedHashSet<File> owned = new LinkedHashSet<>();
            LinkedHashSet<File> ownSources = new LinkedHashSet<>();
            if (type.equals("Android")) {
                JSONArray providers=raw.optJSONArray("selectedSourceSets");
                if(providers!=null)for(int i=0;i<providers.length();i++){
                    JSONObject provider=providers.getJSONObject(i);
                    addFiles(provider.optJSONArray("javaDirectories"),ownSources);
                    addFiles(provider.optJSONArray("kotlinDirectories"),ownSources);
                }
                JSONObject artifact=raw.optJSONObject("artifact");if(artifact!=null)artifact=artifact.optJSONObject("mainArtifact");
                if(artifact!=null){
                    addFiles(artifact.optJSONArray("generatedSourceFolders"),ownSources);
                }
                collectAndroidResources(raw, owned);
            }
            if (type.equals("Java")) {
                JSONArray roots = raw.optJSONArray("sources");
                if (roots != null) for (int i = 0; i < roots.length(); i++) {
                    JSONArray directories = roots.getJSONObject(i).optJSONArray("sourceDirectories");
                    if (directories != null) for (int j = 0; j < directories.length(); j++)
                        addFile(directories.getJSONObject(j), "directory", ownSources);
                }
            }
            if (fixtures != null) {
                owned.clear();
                ownSources.clear();
                addFiles(fixtures.getJSONArray("sources"), ownSources);
            }
            ownedResourceRoots=Collections.unmodifiableSet(owned);
            ownedSourceRoots=Collections.unmodifiableSet(ownSources);
            LinkedHashSet<String> projects = new LinkedHashSet<>();
            LinkedHashMap<File, File> attachments = new LinkedHashMap<>();
            // A dependency's compileSdk must never extend the requesting module's Android API surface.
            if (type.equals("Android")) addFiles(raw.optJSONArray("bootClasspaths"), boot);
            if (fixtures == null) {
                collect(raw, all, new HashSet<>(), sourceFiles, jars, boot, res, projects, attachments, true);
            } else {
                sourceFiles.addAll(ownSources);
                collectAndroidSources(raw, sourceFiles, jars, res);
                addFiles(fixtures.optJSONArray("classpath"), jars);
            }
            sourceAttachments = Collections.unmodifiableMap(attachments);
            sources = Collections.unmodifiableSet(sourceFiles); classpaths = Collections.unmodifiableSet(jars);
            bootClasspaths = Collections.unmodifiableSet(boot); resources = Collections.unmodifiableSet(res);
            projects.remove(path); dependencies = Collections.unmodifiableSet(projects);
        }
        public JSONObject toJson() throws Exception {
            JSONArray attachments = new JSONArray();
            for (Map.Entry<File, File> entry : sourceAttachments.entrySet()) attachments.put(new JSONObject()
                .put("binary", entry.getKey().getPath()).put("sources", entry.getValue().getPath()));
            return new JSONObject().put("sourceAttachments", attachments).put("path", path).put("type", type).put("variant", variant)
                .put("testFixturesComponent", testFixturesComponent)
                .put("projectDir", directory.getPath()).put("sourceVersion", sourceVersion).put("namespace",namespace)
                .put("sources", strings(sources)).put("classpaths", strings(classpaths))
                .put("bootClasspaths", strings(bootClasspaths)).put("resources", strings(resources))
                .put("dependencies", new JSONArray(dependencies));
        }
    }
    public final List<Module> modules;
    private final List<Module> testFixtures;
    public IdeModuleContexts(JSONObject model) throws Exception {
        LinkedHashMap<String,JSONObject> raw = new LinkedHashMap<>();
        JSONArray input = model.getJSONArray("modules");
        for (int i = 0; i < input.length(); i++) {
            JSONObject module = input.getJSONObject(i);
            String path = module.getJSONObject("metadata").getString("projectPath");
            if (raw.put(path, module) != null) throw new IOException("Duplicate Gradle module: " + path);
        }
        ArrayList<Module> result = new ArrayList<>();
        ArrayList<Module> fixtures = new ArrayList<>();
        for (JSONObject module : raw.values()) {
            String type = module.getString("type");
            if (type.equals("Android") || type.equals("Java")) result.add(new Module(module, raw, null));
            JSONObject fixture = selectedTestFixtures(module);
            if (fixture != null) fixtures.add(new Module(module, raw, fixture));
        }
        modules = Collections.unmodifiableList(result);
        testFixtures = Collections.unmodifiableList(fixtures);
    }
    /** Chooses the owning module, not a dependant which merely sees this source transitively. */
    public Module forFile(File input) throws IOException {
        File file = input.getCanonicalFile(); Module result = null; int best = -1;
        for (Module module : modules) {
            String root = module.directory.getPath();
            if ((file.getPath().equals(root) || file.getPath().startsWith(root + File.separator)) && root.length() > best) {
                result = module; best = root.length();
            }
        }
        return result;
    }
    public Module forJavaFile(File input) throws IOException {
        File file = input.getCanonicalFile();
        Module owner = forFile(file), result = owner;
        int best = -1;
        boolean ambiguous = false;
        for (Module candidate : modules) {
            int length = matchingSourceRoot(file, candidate);
            if (length < 0) continue;
            if (length > best) { result = candidate; best = length; ambiguous = false; }
            else if (length == best) ambiguous = true;
        }
        for (Module fixture : testFixtures) {
            int length = matchingSourceRoot(file, fixture);
            if (length < 0) continue;
            if (length > best) {
                result = fixture;
                best = length;
                ambiguous = false;
            } else if (length == best) {
                ambiguous = true;
            }
        }
        if (ambiguous) throw new IOException("Java source root belongs to multiple Gradle components");
        return result;
    }
    private static int matchingSourceRoot(File file, Module module) {
        int best = -1;
        for (File root : module.ownedSourceRoots)
            if (file.getPath().startsWith(root.getPath() + File.separator)) best = Math.max(best, root.getPath().length());
        return best;
    }
    /** Selected source roots can live outside their module directory. Never borrow transitive roots. */
    public Module forResourceFile(File input) throws IOException {
        File file=input.getCanonicalFile();int best=-1;Set<Module> matches=new LinkedHashSet<>();
        for(Module module:modules)for(File declared:module.ownedResourceRoots){
            String root=declared.getCanonicalPath();
            if(!file.getPath().startsWith(root+File.separator))continue;
            if(root.length()>best){best=root.length();matches.clear();}
            if(root.length()==best)matches.add(module);
        }
        if(matches.size()>1)throw new IOException("Resource root belongs to multiple Gradle modules");
        // An explicitly opened inactive source set retains the existing directory fallback.
        return matches.isEmpty()?forFile(file):matches.iterator().next();
    }
    public JSONArray toJson() throws Exception {
        JSONArray result = new JSONArray(); for (Module module : modules) result.put(module.toJson()); return result;
    }
    private static void collect(JSONObject raw, Map<String,JSONObject> all, Set<String> visited,
            Set<File> sources, Set<File> jars, Set<File> boot, Set<File> resources, Set<String> dependencies,
            Map<File, File> attachments, boolean ownCompileGraph) throws Exception {
        JSONObject metadata = raw.getJSONObject("metadata"); String path = metadata.getString("projectPath");
        if (!visited.add(path)) return;
        addFile(metadata, "classesJar", jars);
        String type = raw.getString("type");
        if (type.equals("Java")) {
            JSONArray roots = raw.optJSONArray("sources");
            if (roots != null) for (int i = 0; i < roots.length(); i++) {
                JSONArray dirs = roots.getJSONObject(i).optJSONArray("sourceDirectories");
                if (dirs != null) for (int j = 0; j < dirs.length(); j++) {
                    JSONObject dir = dirs.getJSONObject(j);
                    addFile(dir, "directory", sources);
                }
            }
            JSONArray deps = raw.optJSONArray("dependencies");
            if (deps != null) for (int i = 0; i < deps.length(); i++) {
                JSONObject dep = deps.getJSONObject(i);
                if (!"COMPILE".equals(dep.optString("scope"))) continue;
                addFile(dep, "jarFile", jars);
                attach(dep.optString("jarFile", ""), dep.optString("sources", ""), attachments);
                String target = dep.optString("projectPath", "");
                if (!target.isEmpty()) collectProject(target, all, visited, sources, jars, boot, resources, dependencies, attachments);
            }
        } else if (type.equals("Android")) {
            collectAndroidSources(raw, sources, jars, resources);
            JSONObject libraries = raw.optJSONObject("libraries");
            if (libraries != null) {
                HashSet<String> seen = new HashSet<>();
                Iterator<String> keys = libraries.keys();
                while (keys.hasNext()) collectLibrary(keys.next(), libraries, seen, all, visited, sources, jars, boot, resources, dependencies,
                    attachments, ownCompileGraph);
            }
        }
    }
    private static void collectAndroidSources(JSONObject raw, Set<File> sources, Set<File> jars, Set<File> resources)
            throws Exception {
        JSONArray selected = raw.optJSONArray("selectedSourceSets");
        if (selected == null || selected.length() == 0 || selected.length() > 1024)
            throw new IOException("Android variant source-set model is missing; synchronize project again");
        for (int i = 0; i < selected.length(); i++) {
            JSONObject provider = selected.getJSONObject(i);
            addFiles(provider.optJSONArray("javaDirectories"), sources);
            addFiles(provider.optJSONArray("kotlinDirectories"), sources);
        }
        JSONObject artifact = raw.optJSONObject("artifact");
        if (artifact != null) artifact = artifact.optJSONObject("mainArtifact");
        if (artifact != null) {
            addFiles(artifact.optJSONArray("generatedSourceFolders"), sources);
            addFiles(artifact.optJSONArray("classJars"), jars);
        }
        collectAndroidResources(raw, resources);
    }

    private static void collectAndroidResources(JSONObject raw, Set<File> resources) throws Exception {
        JSONArray selected = raw.optJSONArray("selectedSourceSets");
        if (selected != null) for (int i = 0; i < selected.length(); i++) {
            addFiles(selected.getJSONObject(i).optJSONArray("resDirectories"), resources);
        }
        JSONObject artifact = raw.optJSONObject("artifact");
        JSONObject main = artifact == null ? null : artifact.optJSONObject("mainArtifact");
        if (main != null) addFiles(main.optJSONArray("generatedResourceFolders"), resources);

        // The selected variant's merge task may see generated roots missing from the IDE model.
        JSONObject inputs = raw.optJSONObject("gradleResourceInputs");
        if (inputs == null || !"ok".equals(inputs.optString("status"))
                || !raw.optString("variant").equals(inputs.optString("variant"))
                || !IdeGradleResourceInputs.supportsAgp(inputs.optString("agp"))) return;
        JSONArray layers = inputs.optJSONArray("layers");
        if (layers == null) return;
        if (layers.length() > 16) throw new IOException("Resource layer limit");
        int count = 0;
        for (int i = 0; i < layers.length(); i++) {
            JSONObject layer = layers.getJSONObject(i);
            Object dependency = layer.get("dependency");
            if (!(dependency instanceof Boolean)) throw new IOException("Invalid resource dependency marker");
            JSONArray roots = layer.getJSONArray("roots");
            count += roots.length();
            if (roots.length() > 16 || count > 64) throw new IOException("Resource root limit");
            if (!(Boolean) dependency) addFiles(roots, resources);
        }
    }
    private static void collectLibrary(String key, JSONObject libraries, Set<String> seen,
            Map<String,JSONObject> all, Set<String> visited, Set<File> sources, Set<File> jars,
            Set<File> boot, Set<File> resources, Set<String> projects, Map<File, File> attachments, boolean ownCompileGraph) throws Exception {
        if (!seen.add(key)) return;
        JSONObject lib = libraries.optJSONObject(key); if (lib == null) return;
        String type = libraryType(lib.get("type"));
        if (type.equals("PROJECT")) {
            JSONObject project = lib.optJSONObject("projectInfo");
            if (project != null) {
                String path = project.getString("projectPath");
                JSONObject target = all.get(path);
                if (project.optBoolean("isTestFixtures")) {
                    // AGP already includes transitively exported edges in the consumer's compile graph.
                    if (!ownCompileGraph) return;
                    JSONObject fixture = selectedTestFixtures(target);
                    if (fixture == null || !matchesFixtureVariant(project, fixture))
                        throw new IOException("Dependency " + path + " requires a matching test fixtures variant; synchronize project again");
                    projects.add(path);
                    addFiles(fixture.getJSONArray("sources"), sources);
                    // The consumer's resolved library map owns the fixture's exported dependencies.
                    collectAndroidSources(target, sources, jars, resources);
                } else {
                    requireResolvedVariant(project, target);
                    collectProject(path, all, visited, sources, jars, boot, resources, projects, attachments);
                }
            }
        } else if (type.equals("ANDROID_LIBRARY")) {
            JSONObject android = lib.optJSONObject("androidLibraryData");
            if (android != null) {
                addFiles(android.optJSONArray("compileJarFiles"), jars);
                JSONArray compile = android.optJSONArray("compileJarFiles");
                if (compile != null) for (int i = 0; i < compile.length(); i++)
                    attach(compile.getString(i), lib.optString("srcJar", ""), attachments);
                addFile(android, "resFolder", resources);
            }
        } else if (type.equals("JAVA_LIBRARY")) {
            addFile(lib, "artifact", jars);
            attach(lib.optString("artifact", ""), lib.optString("srcJar", ""), attachments);
        }
        JSONArray deps = lib.optJSONArray("dependencies");
        if (deps != null) for (int i = 0; i < deps.length(); i++)
            collectLibrary(deps.getString(i), libraries, seen, all, visited, sources, jars, boot, resources, projects, attachments, ownCompileGraph);
    }
    /** The pinned tooling Gson serializes AGP enums as ordinals; named captures remain supported. */
    static String libraryType(Object value) throws IOException {
        String[] names = {"PROJECT", "ANDROID_LIBRARY", "JAVA_LIBRARY", "RELOCATED", "NO_ARTIFACT_FILE"};
        if (value instanceof Number) {
            int ordinal = ((Number) value).intValue();
            if (((Number) value).doubleValue() == ordinal && ordinal >= 0 && ordinal < names.length) return names[ordinal];
        } else if (value instanceof String) {
            for (String name : names) if (name.equals(value)) return name;
        }
        throw new IOException("Unsupported Gradle library type: " + value);
    }
    private static void requireResolvedVariant(JSONObject dependency, JSONObject target) throws Exception {
        if (target == null || !"Android".equals(target.optString("type"))) return;
        Set<String> names = new HashSet<>();
        JSONArray providers = target.optJSONArray("selectedSourceSets");
        if (providers != null) for (int i = 0; i < providers.length(); i++)
            names.add(providers.getJSONObject(i).optString("name"));
        List<String> required = new ArrayList<>();
        if (!dependency.isNull("buildType")) required.add(dependency.optString("buildType"));
        JSONObject flavors = dependency.optJSONObject("productFlavors");
        if (flavors != null) {
            Iterator<String> dimensions = flavors.keys();
            while (dimensions.hasNext()) required.add(flavors.getString(dimensions.next()));
        }
        for (String name : required) if (!name.isEmpty() && !names.contains(name))
            throw new IOException("Dependency " + dependency.getString("projectPath") + " resolves " + name
                + "; select a matching module variant and synchronize project again");
    }
    private static JSONObject selectedTestFixtures(JSONObject target) {
        if (target == null || !"Android".equals(target.optString("type"))) return null;
        JSONObject inputs = target.optJSONObject("gradleResourceInputs");
        if (inputs == null) return null;
        JSONObject fixture = inputs.optJSONObject("testFixtures");
        String variant = target.optString("variant");
        return fixture != null && "ok".equals(fixture.optString("status")) && !variant.isEmpty()
            && variant.equals(inputs.optString("variant")) && variant.equals(fixture.optString("variant"))
            && !fixture.optString("component").isEmpty() ? fixture : null;
    }
    private static boolean matchesFixtureVariant(JSONObject dependency, JSONObject fixture) throws JSONException {
        if (!dependency.optString("buildType").equals(fixture.optString("buildType"))) return false;
        JSONObject expected = dependency.optJSONObject("productFlavors"), actual = fixture.getJSONObject("productFlavors");
        if ((expected == null ? 0 : expected.length()) != actual.length()) return false;
        Iterator<String> dimensions = actual.keys();
        while (dimensions.hasNext()) {
            String dimension = dimensions.next();
            if (expected == null || !actual.getString(dimension).equals(expected.optString(dimension))) return false;
        }
        return true;
    }
    private static void collectProject(String path, Map<String,JSONObject> all, Set<String> visited,
            Set<File> sources, Set<File> jars, Set<File> boot, Set<File> resources, Set<String> projects, Map<File, File> attachments) throws Exception {
        JSONObject target = all.get(path);
        if (target == null) throw new IOException("Missing Gradle dependency module: " + path);
        projects.add(path); collect(target, all, visited, sources, jars, boot, resources, projects, attachments, false);
    }
    private static void attach(String binary, String source, Map<File, File> attachments) throws IOException {
        if (binary.isEmpty() || source.isEmpty()) return;
        File key = absolute(binary), value = absolute(source);
        File previous = attachments.putIfAbsent(key, value);
        if (previous != null && !previous.equals(value)) throw new IOException("Conflicting dependency sources: " + binary);
    }
    private static void addFiles(JSONArray array, Set<File> target) throws Exception {
        if (array != null) for (int i = 0; i < array.length(); i++) target.add(absolute(array.getString(i)));
    }
    private static void addFile(JSONObject object, String key, Set<File> target) throws Exception {
        if (!object.isNull(key) && object.has(key)) {
            String path = object.getString(key);
            // Upstream Java models use this sentinel when no output jar has been built yet.
            if (path.equals("module-jar-does-not-exist.jar")) return;
            target.add(absolute(path));
        }
    }
    private static File absolute(String path) throws IOException {
        File file = new File(path);
        if (path.isEmpty() || !file.isAbsolute()) throw new IOException("Non-absolute Gradle model path: " + path);
        return file.getCanonicalFile();
    }
    private static JSONArray strings(Set<File> files) {
        JSONArray result = new JSONArray(); for (File file : files) result.put(file.getPath()); return result;
    }
}
