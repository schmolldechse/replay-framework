package dev.voldechse.replayframework.core.reading;

import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.NoteTrack;
import dev.voldechse.replayframework.adapter.replay.StubReplayPackets;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.FakeStorage;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactPublisher;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.port.ReplayCatalogStub;
import dev.voldechse.replayframework.core.reading.cache.DiskSegmentCache;
import dev.voldechse.replayframework.core.reading.track.TrackOpener;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointWriter;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.segment.ReplaySegmentWriter;
import dev.voldechse.replayframework.format.segment.SegmentHeader;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.TrackTypes;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A small replay in a local store, published and read as the runtime does it.
 * Every track has one checkpoint with one packet and one segment.
 */
public final class PublishedReplay implements AutoCloseable {

    public static final String ADAPTER = "paper-26.2";
    private static final long MILLI = 1_000_000L;

    private final ReplayId id;
    private final ReplayArtifactReader artifacts;
    private final DiskSegmentCache cache;

    private PublishedReplay(ReplayId id, ReplayArtifactReader artifacts, DiskSegmentCache cache) {
        this.id = id;
        this.artifacts = artifacts;
        this.cache = cache;
    }

    /**
     * A track to publish.
     *
     * @param packetId the packet ID of its checkpoint and of all its frames
     * @param millis when it has a frame
     */
    public record Track(TrackSpec spec, int packetId, long... millis) {
    }

    /**
     * Publishes a replay below a directory.
     *
     * @param types the track types its reader knows
     */
    public static PublishedReplay publish(
            Path directory, ReplayId id, Duration duration, TrackTypes types, Track... tracks)
            throws IOException {
        LocalReplayStorage storage = new LocalReplayStorage(directory.resolve("storage"));
        ArtifactIntegrityVerifier verifier = new ArtifactIntegrityVerifier();
        List<ReplayArtifactPublisher.TrackFiles> files = new ArrayList<>();
        for (Track track : tracks) {
            files.add(files(directory.resolve("source").resolve("" + track.spec().id().value()), track));
        }
        ReplayArtifactPublisher.PublishedReplay published = new ReplayArtifactPublisher(
                new ReplayManifestCodec(TrackTypes.BUILT_IN.with(NoteTrack.TYPE)), verifier,
                directory.resolve("publisher")).publish(storage, new ReplayArtifactPublisher.PublishRequest(
                        id, ADAPTER, 0, StubReplayPackets.NO_NUMBERS, 1, duration.toNanos(),
                        BarrierTimeline.ofTimes(List.of(0L)), files, List.of()));
        ReplayArtifactReader artifacts = new ReplayArtifactReader(
                FakeStorage.only(storage),
                ReplayCatalogStub.available(
                        published.manifest(), published.manifestSha256(), storage.establishIdentity()),
                new ReplayManifestCodec(types), verifier, directory.resolve("reader"));
        return new PublishedReplay(
                id, artifacts, new DiskSegmentCache(directory.resolve("cache"), 1L << 20, artifacts));
    }

    private static ReplayArtifactPublisher.TrackFiles files(Path source, Track track) throws IOException {
        Path segment = source.resolve("0.segment");
        SegmentHeader header;
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(segment, ADAPTER)) {
            for (long at : track.millis()) {
                writer.append(new RawPacketFrame(
                        at * MILLI, at / 50L, 0, track.packetId(), PacketPayload.copyOf(new byte[1])));
            }
            header = writer.finish();
        }
        Path checkpoint = source.resolve("0.checkpoint");
        new ReplayCheckpointWriter(checkpoint, ADAPTER).write(new ReplayCheckpoint(0, StatePart.single(
                List.of(RawPacketFrame.untimed(track.packetId(), PacketPayload.copyOf(new byte[1])))), List.of()));
        Path index = source.resolve("index.bin");
        new ReplayIndexWriter().write(index, ReplayIndex.of(
                List.of(new SeekPoint(0, 0L, true)),
                List.of(new SegmentWindow(
                        header.startElapsedNanos(), header.endElapsedNanos(), header.frameCount()))));
        return new ReplayArtifactPublisher.TrackFiles(track.spec(), index, List.of(segment), Map.of(0, checkpoint));
    }

    /** An opener for the replay, with the adapter of a server. */
    public ReplayOpener opener(ReplayAdapter adapter) {
        return new ReplayOpener(
                artifacts,
                new TrackOpener(artifacts, cache,
                        new ReplayIndexReader(), new ReplayCheckpointReader(), new ReplaySegmentReader()),
                adapter);
    }

    public ReplayId id() {
        return id;
    }

    public DiskSegmentCache cache() {
        return cache;
    }

    @Override
    public void close() {
        cache.close();
    }
}
