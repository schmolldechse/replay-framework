package dev.voldechse.replayframework.core.playback.track;

import dev.voldechse.replayframework.adapter.playback.scene.ObserverAnchor;
import dev.voldechse.replayframework.adapter.playback.scene.SceneQueries;
import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.core.async.Parallel;
import dev.voldechse.replayframework.core.playback.buffer.SegmentFrames;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache.SegmentRef;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackData;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * The scene tracks of one playback: the global track and, per recorded world,
 * its terrain and everything else in it.
 *
 * <p>Only the global track and the tracks of the world the viewer watches are
 * played. The tracks of other worlds are read when asked for, such as for the
 * location of players in other worlds, which needs no terrain.</p>
 */
public final class SceneTracks {

    private final TrackReader global;
    private final Map<String, World> worlds;
    private final BarrierTimeline barriers;
    private final long durationNanos;
    private final SceneQueries queries;
    private final Function<TrackReader, PlayedTracks.Track> player;
    private final PlayedTracks played = new PlayedTracks();
    private final Map<String, PositionReader> positions = new HashMap<>();
    /** The global track as it is played; it stays when the world changes. */
    private PlayedTracks.Track playedGlobal;

    /**
     * @param global the global track
     * @param worlds the tracks of each recorded world by its key
     * @param barriers the barriers of the replay
     * @param durationNanos the duration of the replay
     * @param queries finds players and places for viewers in frames
     * @param player makes a track one that is played
     */
    public SceneTracks(
            TrackReader global,
            Map<String, World> worlds,
            BarrierTimeline barriers,
            long durationNanos,
            SceneQueries queries,
            Function<TrackReader, PlayedTracks.Track> player) {
        this.global = Objects.requireNonNull(global, "global");
        this.worlds = Collections.unmodifiableMap(new LinkedHashMap<>(worlds));
        this.barriers = Objects.requireNonNull(barriers, "barriers");
        this.durationNanos = durationNanos;
        this.queries = Objects.requireNonNull(queries, "queries");
        this.player = Objects.requireNonNull(player, "player");
        this.worlds.forEach((world, tracks) ->
                positions.put(world, new PositionReader(tracks.scene(), barriers, durationNanos)));
    }

    /**
     * The tracks of one recorded world.
     *
     * @param scene what is in the world; it alone says where players and entities are
     * @param terrain the chunks; empty when none was recorded
     */
    public record World(TrackReader scene, Optional<TrackReader> terrain) {
        public World {
            Objects.requireNonNull(scene, "scene");
            Objects.requireNonNull(terrain, "terrain");
        }
    }

    /** What the playback plays: the global track and the tracks of the viewed world. */
    public PlaybackData played() {
        return played;
    }

    /**
     * Plays a world from now on; the scene has to be built anew afterwards.
     * Belongs to the thread of the playback, once there is one.
     */
    public void view(String world) {
        if (playedGlobal == null) {
            playedGlobal = player.apply(global);
        }
        List<PlayedTracks.Track> tracks = new ArrayList<>();
        World viewed = worlds.get(Objects.requireNonNull(world, "world"));
        if (viewed != null) {
            // A client needs the chunks before what is in them.
            viewed.terrain().ifPresent(terrain -> tracks.add(player.apply(terrain)));
        }
        tracks.add(playedGlobal);
        if (viewed != null) {
            tracks.add(player.apply(viewed.scene()));
        }
        played.play(tracks);
    }

    /**
     * Where a viewer can first be placed so that it sees something. A
     * recording that follows players shows no world until the first of them is
     * there, so the start of a replay need not have any such place. Blocks.
     *
     * @return the anchors of the earliest moment that has any, players first;
     *         empty when the replay never shows a player or a living entity
     */
    public List<ObserverAnchor> firstAnchors() throws IOException {
        for (BarrierTimeline.Barrier barrier : barriers.barriers()) {
            int next = barrier.ordinal() + 1;
            long endNanos = next < barriers.size() ? barriers.elapsedNanos(next) : durationNanos + 1L;
            List<ObserverAnchor> anchors = anchors(track -> track.checkpoint(barrier).frames());
            if (anchors.isEmpty()) {
                anchors = anchors(track -> track.framesAfter(barrier, endNanos, segments -> {
                    List<SegmentFrames> read = new ArrayList<>();
                    for (SegmentRef segment : segments) {
                        read.add(track.read(segment).frames());
                    }
                    return read;
                }));
            }
            if (!anchors.isEmpty()) {
                return anchors;
            }
        }
        return List.of();
    }

    /** The anchors in some frames of every world, players first. */
    private List<ObserverAnchor> anchors(Parallel.Work<TrackReader, List<RawPacketFrame>> frames) throws IOException {
        return Parallel.map(List.copyOf(worlds.entrySet()), Math.max(1, worlds.size()), world ->
                        queries.observerAnchors(world.getKey(), frames.apply(world.getValue().scene())))
                .stream()
                .flatMap(List::stream)
                .sorted(Comparator.comparing(ObserverAnchor::kind))
                .toList();
    }

    /**
     * Every player at a position: names and the viewed world's players from
     * the scene that was shown, the players of the other worlds read from
     * their tracks. Blocks.
     *
     * @param position the position the scene shows
     * @param shown the players the scene shows
     * @param viewedWorld the world the scene shows
     */
    public List<RecordedPlayer> players(
            Duration position, List<RecordedPlayer> shown, Optional<String> viewedWorld) throws IOException {
        List<String> others = worlds.keySet().stream()
                .filter(world -> !viewedWorld.equals(Optional.of(world)))
                .toList();
        return merge(shown, Parallel.map(others, Math.max(1, others.size()), world ->
                queries.players(world, positions.get(world).at(position.toNanos(), 0L).frames())));
    }

    /** Played players keep their names; a location read from another world fills in where none is known. */
    static List<RecordedPlayer> merge(List<RecordedPlayer> played, List<List<RecordedPlayer>> others) {
        Map<UUID, RecordedPlayer> players = new LinkedHashMap<>();
        played.forEach(player -> players.put(player.id(), player));
        for (List<RecordedPlayer> world : others) {
            for (RecordedPlayer found : world) {
                if (found.location().isEmpty()) {
                    continue;
                }
                RecordedPlayer known = players.get(found.id());
                if (known == null) {
                    players.put(found.id(), found);
                } else if (known.location().isEmpty()) {
                    players.put(found.id(), new RecordedPlayer(known.id(), known.name(), found.location()));
                }
            }
        }
        List<RecordedPlayer> result = new ArrayList<>(players.values());
        result.sort(Comparator.comparing(RecordedPlayer::name, String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(result);
    }
}
