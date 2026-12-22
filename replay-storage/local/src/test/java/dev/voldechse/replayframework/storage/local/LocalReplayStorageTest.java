package dev.voldechse.replayframework.storage.local;

import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.ReplayStorageContract;

import java.nio.file.Path;

/** Runs the common storage contract against the Local backend. */
class LocalReplayStorageTest extends ReplayStorageContract {

    @Override
    protected ReplayStorage createStorage(Path root) {
        return new LocalReplayStorage(root);
    }
}
