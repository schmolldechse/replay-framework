package dev.voldechse.replayframework.studio.viewer.snapshot;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * leaves it for the next join. Files are written to a temporary file first
 * and moved into place, so a crash while writing never leaves half a file.</p>
 */
public final class SnapshotStore {

    /** Version of the file format; a newer file is never read. */
    public static final int FORMAT = 1;

    private static final String SUFFIX = ".json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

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
        Files.createDirectories(directory);
        JsonObject root = new JsonObject();
        root.addProperty("format", FORMAT);
        root.addProperty("player", snapshot.playerId().toString());
        root.addProperty("capturedAt", snapshot.capturedAt().toString());
        JsonObject facets = new JsonObject();
        snapshot.facets().forEach(facets::add);
        root.add("facets", facets);

        Path target = file(snapshot.playerId());
        Path temporary = Files.createTempFile(directory, snapshot.playerId().toString(), ".tmp");
        try {
            Files.writeString(temporary, GSON.toJson(root), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target,
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /**
     * Reads the snapshot of a player.
     *
     * @param playerId the player
     * @return the snapshot, or empty when the player has none
     * @throws IOException when the file cannot be read or is not a snapshot
     *         of this format; the file is left in place
     */
    public Optional<PlayerSnapshot> read(UUID playerId) throws IOException {
        Path file = file(playerId);
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            JsonObject root = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), JsonObject.class);
            if (root == null) {
                throw new IOException("Empty snapshot file " + file.getFileName());
            }
            int format = root.get("format").getAsInt();
            if (format != FORMAT) {
                throw new IOException("Snapshot file " + file.getFileName()
                        + " has format " + format + ", expected " + FORMAT);
            }
            UUID stored = UUID.fromString(root.get("player").getAsString());
            if (!stored.equals(playerId)) {
                throw new IOException("Snapshot file " + file.getFileName() + " belongs to " + stored);
            }
            Map<String, JsonObject> facets = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("facets").entrySet()) {
                facets.put(entry.getKey(), entry.getValue().getAsJsonObject());
            }
            return Optional.of(new PlayerSnapshot(
                    stored, Instant.parse(root.get("capturedAt").getAsString()), facets));
        } catch (JsonParseException | IllegalStateException | NullPointerException
                 | UnsupportedOperationException | IllegalArgumentException
                 | java.time.format.DateTimeParseException invalid) {
            throw new IOException("Unreadable snapshot file " + file.getFileName(), invalid);
        }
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
