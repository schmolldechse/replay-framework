package dev.voldechse.replayframework.core.report;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.replay.StubReplayPackets;
import dev.voldechse.replayframework.analysis.ReplayReport;
import dev.voldechse.replayframework.analysis.ReplayReportCodec;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.FakeStorage;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.port.ReplayCatalogStub;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointWriter;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.segment.ReplaySegmentWriter;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.StagingReplay;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReplayReportBuilderTest {

    private static final ReplayId REPLAY = new ReplayId(new UUID(0, 3));
    private static final TrackSpec TRACK = new GlobalTrack(new TrackId(0));
    private static final String ADAPTER = "paper-26.3";

    @TempDir
    Path root;

    @Test
    void analyzesACopyFromStorageAndRemovesIt() throws Exception {
        LocalReplayStorage storage = new LocalReplayStorage(root.resolve("storage"));
        publish(storage);
        ReplayReportBuilder builder = builder(storage);

        ReplayReport report = new ReplayReportCodec().decode(builder.build(REPLAY));

        assertEquals(REPLAY.value().toString(), report.replay().replayId());
        assertEquals(1L, report.tracks().getFirst().frames());
        assertTrue(report.verification().passed(), report.verification().findings().toString());
        try (Stream<Path> copies = Files.list(root.resolve("reports"))) {
            assertEquals(0L, copies.count());
        }
    }

    @Test
    void reportsAFileTheStoreLost() throws Exception {
        LocalReplayStorage storage = new LocalReplayStorage(root.resolve("storage"));
        publish(storage);
        Files.delete(root.resolve("storage/replays").resolve(REPLAY.toString())
                .resolve("tracks/0/segments/00000000.segment"));

        ReplayReport report = new ReplayReportCodec().decode(builder(storage).build(REPLAY));

        assertFalse(report.verification().passed());
    }

    @Test
    void failsForAnUnknownReplayAndStaysUsable() throws Exception {
        LocalReplayStorage storage = new LocalReplayStorage(root.resolve("storage"));
        ReplayReportBuilder unknown = builder(storage, ReplayCatalogStub.empty());

        assertThrows(ReplayNotFoundException.class, () -> unknown.build(REPLAY));

        publish(storage);
        assertTrue(builder(storage).build(REPLAY).length > 0);
    }

    private ReplayReportBuilder builder(LocalReplayStorage storage) throws Exception {
        return builder(storage,
                ReplayCatalogStub.available(root.resolve("source").resolve("manifest.json"), storage));
    }

    private ReplayReportBuilder builder(LocalReplayStorage storage, ReplayRepository replays) {
        ReplayManifestCodec manifests = new ReplayManifestCodec();
        ReplayArtifactReader reader = new ReplayArtifactReader(
                FakeStorage.only(storage), replays, manifests, new ArtifactIntegrityVerifier(),
                root.resolve("downloads"));
        return new ReplayReportBuilder(reader, manifests, root.resolve("reports"), "test");
    }

    private void publish(LocalReplayStorage storage) throws Exception {
        Path source = root.resolve("source");
        String segment = "tracks/0/segments/00000000.segment";
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(source.resolve(segment), ADAPTER)) {
            writer.append(new RawPacketFrame(0L, 1L, 0, 7, PacketPayload.copyOf(new byte[4])));
            writer.finish();
        }
        String checkpoint = "tracks/0/checkpoints/00000000.checkpoint";
        new ReplayCheckpointWriter(source.resolve(checkpoint), ADAPTER)
                .write(new ReplayCheckpoint(0, StatePart.single(List.of(new RawPacketFrame(
                        0L, 1L, 0, 7, PacketPayload.copyOf(new byte[1])))), List.of()));
        String index = "tracks/0/index.bin";
        new ReplayIndexWriter().write(source.resolve(index), ReplayIndex.of(
                List.of(new SeekPoint(0, 0L, true)), List.of(new SegmentWindow(0L, 0L, 1L))));

        List<ReplayManifest.ArtifactFile> files = new ArrayList<>();
        files.add(file(source, ReplayManifest.ArtifactType.SEGMENT, segment));
        files.add(file(source, ReplayManifest.ArtifactType.CHECKPOINT, checkpoint));
        files.add(file(source, ReplayManifest.ArtifactType.INDEX, index));
        new ReplayManifestCodec().write(source.resolve("manifest.json"), ReplayManifest.of(
                REPLAY.value().toString(), ADAPTER, 777, StubReplayPackets.NO_NUMBERS, 1, 1L,
                BarrierTimeline.ofTimes(List.of(0L)), List.of(TRACK), files));

        StagingReplay staging = storage.stage(REPLAY);
        for (String path : List.of(segment, checkpoint, index, "manifest.json")) {
            storage.put(staging, ArtifactKey.of(path), source.resolve(path));
        }
        storage.publish(staging);
    }

    private static ReplayManifest.ArtifactFile file(Path source, ReplayManifest.ArtifactType type, String path)
            throws Exception {
        byte[] bytes = Files.readAllBytes(source.resolve(path));
        return new ReplayManifest.ArtifactFile(type, path, bytes.length,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    }
}
