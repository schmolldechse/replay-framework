package dev.voldechse.replayframework.storage.local;

import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.schema.Schema;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.provider.SettingCodecs;
import dev.voldechse.replayframework.storage.provider.StorageProvider;
import java.nio.file.Files;
import java.nio.file.Path;

/** Opens directories below the plugin data directory. */
public final class LocalStorageProvider implements StorageProvider {

    private static final Field<Path> ROOT =
            SettingCodecs.RELATIVE_PATH.field("root").withDefault(Path.of("replay-storage"));

    private static final Schema SETTINGS = Schema.builder().strict().field(ROOT).build();

    @Override
    public String type() {
        return "local";
    }

    @Override
    public Schema settings() {
        return SETTINGS;
    }

    @Override
    public ReplayStorage open(Document settings, Path dataDirectory) {
        Path root = dataDirectory.resolve(settings.require(ROOT)).normalize();
        if (Files.isSymbolicLink(root)) {
            throw new IllegalArgumentException("root must not be a symbolic link");
        }
        return new LocalReplayStorage(root);
    }
}
