package dev.voldechse.replayframework.core.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.NoteTrack;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.capture.CaptureBridge;
import dev.voldechse.replayframework.adapter.capture.SceneObservation;
import dev.voldechse.replayframework.adapter.checkpoint.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.StubPlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.scene.ObserverAnchor;
import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackRequest;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.api.playback.ViewerPlacementException;
import dev.voldechse.replayframework.api.recording.RecordingOptions;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.FakeStorage;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactPublisher;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.event.ReplayEventDispatcher;
import dev.voldechse.replayframework.core.playback.cache.DiskSegmentCache;
import dev.voldechse.replayframework.core.playback.session.PlaybackCoordinator;
import dev.voldechse.replayframework.core.playback.session.PlaybackEventDispatcher;
import dev.voldechse.replayframework.core.port.ReplayCatalogStub;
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
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.TrackTypes;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import dev.voldechse.replayframework.storage.local.LocalReplayStorage;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import net.kyori.adventure.key.Key;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/**
 * Opens sessions the way the runtime does: from a published replay through the
 * service, on threads of their own. The replay has two worlds and a track of a
 * type the framework does not know.
 */
@Timeout(30)
class PlaybackSessionTest {

    private static final long MILLI = 1_000_000L;
    private static final Duration DURATION = Duration.ofMillis(1_000L);
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final String ADAPTER = "paper-26.2";
    private static final UUID VIEWER = UUID.randomUUID();
    private static final PacketRegistry REGISTRY = PacketRegistry.of(List.of());
    private static final ReplayDefaults DEFAULTS = new ReplayDefaults(
            ReplayBudget.builder().maxSegmentBytes(64L).build(),
            RecordingOptions.defaults(),
            PlaybackBufferOptions.builder().build());

    @TempDir
    Path directory;

    private final Viewer viewer = new Viewer();
    private final List<PlaybackEndReason> ends = new CopyOnWriteArrayList<>();

    @Test
    void playsAReplayWhoseOtherTracksItDoesNotKnow() throws Exception {
        assertPlays(TrackTypes.BUILT_IN);
    }

    @Test
    void leavesTracksOfOtherFeaturesAloneWhenItKnowsThem() throws Exception {
        assertPlays(TrackTypes.BUILT_IN.with(NoteTrack.TYPE));
    }

    private void assertPlays(TrackTypes types) throws Exception {
        try (DiskSegmentCache cache = open(types)) {
            PlaybackSession session = join(service.open(request()));
            assertEquals(PlaybackStatus.PAUSED, session.snapshot().status());
            assertEquals(List.of("world " + OVERWORLD, "reset", "frame 1", "frame 2"), viewer.log);

            session.play();
            eventually(() -> session.snapshot().status() == PlaybackStatus.ENDED);
            assertEquals(List.of(100L, 300L, 500L, 700L, 900L), viewer.live(), "the frames of the global track and the world");

            PlaybackSnapshot switched = join(session.switchWorld(Key.key(NETHER), target -> {
                viewer.log.add("move to " + target.key().asString());
                return CompletableFuture.completedFuture(null);
            }));
            assertEquals(Duration.ofMillis(1_000L), switched.position());
            assertEquals(List.of("move to " + NETHER, "world " + NETHER, "reset", "frame 1", "frame 3"),
                    viewer.log.subList(viewer.log.indexOf("move to " + NETHER), viewer.log.size()).stream()
                            .limit(5).toList());
            assertThrows(CompletionException.class,
                    () -> join(session.switchWorld(Key.key("minecraft:the_end"), target -> null)));

            assertEquals(PlaybackStatus.CLOSED, join(session.close()).status());
            assertEquals(PlaybackEndReason.CLOSED, join(session.completion()).reason());
            assertEquals(1, viewer.closes);
            // The viewer is free for another session.
            join(join(service.open(request())).close());
        }
    }

    @Test
    void aViewerThatLeavesEndsItsSessionBeforeTheCallReturns() throws Exception {
        try (DiskSegmentCache cache = open(TrackTypes.BUILT_IN)) {
            PlaybackSession session = join(service.open(request()));
            session.play();

            service.viewerDisconnected(VIEWER);

            assertEquals(List.of(PlaybackEndReason.VIEWER_DISCONNECTED), ends);
            assertEquals(PlaybackStatus.CLOSED, session.snapshot().status());
            eventually(() -> viewer.closes == 1);
        }
    }

    @Test
    void deletingTheReplayEndsItsPlaybackAndLeavesNoSegments() throws Exception {
        try (DiskSegmentCache cache = open(TrackTypes.BUILT_IN)) {
            PlaybackSession session = join(service.open(request()));
            session.play();
            eventually(() -> !cache.replays().isEmpty());
            assertEquals(Set.of(replayId), coordinator.replays());

            coordinator.drop(ReplayId.random());
            assertEquals(Set.of(replayId), coordinator.replays());
            coordinator.drop(replayId);
            cache.drop(replayId);

            assertEquals(PlaybackEndReason.REPLAY_DELETED, join(session.completion()).reason());
            assertEquals(PlaybackStatus.CLOSED, session.snapshot().status());
            eventually(() -> viewer.closes == 1 && coordinator.replays().isEmpty());
            eventually(() -> !Files.exists(directory.resolve("cache/segments").resolve(replayId.toString())));
        }
    }

    @Test
    void aViewerThatCannotBePlacedEndsTheOpeningAndIsFreeAgain() throws Exception {
        try (DiskSegmentCache cache = open(TrackTypes.BUILT_IN)) {
            placement = CompletableFuture.failedFuture(new ViewerPlacementException("no room"));

            Throwable failure = assertThrows(CompletionException.class, () -> join(service.open(request()))).getCause();

            assertInstanceOf(ViewerPlacementException.class, failure);
            eventually(() -> viewer.closes == 1);
            placement = CompletableFuture.completedFuture(null);
            join(join(service.open(request())).close());
        }
    }

    private final ReplayId replayId = ReplayId.random();
    private final PlaybackCoordinator coordinator = new PlaybackCoordinator();
    private DefaultPlaybackService service;
    private CompletionStage<Void> placement = CompletableFuture.completedFuture(null);

    /** Publishes the replay and starts the service over it. */
    private DiskSegmentCache open(TrackTypes types) throws IOException {
        LocalReplayStorage storage = new LocalReplayStorage(directory.resolve("storage"));
        ArtifactIntegrityVerifier verifier = new ArtifactIntegrityVerifier();
        WorldDimension overworld = new WorldDimension("minecraft:overworld", -64, 384);
        ReplayArtifactPublisher.PublishedReplay published = new ReplayArtifactPublisher(
                new ReplayManifestCodec(TrackTypes.BUILT_IN.with(NoteTrack.TYPE)), verifier,
                directory.resolve("publisher")).publish(storage, new ReplayArtifactPublisher.PublishRequest(
                        replayId, ADAPTER, 0, REGISTRY.fingerprint(), 1, DURATION.toNanos(),
                        BarrierTimeline.ofTimes(List.of(0L)),
                        List.of(
                                files(new GlobalTrack(new TrackId(0)), 1, 100, 500, 900),
                                files(new WorldTrack(new TrackId(1), OVERWORLD, overworld), 2, 300, 700),
                                files(new WorldTrack(new TrackId(2), NETHER, overworld), 3, 200, 800),
                                files(new NoteTrack(new TrackId(3), "Alex"), 4, 50, 150)),
                        List.of()));
        ReplayArtifactReader reader = new ReplayArtifactReader(
                FakeStorage.only(storage),
                ReplayCatalogStub.available(
                        published.manifest(), published.manifestSha256(), storage.establishIdentity()),
                new ReplayManifestCodec(types), verifier, directory.resolve("reader"));
        DiskSegmentCache cache = new DiskSegmentCache(directory.resolve("cache"), 1L << 20, reader);
        PlaybackEventDispatcher events = new PlaybackEventDispatcher(
                new ReplayEventDispatcher(Thread::startVirtualThread, ignored -> {
                }));
        events.subscribe(TestPlugin.enabled(), event -> {
            if (event instanceof ReplayEventPublisher.PlaybackCompleted completed) {
                ends.add(completed.reason());
            }
        });
        service = new DefaultPlaybackService(
                reader, adapter(), cache,
                new ReplayIndexReader(), new ReplayCheckpointReader(), new ReplaySegmentReader(),
                Thread::startVirtualThread, coordinator, events, new ReplayDiagnostics(),
                (player, candidates) -> placement);
        return cache;
    }

    /** One segment with a frame at each time, and a checkpoint with one packet; all have the given packet ID. */
    private ReplayArtifactPublisher.TrackFiles files(TrackSpec track, int packetId, long... millis) throws IOException {
        Path source = directory.resolve("source").resolve("" + track.id().value());
        Path segment = source.resolve("0.segment");
        SegmentHeader header;
        try (ReplaySegmentWriter writer = new ReplaySegmentWriter(segment, ADAPTER)) {
            for (long at : millis) {
                writer.append(new RawPacketFrame(at * MILLI, at / 50L, 0, packetId, PacketPayload.copyOf(new byte[1])));
            }
            header = writer.finish();
        }
        Path checkpoint = source.resolve("0.checkpoint");
        new ReplayCheckpointWriter(checkpoint, ADAPTER).write(new ReplayCheckpoint(0, StatePart.single(
                List.of(RawPacketFrame.untimed(packetId, PacketPayload.copyOf(new byte[1])))), List.of()));
        Path index = source.resolve("index.bin");
        new ReplayIndexWriter().write(index, ReplayIndex.of(
                List.of(new SeekPoint(0, 0L, true)),
                List.of(new SegmentWindow(
                        header.startElapsedNanos(), header.endElapsedNanos(), header.frameCount()))));
        return new ReplayArtifactPublisher.TrackFiles(track, index, List.of(segment), Map.of(0, checkpoint));
    }

    private PlaybackRequest request() {
        return PlaybackRequest.builder(DEFAULTS).replay(replayId).viewer(player()).build();
    }

    private static Player player() {
        World world = proxy(World.class, method -> switch (method) {
            case "getMinHeight" -> -64;
            case "getMaxHeight" -> 320;
            case "getName" -> "live";
            default -> null;
        });
        return proxy(Player.class, method -> switch (method) {
            case "getUniqueId" -> VIEWER;
            case "getWorld" -> world;
            default -> null;
        });
    }

    private static <T> T proxy(Class<T> type, Function<String, Object> answers) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    default -> answers.apply(method.getName());
                }));
    }

    private ReplayAdapter adapter() {
        return new ReplayAdapter() {
            @Override
            public AdapterDescriptor descriptor() {
                return new AdapterDescriptor(ADAPTER, 0, 1, REGISTRY.fingerprint());
            }

            @Override
            public PacketRegistry packetRegistry() {
                return REGISTRY;
            }

            @Override
            public SceneObservation sceneObservation() {
                return proxy(SceneObservation.class, method -> null);
            }

            @Override
            public CaptureBridge captureBridge() {
                return proxy(CaptureBridge.class, method -> null);
            }

            @Override
            public CheckpointEncoder checkpointEncoder() {
                return proxy(CheckpointEncoder.class, method -> null);
            }

            @Override
            public PlaybackBridge openPlayback(Player player) {
                return viewer;
            }
        };
    }

    private static <T> T join(CompletionStage<T> stage) {
        return stage.toCompletableFuture().orTimeout(20L, TimeUnit.SECONDS).join();
    }

    private static void eventually(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20L);
        while (!condition.getAsBoolean()) {
            assertTrue(System.nanoTime() < deadline, "it did not happen in time");
            Thread.sleep(2L);
        }
    }

    /** Writes down what the viewer is shown. The world whose packets have ID 2 or 3 has a place for a viewer. */
    private static final class Viewer extends StubPlaybackBridge {
        private final List<String> log = new CopyOnWriteArrayList<>();
        private final List<Long> live = new CopyOnWriteArrayList<>();
        private volatile int closes;

        @Override
        public void viewWorld(String recordedWorld) {
            log.add("world " + recordedWorld);
        }

        @Override
        protected void resetView() {
            log.add("reset");
        }

        @Override
        protected void deliver(List<RawPacketFrame> frames, PlaybackEmissionMode mode) {
            for (RawPacketFrame frame : frames) {
                if (mode == PlaybackEmissionMode.LIVE) {
                    live.add(frame.elapsedNanos() / MILLI);
                } else {
                    log.add("frame " + frame.packetId());
                }
            }
        }

        private List<Long> live() {
            return List.copyOf(live);
        }

        @Override
        public List<ObserverAnchor> observerAnchors(String world, List<RawPacketFrame> frames) {
            return frames.isEmpty() || !world.equals(OVERWORLD)
                    ? List.of()
                    : List.of(new ObserverAnchor(ObserverAnchor.Kind.PLAYER, world, 0.0, 64.0, 0.0, 0.0F, 0.0F));
        }

        @Override
        public void close() {
            closes++;
        }
    }
}
