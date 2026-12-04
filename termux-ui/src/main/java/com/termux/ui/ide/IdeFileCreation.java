package com.termux.ui.ide;

import androidx.annotation.RequiresApi;
import com.termux.ui.R;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** File-tree templates adapted from AndroidIDE's NewFileAction, ProjectWriter and ClassBuilder. */
@RequiresApi(26)
public final class IdeFileCreation {
    public enum Kind {
        EMPTY(R.string.ide_create_empty_file), FOLDER(R.string.ide_create_folder),
        CLASS(R.string.ide_create_java_class), INTERFACE(R.string.ide_create_java_interface),
        ENUM(R.string.ide_create_java_enum), ACTIVITY(R.string.ide_create_java_activity),
        LAYOUT(R.string.ide_create_layout), MENU(R.string.ide_create_menu), DRAWABLE(R.string.ide_create_drawable);

        public final int label;
        Kind(int label) { this.label = label; }

        String resource() {
            switch (this) {
                case LAYOUT: return "layout";
                case MENU: return "menu";
                case DRAWABLE: return "drawable";
                default: return null;
            }
        }
    }

    public interface Template {
        String read(String assetPath) throws IOException;
    }

    private static final Pattern JAVA_PATH = Pattern.compile("(?:^|/)src/[^/]+/java/(.+)$");
    private static final Pattern RESOURCE_PATH = Pattern.compile("(?:^|/)src/[^/]+/res(?:/([^/]+))?$");
    private static final String KEYWORDS = " abstract assert boolean break byte case catch char class const continue "
        + "default do double else enum extends final finally float for goto if implements import instanceof int "
        + "interface long native new package private protected public return short static strictfp super switch "
        + "synchronized this throw throws transient try void volatile while true false null _ ";

    private IdeFileCreation() { }

    public static List<Kind> choices(File project, File directory) {
        String relative = relative(project, directory);
        if (JAVA_PATH.matcher(relative).find())
            return Arrays.asList(Kind.CLASS, Kind.INTERFACE, Kind.ENUM, Kind.ACTIVITY, Kind.EMPTY);
        Matcher resource = RESOURCE_PATH.matcher(relative);
        if (!resource.find()) return Collections.singletonList(Kind.EMPTY);
        String resourceFolder = resource.group(1);
        if (resourceFolder == null) return Arrays.asList(Kind.LAYOUT, Kind.MENU, Kind.DRAWABLE, Kind.EMPTY);
        for (Kind kind : Arrays.asList(Kind.LAYOUT, Kind.MENU, Kind.DRAWABLE)) {
            String base = kind.resource();
            if (resourceFolder.equals(base) || resourceFolder.startsWith(base + "-"))
                return Arrays.asList(kind, Kind.EMPTY);
        }
        return Collections.singletonList(Kind.EMPTY);
    }

    public static File create(IdeWorkspace workspace, File project, File directory, Kind kind,
                              String name, boolean activityLayout, String indent, Set<String> openPaths,
                              Template template) throws IOException {
        if (!project.isDirectory() || !project.equals(workspace.checked(project)) || !project.equals(workspace.owner(project))
                || !directory.isDirectory() || !directory.equals(workspace.checked(directory))
                || !project.equals(workspace.owner(directory)))
            throw new IOException("Creation directory changed or leaves the project");
        if (kind != Kind.FOLDER && !choices(project, directory).contains(kind))
            throw new IOException("File type does not match the directory");

        LinkedHashMap<Path, String> files = new LinkedHashMap<>();
        String resource = kind.resource();
        if (resource != null) {
            String base = withoutExtension(name, ".xml");
            if (!base.matches("[a-z][a-z0-9_]*")) throw new IOException("Invalid Android resource name");
            File destination = directory.getName().equals("res") ? new File(directory, resource) : directory;
            files.put(target(workspace, project, destination, base + ".xml"), asset(template, resource));
        } else if (kind == Kind.EMPTY || kind == Kind.FOLDER) {
            files.put(target(workspace, project, directory, name), "");
        } else {
            Matcher source = JAVA_PATH.matcher(relative(project, directory));
            if (!source.find()) throw new IOException("Java package directory required");
            String packagePath = source.group(1);
            for (String component : packagePath.split("/")) requireIdentifier(component);
            String className = withoutExtension(name, ".java");
            requireIdentifier(className);
            if (Arrays.asList("var", "yield", "record", "sealed", "permits").contains(className))
                throw new IOException("Invalid Java type name");
            files.put(target(workspace, project, directory, className + ".java"),
                javaSource(kind, packagePath.replace('/', '.'), className, indent));
            if (kind == Kind.ACTIVITY && activityLayout) {
                File sourceSet = new File(project, relative(project, directory).substring(0, source.start(1))).getParentFile();
                files.put(target(workspace, project, new File(sourceSet, "res/layout"), layoutName(className)),
                    asset(template, "layout"));
            }
        }

        for (Path path : files.keySet()) {
            if (openPaths.contains(path.toString())) throw new IOException("Creation target has an open draft");
        }
        List<Path> created = new ArrayList<>();
        try {
            for (Map.Entry<Path, String> entry : files.entrySet()) {
                Path path = entry.getKey();
                createDirectories(path.getParent(), created);
                if (kind == Kind.FOLDER) {
                    Files.createDirectory(path);
                    created.add(path);
                } else {
                    try (OutputStream out = Files.newOutputStream(path, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                        created.add(path);
                        out.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                    }
                }
            }
        } catch (IOException failure) {
            for (int i = created.size() - 1; i >= 0; i--) {
                try { Files.deleteIfExists(created.get(i)); }
                catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            }
            throw failure;
        }
        return files.keySet().iterator().next().toFile();
    }

    private static String relative(File project, File directory) {
        String root = project.getPath() + File.separator;
        String path = directory.getPath();
        return path.startsWith(root) ? path.substring(root.length()).replace(File.separatorChar, '/') : "";
    }

    private static Path target(IdeWorkspace workspace, File project, File directory, String name) throws IOException {
        if (name.length() > 240 || name.contains("\\") || name.chars().anyMatch(Character::isISOControl))
            throw new IOException("Invalid file name");
        for (String part : name.split("/", -1))
            if (part.isEmpty() || part.equals(".") || part.equals("..")) throw new IOException("Invalid file name");
        File target = new File(directory, name);
        if (!target.equals(workspace.checked(target)) || relative(project, target).isEmpty())
            throw new IOException("Creation target leaves the directory or follows a link");
        for (Path path = target.toPath(); !path.equals(project.toPath()); path = path.getParent())
            if (Files.isSymbolicLink(path)) throw new IOException("Creation target follows a link");
        if (target.exists()) throw new java.nio.file.FileAlreadyExistsException(target.getName());
        return target.toPath();
    }

    private static void createDirectories(Path path, List<Path> created) throws IOException {
        if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return;
        createDirectories(path.getParent(), created);
        Files.createDirectory(path);
        created.add(path);
    }

    private static String withoutExtension(String name, String extension) {
        return name.endsWith(extension) ? name.substring(0, name.length() - extension.length()) : name;
    }

    private static void requireIdentifier(String name) throws IOException {
        if (name.isEmpty() || !Character.isJavaIdentifierStart(name.codePointAt(0)) || KEYWORDS.contains(" " + name + " "))
            throw new IOException("Invalid Java identifier: " + name);
        for (int index = 0; index < name.length();) {
            int point = name.codePointAt(index);
            if (!Character.isJavaIdentifierPart(point) || Character.isIdentifierIgnorable(point))
                throw new IOException("Invalid Java identifier: " + name);
            index += Character.charCount(point);
        }
    }

    private static String javaSource(Kind kind, String packageName, String name, String indent) {
        String header = "package " + packageName + ";\n\n";
        switch (kind) {
            case CLASS: return header + "public class " + name + " {\n}\n";
            case INTERFACE: return header + "public interface " + name + " {\n}\n";
            case ENUM: return header + "public enum " + name + " {\n" + indent + "ENUM_DECLARED\n}\n";
            case ACTIVITY:
                return header + "import android.os.Bundle;\nimport androidx.appcompat.app.AppCompatActivity;\n\n"
                    + "public class " + name + " extends AppCompatActivity {\n"
                    + indent + "@Override\n" + indent + "protected void onCreate(Bundle savedInstanceState) {\n"
                    + indent + indent + "super.onCreate(savedInstanceState);\n" + indent + "}\n}\n";
            default: throw new AssertionError(kind);
        }
    }

    private static String layoutName(String className) throws IOException {
        String base = className.endsWith("Activity") ? "activity" + withoutExtension(className, "Activity")
            : className.endsWith("Fragment") ? "fragment" + withoutExtension(className, "Fragment") : "layout" + className;
        StringBuilder result = new StringBuilder();
        boolean uppercase = false;
        for (int i = 0; i < base.length(); i++) {
            char letter = base.charAt(i);
            if (Character.isUpperCase(letter)) {
                result.append('_').append(Character.toLowerCase(letter));
                uppercase = true;
            } else result.append(letter);
        }
        String name = uppercase ? result.toString() : "layout_" + className.toLowerCase(Locale.ROOT);
        if (!name.matches("[a-z][a-z0-9_]*")) throw new IOException("Cannot derive an Android layout name");
        return name + ".xml";
    }

    private static String asset(Template template, String name) throws IOException {
        return template.read("templates/xml/" + name + ".xml");
    }
}
