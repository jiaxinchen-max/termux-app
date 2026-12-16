package com.termux.ui.wine.importer;

import com.termux.ui.wine.domain.Game;

import java.io.File;
import java.io.IOException;
import java.net.URI;

/** Re-bases launch paths without moving or selecting different game files. */
public final class GameLaunchPaths {
    private GameLaunchPaths() {}

    /** The caller must first authorize newRoot through the host directory resolver. */
    public static Game rebase(Game game, File oldRoot, File newRoot) throws IOException {
        if (game.isNativeDesktop() || game.isWineFileBrowser()
                || !"file".equals(URI.create(game.getRootUri()).getScheme())) {
            throw new IOException("game_root_not_editable");
        }
        validate(game, oldRoot);
        File base = newRoot.getCanonicalFile();
        if (!base.isDirectory()) throw new IOException("game_root_missing");
        if (!base.canRead()) throw new IOException("game_root_unreadable");
        File executable = new File(oldRoot, game.getExecutable()).getCanonicalFile();
        File directory = new File(oldRoot, game.getWorkingDirectory()).getCanonicalFile();
        String relativeExe = relative(base, executable);
        String relativeDirectory = relative(base, directory);
        GameImportValidation.requireSafeGamePaths(relativeExe, relativeDirectory);
        return new Game(game.getId(), game.getName(), base.toURI().toString(), relativeExe,
            relativeDirectory, game.getArguments(), game.getArtworkUri(),
            game.getLastPlayedAt(), game.getCreatedAt());
    }

    public static void validate(Game game, File root) throws IOException {
        if (!GameImportValidation.isSafeRelativeFile(game.getExecutable())) {
            throw new IOException("invalid_game_executable");
        }
        File base = root.getCanonicalFile();
        File executable = new File(base, game.getExecutable()).getCanonicalFile();
        relative(base, executable);
        if (!game.isNativeDesktop() && !game.isWineFileBrowser()
                && (!executable.isFile() || !executable.canRead())) {
            throw new IOException("game_executable_unreadable");
        }
        GameWorkingDirectory.relative(base,
            GameWorkingDirectory.display(base, game.getWorkingDirectory()));
    }

    private static String relative(File root, File target) throws IOException {
        if (root.equals(target)) return ".";
        String prefix = root.getPath().endsWith(File.separator)
            ? root.getPath() : root.getPath() + File.separator;
        if (!target.getPath().startsWith(prefix)) {
            throw new IOException("game_root_excludes_launch_target");
        }
        return target.getPath().substring(prefix.length());
    }
}
