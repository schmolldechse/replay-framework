package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.ObserverAnchor;
import dev.voldechse.replayframework.adapter.playback.SceneQueries;

import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;

/**
 * The scene tracks of one playback: the global track and, per recorded world,
 * its terrain and everything else in it.
 *
 * <p>The timeline reads only the global track and the tracks of the world the
 * viewer watches. A world change replaces those; the tracks of other worlds
 * stay open but are only read when asked for, such as for the location of
 * players in other worlds, which needs no terrain. A track reads segments only when its
 * frames are requested.</p>
 */
final class SceneTracks implements AutoCloseable {

    private final MergedTrackData.TrackData global;
    private final Map<String, World> worlds;
    private final BarrierTimeline barriers;
    private final long durationNanos;
    private final SceneQueries bridge;
    private final MergedTrackData timeline;

    /**
     * @param global the global track
     * @param worlds the tracks of each recorded world by its key
     * @param barriers the shared barrier timeline
     * @param durationNanos the replay duration
     * @param bridge locates players in frames of other worlds
     */
    SceneTracks(
            MergedTrackData.TrackData global,
            Map<String, World> worlds,
            BarrierTimeline barriers,
            long durationNanos,
            SceneQueries bridge) {
        this.global = Objects.requireNonNull(global, "global");
        this.worlds = Collections.unmodifiableMap(new LinkedHashMap<>(worlds));
        this.barriers = Objects.requireNonNull(barriers, "barriers");
        this.durationNanos = durationNanos;
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.timeline = new MergedTrackData(List.of(global));
    }

    /** The data the timeline plays: the global track and the tracks of the viewed world. */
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
        return firstAnchors(0);
    }

    private CompletionStage<List<ObserverAnchor>> firstAnchors(int ordinal) {
        if (ordinal == barriers.size()) {
            return CompletableFuture.completedFuture(List.of());
        }
        BarrierTimeline.Barrier barrier = barriers.barriers().get(ordinal);
        Duration end = Duration.ofNanos(
                ordinal + 1 < barriers.size() ? barriers.elapsedNanos(ordinal + 1) : durationNanos + 1L);
        return anchors(track -> track.checkpoint(barrier).thenApply(ReplayCheckpoint::frames))
                .thenCompose(anchors -> anchors.isEmpty()
                        ? anchors(track -> track.framesAfter(barrier, end))
                        : CompletableFuture.completedFuture(anchors))
                .thenCompose(anchors -> anchors.isEmpty()
                        ? firstAnchors(ordinal + 1)
                        : CompletableFuture.completedFuture(anchors));
    }

    /** The anchors in some frames of every world, players first. */
    private CompletionStage<List<ObserverAnchor>> anchors(
            Function<MergedTrackData.TrackData, CompletionStage<List<RawPacketFrame>>> frames) {
        List<CompletableFuture<List<ObserverAnchor>>> found = worlds.entrySet().stream()
                .map(world -> frames.apply(world.getValue().scene())
                        .thenApply(read -> bridge.observerAnchors(world.getKey(), read))
                        .toCompletableFuture())
                .toList();
        return CompletableFuture.allOf(found.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> found.stream()
                        .flatMap(anchors -> anchors.join().stream())
                        .sorted(Comparator.comparing(ObserverAnchor::kind))
                        .toList());
    }

    /**
     * The tracks of one recorded world.
     *
     * @param scene what is in the world; it alone says where players and entities are
     * @param terrain the chunks; empty when none was recorded
     */
    record World(MergedTrackData.TrackData scene, Optional<MergedTrackData.TrackData> terrain) {
        World {
            Objects.requireNonNull(scene, "scene");
            Objects.requireNonNull(terrain, "terrain");
        }
    }

    /**
     * Plays the given world from now on; the caller rebuilds the view
     * afterwards. A client needs the chunks before what is in them.
     */
    void view(String world) {
        List<MergedTrackData.TrackData> played = new ArrayList<>();
        World viewed = worlds.get(Objects.requireNonNull(world, "world"));
        if (viewed != null) {
            viewed.terrain().ifPresent(played::add);
        }
        played.add(global);
        if (viewed != null) {
            played.add(viewed.scene());
        }
        timeline.tracks(played);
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
        for (Map.Entry<String, World> world : worlds.entrySet()) {
            if (viewedWorld.filter(world.getKey()::equals).isPresent()) {
                continue;
            }
            MergedTrackData.TrackData track = world.getValue().scene();
            others.add(track.checkpoint(barrier)
                    .thenCombine(track.framesAfter(barrier, end), (base, after) -> {
                        List<RawPacketFrame> frames = base.frames();
                        frames.addAll(after);
                        return bridge.players(world.getKey(), frames);
                    })
                    .toCompletableFuture());
        }
        return CompletableFuture.allOf(others.toArray(CompletableFuture[]::new))
                .thenApply(ignored -> merge(played, others.stream().map(CompletableFuture::join).toList()));
    }

    @Override
    public void close() {
        global.close();
        worlds.values().forEach(world -> {
            world.scene().close();
            world.terrain().ifPresent(MergedTrackData.TrackData::close);
        });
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
