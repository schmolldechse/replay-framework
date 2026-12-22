package dev.voldechse.replayframework.runtime;

import dev.voldechse.replayframework.runtime.config.ReplayConfigurationLoader;
import dev.voldechse.replayframework.runtime.storage.StorageProviders;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A disposable configuration whose database password is where the generated file says. */
public final class ConfiguredRuntimeFixture {
    private ConfiguredRuntimeFixture() {}

    /** The loader as the plugin creates it. */
    public static ReplayConfigurationLoader loader() {
        return new ReplayConfigurationLoader(
                StorageProviders.load(ConfiguredRuntimeFixture.class.getClassLoader()));
    }

    public static Path create(String prefix) throws IOException {
        Path directory = Files.createTempDirectory(prefix);
        var failure = assertThrows(IllegalArgumentException.class,
                () -> loader().load(directory));
        assertEquals("postgresql.password: file secrets/postgresql-password does not exist"
                + " in the plugin directory", failure.getMessage());
        Path secrets = Files.createDirectory(directory.resolve("secrets"));
        Files.writeString(secrets.resolve("postgresql-password"), "test-password\n");
        return directory;
    }
}
