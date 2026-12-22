package dev.voldechse.replayframework.core.playback.session;

import dev.voldechse.replayframework.adapter.playback.scene.ShownScene;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackScene;
import dev.voldechse.replayframework.api.playback.RecordedEntity;
import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.RecordedWorld;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.api.playback.ViewerPlacementException;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.playback.state.ContainerStates;
import dev.voldechse.replayframework.core.playback.state.SubjectStates;
import dev.voldechse.replayframework.core.playback.track.SceneTracks;
import dev.voldechse.replayframework.core.playback.viewer.ViewerDimensions;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import net.kyori.adventure.key.Key;

/** What one session can tell about its replay besides playing it: its worlds, and who and what is where. */
final class SessionScene {

    private final ReplayId replayId;
    private final ViewerDimensions worlds;
    private final SceneTracks tracks;
    private final SubjectStates subjects;
    private final ContainerStates containers;
    private final Executor executor;

    /**
     * @param replayId the replay
     * @param worlds its recorded worlds
     * @param tracks its scene
     * @param subjects the states of its subjects
     * @param containers the contents of its containers
     * @param executor reads what the scene that is shown does not hold
     */
    SessionScene(
            ReplayId replayId,
            ViewerDimensions worlds,
            SceneTracks tracks,
            SubjectStates subjects,
            ContainerStates containers,
            Executor executor) {
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.worlds = Objects.requireNonNull(worlds, "worlds");
        this.tracks = Objects.requireNonNull(tracks, "tracks");
        this.subjects = Objects.requireNonNull(subjects, "subjects");
        this.containers = Objects.requireNonNull(containers, "containers");
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    /** The scene a viewer was shown, with everything read at its position. */
    PlaybackScene of(ShownScene shown) {
        return new Shown(shown, Duration.ofNanos(shown.position().positionNanos()));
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

    /**
     * One copy of what the viewer was shown. Everything is read at its
     * position; nothing asks the playback's clock.
     */
    private final class Shown implements PlaybackScene {
        private final ShownScene shown;
        private final Duration position;

        private Shown(ShownScene shown, Duration position) {
            this.shown = shown;
            this.position = position;
        }

        @Override
        public Duration position() {
            return position;
        }

        @Override
        public Key world() {
            return shown.world()
                    .map(Key::key)
                    .orElseThrow(() -> new IllegalStateException("playback has no viewed world"));
        }

        @Override
        public List<RecordedEntity> entities() {
            return shown.entities().stream().map(subjects::withSubject).toList();
        }

        @Override
        public Optional<RecordedEntity> entity(int clientEntityId) {
            return shown.entity(clientEntityId).map(subjects::withSubject);
        }

        @Override
        public CompletionStage<List<RecordedPlayer>> players() {
            return Background.supply(executor, replayId, () ->
                    tracks.players(position, shown.players(), shown.world()));
        }

        @Override
        public CompletionStage<Optional<SubjectState>> state(RecordedSubject subject) {
            Objects.requireNonNull(subject, "subject");
            return Background.supply(executor, replayId, () -> subjects.state(subject, position));
        }

        @Override
        public CompletionStage<Optional<SubjectState>> container(Key world, BlockPosition block) {
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(block, "block");
            return Background.supply(executor, replayId, () ->
                    containers.contents(world.asString(), block, position));
        }
    }
}
