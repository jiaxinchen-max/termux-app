package com.termux.ui.wine.runtime;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.XServerBackendType;
import com.termux.ui.runtime.XServerBackendSelection;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.VortekComponents;

/** Admission is checked before component preparation as well as launch. */
public final class VortekRuntime {
    public static void requireHost(RuntimeProfile profile, GameStoragePaths paths) {
        VortekComponents.validateCombination(profile);
        if (VortekComponents.uses(profile.getGraphicsDriver()) &&
                XServerBackendSelection.read(paths) == XServerBackendType.LIBXSERVER_EXTERNAL &&
                !com.termux.ui.runtime.LibxserverContract.isReady(paths.getTermuxPrefixDirectory()))
            throw new IllegalArgumentException("libxserver_components_missing");
    }
    private VortekRuntime() { }
}
