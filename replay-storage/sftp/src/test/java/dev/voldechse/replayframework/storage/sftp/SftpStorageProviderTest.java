package dev.voldechse.replayframework.storage.sftp;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.storage.provider.StorageProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class SftpStorageProviderTest {

    private final StorageProvider provider = new SftpStorageProvider();

    @TempDir
    Path dataDirectory;

    @BeforeEach
    void writeKeys() throws IOException {
        Files.createDirectories(dataDirectory.resolve("ssh"));
        Files.writeString(dataDirectory.resolve("ssh/known_hosts"), "");
        Files.writeString(dataDirectory.resolve("ssh/key"), "");
    }

    @Test
    void isFoundAsAService() {
        assertEquals(List.of("sftp"), ServiceLoader.load(StorageProvider.class).stream()
                .map(found -> found.get().type()).toList());
    }

    @Test
    void namesEveryRequiredSettingThatIsMissing() {
        assertEquals(4, provider.settings().validate(Document.empty()).size());
        assertEquals(0, provider.settings().validate(settings().build()).size());
    }

    @Test
    void readsTheSettingsWithPathsBelowTheDataDirectory() {
        SftpStorageConfiguration configuration = SftpStorageProvider.configuration(settings()
                .put("port", 2222)
                .put("authentication", "PRIVATE_KEY")
                .put("privateKeyFile", "ssh/key")
                .put("poolSize", 2)
                .put("operationTimeout", "PT45S")
                .build(), dataDirectory);

        assertEquals("storage.example.net", configuration.host());
        assertEquals(2222, configuration.port());
        assertEquals("replay", configuration.username());
        assertEquals("/srv/replays", configuration.basePath());
        Path root = dataDirectory.toAbsolutePath().normalize();
        assertEquals(root.resolve("ssh").resolve("known_hosts"), configuration.knownHostsFile());
        assertEquals(Optional.of(root.resolve("ssh").resolve("key")), configuration.privateKeyFile());
        assertEquals(2, configuration.poolSize());
        assertEquals(Duration.ofSeconds(45), configuration.operationTimeout());
    }

    @Test
    void namesWhatAnAuthenticationNeeds() {
        assertEquals("passwordEnv is required for PASSWORD", assertThrows(IllegalArgumentException.class,
                () -> SftpStorageProvider.configuration(
                        settings().put("authentication", "PASSWORD").build(), dataDirectory)).getMessage());
        assertEquals("privateKeyFile is required for PRIVATE_KEY", assertThrows(IllegalArgumentException.class,
                () -> SftpStorageProvider.configuration(
                        settings().put("authentication", "PRIVATE_KEY").build(), dataDirectory)).getMessage());
        assertEquals("environment variable REPLAY_TEST_ABSENT is missing", assertThrows(
                IllegalArgumentException.class, () -> SftpStorageProvider.configuration(settings()
                        .put("authentication", "PASSWORD").put("passwordEnv", "REPLAY_TEST_ABSENT").build(),
                        dataDirectory)).getMessage());
    }

    private static Document.Builder settings() {
        return Document.builder()
                .put("host", "storage.example.net")
                .put("username", "replay")
                .put("basePath", "/srv/replays")
                .put("knownHostsFile", "ssh/known_hosts");
    }
}
