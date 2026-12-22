package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.ObserverAnchor;
import dev.voldechse.replayframework.adapter.playback.SceneQueries;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.core.playback.buffer.PrefetchPlanner;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Predicate;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class SceneTracksTest {
    private static final BarrierTimeline START = BarrierTimeline.ofTimes(List.of(0L));
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @Test
    void theTimelinePlaysOnlyTheGlobalTrackAndTheViewedWorld() {
        FakeTrack global = new FakeTrack(List.of(frame(10L, 1)));
        FakeTrack overworld = new FakeTrack(List.of(frame(20L, 2)));
        FakeTrack nether = new FakeTrack(List.of(frame(30L, 3)));
        SceneTracks scene = scene(global, Map.of("minecraft:overworld", overworld, "minecraft:the_nether", nether),
                new FakeBridge());

        assertEquals(List.of(1), sequences(scene.timeline()));
        scene.view("minecraft:overworld");
        assertEquals(List.of(1, 2), sequences(scene.timeline()));
        scene.view("minecraft:the_nether");
        assertEquals(List.of(1, 3), sequences(scene.timeline()));
    }

    /** A client needs the chunks before what is in them. */
    @Test
    void theTerrainOfTheViewedWorldComesFirst() {
        FakeTrack global = new FakeTrack(List.of());
        FakeTrack scene = new FakeTrack(List.of());
        FakeTrack terrain = new FakeTrack(List.of());
        global.state = List.of(RawPacketFrame.untimed(1, PacketPayload.copyOf(new byte[0])));
        scene.state = List.of(RawPacketFrame.untimed(2, PacketPayload.copyOf(new byte[0])));
        terrain.state = List.of(RawPacketFrame.untimed(3, PacketPayload.copyOf(new byte[0])));
        SceneTracks tracks = new SceneTracks(
                global,
                Map.of("minecraft:overworld", new SceneTracks.World(scene, Optional.of(terrain))),
                START, 100L, new FakeBridge());

        tracks.view("minecraft:overworld");

        assertEquals(List.of(3, 1, 2), tracks.timeline().checkpointFrames(new BarrierTimeline.Barrier(0, 0L))
                .toCompletableFuture().join().stream().map(RawPacketFrame::packetId).toList());
    }

    /** The terrain is most of a replay; where somebody is does not need it. */
    @Test
    void looksForPlayersOfAnotherWorldWithoutItsTerrain() {
        FakeTrack scene = new FakeTrack(List.of(frame(20L, 2)));
        FakeTrack terrain = new FakeTrack(List.of(frame(30L, 3)));
        FakeBridge bridge = new FakeBridge();
        SceneTracks tracks = new SceneTracks(
                new FakeTrack(List.of()),
                Map.of("minecraft:the_nether", new SceneTracks.World(scene, Optional.of(terrain))),
                START, 100L, bridge);

        tracks.players(Duration.ofNanos(50L), List.of(), Optional.empty()).toCompletableFuture().join();
        tracks.firstAnchors().toCompletableFuture().join();

        assertEquals(0, terrain.reads);
        assertTrue(scene.reads > 0);
    }

    @Test
    void readsPlayersOfOtherWorldsFromTheirTracksOnly() {
        FakeTrack global = new FakeTrack(List.of());
        FakeTrack overworld = new FakeTrack(List.of(frame(20L, 2)));
        FakeTrack nether = new FakeTrack(List.of(frame(30L, 3)));
        Map<String, FakeTrack> worlds = new LinkedHashMap<>();
        worlds.put("minecraft:overworld", overworld);
        worlds.put("minecraft:the_nether", nether);
        FakeBridge bridge = new FakeBridge();
        bridge.played = List.of(
                new RecordedPlayer(ALEX, "Alex", Optional.of(location("minecraft:overworld"))),
                new RecordedPlayer(STEVE, "Steve", Optional.empty()));
        bridge.found = List.of(new RecordedPlayer(STEVE, STEVE.toString(), Optional.of(location("minecraft:the_nether"))));
        SceneTracks scene = scene(global, worlds, bridge);
        scene.view("minecraft:overworld");

        List<RecordedPlayer> players = scene
                .players(Duration.ofNanos(40L), bridge.played, Optional.of("minecraft:overworld"))
                .toCompletableFuture().join();

        assertEquals(List.of(List.of(3)), bridge.scanned);
        assertNull(overworld.requestedAfter);
        assertEquals(new BarrierTimeline.Barrier(0, 0L), nether.requestedAfter);
        assertEquals(List.of("Alex", "Steve"), players.stream().map(RecordedPlayer::name).toList());
        assertEquals(Key.key("minecraft:the_nether"), players.get(1).location().orElseThrow().world());
    }

    @Test
    void aPlayedLocationWinsOverOneReadFromAnotherWorld() {
        RecordedPlayer played = new RecordedPlayer(ALEX, "Alex", Optional.of(location("minecraft:overworld")));
        RecordedPlayer found = new RecordedPlayer(ALEX, ALEX.toString(), Optional.of(location("minecraft:the_nether")));
        RecordedPlayer unknown = new RecordedPlayer(STEVE, STEVE.toString(), Optional.empty());

        List<RecordedPlayer> merged = SceneTracks.merge(List.of(played), List.of(List.of(found, unknown)));

        assertEquals(List.of(played), merged);
        assertTrue(merged.getFirst().inScene());
    }

    /** A recording that follows players starts without a world when none of them is online. */
    @Test
    void aViewerStartsWhereTheReplayFirstShowsSomebody() {
        BarrierTimeline barriers = BarrierTimeline.ofTimes(List.of(0L, 50L, 80L));
        FakeTrack nether = new FakeTrack(List.of(frame(60L, 2), frame(70L, 3)));
        FakeTrack end = new FakeTrack(List.of(frame(90L, 4)));
        FakeBridge bridge = new FakeBridge();
        bridge.anchored = frame -> frame.sequence() >= 3;
        SceneTracks scene = new SceneTracks(
                new FakeTrack(List.of()),
                Map.of("minecraft:the_nether", new SceneTracks.World(nether, Optional.empty()),
                        "minecraft:the_end", new SceneTracks.World(end, Optional.empty())),
                barriers, 100L, bridge);

        List<ObserverAnchor> anchors = scene.firstAnchors().toCompletableFuture().join();

        assertEquals(List.of(3.0), anchors.stream().map(ObserverAnchor::x).toList(),
                "the first moment that shows somebody, and nothing after it");
    }

    @Test
    void aReplayThatNeverShowsAnybodyHasNoPlaceForAViewer() {
        SceneTracks scene = scene(new FakeTrack(List.of()),
                Map.of("minecraft:overworld", new FakeTrack(List.of(frame(20L, 2)))), new FakeBridge());

        assertEquals(List.of(), scene.firstAnchors().toCompletableFuture().join());
    }

    private static SceneTracks scene(FakeTrack global, Map<String, FakeTrack> worlds, FakeBridge bridge) {
        Map<String, SceneTracks.World> tracks = new LinkedHashMap<>();
        worlds.forEach((world, track) -> tracks.put(world, new SceneTracks.World(track, Optional.empty())));
        return new SceneTracks(global, tracks, START, 100L, bridge);
    }

    private static List<Integer> sequences(MergedTrackData data) {
        return data.framesBetween(Duration.ZERO, Duration.ofNanos(100L)).toCompletableFuture().join()
                .stream().map(RawPacketFrame::sequence).toList();
    }

    private static RecordedPlayer.Location location(String world) {
        return new RecordedPlayer.Location(Key.key(world), 1.0, 64.0, 2.0, 0.0F, 0.0F);
    }

    private static RawPacketFrame frame(long elapsedNanos, int sequence) {
        return new RawPacketFrame(elapsedNanos, elapsedNanos / 10L, sequence, 1, PacketPayload.copyOf(new byte[0]));
    }

    private static final class FakeBridge implements SceneQueries {
        private List<RecordedPlayer> played = List.of();
        private List<RecordedPlayer> found = List.of();
        private final List<List<Integer>> scanned = new ArrayList<>();
        private Predicate<RawPacketFrame> anchored = frame -> false;

        @Override
        public List<ObserverAnchor> observerAnchors(String world, List<RawPacketFrame> frames) {
            return frames.stream()
                    .filter(anchored)
                    .map(frame -> new ObserverAnchor(
                            ObserverAnchor.Kind.PLAYER, world, frame.sequence(), 64.0, 0.0, 0.0F, 0.0F))
                    .toList();
        }

        @Override
        public dev.voldechse.replayframework.adapter.playback.ShownScene shown() {
            return dev.voldechse.replayframework.adapter.playback.ShownScene.EMPTY;
        }

        @Override
        public List<RecordedPlayer> players(String world, List<RawPacketFrame> frames) {
            scanned.add(frames.stream().map(RawPacketFrame::sequence).toList());
            return found;
        }
    }

    private static final class FakeTrack implements MergedTrackData.TrackData {
        @Override
        public void close() {
        }

        private final List<RawPacketFrame> frames;
        private BarrierTimeline.Barrier requestedAfter;
        private List<RawPacketFrame> state = List.of();
        private int reads;

        private FakeTrack(List<RawPacketFrame> frames) {
            this.frames = frames;
        }

        @Override
        public CompletionStage<PlaybackTimeline.BufferProgress> ensureAvailable(
                Duration position, PlaybackSpeed speed, PrefetchPlanner.Direction direction) {
            return CompletableFuture.completedFuture(
                    new PlaybackTimeline.BufferProgress(Duration.ZERO, Duration.ZERO, true));
        }

        @Override
        public CompletionStage<ReplayCheckpoint> checkpoint(BarrierTimeline.Barrier barrier) {
            reads++;
            return CompletableFuture.completedFuture(
                    new ReplayCheckpoint(barrier.ordinal(), StatePart.single(state), List.of()));
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesBetween(Duration startInclusive, Duration endInclusive) {
            return CompletableFuture.completedFuture(frames);
        }

        @Override
        public CompletionStage<List<RawPacketFrame>> framesAfter(BarrierTimeline.Barrier barrier, Duration endExclusive) {
            requestedAfter = barrier;
            return CompletableFuture.completedFuture(frames.stream()
                    .filter(frame -> frame.elapsedNanos() >= barrier.elapsedNanos()
                            && frame.elapsedNanos() < endExclusive.toNanos())
                    .toList());
        }

        @Override
        public PlaybackTimeline.BufferProgress progress(Duration position) {
            return new PlaybackTimeline.BufferProgress(Duration.ZERO, Duration.ZERO, true);
        }
    }
}
