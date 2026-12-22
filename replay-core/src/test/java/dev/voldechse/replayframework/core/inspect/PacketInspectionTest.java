package dev.voldechse.replayframework.core.inspect;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.PlaybackBridge;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.inspect.FieldWalker;
import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketDetail;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspection;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketPage;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketQuery;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketRef;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointWriter;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexWriter;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.segment.SegmentHeader;
import dev.voldechse.replayframework.core.port.ReplayCatalogStub;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.SegmentWindow;
import dev.voldechse.replayframework.format.segment.SegmentHeader;
import dev.voldechse.replayframework.core.port.ReplayCatalogStub;
import dev.voldechse.replayframework.core.port.ReplayRepository;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.manifest.ReplayManifestCodec;
import dev.voldechse.replayframework.format.segment.ReplaySegmentWriter;
import dev.voldechse.replayframework.format.track.GlobalTrack;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.StagingReplay;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Six segments of two frames each, one per second; only the last frame has packet type 9. */
class PacketInspectionTest {

    private static final ReplayId REPLAY = new ReplayId(new UUID(0, 4));
    private static final TrackSpec TRACK = new GlobalTrack(new TrackId(0));
    private static final String ADAPTER = "paper-26.3";
    private static final PacketRegistry REGISTRY = PacketRegistry.of(List.of(descriptor(7), descriptor(9)));
    private static final int SEGMENTS = 6;

    @TempDir
    Path root;

    private LocalReplayStorage storage;

    @BeforeEach
    void publish() throws Exception {
        storage = new LocalReplayStorage(root.resolve("storage"), Runnable::run);
        publish(storage);
    }

    @Test
    void refusesWhenSwitchedOff() {
        DefaultPacketInspectionService service = service(false, adapter(777, describing()));

        assertThrows(ExecutionException.class, () -> await(service.open(REPLAY)));
    }

    @Test
    void pagesThroughATrack() throws Exception {
        try (PacketInspection inspection = await(service(true, adapter(777, describing())).open(REPLAY))) {
            PacketQuery first = new PacketQuery(0, 0, Long.MAX_VALUE, Set.of(), Optional.empty(), 3);
            PacketPage page = await(inspection.packets(first));

            assertEquals(3, page.packets().size());
            assertEquals("minecraft:packet_7", page.packets().getFirst().name());
            assertEquals(Optional.of("STATEFUL"), page.packets().getFirst().disposition());
            assertEquals(Optional.of(new PacketRef(0, 1, 1)), page.next());

            PacketPage second = await(inspection.packets(
                    new PacketQuery(0, 0, Long.MAX_VALUE, Set.of(), page.next(), 3)));
            assertEquals(new PacketRef(0, 1, 1), second.packets().getFirst().ref());
        }
    }

    @Test
    void readsOnlyAFewSegmentsPerPage() throws Exception {
        try (PacketInspection inspection = await(service(true, adapter(777, describing())).open(REPLAY))) {
            PacketPage page = await(inspection.packets(
                    new PacketQuery(0, 0, Long.MAX_VALUE, Set.of(9), Optional.empty(), 10)));

            assertTrue(page.packets().isEmpty());
            assertEquals(Optional.of(new PacketRef(0, DefaultPacketInspection.SEGMENTS_PER_PAGE, 0)), page.next());

            PacketPage rest = await(inspection.packets(
                    new PacketQuery(0, 0, Long.MAX_VALUE, Set.of(9), page.next(), 10)));
            assertEquals(List.of(new PacketRef(0, 5, 1)), rest.packets().stream().map(p -> p.ref()).toList());
            assertEquals(Optional.empty(), rest.next());
        }
    }

    @Test
    void limitsAPageToItsTimeRange() throws Exception {
        try (PacketInspection inspection = await(service(true, adapter(777, describing())).open(REPLAY))) {
            PacketPage page = await(inspection.packets(
                    new PacketQuery(0, seconds(3), seconds(5), Set.of(), Optional.empty(), 10)));

            assertEquals(List.of(seconds(3), seconds(4)),
                    page.packets().stream().map(p -> p.elapsedNanos()).toList());
            assertEquals(Optional.empty(), page.next());
        }
    }

    @Test
    void showsAPacketWithItsFields() throws Exception {
        try (PacketInspection inspection = await(service(true, adapter(777, describing())).open(REPLAY))) {
            PacketDetail detail = await(inspection.packet(new PacketRef(0, 2, 1)));

            assertEquals(seconds(5), detail.summary().elapsedNanos());
            assertArrayEquals(new byte[] {5, 5}, detail.payload());
            assertEquals(Optional.of("7"), detail.fields().orElseThrow().value());
            assertEquals(Optional.empty(), detail.undecoded());
        }
    }

    @Test
    void keepsTheBytesOfAPacketThatCannotBeDecoded() throws Exception {
        PacketInspector broken = frame -> {
            throw new IllegalStateException("bad payload");
        };
        try (PacketInspection inspection = await(service(true, adapter(777, broken)).open(REPLAY))) {
            PacketDetail detail = await(inspection.packet(new PacketRef(0, 0, 0)));

            assertEquals(Optional.empty(), detail.fields());
            assertTrue(detail.undecoded().orElseThrow().contains("bad payload"));
            assertEquals(2, detail.payload().length);
        }
    }

    @Test
    void listsAReplayOfAnotherVersionWithoutDecodingIt() throws Exception {
        try (PacketInspection inspection = await(service(true, adapter(778, describing())).open(REPLAY))) {
            assertTrue(inspection.overview().decodingUnavailable().orElseThrow().contains("protocol 777"));
            PacketPage page = await(inspection.packets(PacketQuery.all(0)));
            assertEquals("#7", page.packets().getFirst().name());
            assertEquals(Optional.empty(), await(inspection.packet(page.packets().getFirst().ref())).fields());
        }
    }

    @Test
    void boundsOpenInspectionsAndCleansUp() throws Exception {
        DefaultPacketInspectionService service = service(true, adapter(777, describing()));
        List<PacketInspection> inspections = new ArrayList<>();
        for (int index = 0; index < DefaultPacketInspectionService.MAX_OPEN; index++) {
            inspections.add(await(service.open(REPLAY)));
        }
        assertThrows(ExecutionException.class, () -> await(service.open(REPLAY)));

        PacketInspection first = inspections.getFirst();
        await(first.packets(PacketQuery.all(0)));
        first.close();
        assertThrows(ExecutionException.class, () -> await(first.packets(PacketQuery.all(0))));
        inspections.add(await(service.open(REPLAY)));

        service.close();
        try (Stream<Path> left = Files.list(root.resolve("inspections"))) {
            assertEquals(0L, left.count());
        }
    }

    private static <T> T await(CompletionStage<T> stage) throws Exception {
        return stage.toCompletableFuture().get();
    }

    private static PacketInspector describing() {
        FieldWalker walker = new FieldWalker(List.of());
        return frame -> walker.walk("packet", frame.packetId());
    }

    private DefaultPacketInspectionService service(boolean enabled, ReplayAdapter adapter) {
        ReplayArtifactReader reader = new ReplayArtifactReader(
                storage, new ReplayManifestCodec(), new ArtifactIntegrityVerifier(), Runnable::run,
                root.resolve("downloads"));
        ReplayRepository replays = ReplayCatalogStub.available(REPLAY, manifestSha256());
        return new DefaultPacketInspectionService(
                enabled, reader, replays, adapter, root.resolve("inspections"), Runnable::run);
    }

    private String manifestSha256() {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(Files.readAllBytes(root.resolve("source").resolve("manifest.json"))));
        } catch (IOException | java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static ReplayAdapter adapter(int protocol, PacketInspector inspector) {
        return new ReplayAdapter() {
            @Override
            public dev.voldechse.replayframework.adapter.SceneObservation sceneObservation() {
                return new dev.voldechse.replayframework.core.FakeSceneObservation();
            }

            @Override
            public AdapterDescriptor descriptor() {
                return new AdapterDescriptor(ADAPTER, protocol, 1, REGISTRY.fingerprint());
            }

            @Override
            public PacketRegistry packetRegistry() {
                return REGISTRY;
            }

            @Override
            public CaptureBridge captureBridge() {
                throw new UnsupportedOperationException();
            }

            @Override
            public CheckpointEncoder checkpointEncoder() {
                throw new UnsupportedOperationException();
            }

            @Override
            public PlaybackBridge openPlayback(Player player) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Optional<PacketInspector> packetInspector() {
                return Optional.of(inspector);
            }
        };
    }

    private static PacketDescriptor descriptor(int id) {
        return new PacketDescriptor("play.clientbound.minecraft:packet_" + id, PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND, id, PacketDisposition.STATEFUL,
                true, true, false, "native");
    }

    private static long seconds(int value) {
        return value * 1_000_000_000L;
    }

    private void publish(LocalReplayStorage target) throws Exception {
        Path source = root.resolve("source");
        String checkpoint = "tracks/0/checkpoints/00000000.checkpoint";
        new ReplayCheckpointWriter(source.resolve(checkpoint), ADAPTER)
                .write(new ReplayCheckpoint(0, StatePart.single(List.of(RawPacketFrame.untimed(
                        7, PacketPayload.copyOf(new byte[] {0})))), List.of()));
        List<SeekPoint> points = new ArrayList<>(List.of(new SeekPoint(0, 0L, true)));
        List<SegmentWindow> windows = new ArrayList<>();
        List<String> paths = new ArrayList<>(List.of(checkpoint));
        List<ReplayManifest.ArtifactFile> files = new ArrayList<>();
        for (int ordinal = 0; ordinal < SEGMENTS; ordinal++) {
            String segment = "tracks/0/segments/0000000" + ordinal + ".segment";
            try (ReplaySegmentWriter writer = new ReplaySegmentWriter(source.resolve(segment), ADAPTER)) {
                for (int frame = 0; frame < 2; frame++) {
                    int second = ordinal * 2 + frame;
                    int packet = second == SEGMENTS * 2 - 1 ? 9 : 7;
                    writer.append(new RawPacketFrame(
                            seconds(second), second * 20L, 0, packet, PacketPayload.copyOf(new byte[] {(byte) second, (byte) second})));
                }
                SegmentHeader header = writer.finish();
                windows.add(new SegmentWindow(
                        header.startElapsedNanos(), header.endElapsedNanos(), header.frameCount()));
            }
            paths.add(segment);
            files.add(file(source, ReplayManifest.ArtifactType.SEGMENT, segment));
        }
        String index = "tracks/0/index.bin";
        new ReplayIndexWriter().write(source.resolve(index), ReplayIndex.of(points, windows));
        paths.add(index);
        files.add(file(source, ReplayManifest.ArtifactType.CHECKPOINT, checkpoint));
        files.add(file(source, ReplayManifest.ArtifactType.INDEX, index));
        new ReplayManifestCodec().write(source.resolve("manifest.json"), ReplayManifest.of(
                REPLAY.value().toString(), ADAPTER, 777, REGISTRY.fingerprint(), 1, seconds(SEGMENTS * 2),
                BarrierTimeline.ofTimes(List.of(0L)), List.of(TRACK), files));
        paths.add("manifest.json");

        StagingReplay staging = target.stage(REPLAY).toCompletableFuture().get();
        for (String path : paths) {
            target.put(staging, ArtifactKey.of(path), source.resolve(path)).toCompletableFuture().get();
        }
        target.publish(staging).toCompletableFuture().get();
    }

    private static ReplayManifest.ArtifactFile file(Path source, ReplayManifest.ArtifactType type, String path)
            throws IOException, java.security.NoSuchAlgorithmException {
        byte[] bytes = Files.readAllBytes(source.resolve(path));
        return new ReplayManifest.ArtifactFile(type, path, bytes.length,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
    }
}
