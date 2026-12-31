package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Versioned Termux-native project identity and CMake's actual executable targets. */
public final class IdeLinuxProject {
    public static final String MARKER = ".termux-ide-linux.json";
    static final String WINDOWS_MARKER = ".termux-ide-windows.json";
    static final String WINDOWS_BUILD = "build/windows-x64";
    public final File root, build;
    public final String framework;
    public final IdeLinuxProfile profile;
    public IdeLinuxProject(File directory) throws Exception { this(directory,false); }
    public IdeLinuxProject(File directory,boolean debug) throws Exception {
        root = directory.getCanonicalFile();
        if (!root.isDirectory()) throw new IOException("Project root is missing.");
        File marker = new File(root, MARKER);
        if (isWindows(root)) {
            JSONObject value = json(inside(root, new File(root, WINDOWS_MARKER)));
            if (marker.exists() || value.getInt("version") != 1 || !IdeLinuxProfile.WINDOWS.type.equals(value.getString("type")))
                throw new IOException("Invalid Windows project configuration.");
            profile = IdeLinuxProfile.WINDOWS;
            framework = profile.framework;
        } else if (marker.exists()) {
            JSONObject value = json(inside(root, marker));
            if (!"termux-native".equals(value.getString("environment"))) throw new IOException("Unsupported Linux environment.");
            int version=value.getInt("version");
            if(version==2) {
                profile=IdeLinuxProfile.require(value.getString("type"));
                if (profile == IdeLinuxProfile.WINDOWS) throw new IOException("Windows projects require a Windows project configuration.");
                framework=profile.framework;
            } else if(version==1) {
                framework=value.getString("framework");
                if(!Arrays.asList("gtk3","qt6","console").contains(framework))throw new IOException("Unsupported Linux framework.");
                profile="gtk3".equals(framework)?IdeLinuxProfile.GTK:"qt6".equals(framework)?IdeLinuxProfile.QT:IdeLinuxProfile.C;
            } else throw new IOException("Unsupported Linux project version.");
        } else {framework="cmake";profile=IdeLinuxProfile.C;}
        if(profile==IdeLinuxProfile.JAVA) {
            for(String file:Arrays.asList("gradlew","settings.gradle","build.gradle"))
                if(!inside(root,new File(root,file)).isFile())throw new IOException("Java application project is missing "+file+".");
        } else if(!inside(root,new File(root,"CMakeLists.txt")).isFile())
            throw new IOException("Select a CMake project root containing CMakeLists.txt.");
        String output;
        switch (profile) {
            case WINDOWS: output = debug ? "build/windows-x64-debug" : WINDOWS_BUILD; break;
            case JAVA: output = debug ? "build/termux-debug-java" : "build"; break;
            default: output = debug ? "build/termux-debug" : "build/termux-native"; break;
        }
        build = inside(root, new File(root, output));
    }
    public static boolean isWindows(File project) {
        return project != null && new File(project, WINDOWS_MARKER).exists();
    }
    public static boolean isNative(File project) {
        return isWindows(project) || isLinux(project);
    }
    public static boolean isLinux(File project) {
        return project != null && !isWindows(project) && (new File(project, MARKER).exists()
            || new File(project, "CMakeLists.txt").isFile() && !new File(project, "gradlew").isFile()
                && !new File(project, "settings.gradle").isFile() && !new File(project, "settings.gradle.kts").isFile());
    }
    public static void validateRoot(File project) throws Exception {
        if (isNative(project)) { new IdeLinuxProject(project); return; }
        if (!new File(project, "gradlew").isFile() || !(new File(project, "settings.gradle").isFile()
                || new File(project, "settings.gradle.kts").isFile()))
            throw new IOException("Select an Android, Linux or Windows project root.");
    }
    public static final class Target {
        public final String name;
        public final File executable;
        Target(String name, File executable) { this.name = name; this.executable = executable; }
        @Override public String toString() { return name; }
    }
    public enum TargetProblem { SELECTION_REQUIRED, NO_EXECUTABLES, TARGET_CHANGED, INVALID_NAME, MODEL_INVALID }
    public static final class TargetException extends IOException {
        public final TargetProblem problem;
        public TargetException(TargetProblem problem) {
            super(message(problem)); this.problem = problem;
        }
        public String code() { return "cmake_" + problem.name().toLowerCase(Locale.ROOT); }
        private static String message(TargetProblem problem) {
            switch (problem) {
                case SELECTION_REQUIRED: return "Choose an executable target in the Build panel, then run again.";
                case NO_EXECUTABLES: return "CMake configured successfully but this project has no executable targets.";
                case TARGET_CHANGED: return "The selected CMake target no longer exists. Select a target again.";
                case INVALID_NAME: return "The CMake target name is invalid.";
                default: return "Cannot read this project's CMake executable targets. Configure again and check the task log.";
            }
        }
    }
    public void query() throws IOException {
        File query = inside(build, new File(build, ".cmake/api/v1/query/client-termux-ide/codemodel-v2"));
        if (!query.getParentFile().isDirectory() && !query.getParentFile().mkdirs()) throw new IOException("Cannot prepare CMake query.");
        try (OutputStream ignored = new FileOutputStream(query)) { }
    }
    public List<Target> targets() throws Exception {
        try { return readTargets(); }
        catch (TargetException error) { throw error; }
        catch (Exception error) {
            TargetException failure = new TargetException(TargetProblem.MODEL_INVALID);
            failure.initCause(error); throw failure;
        }
    }
    public boolean hasTargetModel() throws IOException {
        File reply = inside(build, new File(build, ".cmake/api/v1/reply"));
        File[] indexes = reply.listFiles(f -> f.getName().startsWith("index-") && f.getName().endsWith(".json"));
        return indexes != null && indexes.length > 0;
    }
    private List<Target> readTargets() throws Exception {
        if(profile==IdeLinuxProfile.JAVA)return Collections.singletonList(new Target("application",
            inside(build,new File(build,"install/termux-app/bin/termux-app"))));
        File reply = inside(build, new File(build, ".cmake/api/v1/reply"));
        File[] indexes = reply.listFiles(f -> f.getName().startsWith("index-") && f.getName().endsWith(".json"));
        if (indexes == null || indexes.length == 0) return Collections.emptyList();
        Arrays.sort(indexes, Comparator.comparingLong(File::lastModified).thenComparing(File::getName).reversed());
        JSONArray objects = json(inside(reply, indexes[0])).getJSONArray("objects");
        JSONObject model = null;
        for (int i = 0; i < objects.length(); i++) {
            JSONObject object = objects.getJSONObject(i);
            if ("codemodel".equals(object.optString("kind")) && object.getJSONObject("version").getInt("major") == 2)
                model = json(inside(reply, new File(reply, object.getString("jsonFile"))));
        }
        if (model == null) throw new IOException("CMake did not publish its executable targets. Configure again.");
        JSONObject paths = model.getJSONObject("paths");
        if (!root.equals(new File(paths.getString("source")).getCanonicalFile())
                || !build.equals(new File(paths.getString("build")).getCanonicalFile()))
            throw new IOException("CMake targets belong to a different project. Configure again.");
        JSONArray configurations = model.getJSONArray("configurations");
        if (configurations.length() != 1) throw new IOException("Select a single-config Ninja project.");
        JSONArray references = configurations.getJSONObject(0).getJSONArray("targets");
        if (references.length() > 1000) throw new IOException("Too many CMake targets.");
        SortedMap<String, Target> result = new TreeMap<>();
        for (int i = 0; i < references.length(); i++) {
            JSONObject target = json(inside(reply, new File(reply, references.getJSONObject(i).getString("jsonFile"))));
            if (!"EXECUTABLE".equals(target.optString("type"))) continue;
            String name = target.getString("name");
            if (name.isEmpty()) throw new TargetException(TargetProblem.INVALID_NAME);
            validateTarget(name);
            JSONArray artifacts = target.optJSONArray("artifacts");
            if (artifacts == null || (profile != IdeLinuxProfile.WINDOWS && artifacts.length() != 1)) continue;
            File binary = null;
            for (int j = 0; j < artifacts.length(); j++) {
                String path = artifacts.getJSONObject(j).getString("path");
                // The Windows codemodel can list a PDB alongside the executable.
                if (profile == IdeLinuxProfile.WINDOWS && !path.toLowerCase(Locale.ROOT).endsWith(".exe")) continue;
                if (binary != null) throw new IOException("CMake target contains multiple executables.");
                File candidate = new File(path);
                binary = inside(build, candidate.isAbsolute() ? candidate : new File(build, path));
            }
            if (binary != null && result.put(name, new Target(name, binary)) != null)
                throw new IOException("Duplicate CMake target.");
        }
        return new ArrayList<>(result.values());
    }
    public Target requireTarget(String name, boolean runnable) throws Exception {
        validateTarget(name);
        Target target = selectTarget(name, targets());
        if (runnable && (!target.executable.isFile() || (profile != IdeLinuxProfile.WINDOWS && !target.executable.canExecute())))
            throw new IOException("The selected build produced no executable.");
        return target;
    }
    public static Target selectTarget(String name, List<Target> targets) throws TargetException {
        if (name == null || name.isEmpty()) {
            if (targets.isEmpty()) throw new TargetException(TargetProblem.NO_EXECUTABLES);
            if (targets.size() > 1) throw new TargetException(TargetProblem.SELECTION_REQUIRED);
            return targets.get(0);
        }
        validateTarget(name);
        for (Target target : targets) if (target.name.equals(name)) return target;
        throw new TargetException(TargetProblem.TARGET_CHANGED);
    }
    public static void validateTarget(String name) throws TargetException {
        if (name == null || name.isEmpty()) throw new TargetException(TargetProblem.SELECTION_REQUIRED);
        if (!name.matches("[A-Za-z0-9_][A-Za-z0-9_.+\\-]{0,127}"))
            throw new TargetException(TargetProblem.INVALID_NAME);
    }
    static File inside(File boundary, File path) throws IOException {
        File resolved = path.getCanonicalFile();
        if (!resolved.getPath().startsWith(boundary.getCanonicalPath() + File.separator))
            throw new IOException("Linux project path leaves its boundary.");
        return resolved;
    }
    static String read(File file, int limit) throws IOException {
        try (InputStream input = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1;) {
                if (output.size() + count > limit) throw new IOException("Linux metadata exceeds its size limit.");
                output.write(buffer, 0, count);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }
    private static JSONObject json(File path) throws Exception {
        if (!path.isFile() || path.length() > 4 * 1024 * 1024) throw new IOException("Invalid CMake/project metadata.");
        return new JSONObject(read(path, 4 * 1024 * 1024));
    }
}
