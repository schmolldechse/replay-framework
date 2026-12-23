package dev.voldechse.replayframework.core.port;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import net.kyori.adventure.key.Key;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.identity.StoreId;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** A replay catalog that knows one available replay and its manifest digest. */
public final class ReplayCatalogStub implements ReplayRepository {

    /** When the replay of {@link #available} began. */
    public static final Instant STARTED_AT = Instant.parse("2026-08-25T08:00:01Z");

    private final ReplayRow row;

    private ReplayCatalogStub(ReplayRow row) {
        this.row = row;
    }

    /** A catalog that knows no replay. */
    public static ReplayRepository empty() {
        return new ReplayCatalogStub(null);
    }

    /** A catalog with one available replay as its manifest describes it. */
    public static ReplayRepository available(ReplayManifest manifest, String manifestSha256, StoreId store) {
        return new ReplayCatalogStub(new ReplayRow(
                ReplayId.parse(manifest.replayId()), "replay", "", RecordingStatus.AVAILABLE,
                Optional.empty(), Optional.empty(), Optional.empty(),
                manifest.adapterId(), manifest.protocolVersion(), manifest.format(), manifest.payloadVersion(),
                Optional.of(store),
                manifest.durationNanos(), 0L, 0L, 0L, 0L, Optional.of(manifestSha256),
                STARTED_AT.minusSeconds(1L), Optional.of(STARTED_AT), Optional.empty(),
                Document.empty(), 0L, 0L));
    }

    /** A catalog with the replay of a manifest file that was put into the storage as it is. */
    public static ReplayRepository available(Path manifest, ReplayStorage storage) throws IOException {
        return available(new ReplayManifestCodec().read(manifest),
                new ArtifactIntegrityVerifier().sha256(manifest), storage.establishIdentity());
    }

    @Override
    public Optional<ReplayRow> find(ReplayId replayId) {
        return row != null && row.replayId().equals(replayId) ? Optional.of(row) : Optional.empty();
    }

    @Override
    public ReplayRow create(ReplayCreate command) {
        throw new UnsupportedOperationException();
    }

    @Override
    public ReplayPage<ReplayRow> page(ReplayQuery query) {
        throw new UnsupportedOperationException();
    }

    @Override
    public List<String> metadataValues(Key key, int limit) {
        throw new UnsupportedOperationException();
    }

    @Override
    public ReplayRow transition(ReplayTransition command) {
        throw new UnsupportedOperationException();
    }

    @Override
    public ReplayRow place(ReplayId replayId, StoreId store) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void delete(ReplayId replayId) {
        throw new UnsupportedOperationException();
    }
}
