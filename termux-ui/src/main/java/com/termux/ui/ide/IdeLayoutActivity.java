package com.termux.ui.ide;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Associates preview layouts with activities declared in the selected Manifest. */
final class IdeLayoutActivity {
    static final String TOOLS = "http://schemas.android.com/tools";
    private static final int FILE_LIMIT = 128 * 1024;
    private static final int TOTAL_LIMIT = 1024 * 1024;
    final String name, runtimeTheme;
    final List<String> runtimeChoices;
    final List<File> inputs;

    private IdeLayoutActivity(String name, String runtimeTheme, List<File> inputs) {
        this(name, runtimeTheme, Collections.emptyList(), inputs);
    }

    private IdeLayoutActivity(String name, String runtimeTheme, List<String> runtimeChoices, List<File> inputs) {
        this.name = name;
        this.runtimeTheme = runtimeTheme;
        this.runtimeChoices = Collections.unmodifiableList(runtimeChoices);
        this.inputs = Collections.unmodifiableList(inputs);
    }

    static String declaredContext(String context, IdeLayoutManifest manifest, String namespace) {
        if (context.isEmpty()) return "";
        String inNamespace = qualified(context, namespace), inManifest = qualified(context, manifest.packageName);
        if (manifest.activityThemes.containsKey(inNamespace)) return inNamespace;
        if (manifest.activityThemes.containsKey(inManifest)) return inManifest;
        if (manifest.activityThemes.containsKey(context)) return context;
        for (String activity : manifest.activityThemes.keySet()) {
            String resolved = qualified(activity, namespace);
            if (resolved.equals(inNamespace) || resolved.equals(inManifest)) return activity;
        }
        return "";
    }

    private static String qualified(String name, String namespace) {
        if (namespace.isEmpty()) return name;
        if (name.startsWith(".")) return namespace + name;
        return name.contains(".") ? name : namespace + "." + name;
    }

    static IdeLayoutActivity resolve(IdeDiagnosticsSnapshot receipt, IdeLayoutResources resources,
                                    IdeLayoutSourceSets sets, String context) throws IOException {
        return resolve(receipt, resources, sets, context, null);
    }

    static IdeLayoutActivity resolve(IdeDiagnosticsSnapshot receipt, IdeLayoutResources resources,
                                    IdeLayoutSourceSets sets, String context, IdeLayoutOwnership.ReferenceLookup references) throws IOException {
        return resolve(receipt, resources, sets, context, references, null);
    }

    static IdeLayoutActivity resolve(IdeDiagnosticsSnapshot receipt, IdeLayoutResources resources,
                                    IdeLayoutSourceSets sets, String context, IdeLayoutOwnership.ReferenceLookup references,
                                    IdeLayoutOwnership.ThemedLookup themedReferences) throws IOException {
        IdeLayoutManifest manifest = resources.manifest;
        String namespace = sets == null || sets.namespace.isEmpty() ? manifest.packageName : sets.namespace;
        List<File> inputs = new ArrayList<>();
        String explicit = declaredContext(context, manifest, namespace);
        if (!context.isEmpty() && explicit.isEmpty() || manifest.activityThemes.isEmpty())
            return new IdeLayoutActivity("", "", inputs);

        File project = receipt.project.getCanonicalFile();
        File layout = receipt.file.getCanonicalFile();
        IdeLayoutOwnership ownership = new IdeLayoutOwnership(resources, namespace, references, themedReferences);
        Set<File> roots = codeRoots(layout, sets);
        Map<String, IdeLayoutActivityCode.Themes> matches = new LinkedHashMap<>();
        int total = 0;
        for (String activity : manifest.activityThemes.keySet()) {
            if (!explicit.isEmpty() && !activity.equals(explicit)) continue;
            String className = qualified(activity, namespace);
            int dot = className.lastIndexOf('.');
            if (dot <= 0 || className.contains("$")) continue;
            String simpleName = className.substring(dot + 1), packageName = className.substring(0, dot);
            String relative = className.replace('.', File.separatorChar);
            List<File> candidates = new ArrayList<>();
            for (File root : roots) {
                if (!root.getPath().startsWith(project.getPath() + File.separator)) continue;
                for (String extension : new String[]{".java", ".kt"}) {
                    File file = new File(root, relative + extension);
                    if (file.isFile() && file.getCanonicalFile().equals(file)) candidates.add(file);
                }
            }
            inputs.addAll(candidates);
            if (inputs.size() > 96) return new IdeLayoutActivity(explicit, "", new ArrayList<>());
            if (candidates.size() != 1) continue;
            File file = candidates.get(0);
            if (file.length() > FILE_LIMIT) return new IdeLayoutActivity(explicit, "", inputs);
            try (InputStream stream = IdeResourceInputs.open(file, receipt, FILE_LIMIT)) {
                byte[] bytes = new byte[FILE_LIMIT + 1];
                int size = 0, count;
                while (size < bytes.length && (count = stream.read(bytes, size, bytes.length - size)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Activity lookup cancelled");
                    size += count;
                }
                total += size;
                if (size > FILE_LIMIT || total > TOTAL_LIMIT) return new IdeLayoutActivity(explicit, "", inputs);
                String manifestTheme = manifest.activityThemes.get(activity);
                IdeLayoutActivityCode.Themes theme = IdeLayoutActivityCode.matchedThemes(new String(bytes, 0, size, StandardCharsets.UTF_8),
                    file.getName().endsWith(".kt"), simpleName, packageName, namespace, ownership.bindingLayouts(),
                    (reference, runtime) -> matchesLayout(ownership, resources, reference, manifestTheme, runtime));
                if (theme != null) matches.put(activity, theme);
            } catch (InterruptedIOException cancelled) {
                throw cancelled;
            } catch (IOException unreadable) {
                return new IdeLayoutActivity(explicit, "", inputs);
            }
        }
        if (explicit.isEmpty()) {
            // An ancestor layout can carry its Activity explicitly even without a local source file.
            for (String hint : ownership.hintedActivities) matches.putIfAbsent(hint, IdeLayoutActivityCode.Themes.MANIFEST);
            for (Map.Entry<String, String> hint : ownership.hints.entrySet()) {
                String activity = hint.getValue();
                if (!matches.containsKey(activity)
                        && ownership.containsThemedReference(hint.getKey(), manifest.activityThemes.get(activity)))
                    matches.put(activity, IdeLayoutActivityCode.Themes.MANIFEST);
            }
        }
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Activity lookup cancelled");
        if (ownership.lookupLimitReached()) return new IdeLayoutActivity(explicit, "", inputs);
        String selected = explicit.isEmpty() && matches.size() == 1 ? matches.keySet().iterator().next() : explicit;
        IdeLayoutActivityCode.Themes themes = matches.getOrDefault(selected, IdeLayoutActivityCode.Themes.MANIFEST);
        String theme = styleReference(resources, themes.automatic);
        List<String> choices = new ArrayList<>();
        for (String field : themes.choices) {
            String reference = styleReference(resources, field);
            if (!reference.isEmpty()) choices.add(reference);
        }
        return new IdeLayoutActivity(selected, theme, choices, inputs);
    }

    private static boolean matchesLayout(IdeLayoutOwnership ownership, IdeLayoutResources resources,
                                         String reference, String manifestTheme, IdeLayoutActivityCode.Themes runtime) {
        if (ownership.containsReference(reference)) return true;
        String automatic = styleReference(resources, runtime.automatic);
        if (!automatic.isEmpty()) return ownership.containsThemedReference(reference, automatic);
        if (ownership.containsThemedReference(reference, manifestTheme)) return true;
        for (String field : runtime.choices) {
            String choice = styleReference(resources, field);
            if (!choice.isEmpty() && ownership.containsThemedReference(reference, choice)) return true;
        }
        return false;
    }

    private static String styleReference(IdeLayoutResources resources, String field) {
        if (field.isEmpty()) return "";
        String result = "";
        for (String style : resources.styles.names) {
            if (!style.startsWith("@style/") || !style.substring(7).replace('.', '_').equals(field)) continue;
            if (!result.isEmpty()) return "";
            result = style;
        }
        return result;
    }

    private static Set<File> codeRoots(File layout, IdeLayoutSourceSets sets) {
        if (sets != null && !sets.activitySources.isEmpty()) return sets.activitySources;
        File sourceSet = layout.getParentFile().getParentFile().getParentFile();
        Set<File> roots = new LinkedHashSet<>();
        addCodeRoots(roots, sourceSet);
        File source = sourceSet.getParentFile();
        if (source != null && "src".equals(source.getName())) addCodeRoots(roots, new File(source, "main"));
        return roots;
    }

    private static void addCodeRoots(Set<File> roots, File sourceSet) {
        roots.add(new File(sourceSet, "java"));
        roots.add(new File(sourceSet, "kotlin"));
    }

}
