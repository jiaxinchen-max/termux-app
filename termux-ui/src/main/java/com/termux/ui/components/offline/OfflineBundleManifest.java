package com.termux.ui.components.offline;

import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.components.index.ComponentIndex;
import com.termux.ui.components.index.StrictJsonParser;
import com.termux.ui.components.index.ComponentMenuCatalog;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** A bundle is a selection of host-pinned artifacts, never a replacement component index. */
public final class OfflineBundleManifest {
    public static final int MAX_BYTES = 1024 * 1024;
    public final List<ComponentDescriptor> components;

    private OfflineBundleManifest(List<ComponentDescriptor> components) {
        this.components = Collections.unmodifiableList(components);
    }

    public static String path(ComponentDescriptor descriptor) throws IOException {
        return ComponentMenuCatalog.get().path(descriptor);
    }

    public OfflineBundleManifest select(Collection<String> explicit) throws IOException {
        if (explicit.isEmpty()) throw new IOException("offline_selection_empty");
        Map<String, ComponentDescriptor> available = new LinkedHashMap<>();
        for (ComponentDescriptor component : components) available.put(component.getId(), component);
        Set<String> selected = new LinkedHashSet<>(explicit);
        if (selected.size() != explicit.size()) throw new IOException("offline_selection_duplicate");
        for (String id : new ArrayList<>(selected)) {
            if (!available.containsKey(id)) throw new IOException("offline_selection_unknown:" + id);
            for (String related : ComponentMenuCatalog.get().owned(id)) {
                if (!available.containsKey(related)) throw new IOException("offline_selection_requires:" + related);
                selected.add(related);
            }
        }
        List<ComponentDescriptor> result = new ArrayList<>();
        for (ComponentDescriptor component : components) if (selected.contains(component.getId())) result.add(component);
        return new OfflineBundleManifest(result);
    }

    public Set<String> ids() {
        Set<String> result = new LinkedHashSet<>();
        for (ComponentDescriptor descriptor : components) result.add(descriptor.getId());
        return Collections.unmodifiableSet(result);
    }

    public static Map<String, ComponentDescriptor> allowedPaths(ComponentIndex index) throws IOException {
        Map<String, ComponentDescriptor> result = new LinkedHashMap<>();
        for (ComponentDescriptor descriptor : index.getComponents()) {
            if (!descriptor.getSha256().matches("[a-f0-9]{64}"))
                throw new IOException("offline_unpinned_component:" + descriptor.getId());
            result.put(path(descriptor), descriptor);
        }
        return result;
    }

    public static long maxArchiveBytes(ComponentIndex index) throws IOException {
        long size = 16L * 1024 * 1024;
        for (ComponentDescriptor descriptor : index.getComponents()) {
            if (descriptor.getSize() > Long.MAX_VALUE - size) throw new IOException("offline_size_overflow");
            size += descriptor.getSize();
        }
        return size;
    }

    public static OfflineBundleManifest parse(byte[] bytes, ComponentIndex trusted) throws IOException {
        if (bytes.length == 0 || bytes.length > MAX_BYTES) throw new IOException("offline_manifest_limit");
        String source = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        // Bound recursion before handing untrusted input to the existing strict JSON parser.
        boolean string = false, escaped = false; int depth = 0;
        for (int i = 0; i < source.length(); i++) {
            char value = source.charAt(i);
            if (string) {
                if (escaped) escaped = false;
                else if (value == '\\') escaped = true;
                else if (value == '"') string = false;
            } else if (value == '"') string = true;
            else if (value == '[' || value == '{') { if (++depth > 4) throw new IOException("offline_manifest_depth"); }
            else if (value == ']' || value == '}') depth--;
        }
        Map<String, Object> root = object(new StrictJsonParser(source).parse(), "schemaVersion", "components");
        if (!Long.valueOf(2).equals(root.get("schemaVersion")) || !(root.get("components") instanceof List))
            throw new IOException("offline_manifest_schema");
        List<?> entries = (List<?>) root.get("components");
        if (entries.isEmpty() || entries.size() > trusted.getComponents().size()) throw new IOException("offline_manifest_count");
        List<ComponentDescriptor> selected = new ArrayList<>(); Set<String> ids = new HashSet<>();
        for (Object item : entries) {
            Map<String, Object> entry = object(item, "id", "version", "size", "sha256", "path");
            Object ident = entry.get("id");
            if (!(ident instanceof String) || !ids.add((String) ident)) throw new IOException("offline_duplicate_component");
            ComponentDescriptor descriptor = trusted.find((String) ident)
                .orElseThrow(() -> new IOException("offline_unknown_component:" + ident));
            if (!Long.valueOf(descriptor.getVersion()).equals(entry.get("version")) ||
                    !Long.valueOf(descriptor.getSize()).equals(entry.get("size")) ||
                    !descriptor.getSha256().matches("[a-f0-9]{64}") ||
                    !descriptor.getSha256().equals(entry.get("sha256")) || !path(descriptor).equals(entry.get("path")))
                throw new IOException("offline_component_mismatch:" + ident);
            selected.add(descriptor);
        }
        return new OfflineBundleManifest(selected);
    }

    @SuppressWarnings("unchecked") private static Map<String, Object> object(Object value, String... keys) throws IOException {
        if (!(value instanceof Map)) throw new IOException("offline_manifest_object");
        Map<String, Object> object = (Map<String, Object>) value;
        if (!object.keySet().equals(new HashSet<>(Arrays.asList(keys)))) throw new IOException("offline_manifest_fields");
        return object;
    }
}
