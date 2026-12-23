package dev.voldechse.replayframework.core.playback.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.content.ObserverAnchor;
import dev.voldechse.replayframework.adapter.content.StubRecordedContent;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.buffer.BufferWindow;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackData;
import dev.voldechse.replayframework.core.reading.track.TestTrack;
import dev.voldechse.replayframework.core.reading.track.TrackReader;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.TerrainTrack;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class SceneTracksTest {
    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final BarrierTimeline START = BarrierTimeline.ofTimes(List.of(0L));

    private final Map<TrackReader, FakePlayed> played = new HashMap<>();

    /** A client needs the chunks before what is in them. */
    @Test
    void playsTheTerrainOfTheViewedWorldThenTheGlobalTrackThenTheWorld() {
        TestTrack global = track(0, List.of());
        TestTrack scene = track(1, List.of());
        TestTrack terrain = track(2, List.of());
        SceneTracks tracks = scene(global, Map.of(OVERWORLD, new SceneTracks.World(scene, Optional.of(terrain))),
                START, new Anchors());

        tracks.view(OVERWORLD);
        tracks.played().move(5L, PlaybackSpeed.NORMAL);

        assertEquals(List.of(terrain, global, scene), FakePlayed.moved);
    }

    @Test
    void anotherWorldReplacesTheTracksOfTheOldOneAndKeepsTheGlobalTrack() {
        TestTrack global = track(0, List.of());
        TestTrack overworld = track(1, List.of());
        TestTrack nether = track(2, List.of());
        SceneTracks tracks = scene(global, worlds(OVERWORLD, overworld, NETHER, nether), START, new Anchors());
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

    /** The terrain is most of a replay; a place for a viewer is found without it. */
    @Test
    void looksForAPlaceForTheViewerWithoutTheTerrain() throws IOException {
        TestTrack scene = track(1, List.of(frame(20L, 2)));
        TestTrack terrain = track(2, List.of(frame(30L, 3)));
        SceneTracks tracks = scene(track(0, List.of()),
                Map.of(NETHER, new SceneTracks.World(scene, Optional.of(terrain))), START, new Anchors());

        tracks.firstAnchors();

        assertEquals(0, terrain.checkpointReads.get() + terrain.segmentReads.get());
        assertTrue(scene.segmentReads.get() > 0);
    }

    /** A recording that follows players starts without a world when none of them is online. */
    @Test
    void aViewerStartsWhereTheReplayFirstShowsSomebody() throws IOException {
        BarrierTimeline barriers = BarrierTimeline.ofTimes(List.of(0L, 50L, 80L));
        TestTrack nether = TestTrack.of(spec(1), barriers, Map.of(), List.of(frame(60L, 2), frame(70L, 3)));
        TestTrack end = TestTrack.of(spec(2), barriers, Map.of(), List.of(frame(90L, 4)));
        Anchors content = new Anchors();
        content.anchored = frame -> frame.sequence() >= 3;

        List<ObserverAnchor> anchors = scene(
                TestTrack.of(new GlobalTrack(new TrackId(0)), barriers, Map.of(), List.of()),
                worlds(NETHER, nether, "minecraft:the_end", end), barriers, content).firstAnchors();

        assertEquals(List.of(3.0), anchors.stream().map(ObserverAnchor::x).toList(),
                "the first moment that shows somebody, and nothing after it");
    }

    @Test
    void aReplayThatNeverShowsAnybodyHasNoPlaceForAViewer() throws IOException {
        SceneTracks scene = scene(track(0, List.of()),
                Map.of(OVERWORLD, new SceneTracks.World(track(1, List.of(frame(20L, 2))), Optional.empty())),
                START, new Anchors());

        assertEquals(List.of(), scene.firstAnchors());
    }

    private SceneTracks scene(
            TrackReader global, Map<String, SceneTracks.World> worlds, BarrierTimeline barriers, Anchors content) {
        FakePlayed.moved.clear();
        return new SceneTracks(global, worlds, barriers, 100L, content, reader -> {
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

    private static RawPacketFrame frame(long elapsedNanos, int sequence) {
        return new RawPacketFrame(elapsedNanos, elapsedNanos / 10L, sequence, 1, PacketPayload.copyOf(new byte[0]));
    }

    /** Finds a place for a viewer at the frames a test names. */
    private static final class Anchors extends StubRecordedContent {
        private Predicate<RawPacketFrame> anchored = frame -> false;

        @Override
        public List<ObserverAnchor> observerAnchors(String world, List<RawPacketFrame> frames) {
            return frames.stream()
                    .filter(anchored)
                    .map(frame -> new ObserverAnchor(
                            ObserverAnchor.Kind.PLAYER, world, frame.sequence(), 64.0, 0.0, 0.0F, 0.0F))
                    .toList();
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
