package dev.voldechse.replayframework.studio.viewer.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SnapshotStoreTest {

    private static final UUID PLAYER = UUID.fromString("55555555-5555-5555-5555-555555555555");

    @TempDir
    Path directory;

    @Test
    void writesAndReadsASnapshot() throws IOException {
        SnapshotStore store = new SnapshotStore(directory.resolve("viewer-snapshots"));
        PlayerSnapshot written = snapshot();

        store.write(written);

        PlayerSnapshot read = store.read(PLAYER).orElseThrow();
        assertEquals(written, read);
        assertEquals(List.of(PLAYER), store.stored());
        assertTrue(store.exists(PLAYER));
    }

    @Test
    void aSnapshotSurvivesARestartOfTheStore() throws IOException {
        new SnapshotStore(directory).write(snapshot());

        // a crash: the next start opens a new store over the same folder
        SnapshotStore afterCrash = new SnapshotStore(directory);

        assertEquals(snapshot().facets(), afterCrash.read(PLAYER).orElseThrow().facets());
    }

    @Test
    void leavesNoTemporaryFilesBehind() throws IOException {
        SnapshotStore store = new SnapshotStore(directory);
        store.write(snapshot());
        store.write(snapshot());

        try (var files = Files.list(directory)) {
            assertEquals(List.of(PLAYER + ".json"),
                    files.map(file -> file.getFileName().toString()).toList());
        }
    }

    @Test
    void deletesTheSnapshot() throws IOException {
        SnapshotStore store = new SnapshotStore(directory);
        store.write(snapshot());

        store.delete(PLAYER);

        assertFalse(store.exists(PLAYER));
        assertTrue(store.read(PLAYER).isEmpty());
    }

    @Test
    void anUnreadableFileFailsAndStaysInPlace() throws IOException {
        Files.writeString(directory.resolve(PLAYER + ".json"), "{ not json");
        SnapshotStore store = new SnapshotStore(directory);

        assertThrows(IOException.class, () -> store.read(PLAYER));
        assertTrue(store.exists(PLAYER));
    }

    @Test
    void aFileOfAnotherFormatIsNotRead() throws IOException {
        Files.writeString(directory.resolve(PLAYER + ".json"),
                "{\"format\": 99, \"player\": \"" + PLAYER + "\", \"capturedAt\": \"2026-12-06T00:00:00Z\", \"facets\": {}}");

        assertThrows(IOException.class, () -> new SnapshotStore(directory).read(PLAYER));
    }

    private static PlayerSnapshot snapshot() {
        JsonObject vitals = new JsonObject();
        vitals.addProperty("health", 17.5);
        vitals.addProperty("food", 13);
        JsonObject gameMode = new JsonObject();
        gameMode.addProperty("gameMode", "SURVIVAL");
        return new PlayerSnapshot(
                PLAYER,
                Instant.parse("2026-12-06T12:00:00Z"),
                Map.of("vitals", vitals, "gameMode", gameMode));
    }
}
