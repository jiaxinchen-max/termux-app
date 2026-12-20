package com.termux.ui.wine.artwork;

import com.termux.ui.wine.data.GameRepository;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.recovery.GameAssetMutationLock;
import java.io.IOException;
import java.io.InputStream;

/** Serializes cover publication with other cover edits and game removal. */
public final class GameArtworkEditor {
    private final GameRepository games;
    private final GameArtworkStore store;

    public GameArtworkEditor(GameRepository games, GameArtworkStore store) {
        this.games = games;
        this.store = store;
    }

    public Game replace(String gameId, InputStream image) throws IOException {
        return GameAssetMutationLock.call(() -> {
            if (!games.find(gameId).isPresent()) throw new IOException("game_not_found");
            try (GameArtworkStore.Mutation mutation = store.stageReplacement(gameId, image)) {
                Game updated = games.updateArtwork(gameId, mutation.getReference());
                mutation.commit();
                return updated;
            }
        });
    }

    public Game remove(String gameId) throws IOException {
        return GameAssetMutationLock.call(() -> {
            if (!games.find(gameId).isPresent()) throw new IOException("game_not_found");
            try (GameArtworkStore.Mutation mutation = store.stageRemoval(gameId)) {
                Game updated = games.updateArtwork(gameId, "");
                mutation.commit();
                return updated;
            }
        });
    }
}
