package com.termux.ui.files;

import com.termux.ui.diagnostics.DiagnosticLog;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.EnumSet;
import java.util.Set;

/** Deletion only: bounded private trees, no links followed and no group/other permissions added. */
public final class PrivateTreeDeletion {
    private PrivateTreeDeletion() { }

    public static void delete(File boundary, File target, String code) throws IOException {
        Path lexical = boundary.toPath().toAbsolutePath().normalize();
        Path requested = target.toPath().toAbsolutePath().normalize();
        try {
            if (!requested.startsWith(lexical)) throw new IOException(code + "_path_escape");
            Path root = boundary.getCanonicalFile().toPath();
            Path path = root.resolve(lexical.relativize(requested));
            UserPrincipal owner = Files.getOwner(root, LinkOption.NOFOLLOW_LINKS);
            if (parentsAreDirectories(root, path)) remove(root, path, owner, 0, new int[]{0}, code);
        } catch (IOException | RuntimeException error) {
            if (!(error instanceof DeletionFailure))
                DiagnosticLog.pathFailure(DiagnosticLog.owner(target) != null ? DiagnosticLog.owner(target) : boundary,
                    target, "delete-tree", error);
            throw error;
        }
    }

    private static boolean parentsAreDirectories(Path root, Path path) throws IOException {
        Path parent = path.getParent();
        if (path.equals(root)) return true;
        for (Path current = root; current != null;) {
            BasicFileAttributes stat;
            try { stat = Files.readAttributes(current, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); }
            catch (NoSuchFileException absent) { return false; }
            if (!stat.isDirectory() || stat.isSymbolicLink()) throw new IOException("private_asset_path_escape");
            if (current.equals(parent)) return true;
            Path relative = current.relativize(parent);
            current = relative.getNameCount() == 0 ? null : current.resolve(relative.getName(0));
        }
        throw new IOException("private_asset_path_escape");
    }

    private static void remove(Path root, Path path, UserPrincipal owner, int depth,
                               int[] entries, String code) throws IOException {
        try {
            if (depth > 64 || ++entries[0] > 250_000) throw new IOException(code + "_limit");
            if (!parentsAreDirectories(root, path)) return;
            PosixFileAttributes stat;
            try { stat = Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS); }
            catch (NoSuchFileException absent) { return; }
            if (stat.isDirectory() && !stat.isSymbolicLink()) {
                Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
                permissions.addAll(stat.permissions());
                boolean changed = permissions.addAll(EnumSet.of(PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE));
                if (changed) {
                    if (!stat.owner().equals(owner)) throw new IOException(code + "_directory_owner_mismatch");
                    DirectoryPermissions.repair.apply(path);
                    PosixFileAttributes after = Files.readAttributes(path, PosixFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (!after.isDirectory() || after.isSymbolicLink() || !stat.owner().equals(after.owner())
                            || (stat.fileKey() != null && !stat.fileKey().equals(after.fileKey())))
                        throw new IOException(code + "_directory_changed");
                }
                try (DirectoryStream<Path> children = Files.newDirectoryStream(path)) {
                    for (Path child : children) remove(root, child, owner, depth + 1, entries, code);
                } catch (DirectoryIteratorException error) { throw error.getCause(); }
                catch (NoSuchFileException absent) { return; }
            }
            // deleteIfExists distinguishes ENOENT from permissions and other real failures.
            Files.deleteIfExists(path);
        } catch (IOException | RuntimeException error) {
            if (error instanceof DeletionFailure) throw (DeletionFailure) error;
            File file = path.toFile();
            DiagnosticLog.pathFailure(DiagnosticLog.owner(file) != null ? DiagnosticLog.owner(file) : root.toFile(),
                file, "delete-entry", error);
            throw new DeletionFailure(code, error);
        }
    }
    private static final class DeletionFailure extends IOException {
        DeletionFailure(String code, Throwable cause) { super(code + "_delete_failed", cause); }
    }

}
