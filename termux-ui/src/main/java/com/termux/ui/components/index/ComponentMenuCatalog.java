package com.termux.ui.components.index;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The same packaged metadata is read by the UI, archive reader and Python bundler. */
public final class ComponentMenuCatalog {
    public static final class Group {
        public final String id, title, titleZh;
        Group(String id, String title, String titleZh) { this.id = id; this.title = title; this.titleZh = titleZh; }
        public String title(Locale locale) { return "zh".equals(locale.getLanguage()) ? titleZh : title; }
    }
    private final Map<String, Group> groups = new LinkedHashMap<>();
    private final Map<String, String> paths = new LinkedHashMap<>();
    private final Map<String, List<String>> owned = new LinkedHashMap<>();
    private static final class Holder {
        static final ComponentMenuCatalog INSTANCE = load();
        static ComponentMenuCatalog load() {
            try (InputStream input = ComponentMenuCatalog.class.getResourceAsStream("/component-menu.json")) {
                if (input == null) throw new IOException("component_menu_missing");
                return new ComponentMenuCatalog(input);
            } catch (IOException e) { throw new IllegalStateException("Invalid packaged component menu", e); }
        }
    }
    public static ComponentMenuCatalog get() { return Holder.INSTANCE; }

    @SuppressWarnings("unchecked")
    public ComponentMenuCatalog(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(); byte[] buffer = new byte[8192]; int n;
        while ((n = input.read(buffer)) != -1) {
            if (bytes.size() + n > 1024 * 1024) throw new IOException("component_menu_limit");
            bytes.write(buffer, 0, n);
        }
        try {
            Map<String, Object> root = (Map<String, Object>) new StrictJsonParser(new String(bytes.toByteArray(), StandardCharsets.UTF_8)).parse();
            if (!Long.valueOf(1).equals(root.get("schemaVersion")) || !root.keySet().equals(new HashSet<>(Arrays.asList("schemaVersion", "groups", "components", "ownedComponents"))))
                throw new IllegalArgumentException();
            for (Object value : (List<?>)root.get("groups")) {
                Map<String, Object> row = (Map<String, Object>)value;
                String id = (String)row.get("id");
                if (!id.matches("[a-z0-9-]+(?:/[a-z0-9-]+){0,3}") || groups.containsKey(id)) throw new IllegalArgumentException();
                int separator = id.lastIndexOf('/');
                if (separator > 0 && !groups.containsKey(id.substring(0, separator))) throw new IllegalArgumentException();
                groups.put(id, new Group(id, Objects.requireNonNull((String)row.get("title")), Objects.requireNonNull((String)row.get("titleZh"))));
            }
            for (Map.Entry<String, Object> row : ((Map<String, Object>)root.get("components")).entrySet()) {
                String path = (String)row.getValue();
                if (!row.getKey().matches("[A-Za-z0-9._-]+") || !groups.containsKey(path)) throw new IllegalArgumentException();
                paths.put(row.getKey(), path);
            }
            for (Map.Entry<String, Object> row : ((Map<String, Object>)root.get("ownedComponents")).entrySet()) {
                if (!paths.containsKey(row.getKey())) throw new IllegalArgumentException();
                List<String> ids = new ArrayList<>();
                for (Object id : (List<?>)row.getValue()) {
                    if (!(id instanceof String) || !paths.containsKey(id) || id.equals(row.getKey()) || ids.contains(id)) throw new IllegalArgumentException();
                    ids.add((String)id);
                }
                owned.put(row.getKey(), Collections.unmodifiableList(ids));
            }
        } catch (RuntimeException e) { throw new IOException("component_menu_invalid", e); }
    }
    public Set<String> ids() { return Collections.unmodifiableSet(paths.keySet()); }
    public String group(String id) { return paths.get(id); }
    public Group groupInfo(String id) { return groups.get(id); }
    public List<String> owned(String id) { return owned.getOrDefault(id, Collections.emptyList()); }
    public String path(ComponentDescriptor descriptor) throws IOException {
        String group = paths.get(descriptor.getId());
        if (group == null) throw new IOException("offline_component_unclassified:" + descriptor.getId());
        return group + "/" + descriptor.getId() + "-" + descriptor.getVersion() + ".archive";
    }
    public boolean within(String component, String group) {
        String path = paths.get(component);
        return path != null && (group.isEmpty() || path.equals(group) || path.startsWith(group + "/"));
    }
    public List<Group> children(String parent, Collection<ComponentDescriptor> available) {
        List<Group> result = new ArrayList<>();
        for (Group group : groups.values()) {
            int slash = group.id.lastIndexOf('/');
            if (!(slash < 0 ? "" : group.id.substring(0, slash)).equals(parent)) continue;
            for (ComponentDescriptor descriptor : available) if (within(descriptor.getId(), group.id)) { result.add(group); break; }
        }
        return result;
    }
}
