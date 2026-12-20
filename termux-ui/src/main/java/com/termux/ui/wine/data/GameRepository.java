package com.termux.ui.wine.data;

import com.termux.ui.wine.domain.Game;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

public interface GameRepository {
    List<Game> list() throws IOException;
    Optional<Game> find(String gameId) throws IOException;
    void save(Game game) throws IOException;
    void delete(String gameId) throws IOException;

    /** Implementations with shared persistent storage override this as an atomic read/modify/write. */
    default Game updateArtwork(String gameId, String reference) throws IOException {
        Game game = find(gameId).orElseThrow(() -> new IOException("game_not_found"));
        Game updated = new Game(game.getId(), game.getName(), game.getRootUri(),
            game.getExecutable(), game.getWorkingDirectory(), game.getArguments(), reference,
            game.getLastPlayedAt(), game.getCreatedAt());
        save(updated);
        return updated;
    }
}
