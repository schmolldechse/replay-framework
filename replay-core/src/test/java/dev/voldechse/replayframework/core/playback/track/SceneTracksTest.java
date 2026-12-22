package dev.voldechse.replayframework.core.playback.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.playback.scene.ObserverAnchor;
import dev.voldechse.replayframework.adapter.playback.scene.SceneQueries;
import dev.voldechse.replayframework.adapter.playback.scene.ShownScene;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.core.playback.buffer.BufferWindow;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackData;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.TerrainTrack;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Predicate;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class SceneTracksTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final BarrierTimeline START = BarrierTimeline.ofTimes(List.of(0L));
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    private final Map<TrackReader, FakePlayed> played = new HashMap<>();

    /** A client needs the chunks before what is in them. */
    @Test
    void playsTheTerrainOfTheViewedWorldThenTheGlobalTrackThenTheWorld() {
        TestTrack global = track(0, List.of());
        TestTrack scene = track(1, List.of());
        TestTrack terrain = track(2, List.of());
        SceneTracks tracks = scene(global, Map.of(OVERWORLD, new SceneTracks.World(scene, Optional.of(terrain))),
                START, new FakeBridge());

        tracks.view(OVERWORLD);
        tracks.played().move(5L, PlaybackSpeed.NORMAL);

        assertEquals(List.of(terrain, global, scene), FakePlayed.moved);
    }

    @Test
    void anotherWorldReplacesTheTracksOfTheOldOneAndKeepsTheGlobalTrack() {
        TestTrack global = track(0, List.of());
        TestTrack overworld = track(1, List.of());
        TestTrack nether = track(2, List.of());
        SceneTracks tracks = scene(global, worlds(OVERWORLD, overworld, NETHER, nether), START, new FakeBridge());
        tracks.view(OVERWORLD);
        FakePlayed playedGlobal = played.get(global);

        tracks.view(NETHER);

        assertSame(playedGlobal, played.get(global));
        assertFalse(playedGlobal.closed);
        assertTrue(played.get(overworld).closed);
        assertFalse(played.get(nether).closed);
        tracks.played().close();
        assertTrue(playedGlobal.closed);
        assertTrue(played.get(nether).closed);
    }

    /** The terrain is most of a replay; where somebody is does not need it. */
    @Test
    void looksForPlayersOfAnotherWorldWithoutItsTerrain() throws IOException {
        TestTrack scene = track(1, List.of(frame(20L, 2)));
        TestTrack terrain = track(2, List.of(frame(30L, 3)));
        SceneTracks tracks = scene(track(0, List.of()),
                Map.of(NETHER, new SceneTracks.World(scene, Optional.of(terrain))), START, new FakeBridge());

        tracks.players(Duration.ofNanos(50L), List.of(), Optional.empty());
        tracks.firstAnchors();

        assertEquals(0, terrain.checkpointReads.get() + terrain.segmentReads.get());
        assertTrue(scene.segmentReads.get() > 0);
    }

    @Test
    void readsPlayersOfOtherWorldsFromTheirTracksOnly() throws IOException {
        TestTrack overworld = track(1, List.of(frame(20L, 2)));
        TestTrack nether = track(2, List.of(frame(30L, 3), frame(60L, 4)));
        FakeBridge bridge = new FakeBridge();
        List<RecordedPlayer> shown = List.of(
                new RecordedPlayer(ALEX, "Alex", Optional.of(location(OVERWORLD))),
                new RecordedPlayer(STEVE, "Steve", Optional.empty()));
        bridge.found = List.of(new RecordedPlayer(STEVE, STEVE.toString(), Optional.of(location(NETHER))));
        SceneTracks scene = scene(track(0, List.of()), worlds(OVERWORLD, overworld, NETHER, nether), START, bridge);

        List<RecordedPlayer> players = scene.players(Duration.ofNanos(40L), shown, Optional.of(OVERWORLD));
        scene.players(Duration.ofNanos(41L), shown, Optional.of(OVERWORLD));

        assertEquals(List.of(List.of(3), List.of(3)), bridge.scanned, "nothing after the position");
        assertEquals(0, overworld.segmentReads.get());
        assertEquals(1, nether.segmentReads.get(), "a segment is read once for moments close by");
        assertEquals(List.of("Alex", "Steve"), players.stream().map(RecordedPlayer::name).toList());
        assertEquals(Key.key(NETHER), players.get(1).location().orElseThrow().world());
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
    void aViewerStartsWhereTheReplayFirstShowsSomebody() throws IOException {
        BarrierTimeline barriers = BarrierTimeline.ofTimes(List.of(0L, 50L, 80L));
        TestTrack nether = TestTrack.of(spec(1), barriers, Map.of(), List.of(frame(60L, 2), frame(70L, 3)));
        TestTrack end = TestTrack.of(spec(2), barriers, Map.of(), List.of(frame(90L, 4)));
        FakeBridge bridge = new FakeBridge();
        bridge.anchored = frame -> frame.sequence() >= 3;

        List<ObserverAnchor> anchors = scene(
                TestTrack.of(new GlobalTrack(new TrackId(0)), barriers, Map.of(), List.of()),
                worlds(NETHER, nether, "minecraft:the_end", end), barriers, bridge).firstAnchors();

        assertEquals(List.of(3.0), anchors.stream().map(ObserverAnchor::x).toList(),
                "the first moment that shows somebody, and nothing after it");
    }

    @Test
    void aReplayThatNeverShowsAnybodyHasNoPlaceForAViewer() throws IOException {
        SceneTracks scene = scene(track(0, List.of()),
                Map.of(OVERWORLD, new SceneTracks.World(track(1, List.of(frame(20L, 2))), Optional.empty())),
                START, new FakeBridge());

        assertEquals(List.of(), scene.firstAnchors());
    }

    private SceneTracks scene(
            TrackReader global, Map<String, SceneTracks.World> worlds, BarrierTimeline barriers, FakeBridge bridge) {
        FakePlayed.moved.clear();
        return new SceneTracks(global, worlds, barriers, 100L, bridge, reader -> {
            FakePlayed track = new FakePlayed(reader);
            played.put(reader, track);
            return track;
        });
    }

    private static Map<String, SceneTracks.World> worlds(
            String first, TrackReader firstTrack, String second, TrackReader secondTrack) {
        Map<String, SceneTracks.World> worlds = new LinkedHashMap<>();
        worlds.put(first, new SceneTracks.World(firstTrack, Optional.empty()));
        worlds.put(second, new SceneTracks.World(secondTrack, Optional.empty()));
        return worlds;
    }

    private static TestTrack track(int id, List<RawPacketFrame> frames) {
        return TestTrack.of(id == 0 ? new GlobalTrack(new TrackId(0)) : spec(id), START, Map.of(), frames);
    }

    private static TrackSpec spec(int id) {
        return new TerrainTrack(new TrackId(id), "minecraft:world_" + id);
    }

    private static RecordedPlayer.Location location(String world) {
        return new RecordedPlayer.Location(Key.key(world), 1.0, 64.0, 2.0, 0.0F, 0.0F);
    }

    private static RawPacketFrame frame(long elapsedNanos, int sequence) {
        return new RawPacketFrame(elapsedNanos, elapsedNanos / 10L, sequence, 1, PacketPayload.copyOf(new byte[0]));
    }

    private static final class FakeBridge implements SceneQueries {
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
        public ShownScene shown() {
            return ShownScene.EMPTY;
        }

        @Override
        public List<RecordedPlayer> players(String world, List<RawPacketFrame> frames) {
            scanned.add(frames.stream().map(RawPacketFrame::sequence).toList());
            return found;
        }
    }

    /** A played track that writes down when it is moved and closed. */
    private static final class FakePlayed implements PlayedTracks.Track {
        private static final List<TrackReader> moved = new ArrayList<>();
        private final TrackReader reader;
        private boolean closed;

        private FakePlayed(TrackReader reader) {
            this.reader = reader;
        }

        @Override
        public void move(long positionNanos, PlaybackSpeed speed) {
            moved.add(reader);
        }

        @Override
        public boolean holds(long startNanos, long endNanos) {
            return true;
        }

        @Override
        public List<RawPacketFrame> framesBetween(long startNanos, long endNanos) {
            return List.of();
        }

        @Override
        public BufferWindow window(long positionNanos) {
            return new BufferWindow(0L, 100L);
        }

        @Override
        public Callable<PlayedTracks.Restored> restore(BarrierTimeline.Barrier barrier, long endNanos) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Callable<PlaybackData.Excerpt> read(long startNanos, long endNanos) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() {
            closed = true;
        }
    }
}
