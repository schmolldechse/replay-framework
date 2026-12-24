package dev.voldechse.replayframework.core.playback.session;

import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackMetrics;
import dev.voldechse.replayframework.api.playback.PlaybackScene;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.WorldMove;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import dev.voldechse.replayframework.core.failure.FailureTranslator;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackMetricsRecorder;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackTimeline;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;

/** Adapts one internal timeline to the public playback-session contract. */
final class DefaultPlaybackSession implements PlaybackSession {
    private final PlaybackSessionId id;
    private final ReplayId replayId;
    private final UUID viewerId;
    private final PlaybackTimeline timeline;
    private final SessionScene scene;
    private final PlaybackMetricsRecorder metrics;
    private final CompletableFuture<ReplayEventPublisher.PlaybackCompleted> completion;

    /**
     * @param id the session
     * @param replayId the replay
     * @param viewerId the viewer
     * @param timeline plays the replay
     * @param scene what can be asked about it
     * @param metrics the measurements
     * @param completion completes with the end of the session
     */
    DefaultPlaybackSession(
            PlaybackSessionId id,
            ReplayId replayId,
            UUID viewerId,
            PlaybackTimeline timeline,
            SessionScene scene,
            PlaybackMetricsRecorder metrics,
            CompletableFuture<ReplayEventPublisher.PlaybackCompleted> completion) {
        this.id = Objects.requireNonNull(id, "id");
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.viewerId = Objects.requireNonNull(viewerId, "viewerId");
        this.timeline = Objects.requireNonNull(timeline, "timeline");
        this.scene = Objects.requireNonNull(scene, "scene");
        this.metrics = Objects.requireNonNull(metrics, "metrics");
        this.completion = Objects.requireNonNull(completion, "completion");
    }

    @Override
    public PlaybackScene scene() {
        return scene.of(timeline.shownScene());
    }

    @Override
    public PlaybackMetrics metrics() {
        return metrics.metrics();
    }

    @Override
    public Set<MissingEntry> missingEntries() {
        return scene.missingEntries();
    }

    @Override
    public PlaybackSessionId id() {
        return id;
    }

    @Override
    public ReplayId replayId() {
        return replayId;
    }

    @Override
    public UUID viewerId() {
        return viewerId;
    }

    @Override
    public PlaybackSnapshot snapshot() {
        return timeline.snapshot();
    }

    @Override
    public void play() {
        timeline.play();
    }

    @Override
    public void pause() {
        timeline.pause();
    }

    @Override
    public void speed(PlaybackSpeed speed) {
        timeline.speed(Objects.requireNonNull(speed, "speed"));
    }

    @Override
    public CompletionStage<PlaybackSnapshot> restart() {
        return translated(timeline.restart());
    }

    @Override
    public CompletionStage<PlaybackSnapshot> seekTo(Duration position) {
        return translated(timeline.seekTo(Objects.requireNonNull(position, "position")));
    }

    @Override
    public CompletionStage<PlaybackSnapshot> seekBy(Duration delta) {
        return translated(timeline.seekBy(Objects.requireNonNull(delta, "delta")));
    }

    @Override
    public CompletionStage<PlaybackSnapshot> switchWorld(Key world, WorldMove move) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(move, "move");
        Optional<RecordedWorld> target = scene.world(world);
        if (target.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException(
                    "the replay has no recorded world " + world.asString()));
        }
        return translated(timeline.switchWorld(
                world.asString(),
                () -> Objects.requireNonNull(move.moveViewer(target.get()), "move result"),
                () -> scene.select(target.get())));
    }

    @Override
    public CompletionStage<ReplayEventPublisher.PlaybackCompleted> completion() {
        return completion.minimalCompletionStage();
    }

    private <T> CompletionStage<T> translated(CompletionStage<T> stage) {
        return FailureTranslator.translated(replayId(), stage);
    }

    @Override
    public CompletionStage<PlaybackSnapshot> close() {
        return close(PlaybackEndReason.CLOSED);
    }

    /** Closes the session after the commands given before, for a reason other than its caller's wish. */
    CompletionStage<PlaybackSnapshot> close(PlaybackEndReason reason) {
        return timeline.close(reason);
    }

    /**
     * Closes the session for a reason the framework detected itself (the
     * viewer left, the runtime shuts down) and reports the completion on the
     * calling thread before returning.
     */
    CompletionStage<PlaybackSnapshot> closeNow(PlaybackEndReason reason) {
        return timeline.closeNow(reason);
    }
}
