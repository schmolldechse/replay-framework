package dev.voldechse.replayframework.core.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactPublisher;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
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
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.TerrainTrack;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Checkpoints of a published track, read through storage. */
class TrackOpenerCheckpointTest {

    private static final String ADAPTER = "paper-26.3";
    private static final ReplayId REPLAY = new ReplayId(new UUID(0L, 5L));
    private static final BarrierTimeline BARRIERS = BarrierTimeline.ofTimes(List.of(0L, 10L, 20L));

    @TempDir
    Path root;

    @Test
    void aCheckpointWithABaseIsReadAsTheWholeState() throws Exception {
        MergedTrackData.TrackData terrain = publish(
                new ReplayCheckpoint(0, List.of(chunk(1, 'a'), chunk(2, 'b'), chunk(3, 'c')), List.of()),
                new ReplayCheckpoint(2, OptionalInt.of(0),
                        List.of(new StatePart(1, List.of()), chunk(3, 'x'), chunk(4, 'd')), List.of()));

        assertEquals("abc", state(terrain, 0));
        assertEquals("", state(terrain, 1), "the track had nothing at this barrier");
        assertEquals("axd", state(terrain, 2), "chunk 2 is gone, chunk 3 changed, chunk 4 is new");
    }

    @Test
    void aBaseThatLacksAPartIsDamage() throws Exception {
        MergedTrackData.TrackData terrain = publish(
                new ReplayCheckpoint(0, List.of(chunk(1, 'a')), List.of()),
                new ReplayCheckpoint(2, OptionalInt.of(0), List.of(new StatePart(9, List.of())), List.of()));

        CompletionException failure = assertThrows(CompletionException.class, () -> state(terrain, 2));
        assertInstanceOf(CorruptReplayArtifactException.class, failure.getCause());
    }

    private static String state(MergedTrackData.TrackData track, int ordinal) {
        StringBuilder text = new StringBuilder();
        track.checkpoint(BARRIERS.barriers().get(ordinal)).toCompletableFuture().join().frames()
                .forEach(frame -> text.append((char) frame.payload().toByteArray()[0]));
        return text.toString();
    }

    private static StatePart chunk(long key, char content) {
        return new StatePart(key, List.of(
                RawPacketFrame.untimed(46, PacketPayload.copyOf(new byte[] {(byte) content}))));
    }

    private MergedTrackData.TrackData publish(ReplayCheckpoint first, ReplayCheckpoint third) throws Exception {
        Path source = root.resolve("source");
        Path global = source.resolve("global.bin");
        Path index = source.resolve("terrain.bin");
        Path firstFile = source.resolve("0.checkpoint");
        Path thirdFile = source.resolve("2.checkpoint");
        SeekPoint without = new SeekPoint(0, 0L, false);
        SeekPoint with = new SeekPoint(0, 0L, true);
        new ReplayIndexWriter().write(global, ReplayIndex.of(List.of(without, without, without), List.of()));
        new ReplayIndexWriter().write(index, ReplayIndex.of(List.of(with, without, with), List.of()));
        new ReplayCheckpointWriter(firstFile, ADAPTER).write(first);
        new ReplayCheckpointWriter(thirdFile, ADAPTER).write(third);
        LocalReplayStorage storage = new LocalReplayStorage(root.resolve("storage"), Runnable::run);
        ReplayManifestCodec codec = new ReplayManifestCodec();
        ArtifactIntegrityVerifier verifier = new ArtifactIntegrityVerifier();
        TerrainTrack terrain = new TerrainTrack(new TrackId(1), "minecraft:overworld");
        var published = new ReplayArtifactPublisher(storage, codec, verifier, Runnable::run, root.resolve("publisher"))
                .publish(new ReplayArtifactPublisher.PublishRequest(
                        REPLAY, ADAPTER, 777, "f".repeat(64), 1, 20L, BARRIERS,
                        List.of(new ReplayArtifactPublisher.TrackFiles(
                                        new GlobalTrack(new TrackId(0)), global, List.of(), Map.of()),
                                new ReplayArtifactPublisher.TrackFiles(
                                        terrain, index, List.of(), Map.of(0, firstFile, 2, thirdFile))),
                        List.of()))
                .toCompletableFuture().join();
        ReplayArtifactReader reader = new ReplayArtifactReader(
                storage, codec, verifier, Runnable::run, root.resolve("reader"));
        TrackOpener opener = new TrackOpener(
                reader,
                (replay, segment) -> CompletableFuture.failedFuture(new AssertionError("the track has no segments")),
                new ReplayIndexReader(), new ReplayCheckpointReader(), new ReplaySegmentReader(), Runnable::run);
        return opener.open(
                new ReplayArtifactReader.VerifiedReplay(REPLAY, published.manifest()), terrain,
                PlaybackBufferOptions.builder().build()).toCompletableFuture().join().data();
    }
}
