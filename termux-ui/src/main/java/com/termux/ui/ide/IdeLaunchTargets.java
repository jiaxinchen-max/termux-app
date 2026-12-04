package com.termux.ui.ide;

import java.io.IOException;
import java.util.*;
import org.json.JSONObject;

/** Installed-app launch choices use the selected variant's original applicationId. */
public final class IdeLaunchTargets {
    public static final class Target {
        public final String module, variant, applicationId;
        private Target(IdeGradleTargets.Variant variant) {
            module = variant.module; this.variant = variant.name; applicationId = variant.applicationId;
        }
        @Override public String toString() { return module + " · " + variant + "\n" + applicationId; }
    }
    public final long syncedAt;
    public final List<Target> applications;
    public IdeLaunchTargets(JSONObject model) throws Exception {
        IdeGradleTargets variants = new IdeGradleTargets(model); syncedAt = variants.syncedAt;
        List<Target> choices = new ArrayList<>(); Set<String> modules = new HashSet<>();
        for (IdeGradleTargets.Variant variant : variants.variants) if (variant.selected && variant.apk) {
            if (!modules.add(variant.module)) throw new IOException("Duplicate application module");
            if (!validApplicationId(variant.applicationId)) throw new MissingApplicationIdException();
            choices.add(new Target(variant));
        }
        applications = Collections.unmodifiableList(choices);
    }
    public void require(Target target, long expectedSync) throws IOException {
        if (syncedAt == expectedSync) for (Target current : applications)
            if (current.module.equals(target.module) && current.variant.equals(target.variant)
                    && current.applicationId.equals(target.applicationId)) return;
        throw new IdeProjectModelStore.StaleModelException();
    }
    public static boolean validApplicationId(String value) {
        return value != null && value.length() <= 255
            && value.matches("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+");
    }
    public static final class MissingApplicationIdException extends IOException { }
}
