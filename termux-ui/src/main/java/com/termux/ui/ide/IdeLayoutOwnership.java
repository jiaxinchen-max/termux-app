package com.termux.ui.ide;

import org.w3c.dom.Element;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reverse include edges from the same selected layouts used by the renderer. */
final class IdeLayoutOwnership {
    @FunctionalInterface
    interface ReferenceLookup {
        String resolve(String reference) throws IOException;
    }
    @FunctionalInterface
    interface ThemedLookup {
        boolean contains(String root, String target, String theme) throws IOException;
    }

    final Set<String> layouts = new LinkedHashSet<>();
    final Set<String> hintedActivities = new LinkedHashSet<>();
    final Map<String, String> hints = new LinkedHashMap<>();
    private final Set<String> bindingCandidates = new LinkedHashSet<>();
    private final String namespace;
    private final ReferenceLookup lookup;
    private final ThemedLookup themedLookup;
    private final Map<String, String> targets = new LinkedHashMap<>();
    private final Map<String, Boolean> themedMatches = new LinkedHashMap<>();
    private boolean themeIncludes, lookupLimit;
    private final String current;

    IdeLayoutOwnership(IdeLayoutResources resources, String namespace) throws InterruptedIOException {
        this(resources, namespace, null);
    }

    IdeLayoutOwnership(IdeLayoutResources resources, String namespace, ReferenceLookup lookup) throws InterruptedIOException {
        this(resources, namespace, lookup, null);
    }

    IdeLayoutOwnership(IdeLayoutResources resources, String namespace, ReferenceLookup lookup,
                       ThemedLookup themedLookup) throws InterruptedIOException {
        this.namespace = namespace;
        this.lookup = lookup;
        this.themedLookup = themedLookup;
        current = IdeLayoutTheme.qualify(namespace, resources.currentLayout);
        if (resources.currentLayout.isEmpty()) return;
        // The resource inventory excludes the file being edited.
        bindingCandidates.add(current);
        Map<String, Set<String>> parents = new LinkedHashMap<>();
        int count = 0;
        for (Map.Entry<String, String> entry : resources.layouts.entrySet()) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Layout lookup cancelled");
            if (++count > 128) {
                // Partial edges could incorrectly make a shared layout look unique.
                themeIncludes = false;
                layouts.add(current);
                return;
            }
            String owner = IdeLayoutTheme.qualify(namespace, entry.getKey());
            // A selected alias can shadow a source layout of the same name.
            if (!owner.equals(selectedReference(owner))) continue;
            int colon = owner.indexOf(':');
            String ownerPackage = colon < 0 ? "" : owner.substring(1, colon);
            Element root;
            try {
                root = IdeLayoutDocument.parse(entry.getValue()).getDocumentElement();
            } catch (InterruptedIOException cancelled) {
                throw cancelled;
            } catch (Exception invalid) {
                continue;
            }
            bindingCandidates.add(owner);
            String hint = IdeLayoutActivity.declaredContext(
                root.getAttributeNS(IdeLayoutActivity.TOOLS, "context").trim(), resources.manifest, namespace);
            if (!hint.isEmpty()) hints.put(owner, hint);
            List<Element> pending = new ArrayList<>();
            pending.add(root);
            for (int index = 0; index < pending.size(); index++) {
                Element node = pending.get(index);
                if (IdeLayoutExpansion.plain(node, "include")) {
                    String child = IdeLayoutTheme.qualify(ownerPackage, node.getAttribute("layout").trim());
                    themeIncludes |= child.startsWith("?");
                    if (child.matches("@(?:[A-Za-z_][A-Za-z0-9_.]*:)?layout/[a-z_][a-z0-9_]*")) {
                        String target = selectedReference(child);
                        if (!target.isEmpty()) parents.computeIfAbsent(target, key -> new LinkedHashSet<>()).add(owner);
                    }
                } else pending.addAll(IdeLayoutDocument.children(node));
            }
        }
        ArrayDeque<String> reachable = new ArrayDeque<>();
        layouts.add(current);
        reachable.add(current);
        while (!reachable.isEmpty()) {
            String child = reachable.removeFirst();
            for (String parent : parents.getOrDefault(child, java.util.Collections.emptySet())) {
                if (!layouts.add(parent)) continue;
                reachable.addLast(parent);
                if (hints.containsKey(parent)) hintedActivities.add(hints.get(parent));
            }
        }
    }

    boolean containsReference(String reference) {
        return layouts.contains(selectedReference(reference));
    }

    Set<String> bindingLayouts() {
        return themeIncludes && themedLookup != null ? bindingCandidates : layouts;
    }

    boolean containsThemedReference(String root, String theme) {
        if (themedLookup == null || !themeIncludes) return false;
        String selected = selectedReference(root);
        if (!bindingCandidates.contains(selected)) return false;
        String key = selected + "\n" + theme;
        Boolean cached = themedMatches.get(key);
        if (cached != null) return cached;
        if (themedMatches.size() >= 128) {
            lookupLimit = true;
            return false;
        }
        boolean contains;
        try {
            contains = themedLookup.contains(local(selected), local(current), local(theme));
        } catch (IOException inaccessible) {
            // This theme has no valid preview tree in the current resource snapshot.
            contains = false;
        }
        themedMatches.put(key, contains);
        return contains;
    }

    boolean lookupLimitReached() { return lookupLimit; }

    private String local(String reference) {
        return com.termux.ide.plugin.api.ResourcePlugin.Namespace.local(namespace, reference);
    }

    private String selectedReference(String reference) {
        if (lookup == null) return reference;
        String previous = targets.get(reference);
        if (previous != null) return previous;
        String selected;
        try {
            selected = IdeLayoutTheme.qualify(namespace, lookup.resolve(local(reference)));
        } catch (IOException inaccessible) {
            // A failed native lookup cannot establish a layout owner.
            selected = "";
        }
        if (targets.size() < 256) targets.put(reference, selected);
        return selected;
    }
}
