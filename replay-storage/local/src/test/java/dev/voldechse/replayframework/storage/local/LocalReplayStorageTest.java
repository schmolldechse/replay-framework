package dev.voldechse.replayframework.storage.local;

import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.ReplayStorageContract;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Runs the common storage contract against the Local backend. */
class LocalReplayStorageTest extends ReplayStorageContract {

    @Override
    protected ReplayStorage createStorage(Path root) {
        return new LocalReplayStorage(root);
    }

    @Override
    protected ReplayStorage reopenStorage() {
        return new LocalReplayStorage(root);
    }

    @Test
    void refusesADamagedIdentityAndDoesNotReplaceIt() throws IOException {
        Path marker = root.resolve("store.json");
        Files.writeString(marker, "{\"id\":\"not an identity\"}");
        ReplayStorage storage = reopenStorage();

        assertThrows(IOException.class, storage::identity);
        assertThrows(IOException.class, storage::establishIdentity);
        assertEquals("{\"id\":\"not an identity\"}", Files.readString(marker));
    }

    /** A server that went down while it wrote the identity leaves a store that still has none. */
    @Test
    void aHalfWrittenIdentityIsNone() throws IOException {
        Path abandoned = Files.writeString(root.resolve("store.json.abandoned.part"), "{\"id\":");
        ReplayStorage storage = reopenStorage();
        assertEquals(Optional.empty(), storage.identity());

        assertEquals(Optional.of(storage.establishIdentity()), reopenStorage().identity());
        try (Stream<Path> files = Files.list(root)) {
            assertEquals(Set.of(abandoned, root.resolve("store.json")), files.collect(Collectors.toSet()),
                    "establishing leaves nothing but the identity");
        }
    }

    @Test
    void takesItsIdentityAlongWhenTheDirectoryMoves() throws IOException {
        Path before = root.resolve("before");
        Path after = root.resolve("after");
        var identity = new LocalReplayStorage(before).establishIdentity();

        Files.move(before, after);

        assertEquals(identity, new LocalReplayStorage(after).identity().orElseThrow());
        assertEquals(Optional.empty(), new LocalReplayStorage(before).identity());
    }
}
