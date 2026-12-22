package dev.voldechse.replayframework.core.port;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.key.Key;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** A replay catalog that knows one available replay and its manifest digest. */
public final class ReplayCatalogStub implements ReplayRepository {

    private final ReplayRow row;

    private ReplayCatalogStub(ReplayRow row) {
        this.row = row;
    }

    /** A catalog that knows no replay. */
    public static ReplayRepository empty() {
        return new ReplayCatalogStub(null);
    }

    /** A catalog with one available replay as its manifest describes it. */
    public static ReplayRepository available(ReplayManifest manifest, String manifestSha256) {
        return new ReplayCatalogStub(new ReplayRow(
                ReplayId.parse(manifest.replayId()), "replay", "", RecordingStatus.AVAILABLE,
                Optional.empty(), Optional.empty(), Optional.empty(),
                manifest.adapterId(), manifest.protocolVersion(), manifest.format(), manifest.payloadVersion(),
                ReplayStorageBackend.LOCAL, manifest.replayId(),
                manifest.durationNanos(), 0L, 0L, 0L, 0L, Optional.of(manifestSha256),
                Instant.parse("2026-08-25T08:00:00Z"), Optional.empty(), Optional.empty(),
                Document.empty(), 0L, 0L));
    }

    /** A catalog with one available replay whose manifest has this digest. */
    public static ReplayRepository available(ReplayId replayId, String manifestSha256) {
        return new ReplayCatalogStub(new ReplayRow(
                replayId, "replay", "", RecordingStatus.AVAILABLE,
                Optional.empty(), Optional.empty(), Optional.empty(),
                "paper-26.2", 0, 1, 1,
                ReplayStorageBackend.LOCAL, replayId.toString(),
                0L, 0L, 0L, 0L, 0L, Optional.of(manifestSha256),
                Instant.parse("2026-08-25T08:00:00Z"), Optional.empty(), Optional.empty(),
                Document.empty(), 0L, 0L));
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
    public void delete(ReplayId replayId) {
        throw new UnsupportedOperationException();
    }
}
