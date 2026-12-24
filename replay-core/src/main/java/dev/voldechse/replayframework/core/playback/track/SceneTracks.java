package dev.voldechse.replayframework.core.playback.track;

import dev.voldechse.replayframework.adapter.content.ObserverAnchor;
import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.core.async.Parallel;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackData;
import dev.voldechse.replayframework.core.reading.cache.SegmentCache.SegmentRef;
import dev.voldechse.replayframework.core.reading.track.SegmentFrames;
import dev.voldechse.replayframework.core.reading.track.TrackReader;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * The scene tracks of one playback: the global track and, per recorded world,
 * its terrain and everything else in it.
 *
 * <p>Only the global track and the tracks of the world the viewer watches are played. Questions
 * about other worlds are answered by {@link
 * dev.voldechse.replayframework.core.reading.ReplayContent}.</p>
 */
public final class SceneTracks {

    private final TrackReader global;
    private final Map<String, World> worlds;
    private final BarrierTimeline barriers;
    private final long durationNanos;
    private final RecordedContent content;
    private final Function<TrackReader, PlayedTracks.Track> player;
    private final PlayedTracks played = new PlayedTracks();
    /** The global track as it is played. It stays when the world changes. */
    private PlayedTracks.Track playedGlobal;

    /**
     * @param global the global track
     * @param worlds the tracks of each recorded world by its key
     * @param barriers the barriers of the replay
     * @param durationNanos the duration of the replay
     * @param content finds places for viewers in frames
     * @param player makes a track one that is played
     */
    public SceneTracks(
            TrackReader global,
            Map<String, World> worlds,
            BarrierTimeline barriers,
            long durationNanos,
            RecordedContent content,
            Function<TrackReader, PlayedTracks.Track> player) {
        this.global = Objects.requireNonNull(global, "global");
        this.worlds = Collections.unmodifiableMap(new LinkedHashMap<>(worlds));
        this.barriers = Objects.requireNonNull(barriers, "barriers");
        this.durationNanos = durationNanos;
        this.content = Objects.requireNonNull(content, "content");
        this.player = Objects.requireNonNull(player, "player");
    }

    /**
     * The tracks of one recorded world.
     *
     * @param scene the entities, effects and other contents of the world. Players and entities can
     *     be located with it alone
     * @param terrain the chunks, empty when none was recorded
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
     * Selects the world that is played. The scene has to be rebuilt afterwards. Called on the
     * thread of the playback once it exists.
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
     * @return the anchors of the earliest moment that has any, players first,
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
                        content.observerAnchors(world.getKey(), frames.apply(world.getValue().scene())))
                .stream()
                .flatMap(List::stream)
                .sorted(Comparator.comparing(ObserverAnchor::kind))
                .toList();
    }
}
