package dev.voldechse.replayframework.core.reading.moment;

import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.adapter.content.RecordedScene;
import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.RecordedPlayer;
import dev.voldechse.replayframework.core.async.Parallel;
import dev.voldechse.replayframework.core.reading.track.PositionReaders;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Who and what is in the recorded worlds at a position, read from the global
 * track and the track of each world. Chunks are not needed for that and are
 * never read.
 */
public final class WorldScenes {

    /** Stands for no world when a replay has none and only the names of its players are known. */
    private static final String NOWHERE = "replay:nowhere";

    private final TrackSpec global;
    private final Map<String, TrackSpec> worlds = new LinkedHashMap<>();
    private final RecordedContent content;
    private final PositionReaders positions;

    /**
     * @param manifest the replay
     * @param content understands its frames
     * @param positions reads its tracks
     */
    public WorldScenes(ReplayManifest manifest, RecordedContent content, PositionReaders positions) {
        this.content = Objects.requireNonNull(content, "content");
        this.positions = Objects.requireNonNull(positions, "positions");
        TrackSpec found = null;
        for (TrackSpec track : manifest.tracks()) {
            if (track instanceof WorldTrack world) {
                worlds.put(world.world(), world);
            } else if (track instanceof GlobalTrack) {
                found = track;
            }
        }
        this.global = Objects.requireNonNull(found, "a replay has a global track");
    }

    /** Every entity of a world; none when the replay does not have the world. */
    public List<RecordedEntity> entities(String world, Duration position) throws IOException {
        TrackSpec track = worlds.get(Objects.requireNonNull(world, "world"));
        return track == null
                ? List.of()
                : content.scene(world, frames(global, position), frames(track, position)).entities();
    }

    /**
     * Every player the replay knows, sorted by name, with its location in the
     * world it is in. The scene of each world names all of them and locates
     * those who are there.
     */
    public List<RecordedPlayer> players(Duration position) throws IOException {
        List<RawPacketFrame> names = frames(global, position);
        List<RecordedScene> scenes = worlds.isEmpty()
                ? List.of(content.scene(NOWHERE, names, List.of()))
                : Parallel.map(List.copyOf(worlds.entrySet()), worlds.size(), world ->
                        content.scene(world.getKey(), names, frames(world.getValue(), position)));
        Map<UUID, RecordedPlayer> players = new LinkedHashMap<>();
        for (RecordedScene scene : scenes) {
            scene.players().forEach(player -> players.merge(
                    player.id(), player, (known, other) -> known.inScene() ? known : other));
        }
        List<RecordedPlayer> sorted = new ArrayList<>(players.values());
        sorted.sort(Comparator.comparing(RecordedPlayer::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(sorted);
    }

    private List<RawPacketFrame> frames(TrackSpec track, Duration position) throws IOException {
        return positions.of(track).at(position.toNanos(), 0L).frames();
    }
}
