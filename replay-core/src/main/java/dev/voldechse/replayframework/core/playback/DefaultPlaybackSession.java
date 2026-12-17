package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.api.playback.PlaybackContribution;
import java.util.List;
import java.util.function.Supplier;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.core.failure.FailureTranslator;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackMetrics;
import dev.voldechse.replayframework.api.playback.PlaybackSession;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackMetricsRecorder;

import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;

/** Adapts one internal timeline to the public playback-session contract. */
final class DefaultPlaybackSession implements PlaybackSession {
    private final CompletableFuture<ReplayEventPublisher.PlaybackCompleted> completion;
    private final PlaybackSessionId id;
    private final ReplayId replayId;
    private final UUID viewerId;
    private final PlaybackTimeline timeline;
    private final PlaybackCoordinator coordinator;
    private final StateTracks stateTracks;
    private final SceneTracks sceneTracks;
    private final PlaybackMetricsRecorder metrics;
    private final ViewerDimensions dimensions;
    private final AtomicBoolean released = new AtomicBoolean();

    private volatile Supplier<List<PlaybackContribution>> contributions = List::of;

    void describeContributions(Supplier<List<PlaybackContribution>> description) {
        this.contributions = Objects.requireNonNull(description, "description");
    }

    @Override
    public List<PlaybackContribution> contributions() {
        return contributions.get();
    }

    DefaultPlaybackSession(
            PlaybackSessionId id,
            ReplayId replayId,
            UUID viewerId,
            PlaybackTimeline timeline,
            PlaybackCoordinator coordinator) {
        this(id, replayId, viewerId, timeline, coordinator, null, null, null);
    }

    DefaultPlaybackSession(
            PlaybackSessionId id,
            ReplayId replayId,
            UUID viewerId,
            PlaybackTimeline timeline,
            PlaybackCoordinator coordinator,
            StateTracks stateTracks,
            SceneTracks sceneTracks,
            ViewerDimensions dimensions) {
        this(id, replayId, viewerId, timeline, coordinator, stateTracks, sceneTracks, dimensions,
                new PlaybackMetricsRecorder(id.value().toString(), PlaybackDiagnosticsSettings.DEFAULTS,
                        System::nanoTime, PlaybackMetricsRecorder.Alerts.NONE),
                new CompletableFuture<>());
    }

    DefaultPlaybackSession(
            PlaybackSessionId id,
            ReplayId replayId,
            UUID viewerId,
            PlaybackTimeline timeline,
            PlaybackCoordinator coordinator,
            StateTracks stateTracks,
            SceneTracks sceneTracks,
            ViewerDimensions dimensions,
            PlaybackMetricsRecorder metrics,
            CompletableFuture<ReplayEventPublisher.PlaybackCompleted> completion) {
        this.completion = Objects.requireNonNull(completion, "completion");
        this.dimensions = dimensions;
        this.metrics = Objects.requireNonNull(metrics, "metrics");
        this.sceneTracks = sceneTracks;
        this.id = Objects.requireNonNull(id, "id");
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.viewerId = Objects.requireNonNull(viewerId, "viewerId");
        this.timeline = Objects.requireNonNull(timeline, "timeline");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.stateTracks = stateTracks;
    }

    @Override
    public CompletionStage<java.util.Optional<dev.voldechse.replayframework.api.playback.SubjectState>> state(
            dev.voldechse.replayframework.api.playback.RecordedSubject subject) {
        if (stateTracks == null) {
            return java.util.concurrent.CompletableFuture.completedFuture(java.util.Optional.empty());
        }
        return translated(stateTracks.state(subject, timeline.snapshot().position()));
    }

    @Override
    public CompletionStage<java.util.Optional<dev.voldechse.replayframework.api.playback.SubjectState>> container(
            net.kyori.adventure.key.Key world, dev.voldechse.replayframework.api.recording.BlockPosition position) {
        java.util.Objects.requireNonNull(world, "world");
        java.util.Objects.requireNonNull(position, "position");
        if (stateTracks == null) {
            return java.util.concurrent.CompletableFuture.completedFuture(java.util.Optional.empty());
        }
        return stateTracks.block(world.asString(), position, timeline.snapshot().position());
    }

    @Override
    public java.util.Optional<dev.voldechse.replayframework.api.playback.RecordedEntity> entity(int clientEntityId) {
        return timeline.entity(clientEntityId).map(this::withSubject);
    }

    private dev.voldechse.replayframework.api.playback.RecordedEntity withSubject(
            dev.voldechse.replayframework.api.playback.RecordedEntity entity) {
        return stateTracks == null ? entity : stateTracks.withSubject(entity);
    }

    @Override
    public java.util.List<dev.voldechse.replayframework.api.playback.RecordedEntity> entities() {
        return timeline.entities().stream().map(this::withSubject).toList();
    }

    @Override
    public PlaybackMetrics metrics() {
        return metrics.metrics();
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
    public CompletionStage<java.util.List<dev.voldechse.replayframework.api.playback.RecordedPlayer>> recordedPlayers() {
        if (sceneTracks == null) {
            return java.util.concurrent.CompletableFuture.completedFuture(timeline.recordedPlayers());
        }
        return translated(sceneTracks.players(timeline.snapshot().position()));
    }

    @Override
    public net.kyori.adventure.key.Key viewedWorld() {
        return timeline.viewedWorld();
    }

    @Override
    public CompletionStage<PlaybackSnapshot> switchWorld(
            net.kyori.adventure.key.Key world,
            dev.voldechse.replayframework.api.playback.WorldMove move) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(move, "move");
        dev.voldechse.replayframework.api.playback.RecordedWorld target = dimensions == null
                ? null
                : dimensions.find(world.asString()).orElse(null);
        if (target == null || sceneTracks == null) {
            return java.util.concurrent.CompletableFuture.failedFuture(new IllegalArgumentException(
                    "the replay has no recorded world " + world.asString()));
        }
        return translated(timeline.switchWorld(
                world.asString(),
                () -> Objects.requireNonNull(move.moveViewer(target), "move result"),
                () -> {
                    dimensions.requireFits(target);
                    sceneTracks.view(world.asString());
                }));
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
        return afterClose(timeline.closeAsync());
    }

    /**
     * Closes the session for a reason the framework detected itself (the
     * viewer left, the runtime shuts down) and reports the completion on the
     * calling thread before returning.
     */
    CompletionStage<PlaybackSnapshot> closeNow(dev.voldechse.replayframework.api.playback.PlaybackEndReason reason) {
        return afterClose(timeline.closeNow(reason));
    }

    private CompletionStage<PlaybackSnapshot> afterClose(CompletionStage<PlaybackSnapshot> closeStage) {
        closeStage.whenComplete((ignored, failure) -> {
            if (stateTracks != null) {
                stateTracks.close();
            }
            if (sceneTracks != null) {
                sceneTracks.close();
            }
            release();
        });
        return closeStage;
    }

    private void release() {
        if (released.compareAndSet(false, true)) {
            coordinator.release(id, viewerId);
        }
    }
}
