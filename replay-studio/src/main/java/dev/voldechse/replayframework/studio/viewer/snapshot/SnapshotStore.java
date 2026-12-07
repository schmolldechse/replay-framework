package dev.voldechse.replayframework.studio.viewer.snapshot;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.api.document.io.Documents;
import dev.voldechse.replayframework.api.document.migration.Migrations;
import dev.voldechse.replayframework.api.document.node.Document;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Keeps one snapshot file per player:
 * {@code plugins/ReplayStudio/viewer-snapshots/<uuid>.json}.
 *
 * <p>The file is the source of truth. It is written before the player is
 * changed and deleted only after a complete restore, so a crash in between
 * leaves it for the next join. Writing is atomic, so a crash while writing
 * never leaves half a file.</p>
 *
 * <p>The key {@code format} versions the file. A file of a newer format is
 * never read, so an older Studio cannot lose what a newer one wrote.</p>
 */
public final class SnapshotStore {

    /** The file format this version writes. */
    public static final int FORMAT = 1;

    private static final Migrations FORMATS = Migrations.builder(FORMAT).key("format").build();
    private static final Codec<PlayerSnapshot> CODEC = RecordCodec.of(PlayerSnapshot.class);

    private static final String SUFFIX = ".json";

    private final Path directory;

    /**
     * @param directory the folder of the snapshot files; created when needed
     */
    public SnapshotStore(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory");
    }

    /**
     * Writes a snapshot, replacing any earlier one of the player.
     *
     * @param snapshot the snapshot
     * @throws IOException when the file cannot be written
     */
    public void write(PlayerSnapshot snapshot) throws IOException {
        Document document = Codecs.DOCUMENT.decode(CODEC.encode(snapshot));
        Documents.write(file(snapshot.playerId()), FORMATS.stamp(document));
    }

    /**
     * Reads the snapshot of a player.
     *
     * @param playerId the player
     * @return the snapshot, or empty when the player has none
     * @throws IOException when the file cannot be read or is not a snapshot
     *         of a known format; the file is left in place
     */
    public Optional<PlayerSnapshot> read(UUID playerId) throws IOException {
        Path file = file(playerId);
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        PlayerSnapshot snapshot;
        try {
            Document document = FORMATS.migrate(Documents.read(file));
            snapshot = CODEC.decode(document.without(FORMATS.key()));
        } catch (DocumentException invalid) {
            throw new IOException("Unreadable snapshot file " + file.getFileName() + ": " + invalid.getMessage(),
                    invalid);
        }
        if (!snapshot.playerId().equals(playerId)) {
            throw new IOException("Snapshot file " + file.getFileName() + " belongs to " + snapshot.playerId());
        }
        return Optional.of(snapshot);
    }

    /**
     * @param playerId the player
     * @return whether a snapshot file of the player exists
     */
    public boolean exists(UUID playerId) {
        return Files.exists(file(playerId));
    }

    /**
     * Deletes the snapshot of a player, if there is one.
     *
     * @param playerId the player
     * @throws IOException when the file cannot be deleted
     */
    public void delete(UUID playerId) throws IOException {
        Files.deleteIfExists(file(playerId));
    }

    /**
     * Lists the players with a snapshot file.
     *
     * @return the players
     * @throws IOException when the folder cannot be read
     */
    public List<UUID> stored() throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        List<UUID> players = new ArrayList<>();
        try (Stream<Path> files = Files.list(directory)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString();
                if (!name.endsWith(SUFFIX)) {
                    continue;
                }
                try {
                    players.add(UUID.fromString(name.substring(0, name.length() - SUFFIX.length())));
                } catch (IllegalArgumentException foreign) {
                    // not a snapshot file
                }
            }
        }
        return players;
    }

    private Path file(UUID playerId) {
        return directory.resolve(Objects.requireNonNull(playerId, "playerId") + SUFFIX);
    }
}
