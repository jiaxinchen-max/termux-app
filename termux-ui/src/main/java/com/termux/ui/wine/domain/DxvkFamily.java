package com.termux.ui.wine.domain;

import java.util.Locale;
import java.util.regex.Pattern;

/** Menu families share the existing DXVK installation type and profile value. */
public enum DxvkFamily {
    STANDARD("DXVK"), GPL_ASYNC("DXVK GPL Async");

    private static final Pattern GPL = Pattern.compile("(^|[^a-z0-9])(?:dxvk[-_ ]*)?gpl[-_ ]*async([^a-z0-9]|$)");
    private final String displayName;

    DxvkFamily(String displayName) { this.displayName = displayName; }
    public String displayName() { return displayName; }

    public static DxvkFamily of(String id, String legacyName) {
        String group = com.termux.ui.components.index.ComponentMenuCatalog.get().group(id);
        if ("directx/dxvk-gpl-async".equals(group)) return GPL_ASYNC;
        if ("directx/dxvk".equals(group)) return STANDARD;
        String value = id == null ? "" : id.toLowerCase(Locale.ROOT);
        // Explicit markers on new imports win over user-entered names/slugs.
        if (value.startsWith("custom-dxvk-family-standard-")) return STANDARD;
        if (value.startsWith("custom-dxvk-family-gplasync-")) return GPL_ASYNC;
        if (GPL.matcher(value).find()) return GPL_ASYNC;
        // Old custom/host records only had a name; unknown records remain reachable in DXVK.
        if (GPL.matcher(legacyName == null ? "" : legacyName.toLowerCase(Locale.ROOT)).find()) return GPL_ASYNC;
        return STANDARD;
    }

    public String customIdPrefix() {
        return "custom-dxvk-family-" + (this == GPL_ASYNC ? "gplasync-" : "standard-");
    }
}
