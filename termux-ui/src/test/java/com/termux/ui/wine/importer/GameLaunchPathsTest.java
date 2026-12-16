package com.termux.ui.wine.importer;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.domain.Game;
import com.termux.ui.wine.domain.LaunchSpec;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.RuntimeProfilePreset;
import com.termux.ui.wine.domain.RuntimeProfilePresets;
import com.termux.ui.wine.runtime.LaunchSpecFactory;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.*;

public class GameLaunchPathsTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private File root;
    private File bin;
    private Game original;

    @Before public void createGame() throws Exception {
        root = temp.newFolder("古剑 奇谭二");
        bin = new File(root, "Bin");
        assertTrue(bin.mkdir());
        Files.write(new File(bin, "古剑奇谭二.exe").toPath(), new byte[]{1, 2, 3});
        original = new Game("game-1", "古剑奇谭二", bin.toURI().toString(),
            "古剑奇谭二.exe", ".", Arrays.asList("--flag", "two words"), "local-games://artwork/game-1", 42, 10);
    }

    @Test public void parentRootPreservesActualTargetsAndMetadata() throws Exception {
        Game updated = GameLaunchPaths.rebase(original, bin, root);
        assertEquals(root.getCanonicalFile(), new File(URI.create(updated.getRootUri())));
        assertEquals("Bin/古剑奇谭二.exe", updated.getExecutable());
        assertEquals("Bin", updated.getWorkingDirectory());
        assertEquals(new File(bin, original.getExecutable()).getCanonicalFile(),
            new File(root, updated.getExecutable()).getCanonicalFile());
        assertEquals(bin.getCanonicalPath(), GameWorkingDirectory.display(root, updated.getWorkingDirectory()));
        assertEquals(original.getId(), updated.getId());
        assertEquals(original.getName(), updated.getName());
        assertEquals(original.getArguments(), updated.getArguments());
        assertEquals(original.getArtworkUri(), updated.getArtworkUri());
        assertEquals(42, updated.getLastPlayedAt());
        assertEquals(10, updated.getCreatedAt());
        assertArrayEquals(new byte[]{1, 2, 3}, Files.readAllBytes(new File(bin, original.getExecutable()).toPath()));
        assertEquals(".", original.getWorkingDirectory()); // The original draft remains unchanged.
    }

    @Test public void rootCanBeNarrowedWhenItContainsBothTargets() throws Exception {
        Game parent = GameLaunchPaths.rebase(original, bin, root);
        Game narrowed = GameLaunchPaths.rebase(parent, root, bin);
        assertEquals(original.getExecutable(), narrowed.getExecutable());
        assertEquals(".", narrowed.getWorkingDirectory());
    }

    @Test public void rejectsRootThatExcludesWorkingDirectoryEvenIfExeIsInside() throws Exception {
        Game parent = GameLaunchPaths.rebase(original, bin, root)
            .withLaunchDetails(original.getName(), ".", original.getArguments());
        IOException error = assertThrows(IOException.class, () -> GameLaunchPaths.rebase(parent, root, bin));
        assertEquals("game_root_excludes_launch_target", error.getMessage());
    }

    @Test public void samePrefixAndSameNamedExeCannotReplaceActualTarget() throws Exception {
        File sibling = temp.newFolder("古剑 奇谭二-other");
        Files.write(new File(sibling, original.getExecutable()).toPath(), new byte[]{9});
        assertThrows(IOException.class, () -> GameLaunchPaths.rebase(original, bin, sibling));
    }

    @Test public void missingRootOrMissingExeIsRejected() throws Exception {
        assertThrows(IOException.class, () -> GameLaunchPaths.rebase(original, bin, new File(root, "missing")));
        assertTrue(new File(bin, original.getExecutable()).delete());
        assertThrows(IOException.class, () -> GameLaunchPaths.rebase(original, bin, root));
    }

    @Test public void symlinkEscapeIsRejectedButRootAliasKeepsActualTarget() throws Exception {
        File outside = temp.newFolder("outside");
        File escaped = new File(bin, "escape");
        Files.createSymbolicLink(escaped.toPath(), outside.toPath());
        Game bad = original.withLaunchDetails(original.getName(), "escape", original.getArguments());
        assertThrows(IOException.class, () -> GameLaunchPaths.rebase(bad, bin, root));
        File alias = new File(temp.getRoot(), "alias");
        Files.createSymbolicLink(alias.toPath(), root.toPath());
        assertEquals("Bin/古剑奇谭二.exe", GameLaunchPaths.rebase(original, bin, alias).getExecutable());
    }

    @Test public void invalidStoredPathsCannotBeRebased() throws Exception {
        for (String executable : Arrays.asList("../Bin/古剑奇谭二.exe", "/tmp/game.exe", "Bin\\game.exe")) {
            Game bad = new Game(original.getId(), original.getName(), original.getRootUri(), executable,
                ".", original.getArguments(), "", 0);
            assertThrows(IOException.class, () -> GameLaunchPaths.rebase(bad, bin, root));
        }
    }

    @Test public void safAndBuiltinEntriesCannotBeRebased() throws Exception {
        Game saf = new Game("saf", "SAF", "content://com.android.externalstorage.documents/tree/primary%3Agame",
            original.getExecutable(), ".", original.getArguments(), "", 0);
        assertThrows(IOException.class, () -> GameLaunchPaths.rebase(saf, bin, root));
        for (String executable : Arrays.asList(Game.NATIVE_DESKTOP, Game.WINE_FILE_BROWSER)) {
            Game builtin = new Game("builtin", "Desktop", original.getRootUri(), executable,
                ".", original.getArguments(), "", 0);
            assertThrows(IOException.class, () -> GameLaunchPaths.rebase(builtin, bin, root));
            GameLaunchPaths.validate(builtin, bin); // Built-in targets need no physical EXE.
        }
    }

    @Test public void savedRecordAndNewLaunchUseRebasedPathsWhileExistingLaunchStaysFrozen() throws Exception {
        File files = temp.newFolder("files");
        GameStoragePaths paths = new GameStoragePaths(files);
        RuntimeProfile profile = RuntimeProfilePresets.create(original.getId(), RuntimeProfilePreset.RECOMMENDED);
        LaunchSpecFactory factory = new LaunchSpecFactory(paths);
        LaunchSpec before = factory.create("before", original, profile, bin.getPath());
        Game updated = GameLaunchPaths.rebase(original, bin, root);
        FileGameRepository games = new FileGameRepository(paths.getLibraryDirectory());
        games.save(original);
        games.save(updated);
        Game reopened = new FileGameRepository(paths.getLibraryDirectory()).find(original.getId()).get();
        LaunchSpec after = factory.create("after", reopened, profile, root.getPath());
        assertEquals(root.getCanonicalPath(), after.getGameRootPath());
        assertEquals("Bin/古剑奇谭二.exe", after.getExecutable());
        assertEquals("Bin", after.getWorkingDirectory());
        assertEquals(bin.getCanonicalPath(), before.getGameRootPath());
        assertEquals(original.getExecutable(), before.getExecutable());
        assertEquals(".", before.getWorkingDirectory());
    }

    @Test public void uncommittedOrFailedSaveLeavesAllPublishedPathsUnchanged() throws Exception {
        File files = temp.newFolder("storage");
        GameStoragePaths paths = new GameStoragePaths(files);
        FileGameRepository games = new FileGameRepository(paths.getLibraryDirectory());
        games.save(original);
        Game updated = GameLaunchPaths.rebase(original, bin, root);
        GameImportDrafts drafts = new GameImportDrafts(files);
        drafts.discard(original.getId()); // Closing an existing record must not publish its draft.
        assertEquals(original.getRootUri(), games.find(original.getId()).get().getRootUri());
        File obstruction = new File(paths.getLibraryDirectory(), original.getId() + ".tmp");
        assertTrue(obstruction.mkdir());
        assertTrue(new File(obstruction, "block-publication").createNewFile());
        assertThrows(IOException.class, () -> drafts.commit(updated,
            RuntimeProfilePresets.create(original.getId(), RuntimeProfilePreset.RECOMMENDED)));
        Game unchanged = games.find(original.getId()).get();
        assertEquals(original.getRootUri(), unchanged.getRootUri());
        assertEquals(original.getExecutable(), unchanged.getExecutable());
        assertEquals(original.getWorkingDirectory(), unchanged.getWorkingDirectory());
        assertTrue(new File(obstruction, "block-publication").delete());
        assertTrue(obstruction.delete());
        drafts.commit(updated, RuntimeProfilePresets.create(original.getId(), RuntimeProfilePreset.RECOMMENDED));
        assertEquals(updated.getRootUri(), games.find(original.getId()).get().getRootUri());
    }
}
