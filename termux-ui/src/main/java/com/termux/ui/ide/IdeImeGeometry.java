package com.termux.ui.ide;

/** Minimal, non-accumulating displacement to reveal an input row in the unobscured window. */
public final class IdeImeGeometry {
    private IdeImeGeometry() { }
    public static float pan(float anchorTop, float anchorBottom, float safeTop, float safeBottom, float margin) {
        if (safeBottom <= safeTop) return 0;
        float room = Math.max(0, Math.min(margin, (safeBottom - safeTop - (anchorBottom - anchorTop)) / 2));
        if (anchorBottom > safeBottom - room) return Math.max(safeTop - anchorTop, safeBottom - room - anchorBottom);
        if (anchorTop < safeTop + room) return safeTop + room - anchorTop;
        return 0;
    }
}
