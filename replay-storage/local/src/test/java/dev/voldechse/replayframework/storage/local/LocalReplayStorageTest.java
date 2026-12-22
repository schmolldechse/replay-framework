package dev.voldechse.replayframework.storage.local;

import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.ReplayStorageContract;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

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

    @Test
    void takesItsIdentityAlongWhenTheDirectoryMoves() throws IOException {
        Path before = root.resolve("before");
        Path after = root.resolve("after");
        var identity = new LocalReplayStorage(before).establishIdentity();

        Files.move(before, after);

        assertEquals(identity, new LocalReplayStorage(after).identity().orElseThrow());
        assertEquals(java.util.Optional.empty(), new LocalReplayStorage(before).identity());
    }
}
