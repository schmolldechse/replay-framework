package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.ObserverAnchor;
import dev.voldechse.replayframework.adapter.playback.SceneQueries;

import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * The scene tracks of one playback: the global track and one track per
 * recorded world.
 *
 * <p>The timeline reads only the global track and the track of the world the
 * viewer watches. A world change replaces the world track; the other world
 * tracks stay open but are only read when asked for, such as for the
 * location of players in other worlds. A track reads segments only when its
 * frames are requested.</p>
 */
final class SceneTracks implements AutoCloseable {

    private final MergedTrackData.Track global;
    private final Map<String, MergedTrackData.Track> worlds;
    private final BarrierTimeline barriers;
    private final long durationNanos;
    private final SceneQueries bridge;
    private final MergedTrackData timeline;

    /**
     * @param global the global track
     * @param worlds the world tracks by world key
     * @param reference the global track's index, used when no barrier timeline is available
     * @param durationNanos the replay duration
     * @param bridge locates players in frames of other worlds
     */
    SceneTracks(
            MergedTrackData.Track global,
            Map<String, MergedTrackData.Track> worlds,
            ReplayIndex reference,
            long durationNanos,
            SceneQueries bridge) {
        this(global, worlds, BarrierTimeline.from(reference), durationNanos, bridge);
    }

    /**
     * @param global the global track
     * @param worlds the world tracks by world key
     * @param barriers the shared barrier timeline
     * @param durationNanos the replay duration
     * @param bridge locates players in frames of other worlds
     */
    SceneTracks(
            MergedTrackData.Track global,
            Map<String, MergedTrackData.Track> worlds,
            BarrierTimeline barriers,
            long durationNanos,
            SceneQueries bridge) {
        this.global = Objects.requireNonNull(global, "global");
        this.worlds = Map.copyOf(Objects.requireNonNull(worlds, "worlds"));
        this.barriers = Objects.requireNonNull(barriers, "barriers");
        this.durationNanos = durationNanos;
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.timeline = new MergedTrackData(List.of(global));
    }

    /** The data the timeline plays: the global track and the viewed world's track. */
    MergedTrackData timeline() {
        return timeline;
    }

    /**
     * Where a viewer can first be placed so that it sees something. A
     * recording that follows players shows no world until the first of them is
     * there, so the start of a replay need not have any such place.
     *
     * @return the anchors of the earliest moment that has any; empty when the
     *         replay never shows a player or a living entity
     */
    CompletionStage<List<ObserverAnchor>> firstAnchors() {
        List<MergedTrackData.Track> tracks = new ArrayList<>(worlds.values());
        return tracks.isEmpty()
                ? CompletableFuture.completedFuture(List.of())
                : firstAnchors(new MergedTrackData(tracks), 0);
    }

    private CompletionStage<List<ObserverAnchor>> firstAnchors(MergedTrackData shown, int ordinal) {
        if (ordinal == barriers.size()) {
            return CompletableFuture.completedFuture(List.of());
        }
        BarrierTimeline.Barrier barrier = barriers.barriers().get(ordinal);
        long end = ordinal + 1 < barriers.size() ? barriers.elapsedNanos(ordinal + 1) : durationNanos + 1L;
        return shown.checkpointFrames(barrier)
                .thenApply(bridge::observerAnchors)
                .thenCompose(anchors -> anchors.isEmpty()
                        ? shown.framesAfter(barrier, Duration.ofNanos(end)).thenApply(bridge::observerAnchors)
                        : CompletableFuture.completedFuture(anchors))
                .thenCompose(anchors -> anchors.isEmpty()
                        ? firstAnchors(shown, ordinal + 1)
                        : CompletableFuture.completedFuture(anchors));
    }

    /** Plays the given world from now on; the caller rebuilds the view afterwards. */
    void view(String world) {
        Objects.requireNonNull(world, "world");
        MergedTrackData.Track track = worlds.get(world);
        timeline.tracks(track == null ? List.of(global) : List.of(global, track));
    }

    /**
     * Every player at a position: names and the viewed world's players from
     * the scene that was shown, the players of the other worlds read from
     * their tracks.
     *
     * @param position the position the scene shows
     * @param played the players the scene shows
     * @param viewedWorld the world the scene shows
     */
    CompletionStage<List<RecordedPlayer>> players(
            Duration position, List<RecordedPlayer> played, Optional<String> viewedWorld) {
        BarrierTimeline.Barrier barrier = barriers.seekFloor(position)
                .orElseThrow(() -> new IllegalStateException("replay has no checkpoint before " + position));
        Duration end = Duration.ofNanos(Math.min(position.toNanos() + 1L, durationNanos + 1L));
        List<CompletableFuture<List<RecordedPlayer>>> others = new ArrayList<>();
        for (Map.Entry<String, MergedTrackData.Track> world : worlds.entrySet()) {
            if (viewedWorld.filter(world.getKey()::equals).isPresent()) {
                continue;
            }
            MergedTrackData.Track track = world.getValue();
            SeekPoint anchor = track.anchor(barrier);
            others.add(track.data().checkpointFrames(anchor)
                    .thenCombine(track.data().framesAfter(anchor, end), (base, after) -> {
                        List<RawPacketFrame> frames = new ArrayList<>(base.size() + after.size());
                        frames.addAll(base);
                        frames.addAll(after);
                        return bridge.players(frames);
                    })
                    .toCompletableFuture());
        }
        return CompletableFuture.allOf(others.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> merge(played, others.stream().map(CompletableFuture::join).toList()));
    }

    @Override
    public void close() {
        global.data().close();
        worlds.values().forEach(track -> track.data().close());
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
