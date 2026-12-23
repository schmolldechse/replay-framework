package dev.voldechse.replayframework.core.reading;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.replay.StubReplayPackets;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.TestAdapter;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.FakeStorage;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.port.ReplayCatalogStub;
import dev.voldechse.replayframework.core.reading.track.TrackOpener;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/** Opened replays, and an opener, for tests that must not read any. */
public final class TestContent {

    private TestContent() {
    }

    /** The content of a replay nobody asks about. */
    public static ReplayContent withoutTracks(ReplayId id, Duration duration) {
        ReplayManifest manifest = ReplayManifest.of(
                id.toString(), "paper-26.2", 0, StubReplayPackets.NO_NUMBERS, 1, duration.toNanos(),
                BarrierTimeline.ofTimes(List.of(0L)), List.of(new GlobalTrack(new TrackId(0))),
                List.of(new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, "tracks/0/index.bin", 1L, "0".repeat(64))));
        return new ReplayContent(
                new StoredReplay(new ReplayArtifactReader.VerifiedReplay(
                        id, manifest, new FakeStorage(), ReplayCatalogStub.STARTED_AT), tracks(artifacts())),
                new StubReplayPackets(), new MissingEntries(id));
    }

    /** An opener over an empty catalog. */
    public static ReplayOpener opensNothing() {
        ReplayArtifactReader artifacts = artifacts();
        PacketRegistry registry = PacketRegistry.of(List.of());
        return new ReplayOpener(artifacts, tracks(artifacts), new TestAdapter(
                new AdapterDescriptor("paper-26.2", 0, 1, StubReplayPackets.NO_NUMBERS), registry, new StubReplayPackets()));
    }

    private static ReplayArtifactReader artifacts() {
        return new ReplayArtifactReader(
                FakeStorage.only(new FakeStorage()), ReplayCatalogStub.empty(), new ReplayManifestCodec(),
                new ArtifactIntegrityVerifier(), Path.of("unused"));
    }

    private static TrackOpener tracks(ReplayArtifactReader artifacts) {
        return new TrackOpener(artifacts, (replay, segment) -> {
            throw new AssertionError("nothing must be read");
        }, new ReplayIndexReader(), new ReplayCheckpointReader(), new ReplaySegmentReader());
    }
}
