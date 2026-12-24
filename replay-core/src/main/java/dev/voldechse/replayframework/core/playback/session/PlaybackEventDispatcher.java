package dev.voldechse.replayframework.core.playback.session;

import dev.voldechse.replayframework.adapter.playback.viewer.ViewerInteractions;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.core.event.ReplayEventDispatcher;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.plugin.Plugin;

/** Core playback adapter for the shared recording/playback event dispatcher. */
public final class PlaybackEventDispatcher implements ReplayEventPublisher {
    private final ReplayEventDispatcher delegate;

    public PlaybackEventDispatcher(ReplayEventDispatcher delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public Subscription subscribe(Plugin owner, Consumer<? super ReplayEvent> listener) {
        return delegate.subscribe(owner, listener);
    }

    public void statusChanged(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackStatus previous,
            PlaybackStatus current,
            PlaybackSnapshot snapshot) {
        delegate.playbackStatusChanged(sessionId, replayId, viewerId, previous, current, snapshot);
    }

    public void speedChanged(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackSpeed previous,
            PlaybackSpeed current,
            PlaybackSnapshot snapshot) {
        delegate.playbackSpeedChanged(sessionId, replayId, viewerId, previous, current, snapshot);
    }

    public void seeked(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            Duration requestedPosition,
            Duration appliedPosition,
            PlaybackSnapshot snapshot) {
        delegate.playbackSeeked(
                sessionId,
                replayId,
                viewerId,
                requestedPosition,
                appliedPosition,
                snapshot);
    }

    public void bufferChanged(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackSnapshot snapshot) {
        delegate.playbackBufferChanged(sessionId, replayId, viewerId, snapshot);
    }

    void entityInteracted(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            ViewerInteractions.EntityInteraction interaction) {
        delegate.playbackEntityInteracted(
                sessionId, replayId, viewerId, interaction.entity(), interaction.attack(), interaction.hand());
    }

    void blockInteracted(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            ViewerInteractions.BlockInteraction interaction) {
        delegate.playbackBlockInteracted(sessionId, replayId, viewerId, interaction);
    }

    void diagnostic(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            ReplayEventPublisher.PlaybackDiagnostic.Kind kind,
            Duration duration) {
        delegate.playbackDiagnostic(sessionId, replayId, viewerId, kind, duration);
    }

    public void opened(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackSnapshot snapshot) {
        delegate.playbackOpened(sessionId, replayId, viewerId, snapshot);
    }

    public void completed(ReplayEventPublisher.PlaybackCompleted completed) {
        delegate.playbackCompleted(completed);
    }
}
