package dev.voldechse.replayframework.core.recording.publication;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.replay.removal.LocalReplayData;
import dev.voldechse.replayframework.core.replay.removal.ReplayDirectories;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Owns the per-replay recording workspaces below {@code workspaceRoot/recordings}.
 *
 * <p>A workspace is addressed by its replay, never by a path, and symbolic
 * links are rejected. The class performs synchronous file system work and is
 * called from the recording, finalizer and maintenance executors.</p>
 */
public final class RecordingWorkspaces implements LocalReplayData {
    private final ReplayDirectories directories;

    public RecordingWorkspaces(Path workspaceRoot) {
        this.directories = new ReplayDirectories(
                Objects.requireNonNull(workspaceRoot, "workspaceRoot").resolve("recordings"));
    }

    /** Creates the workspace for one replay and returns its path. */
    public Path create(ReplayId replayId) {
        Path stagingRoot = directories.root();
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
        return directories.of(replayId);
    }

    /** Whether the workspace of a replay holds a sealed recording that waits for publication. */
    public boolean isSealed(ReplayId replayId) {
        return SealedRecording.exists(path(replayId));
    }

    /** The replays that have a workspace, in order of their IDs. */
    @Override
    public List<ReplayId> replays() {
        return directories.list();
    }

    /** Deletes the workspace of a replay; nothing when there is none. */
    @Override
    public void drop(ReplayId replayId) {
        directories.delete(replayId);
    }

    /** A sealed recording is complete and exists nowhere else until it is published. */
    @Override
    public Optional<String> reasonToKeep(ReplayId replayId) {
        return isSealed(replayId)
                ? Optional.of("The recording " + replayId + " is complete but was never published, and the catalog"
                        + " does not know it. It stays in " + path(replayId) + ". Start the server with the database"
                        + " it was recorded with to publish it, or delete the folder")
                : Optional.empty();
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
