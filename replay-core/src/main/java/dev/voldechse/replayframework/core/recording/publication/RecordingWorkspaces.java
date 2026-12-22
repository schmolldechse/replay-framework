package dev.voldechse.replayframework.core.recording.publication;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Owns the per-replay recording workspaces below {@code workspaceRoot/recordings}.
 *
 * <p>Every path is validated against the staging root. Symbolic links, the
 * staging root itself and paths outside it are rejected. The class performs
 * synchronous file system work and is called from the recording, finalizer
 * and maintenance executors.</p>
 */
public final class RecordingWorkspaces {
    private final Path stagingRoot;

    public RecordingWorkspaces(Path workspaceRoot) {
        Path root = Objects.requireNonNull(workspaceRoot, "workspaceRoot")
                .toAbsolutePath()
                .normalize();
        this.stagingRoot = root.resolve("recordings").normalize();
    }

    /** Creates the workspace for one replay and returns its path. */
    public Path create(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        Path directory = path(replayId);
        try {
            rejectExistingWorkspaceLink(stagingRoot, "recording staging root");
            Files.createDirectories(stagingRoot);
            rejectExistingWorkspaceLink(stagingRoot, "recording staging root");
            rejectExistingWorkspaceEntry(directory);
            Files.createDirectories(directory);
        } catch (IOException failure) {
            throw new IllegalStateException("could not create recording workspace", failure);
        }
        rejectExistingWorkspaceLink(directory, "recording workspace");
        return directory;
    }

    /** Returns the workspace path of one replay without creating it. */
    public Path path(ReplayId replayId) {
        Objects.requireNonNull(replayId, "replayId");
        Path directory = stagingRoot.resolve(replayId.toString()).normalize();
        if (!directory.startsWith(stagingRoot)) {
            throw new SecurityException("recording workspace escapes its staging root");
        }
        return directory;
    }

    /** Whether the workspace of a replay holds a sealed recording that waits for publication. */
    public boolean isSealed(ReplayId replayId) {
        return SealedRecording.exists(path(replayId));
    }

    /** Deletes one workspace, rejecting the root and paths outside it. */
    public void delete(ReplayId replayId) {
        delete(path(replayId));
    }

    /** Deletes one workspace directory recursively; a missing directory is a no-op. */
    public void delete(Path workspace) {
        Path directory = requireWorkspace(workspace);
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isSymbolicLink(directory)) {
            throw new SecurityException("recording workspace must not be a symbolic link");
        }
        try (var paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            });
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /** Lists the replay IDs that have a workspace directory, sorted by id. */
    public List<ReplayId> list() {
        if (!Files.isDirectory(stagingRoot, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        List<ReplayId> ids = new ArrayList<>();
        try (var paths = Files.list(stagingRoot)) {
            paths.filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> !Files.isSymbolicLink(path))
                    .forEach(path -> {
                        try {
                            ids.add(ReplayId.parse(path.getFileName().toString()));
                        } catch (RuntimeException ignored) {
                            // A foreign directory is not a recording workspace.
                        }
                    });
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        ids.sort(Comparator.comparing(ReplayId::value));
        return List.copyOf(ids);
    }

    /** Returns the last modification time of one workspace, if it still exists. */
    public Optional<Instant> lastModified(ReplayId replayId) {
        Path directory = path(replayId);
        try {
            FileTime modified = Files.getLastModifiedTime(directory, LinkOption.NOFOLLOW_LINKS);
            return Optional.of(modified.toInstant());
        } catch (IOException failure) {
            return Optional.empty();
        }
    }

    private Path requireWorkspace(Path workspace) {
        Objects.requireNonNull(workspace, "workspace");
        Path directory = workspace.toAbsolutePath().normalize();
        Path parent = directory.getParent();
        if (parent == null || directory.equals(stagingRoot)) {
            throw new SecurityException(
                    "recording workspace is not a direct child of its staging root");
        }
        if (!parent.equals(stagingRoot)) {
            // The writer canonicalizes its workspace; compare the real parent
            // when the configured root and the writer's path differ in form.
            try {
                if (!Files.exists(stagingRoot, LinkOption.NOFOLLOW_LINKS)
                        || !parent.toRealPath().equals(stagingRoot.toRealPath())) {
                    throw new SecurityException(
                            "recording workspace is not a direct child of its staging root");
                }
            } catch (IOException failure) {
                throw new SecurityException(
                        "recording workspace is not a direct child of its staging root", failure);
            }
        }
        return directory;
    }

    private static void rejectExistingWorkspaceLink(Path path, String description) {
        if (Files.isSymbolicLink(path)) {
            throw new SecurityException(description + " must not be a symbolic link");
        }
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)
                && !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException(description + " must be a directory");
        }
    }

    private static void rejectExistingWorkspaceEntry(Path path) {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)
                && (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                || Files.isSymbolicLink(path))) {
            throw new SecurityException("recording workspace must be a non-link directory");
        }
    }
}
