package dev.voldechse.replayframework.runtime.storage;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.artifact.ReplayStores;
import dev.voldechse.replayframework.runtime.config.ReplayRuntimeConfiguration.StorageSettings;
import dev.voldechse.replayframework.runtime.config.ReplayRuntimeConfiguration.StoreSettings;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import dev.voldechse.replayframework.storage.provider.StorageProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class StorageProvidersTest {

    private final StorageProviders providers = StorageProviders.load(getClass().getClassLoader());

    @TempDir
    Path dataDirectory;

    @Test
    void findsTheStoragesOfTheFrameworkAndOneItDoesNotKnow() {
        assertEquals(List.of("local", "memory", "s3", "sftp"), List.copyOf(providers.types()));
        assertEquals("s3", providers.find("S3").orElseThrow().type());
    }

    @Test
    void opensEveryStoreAndContactsNone() throws IOException {
        Map<String, StoreSettings> stores = new LinkedHashMap<>();
        stores.put("main", store("local", Document.builder().put("root", "main").build()));
        stores.put("old", store("local", Document.builder().put("root", "old").build()));
        stores.put("other", store("memory", Document.builder().put("label", "test").build()));

        ReplayStores opened = StorageProviders.open(new StorageSettings("main", stores), dataDirectory);

        try (var files = Files.list(dataDirectory)) {
            assertEquals(0L, files.count());
        }
        ReplayStorage storage = opened.holding(ReplayId.random(), opened.active());
        assertInstanceOf(LocalReplayStorage.class, storage);
        assertEquals(new LocalReplayStorage(dataDirectory.resolve("main")).identity(), storage.identity());
        assertFalse(Files.exists(dataDirectory.resolve("old")));
        opened.close();
    }

    @Test
    void namesTheStoreThatCannotBeOpenedAndClosesTheOthers() {
        Closing closing = new Closing();
        Map<String, StoreSettings> stores = new LinkedHashMap<>();
        stores.put("main", new StoreSettings(closing, Document.empty()));
        stores.put("broken", store("memory", Document.builder().put("label", " ").build()));

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> StorageProviders.open(new StorageSettings("main", stores), dataDirectory));

        assertEquals("storage.stores.broken: label must not be blank", failure.getMessage());
        assertEquals(true, closing.opened.closed);
    }

    private StoreSettings store(String type, Document values) {
        return new StoreSettings(providers.find(type).orElseThrow(), values);
    }

    private static final class Closing implements StorageProvider {
        private final MemoryStorageProvider.MemoryStorage opened = new MemoryStorageProvider.MemoryStorage();

        @Override
        public String type() {
            return "closing";
        }

        @Override
        public dev.voldechse.replayframework.api.document.schema.Schema settings() {
            return dev.voldechse.replayframework.api.document.schema.Schema.builder().build();
        }

        @Override
        public ReplayStorage open(Document settings, Path directory) {
            return opened;
        }
    }
}
