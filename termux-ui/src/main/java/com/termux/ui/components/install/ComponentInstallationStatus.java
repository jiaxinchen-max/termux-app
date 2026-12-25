package com.termux.ui.components.install;

import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.wine.domain.OpenGLComponents;
import com.termux.ui.wine.domain.SharedDxvkComponents;
import com.termux.ui.wine.domain.TurnipComponents;
import com.termux.ui.wine.runtime.NativeBox64Versions;

import java.io.File;
import java.io.IOException;

/** Local installation facts. Publishing a component into the host is a separate operation. */
public final class ComponentInstallationStatus {
    private ComponentInstallationStatus() { }

    public static boolean isInstalled(ComponentDescriptor descriptor, InstalledComponent component) {
        if (component == null || !descriptor.getId().equals(component.getPackageName())) return false;
        File directory = component.getDirectory();
        try {
            if (!directory.isDirectory() || !directory.getAbsoluteFile().equals(directory.getCanonicalFile())) return false;
            String id = component.getPackageName();
            if (OpenGLComponents.contains(id)) OpenGLComponents.validatePayload(directory, id);
            else if (TurnipComponents.isBuiltIn(id)) TurnipComponents.validatePayload(directory);
            else if (SharedDxvkComponents.isBuiltIn(id)) SharedDxvkComponents.payloadRoot(directory);
            else if (id.startsWith("glibc_wine_") || id.startsWith("glibc_proton_"))
                return nonEmpty(directory, "glibc/" + id + "/bin/wine");
            else if (NativeBox64Versions.isBuiltIn(id)) return nonEmpty(directory, "glibc/bin/box64");
            else {
                // Other archives retain their installer-owned layout. An empty version directory
                // (or one containing only its receipt) is never an installed payload.
                File[] children = directory.listFiles();
                if (children == null) return false;
                for (File child : children)
                    if (!child.getName().equals(".wine-component.properties")) return true;
                return false;
            }
            return true;
        } catch (IOException invalid) { return false; }
    }

    private static boolean nonEmpty(File root, String relative) throws IOException {
        File file = new File(root, relative);
        return file.isFile() && file.length() > 0
            && file.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator);
    }
}
