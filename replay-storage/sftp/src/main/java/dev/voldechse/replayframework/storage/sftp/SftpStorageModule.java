package dev.voldechse.replayframework.storage.sftp;

import com.google.inject.AbstractModule;
import com.google.inject.Provides;
import com.google.inject.Singleton;
import dev.voldechse.replayframework.storage.ReplayStorage;

import java.util.Objects;

/** Internal Guice composition root for the SSHJ replay storage backend. */
public final class SftpStorageModule extends AbstractModule {

    private final SftpStorageConfiguration configuration;

    public SftpStorageModule(SftpStorageConfiguration configuration) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
    }

    @Provides
    @Singleton
    ReplayStorage provideReplayStorage() {
        return new SftpReplayStorage(configuration);
    }
}
