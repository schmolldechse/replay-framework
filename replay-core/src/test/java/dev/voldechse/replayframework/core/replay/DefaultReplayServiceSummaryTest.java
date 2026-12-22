package dev.voldechse.replayframework.core.replay;

import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.api.replay.ReplayStorageBackend;
import dev.voldechse.replayframework.api.replay.ReplaySummary;
import dev.voldechse.replayframework.core.metadata.MetadataDecoder;
import dev.voldechse.replayframework.core.metadata.MetadataRegistry;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DefaultReplayServiceSummaryTest {

    @Test
    void mapsRepositoryMetricsWithoutReadingReplayStorage() {
        ReplayId replayId = ReplayId.random();
        Instant createdAt = Instant.parse("2026-08-26T10:15:30Z");
        ReplayRepository.ReplayRow row = new ReplayRepository.ReplayRow(
                replayId,
                "Arena finale",
                "Round 3",
                RecordingStatus.AVAILABLE,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                "paper-26_2",
                782,
                1,
                1,
                ReplayStorageBackend.LOCAL,
                "replays/" + replayId,
                2_500_000_000L,
                4096L,
                12,
                1,
                1,
                Optional.of("0".repeat(64)),
                createdAt,
                Optional.of(createdAt),
                Optional.of(createdAt.plusSeconds(125)),
                Document.empty(),
                0,
                1);
        StubRepository repository = new StubRepository(new ReplayPage<>(List.of(row), Optional.of("next")));

        ReplaySummary summary = new DefaultReplayService(repository, new NoopStorage(),
                () -> new AdapterDescriptor("paper-26_2", 782, 1, "0".repeat(64)),
                new MetadataDecoder(new MetadataRegistry(new MarkerRegistry())), Runnable::run)
                .querySummaries(ReplayQuery.builder().status(RecordingStatus.AVAILABLE).build())
                .toCompletableFuture()
                .join()
                .items()
                .getFirst();

        assertEquals(replayId, summary.replayId());
        assertEquals("Arena finale", summary.title());
        assertEquals("paper-26_2", summary.adapterId());
        assertEquals(java.time.Duration.ofNanos(2_500_000_000L), summary.duration());
        assertEquals(createdAt, summary.createdAt());
        assertEquals(4096L, summary.totalBytes());
        assertTrue(summary.compatibility().playable());
        assertEquals(Optional.of("next"), repository.lastPage.nextCursor());
    }

    private static final class StubRepository implements ReplayRepository {
        private final ReplayPage<ReplayRow> page;
        private ReplayPage<ReplayRow> lastPage;

        private StubRepository(ReplayPage<ReplayRow> page) {
            this.page = page;
        }

        @Override
        public ReplayRow create(ReplayCreate command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<ReplayRow> find(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public java.util.List<String> metadataValues(
                net.kyori.adventure.key.Key key, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ReplayPage<ReplayRow> page(ReplayQuery query) {
            lastPage = page;
            return page;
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

    private static final class NoopStorage implements ReplayStorage {
        @Override
        public StagingReplay stage(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void put(StagingReplay staging, ArtifactKey key, Path source) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void publish(StagingReplay staging) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Path fetch(
                ReplayId replayId, ArtifactKey key, Optional<ByteRange> range, Path target) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean exists(ReplayId replayId, ArtifactKey key) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void delete(ReplayId replayId) {
            throw new UnsupportedOperationException();
        }
    }
}
