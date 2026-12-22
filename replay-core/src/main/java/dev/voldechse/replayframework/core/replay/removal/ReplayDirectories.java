package dev.voldechse.replayframework.core.replay.removal;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A directory with one directory per replay, named by its ID, so that what
 * belongs to a replay can be found and removed with it. Other entries are
 * ignored, and symbolic links are never followed.
 */
public final class ReplayDirectories {
    private final Path root;

    /** @param root the directory that holds them; it need not exist */
    public ReplayDirectories(Path root) {
        this.root = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
    }

    /** The directory that holds those of the replays. */
    public Path root() {
        return root;
    }

    /** The directory of a replay, whether it exists or not. */
    public Path of(ReplayId replay) {
        return root.resolve(Objects.requireNonNull(replay, "replay").toString());
    }

    /** The replay an entry of the root is the directory of; empty for anything else. */
    public Optional<ReplayId> replay(Path entry) {
        if (!Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        try {
            ReplayId replay = ReplayId.parse(entry.getFileName().toString());
            return of(replay).equals(entry.toAbsolutePath().normalize()) ? Optional.of(replay) : Optional.empty();
        } catch (IllegalArgumentException foreign) {
            return Optional.empty();
        }
    }

    /** The replays that have a directory, in order of their IDs. */
    public List<ReplayId> list() {
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        List<ReplayId> replays = new ArrayList<>();
        try (var entries = Files.newDirectoryStream(root)) {
            entries.forEach(entry -> replay(entry).ifPresent(replays::add));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        replays.sort(Comparator.comparing(ReplayId::value));
        return List.copyOf(replays);
    }

    /** Deletes the directory of a replay with everything in it; nothing when there is none. */
    public void delete(ReplayId replay) {
        Path directory = of(replay);
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (Files.isSymbolicLink(directory)) {
            throw new SecurityException("the directory of a replay must not be a symbolic link: " + directory);
        }
        try (var paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
