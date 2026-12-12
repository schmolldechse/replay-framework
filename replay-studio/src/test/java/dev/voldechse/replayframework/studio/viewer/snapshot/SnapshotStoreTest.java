package dev.voldechse.replayframework.studio.viewer.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import dev.voldechse.replayframework.api.document.node.Document;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SnapshotStoreTest {

    private static final UUID PLAYER = UUID.fromString("55555555-5555-5555-5555-555555555555");

    /** A snapshot file as Studio wrote it with Gson, before the document kit. */
    private static final String FILE_BEFORE_THE_KIT = """
            {
              "format": 1,
              "player": "55555555-5555-5555-5555-555555555555",
              "capturedAt": "2026-12-06T12:00:00Z",
              "facets": {
                "location": {
                  "world": "11111111-1111-1111-1111-111111111111",
                  "worldName": "world",
                  "x": 10.5,
                  "y": 80.0,
                  "z": -5.25,
                  "yaw": 35.0,
                  "pitch": 15.5
                },
                "gameMode": {
                  "gameMode": "SURVIVAL"
                },
                "inventory": {
                  "slots": [
                    "AAEC",
                    null,
                    "AwQF"
                  ],
                  "heldSlot": 2
                },
                "vitals": {
                  "health": 17.5,
                  "absorption": 0.0,
                  "food": 13,
                  "saturation": 5.0,
                  "exhaustion": 0.25,
                  "air": 300
                },
                "experience": {
                  "level": 21,
                  "progress": 0.5,
                  "total": 400
                },
                "movement": {
                  "allowFlight": false,
                  "flying": false,
                  "flySpeed": 0.1,
                  "walkSpeed": 0.2,
                  "gravity": true,
                  "fallDistance": 0.0
                },
                "flags": {
                  "invulnerable": false,
                  "invisible": false,
                  "glowing": false,
                  "collidable": true,
                  "fireTicks": -20,
                  "freezeTicks": 0
                },
                "effects": {
                  "effects": [
                    {
                      "type": "minecraft:speed",
                      "duration": 200,
                      "amplifier": 1,
                      "ambient": false,
                      "particles": true,
                      "icon": true
                    }
                  ]
                },
                "scoreboard": {
                  "main": true
                }
              }
            }
            """;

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
    void readsAFileWrittenBeforeTheKitAndWritesItTheSame() throws IOException {
        Path file = directory.resolve(PLAYER + ".json");
        Files.writeString(file, FILE_BEFORE_THE_KIT);
        SnapshotStore store = new SnapshotStore(directory);

        PlayerSnapshot snapshot = store.read(PLAYER).orElseThrow();

        assertEquals(Instant.parse("2026-12-06T12:00:00Z"), snapshot.capturedAt());
        var location = decode(new StandardFacets.LocationFacet(), snapshot);
        assertEquals(UUID.fromString("11111111-1111-1111-1111-111111111111"), location.world());
        assertEquals(15.5f, location.pitch());
        assertEquals(GameMode.SURVIVAL, decode(new StandardFacets.GameModeFacet(), snapshot).gameMode());
        var inventory = decode(new StandardFacets.InventoryFacet(TEXT_ITEMS), snapshot);
        assertEquals(List.of(Optional.of("AAEC"), Optional.empty(), Optional.of("AwQF")), inventory.slots());
        assertEquals(Optional.empty(), inventory.cursor());
        assertEquals(13, decode(new StandardFacets.VitalsFacet(), snapshot).food());
        assertEquals(0.5f, decode(new StandardFacets.ExperienceFacet(), snapshot).progress());
        assertEquals(0.1f, decode(new StandardFacets.MovementFacet(), snapshot).flySpeed());
        assertEquals(-20, decode(new StandardFacets.FlagsFacet(), snapshot).fireTicks());
        assertEquals("minecraft:speed",
                decode(new StandardFacets.EffectsFacet(), snapshot).effects().getFirst().type());
        assertTrue(decode(new StandardFacets.ScoreboardFacet(), snapshot).main());

        store.write(snapshot);

        assertEquals(JsonParser.parseString(FILE_BEFORE_THE_KIT), JsonParser.parseString(Files.readString(file)));
    }

    @Test
    void aBrokenFacetFailsWithItsPath() throws IOException {
        Files.writeString(directory.resolve(PLAYER + ".json"),
                FILE_BEFORE_THE_KIT.replace("\"food\": 13", "\"food\": \"full\""));
        PlayerSnapshot snapshot = new SnapshotStore(directory).read(PLAYER).orElseThrow();

        var failure = assertThrows(dev.voldechse.replayframework.api.document.DocumentException.class,
                () -> decode(new StandardFacets.VitalsFacet(), snapshot));
        assertEquals("food: expected integer, got string", failure.getMessage());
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
    void aFileOfANewerFormatIsNotRead() throws IOException {
        Files.writeString(directory.resolve(PLAYER + ".json"),
                "{\"format\": 99, \"player\": \"" + PLAYER + "\", \"capturedAt\": \"2026-12-06T00:00:00Z\", \"facets\": {}}");

        IOException failure = assertThrows(IOException.class, () -> new SnapshotStore(directory).read(PLAYER));
        assertTrue(failure.getMessage().contains("format: version 99 is newer than 1"), failure.getMessage());
    }

    private static <T> T decode(SnapshotFacet<T> facet, PlayerSnapshot snapshot) {
        return facet.codec().decode(snapshot.facet(facet.id()).orElseThrow());
    }

    /** Keeps the item text; the store test never needs real items. */
    private static final ItemCodec TEXT_ITEMS = new ItemCodec() {
        @Override
        public String encode(ItemStack item) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ItemStack decode(String encoded) {
            throw new UnsupportedOperationException();
        }
    };

    private static PlayerSnapshot snapshot() {
        Map<String, Document> facets = new LinkedHashMap<>();
        facets.put("vitals", Document.builder().put("health", 17.5).put("food", 13).build());
        facets.put("gameMode", Document.builder().put("gameMode", "SURVIVAL").build());
        return new PlayerSnapshot(PLAYER, Instant.parse("2026-12-06T12:00:00Z"), facets);
    }
}
