package dev.voldechse.replayframework.core.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.NoteTrack;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.adapter.content.ObserverAnchor;
import dev.voldechse.replayframework.adapter.content.RecordedScene;
import dev.voldechse.replayframework.adapter.content.StubRecordedContent;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.adapter.playback.StubPlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.adapter.replay.StubReplayPackets;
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
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.content.RecordedPlayer;
import dev.voldechse.replayframework.api.replay.content.RecordedReplay;
import dev.voldechse.replayframework.api.replay.content.ReplayMoment;
import dev.voldechse.replayframework.core.TestAdapter;
import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.event.ReplayEventDispatcher;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.core.playback.session.PlaybackCoordinator;
import dev.voldechse.replayframework.core.playback.session.PlaybackEventDispatcher;
import dev.voldechse.replayframework.core.reading.PublishedReplay;
import dev.voldechse.replayframework.core.reading.ReadableReplay;
import dev.voldechse.replayframework.core.reading.ReplayOpener;
import dev.voldechse.replayframework.core.reading.cache.DiskSegmentCache;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.TrackTypes;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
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
            // As ReplayRemoval does, for what was fetched while the replay went.
            cache.drop(replayId);
            eventually(() -> !Files.exists(directory.resolve("cache/segments").resolve(replayId.toString())));
        }
    }

    /** A playback only says which moment it shows; the moment is the one anybody can ask for without a viewer. */
    @Test
    void theMomentOfASceneIsTheReplayAtThePositionItShows() throws Exception {
        try (DiskSegmentCache cache = open(TrackTypes.BUILT_IN)) {
            PlaybackSession session = join(service.open(request()));
            RecordedReplay replay = new ReadableReplay(opener.open(replayId), Thread::startVirtualThread);

            for (long millis : List.of(0L, 250L, 750L, 100L, 1_000L)) {
                join(session.seekTo(Duration.ofMillis(millis)));
                ReplayMoment moment = session.scene().moment();
                assertEquals(Duration.ofMillis(millis), moment.position());
                assertEquals(join(replay.at(Duration.ofMillis(millis)).players()), join(moment.players()));
            }

            ReplayMoment last = session.scene().moment();
            assertEquals(List.of("4 3", "4 3"), join(last.players()).stream().map(RecordedPlayer::name).toList());
            join(session.close());
            assertEquals(2, join(last.players()).size(), "a scene answers also after its playback ended");
            opener.drop(replayId);
            assertInstanceOf(ReplayNotFoundException.class,
                    assertThrows(CompletionException.class, () -> join(last.players())).getCause());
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
    private ReplayOpener opener;
    private CompletionStage<Void> placement = CompletableFuture.completedFuture(null);

    /** Publishes the replay and starts the service over it. */
    private DiskSegmentCache open(TrackTypes types) throws IOException {
        WorldDimension overworld = new WorldDimension("minecraft:overworld", -64, 384);
        PublishedReplay published = PublishedReplay.publish(
                directory, replayId, DURATION, types,
                new PublishedReplay.Track(new GlobalTrack(new TrackId(0)), 1, 100, 500, 900),
                new PublishedReplay.Track(new WorldTrack(new TrackId(1), OVERWORLD, overworld), 2, 300, 700),
                new PublishedReplay.Track(new WorldTrack(new TrackId(2), NETHER, overworld), 3, 200, 800),
                new PublishedReplay.Track(new NoteTrack(new TrackId(3), "Alex"), 4, 50, 150));
        PlaybackEventDispatcher events = new PlaybackEventDispatcher(
                new ReplayEventDispatcher(Thread::startVirtualThread, ignored -> {
                }));
        events.subscribe(TestPlugin.enabled(), event -> {
            if (event instanceof ReplayEventPublisher.PlaybackCompleted completed) {
                ends.add(completed.reason());
            }
        });
        ReplayAdapter adapter = new TestAdapter(
                new AdapterDescriptor(PublishedReplay.ADAPTER, 0, 1, StubReplayPackets.NO_NUMBERS), REGISTRY,
                new StubReplayPackets(new Content()) {
                    @Override
                    public PlaybackBridge openPlayback(Player player, PlaybackIdentityContext identity) {
                        return viewer;
                    }
                });
        opener = published.opener(adapter);
        service = new DefaultPlaybackService(
                opener, adapter, Thread::startVirtualThread, coordinator, events, new ReplayDiagnostics(),
                (player, candidates) -> placement, PlaybackDiagnosticsSettings.DEFAULTS);
        return published.cache();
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

    /** The overworld has a place for a viewer. A scene names a player after the frames it was made of. */
    private static final class Content extends StubRecordedContent {
        @Override
        public List<ObserverAnchor> observerAnchors(String world, List<RawPacketFrame> frames) {
            return frames.isEmpty() || !world.equals(OVERWORLD)
                    ? List.of()
                    : List.of(new ObserverAnchor(ObserverAnchor.Kind.PLAYER, world, 0.0, 64.0, 0.0, 0.0F, 0.0F));
        }

        @Override
        public RecordedScene scene(String world, List<RawPacketFrame> global, List<RawPacketFrame> frames) {
            return new RecordedScene(List.of(new RecordedPlayer(
                    new UUID(0L, world.hashCode()), global.size() + " " + frames.size(), Optional.empty())), List.of());
        }
    }

    /** Writes down what the viewer is shown. */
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
        public void close() {
            closes++;
        }
    }
}
