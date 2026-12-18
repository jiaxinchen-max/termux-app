package com.termux.ui.wine.activity;

import com.termux.ui.platform.X11SessionOverrides;
import com.termux.ui.platform.X11SessionOverrides.ControllerOptions;
import com.termux.x11.X11SessionView;

/** Coordinates the live session and durable per-game intent, never writes from lifecycle cleanup. */
final class GameControllerOptions {
    private final X11SessionOverrides overrides;
    private final String gameId;
    private final X11SessionView session;
    private ControllerOptions saved;

    GameControllerOptions(X11SessionOverrides overrides, String gameId, X11SessionView session) {
        this.overrides = overrides;
        this.gameId = gameId;
        this.session = session;
        saved = overrides.getGameControllerOptions(gameId);
    }

    boolean restore() {
        try {
            return session.setGameControllerOptions(saved.pointerMode, saved.showControls);
        } catch (RuntimeException failure) {
            return false;
        }
    }

    boolean setPointerMode(X11SessionView.PointerMode mode) {
        return change(new ControllerOptions(mode, saved.showControls));
    }

    boolean setShowControls(boolean show) {
        return change(new ControllerOptions(saved.pointerMode, show));
    }

    private boolean change(ControllerOptions next) {
        if (session.getActiveInputProfileId() == 0) return false;
        try {
            if (!session.setGameControllerOptions(next.pointerMode, next.showControls)) return false;
            if (overrides.setGameControllerOptions(gameId, next)) {
                saved = next;
                return true;
            }
        } catch (RuntimeException failure) {
            // Keep the prior live intent even if the persistence backend fails exceptionally.
        }
        restore();
        return false;
    }
}
