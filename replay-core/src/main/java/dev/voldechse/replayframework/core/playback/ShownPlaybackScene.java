package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.ShownScene;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackScene;
import dev.voldechse.replayframework.api.playback.RecordedEntity;
import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.core.failure.FailureTranslator;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;

/**
 * The scene a viewer was shown, with the state tracks read at its position.
 *
 * <p>Everything here comes from the one {@link ShownScene} copy and its
 * position; nothing asks the playback's clock.</p>
 */
final class ShownPlaybackScene implements PlaybackScene {

    private final ReplayId replayId;
    private final ShownScene shown;
    private final Duration position;
    private final SubjectStateTracks subjectTracks;
    private final BlockStateTracks blockTracks;
    private final SceneTracks sceneTracks;

    ShownPlaybackScene(
            ReplayId replayId,
            ShownScene shown,
            SubjectStateTracks subjectTracks,
            BlockStateTracks blockTracks,
            SceneTracks sceneTracks) {
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.shown = Objects.requireNonNull(shown, "shown");
        this.position = Duration.ofNanos(shown.position().positionNanos());
        this.subjectTracks = subjectTracks;
        this.blockTracks = blockTracks;
        this.sceneTracks = sceneTracks;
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
        return shown.entities().stream().map(this::withSubject).toList();
    }

    @Override
    public Optional<RecordedEntity> entity(int clientEntityId) {
        return shown.entity(clientEntityId).map(this::withSubject);
    }

    @Override
    public CompletionStage<List<RecordedPlayer>> players() {
        if (sceneTracks == null) {
            return CompletableFuture.completedFuture(shown.players());
        }
        return translated(sceneTracks.players(position, shown.players(), shown.world()));
    }

    @Override
    public CompletionStage<Optional<SubjectState>> state(RecordedSubject subject) {
        Objects.requireNonNull(subject, "subject");
        if (subjectTracks == null) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        return translated(subjectTracks.state(subject, position));
    }

    @Override
    public CompletionStage<Optional<SubjectState>> container(Key world, BlockPosition block) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(block, "position");
        if (blockTracks == null) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        return translated(blockTracks.block(world.asString(), block, position));
    }

    private RecordedEntity withSubject(RecordedEntity entity) {
        return subjectTracks == null ? entity : subjectTracks.withSubject(entity);
    }

    private <T> CompletionStage<T> translated(CompletionStage<T> stage) {
        return FailureTranslator.translated(replayId, stage);
    }
}
