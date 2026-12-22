package dev.voldechse.replayframework.storage.local;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.provider.StorageProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class LocalStorageProviderTest {

    private final StorageProvider provider = new LocalStorageProvider();

    @TempDir
    Path dataDirectory;

    @Test
    void isFoundAsAService() {
        assertEquals(List.of("local"), ServiceLoader.load(StorageProvider.class).stream()
                .map(found -> found.get().type()).toList());
    }

    @Test
    void opensTheDirectoryBelowTheDataDirectoryWithoutTouchingIt() throws IOException {
        ReplayStorage storage = provider.open(Document.builder().put("root", "archive").build(), dataDirectory);

        assertFalse(Files.exists(dataDirectory.resolve("archive")));
        storage.establishIdentity();
        assertTrue(Files.exists(dataDirectory.resolve("archive").resolve("store.json")));
    }

    @Test
    void refusesPathsOutsideTheDataDirectory() {
        assertEquals(1, provider.settings().validate(Document.builder().put("root", "../elsewhere").build()).size());
        assertEquals(1, provider.settings().validate(Document.builder().put("rot", "typo").build()).size());
    }
}
