package com.termux.ui.ide;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;
import java.util.UUID;

/** API26 filesystem mutations, bounded to one project and without following leaf links. */
public final class IdeFileActions {
    public static final class Plan {
        public final File project, source;
        public final boolean directory;
        public final boolean projectRoot;
        private final BasicFileAttributes before;
        private Plan(File project, File source, BasicFileAttributes before) {
            this.project = project; this.source = source; this.before = before; directory = before.isDirectory();projectRoot=project.equals(source);
        }
        public boolean contains(String path) {
            return path.equals(source.getPath()) || directory && path.startsWith(source.getPath() + File.separator);
        }
        public File target(String name) throws IOException {
            if(projectRoot)IdeWorkspace.requireProjectName(name);else validateName(name);
            return new File(source.getParentFile(), name);
        }
    }
    public static final class Result {
        public final Plan plan;
        public final File target, cleanup;
        public final IOException cleanupFailure;
        private Result(Plan plan, File target, File cleanup, IOException failure) {
            this.plan = plan; this.target = target; this.cleanup = cleanup; cleanupFailure = failure;
        }
        /** Null denotes a deleted location. Directory descendants retain their relative suffix. */
        public String map(String path) {
            if (path == null || !plan.contains(path)) return path;
            return target == null ? null : target.getPath() + path.substring(plan.source.getPath().length());
        }
    }
    public static Plan inspect(IdeWorkspace workspace, File project, File input) throws IOException {
        File root = workspace.checked(project);
        if (!root.isDirectory() || !root.getParentFile().equals(workspace.root)) throw new IOException("Not a project");
        File parent = workspace.checked(input.getAbsoluteFile().getParentFile());
        if (!parent.equals(root) && !parent.getPath().startsWith(root.getPath() + File.separator))
            throw new IOException("File operation leaves project");
        if (input.getName().isEmpty() || input.getName().equals(".") || input.getName().equals(".."))
            throw new IOException("Invalid entry");
        File source = new File(parent, input.getName());
        if (source.equals(root)) throw new IOException("Use the project action for project roots");
        return new Plan(root, source, attributes(source));
    }
    private static BasicFileAttributes attributes(File file) throws IOException {
        return Files.readAttributes(file.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
    }
    public static Plan inspectProject(IdeWorkspace workspace,File project)throws IOException {
        File root=workspace.checked(project);
        if(!root.equals(project.getAbsoluteFile())||!root.getParentFile().equals(workspace.root)||!root.isDirectory())throw new IOException("Not a plain project root");
        return new Plan(root,root,attributes(root));
    }
    public static File projectRenameTarget(Plan plan,String name)throws IOException {
        if(!plan.projectRoot)throw new IOException("Not a project rename");
        File target=plan.target(name);validate(plan);
        if(!target.equals(plan.source)&&Files.exists(target.toPath(),LinkOption.NOFOLLOW_LINKS))throw new FileAlreadyExistsException(target.getPath());
        return target;
    }
    private static void validate(Plan plan) throws IOException {
        BasicFileAttributes now = attributes(plan.source);
        if (!Objects.equals(plan.before.fileKey(), now.fileKey()) || plan.before.size() != now.size()
            || !plan.before.lastModifiedTime().equals(now.lastModifiedTime())
            || plan.before.isDirectory() != now.isDirectory() || plan.before.isSymbolicLink() != now.isSymbolicLink())
            throw new IOException("The selected entry changed; select it again");
        // A parent replaced by a symlink must not redirect this operation.
        if (!plan.source.getParentFile().equals(plan.source.getParentFile().getCanonicalFile()))
            throw new IOException("The selected parent changed");
    }
    public static Result rename(Plan plan, String name) throws IOException {
        File target = plan.target(name); validate(plan);
        if (target.equals(plan.source)) return new Result(plan, target, null, null);
        // No REPLACE_EXISTING: never intentionally replace a sibling or a dangling symlink.
        Files.move(plan.source.toPath(), target.toPath());
        return new Result(plan, target, null, null);
    }
    public static Result delete(IdeWorkspace workspace, Plan plan) throws IOException {
        if(plan.projectRoot)throw new IOException("Use the project deletion action");
        if (!plan.project.getParentFile().equals(workspace.root)) throw new IOException("Wrong workspace");
        validate(plan);
        File trash = new File(workspace.root, ".deleted-entry-" + UUID.randomUUID());
        Files.move(plan.source.toPath(), trash.toPath(), StandardCopyOption.ATOMIC_MOVE);
        IOException failure = null;
        try { cleanup(workspace, trash); } catch (IOException e) { failure = e; }
        // The entry is gone from the project even if physical cleanup was incomplete.
        return new Result(plan, null, failure == null ? null : trash, failure);
    }
    public static void cleanup(IdeWorkspace workspace, File trash) throws IOException {
        if (!trash.getParentFile().equals(workspace.root) || !trash.getName().matches("\\.deleted-entry-[0-9a-f-]{36}"))
            throw new IOException("Invalid deleted-entry storage");
        if (!Files.exists(trash.toPath(), LinkOption.NOFOLLOW_LINKS)) return;
        final int[] visited = {0};
        Files.walkFileTree(trash.toPath(), new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (++visited[0] > 100000 || trash.toPath().relativize(dir).getNameCount() > 128)
                    throw new IOException("Delete tree exceeds limits");
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (++visited[0] > 100000) throw new IOException("Delete tree exceeds limits");
                Files.delete(file); return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path dir, IOException error) throws IOException {
                if (error != null) throw error;
                Files.delete(dir); return FileVisitResult.CONTINUE;
            }
        });
    }
    public static void validateName(String name) throws IOException {
        if (name.isEmpty() || name.equals(".") || name.equals("..") || !name.equals(name.trim())
            || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0) throw new IOException("Invalid file name");
        for (int i = 0; i < name.length(); i++) if (Character.isISOControl(name.charAt(i))) throw new IOException("Invalid file name");
        ByteBuffer encoded = StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(name));
        if (encoded.remaining() > 255) throw new IOException("File name exceeds filesystem limit");
    }
    private IdeFileActions() { }
}
