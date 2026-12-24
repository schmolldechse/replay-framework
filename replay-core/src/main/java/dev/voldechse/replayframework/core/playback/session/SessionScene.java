package dev.voldechse.replayframework.core.playback.session;

import dev.voldechse.replayframework.adapter.playback.viewer.ShownScene;
import dev.voldechse.replayframework.api.playback.PlaybackScene;
import dev.voldechse.replayframework.api.playback.ViewerPlacementException;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import dev.voldechse.replayframework.api.replay.content.ReplayMoment;
import dev.voldechse.replayframework.core.playback.track.SceneTracks;
import dev.voldechse.replayframework.core.playback.viewer.ViewerDimensions;
import dev.voldechse.replayframework.core.reading.ReadableReplay;
import dev.voldechse.replayframework.core.reading.ReplayContent;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import net.kyori.adventure.key.Key;

/** What one session shows of its replay: a recorded world, and the scenes its viewer was given of it. */
final class SessionScene {

    private final ViewerDimensions worlds;
    private final SceneTracks tracks;
    private final ReplayContent content;
    private final ReadableReplay replay;

    /**
     * @param worlds the recorded worlds
     * @param tracks what is played of them
     * @param content the opened replay
     * @param executor answers questions about the replay
     */
    SessionScene(ViewerDimensions worlds, SceneTracks tracks, ReplayContent content, Executor executor) {
        this.worlds = Objects.requireNonNull(worlds, "worlds");
        this.tracks = Objects.requireNonNull(tracks, "tracks");
        this.content = Objects.requireNonNull(content, "content");
        this.replay = new ReadableReplay(content, executor);
    }

    /** The scene a viewer was shown, with the replay at its position. */
    PlaybackScene of(ShownScene shown) {
        return new Shown(shown, replay.at(Duration.ofNanos(shown.position().positionNanos())));
    }

    /** What the replay refers to and this server lacks, as far as it was read. */
    Set<MissingEntry> missingEntries() {
        return content.missingEntries();
    }

    Optional<RecordedWorld> world(Key world) {
        return worlds.find(world.asString());
    }

    /**
     * Plays the tracks of a recorded world from now on. Belongs to the thread
     * of the playback.
     *
     * @throws ViewerPlacementException when the viewer is in a world that cannot show it
     */
    void select(RecordedWorld world) {
        worlds.requireFits(world);
        tracks.view(world.key().asString());
    }

    /** A copy of what the viewer was shown. It does not depend on the clock of the playback. */
    private final class Shown implements PlaybackScene {
        private final ShownScene shown;
        private final ReplayMoment moment;

        private Shown(ShownScene shown, ReplayMoment moment) {
            this.shown = shown;
            this.moment = moment;
        }

        @Override
        public ReplayMoment moment() {
            return moment;
        }

        @Override
        public Key world() {
            return shown.world()
                    .map(Key::key)
                    .orElseThrow(() -> new IllegalStateException("playback has no viewed world"));
        }

        @Override
        public List<RecordedEntity> entities() {
            return shown.entities().stream().map(content::withSubject).toList();
        }

        @Override
        public Optional<RecordedEntity> entity(int clientEntityId) {
            return shown.entity(clientEntityId).map(content::withSubject);
        }
    }
}
