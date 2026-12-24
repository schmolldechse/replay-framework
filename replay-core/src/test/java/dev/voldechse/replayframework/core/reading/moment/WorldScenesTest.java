package dev.voldechse.replayframework.core.reading.moment;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.adapter.content.RecordedScene;
import dev.voldechse.replayframework.adapter.content.StubRecordedContent;
import dev.voldechse.replayframework.adapter.replay.StubReplayPackets;
import dev.voldechse.replayframework.api.replay.content.RecordedPlayer;
import dev.voldechse.replayframework.core.reading.track.PositionReaders;
import dev.voldechse.replayframework.core.reading.track.TestTrack;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.TerrainTrack;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class WorldScenesTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final BarrierTimeline START = BarrierTimeline.ofTimes(List.of(0L));
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    private final Map<TrackSpec, TestTrack> tracks = new LinkedHashMap<>();
    /** The sequences of the frames each world's scene was made of. The global track's first. */
    private final Map<String, List<Integer>> read = new TreeMap<>();
    /** Who is in a world. */
    private final Map<String, UUID> there = new LinkedHashMap<>();

    @Test
    void locatesEveryPlayerInTheWorldItIsIn() throws IOException {
        TestTrack global = track(new GlobalTrack(new TrackId(0)), frame(10L, 1));
        TestTrack overworld = track(world(1, OVERWORLD), frame(20L, 2));
        TestTrack nether = track(world(2, NETHER), frame(30L, 3), frame(60L, 4));
        there.put(NETHER, STEVE);
        WorldScenes scenes = scenes();

        List<RecordedPlayer> players = scenes.players(Duration.ofNanos(40L));
        scenes.players(Duration.ofNanos(41L));

        assertEquals(List.of("Alex", "Steve"), players.stream().map(RecordedPlayer::name).toList());
        assertEquals(Optional.empty(), players.get(0).location());
        assertEquals(Key.key(NETHER), players.get(1).location().orElseThrow().world());
        assertEquals(Map.of(OVERWORLD, List.of(1, 2), NETHER, List.of(1, 3)), read, "nothing after the position");
        for (TestTrack track : List.of(global, overworld, nether)) {
            assertEquals(1, track.segmentReads.get(), "a segment is read once for moments close by");
        }
    }

    @Test
    void readsNoChunksAndOnlyTheWorldThatIsAskedFor() throws IOException {
        track(new GlobalTrack(new TrackId(0)));
        TestTrack overworld = track(world(1, OVERWORLD), frame(20L, 2));
        track(world(2, NETHER), frame(20L, 3));
        TestTrack terrain = track(new TerrainTrack(new TrackId(3), OVERWORLD), frame(20L, 4));
        WorldScenes scenes = scenes();

        scenes.entities(NETHER, Duration.ofNanos(40L));

        assertEquals(Map.of(NETHER, List.of(3)), read);
        assertEquals(0, overworld.checkpointReads.get() + overworld.segmentReads.get());
        assertEquals(0, terrain.checkpointReads.get() + terrain.segmentReads.get());
        assertEquals(List.of(), scenes.entities("minecraft:the_end", Duration.ofNanos(40L)));
    }

    /** A recording that follows players has no world as long as nobody is online. */
    @Test
    void namesThePlayersOfAReplayWithoutAWorld() throws IOException {
        track(new GlobalTrack(new TrackId(0)), frame(10L, 1));

        List<RecordedPlayer> players = scenes().players(Duration.ofNanos(40L));

        assertEquals(List.of("Alex", "Steve"), players.stream().map(RecordedPlayer::name).toList());
    }

    private WorldScenes scenes() {
        List<TrackSpec> specs = List.copyOf(tracks.keySet());
        ReplayManifest manifest = ReplayManifest.of(
                new UUID(0L, 1L).toString(), "paper-26.3", 777, StubReplayPackets.NO_NUMBERS, 1, 100L, START, specs,
                specs.stream().map(spec -> new ReplayManifest.ArtifactFile(
                        ReplayManifest.ArtifactType.INDEX, spec.directory() + "/index.bin", 1L, "0".repeat(64))).toList());
        return new WorldScenes(manifest, new Content(), new PositionReaders(manifest, tracks::get));
    }

    private TestTrack track(TrackSpec spec, RawPacketFrame... frames) {
        TestTrack track = TestTrack.of(spec, START, Map.of(), List.of(frames));
        tracks.put(spec, track);
        return track;
    }

    private static WorldTrack world(int id, String world) {
        return new WorldTrack(new TrackId(id), world, new WorldDimension("minecraft:overworld", -64, 384));
    }

    private static RawPacketFrame frame(long elapsedNanos, int sequence) {
        return new RawPacketFrame(elapsedNanos, 0L, sequence, 1, PacketPayload.copyOf(new byte[0]));
    }

    /** Knows Alex and Steve everywhere, and who of them is in a world. */
    private final class Content extends StubRecordedContent {
        @Override
        public RecordedScene scene(String world, List<RawPacketFrame> global, List<RawPacketFrame> frames) {
            List<Integer> sequences = new ArrayList<>();
            global.forEach(frame -> sequences.add(frame.sequence()));
            frames.forEach(frame -> sequences.add(frame.sequence()));
            synchronized (read) {
                read.put(world, sequences);
            }
            return new RecordedScene(List.of(player(world, STEVE, "Steve"), player(world, ALEX, "Alex")), List.of());
        }

        private RecordedPlayer player(String world, UUID id, String name) {
            return new RecordedPlayer(id, name, id.equals(there.get(world))
                    ? Optional.of(new RecordedPlayer.Location(Key.key(world), 1.0, 64.0, 2.0, 0.0F, 0.0F))
                    : Optional.empty());
        }
    }
}
