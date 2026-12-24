package dev.voldechse.replayframework.core.event;

import static dev.voldechse.replayframework.api.event.ReplayEventPublisher.PlaybackBufferChanged;
import static dev.voldechse.replayframework.api.event.ReplayEventPublisher.PlaybackCompleted;
import static dev.voldechse.replayframework.api.event.ReplayEventPublisher.PlaybackSeeked;
import static dev.voldechse.replayframework.api.event.ReplayEventPublisher.PlaybackSpeedChanged;
import static dev.voldechse.replayframework.api.event.ReplayEventPublisher.PlaybackStatusChanged;

import dev.voldechse.replayframework.adapter.playback.viewer.ViewerInteractions;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.core.ownership.Owned;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.bukkit.plugin.Plugin;

/**
 * Shared event source for recording and playback lifecycle events. Every
 * subscription receives them one after the other in the order they were
 * published, and none waits for the listener of another.
 */
public final class ReplayEventDispatcher implements ReplayEventPublisher, Owned, AutoCloseable {
    private final Executor eventExecutor;
    private final Consumer<String> logger;
    private final CopyOnWriteArrayList<SubscriptionImpl> subscriptions =
            new CopyOnWriteArrayList<>();
    private final ConcurrentMap<PlaybackSessionId, Boolean> completedPlaybacks =
            new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();

    public ReplayEventDispatcher(Executor eventExecutor, Consumer<String> logger) {
        this.eventExecutor = Objects.requireNonNull(eventExecutor, "eventExecutor");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    @Override
    public Subscription subscribe(Plugin owner, Consumer<? super ReplayEvent> listener) {
        Owned.requireEnabled(owner);
        if (closed.get()) {
            throw new IllegalStateException("replay event dispatcher is closed");
        }
        SubscriptionImpl subscription = new SubscriptionImpl(
                owner, Objects.requireNonNull(listener, "listener"));
        subscriptions.add(subscription);
        if (closed.get()) {
            subscription.close();
            throw new IllegalStateException("replay event dispatcher is closed");
        }
        return subscription;
    }

    public void playbackStatusChanged(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackStatus previous,
            PlaybackStatus current,
            PlaybackSnapshot snapshot) {
        publish(new PlaybackStatusChanged(
                sessionId, replayId, viewerId, previous, current, snapshot, Instant.now()));
    }

    public void playbackSpeedChanged(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackSpeed previous,
            PlaybackSpeed current,
            PlaybackSnapshot snapshot) {
        publish(new PlaybackSpeedChanged(
                sessionId, replayId, viewerId, previous, current, snapshot, Instant.now()));
    }

    public void playbackSeeked(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            Duration requestedPosition,
            Duration appliedPosition,
            PlaybackSnapshot snapshot) {
        publish(new PlaybackSeeked(
                sessionId,
                replayId,
                viewerId,
                requestedPosition,
                appliedPosition,
                snapshot,
                Instant.now()));
    }

    public void playbackBufferChanged(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackSnapshot snapshot) {
        publish(new PlaybackBufferChanged(
                sessionId, replayId, viewerId, snapshot, Instant.now()));
    }

    public void playbackDiagnostic(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackDiagnostic.Kind kind,
            Duration duration) {
        publish(new PlaybackDiagnostic(sessionId, replayId, viewerId, kind, duration, Instant.now()));
    }

    public void playbackOpened(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            PlaybackSnapshot snapshot) {
        publish(new ReplayEventPublisher.PlaybackOpened(
                sessionId, replayId, viewerId, snapshot, Instant.now()));
    }

    /**
     * Publishes the completion of a playback session once. Completions whose
     * reason is delivered synchronously reach the listeners on the calling
     * thread before this method returns.
     */
    public void playbackCompleted(PlaybackCompleted event) {
        Objects.requireNonNull(event, "event");
        if (completedPlaybacks.putIfAbsent(event.sessionId(), Boolean.TRUE) != null) {
            return;
        }
        if (event.reason().deliveredSynchronously()) {
            publishNow(event);
        } else {
            publish(event);
        }
    }

    /** Publishes a viewer's interaction with a replay entity. */
    public void playbackEntityInteracted(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            dev.voldechse.replayframework.api.replay.content.RecordedEntity entity,
            boolean attack,
            org.bukkit.inventory.EquipmentSlot hand) {
        publish(new ReplayEventPublisher.PlaybackEntityInteracted(
                sessionId, replayId, viewerId, entity, attack, hand, Instant.now()));
    }

    /** Publishes a viewer's click on a block of the replay with recorded state. */
    public void playbackBlockInteracted(
            PlaybackSessionId sessionId,
            ReplayId replayId,
            UUID viewerId,
            ViewerInteractions.BlockInteraction interaction) {
        publish(new ReplayEventPublisher.PlaybackBlockInteracted(
                sessionId, replayId, viewerId, interaction.world(), interaction.position(),
                interaction.block(), interaction.hand(), Instant.now()));
    }

    @Override
    public void retire(Plugin owner) {
        Objects.requireNonNull(owner, "owner");
        for (SubscriptionImpl subscription : subscriptions) {
            if (subscription.owner == owner) {
                subscription.retired = true;
            }
        }
    }

    @Override
    public void purge() {
        for (SubscriptionImpl subscription : subscriptions) {
            if (subscription.retired) {
                subscription.close();
            }
        }
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            for (SubscriptionImpl subscription : subscriptions) {
                subscription.close();
            }
            subscriptions.clear();
        }
    }

    /** Publishes one already validated event from an internal core component. */
    public void publish(ReplayEvent event) {
        Objects.requireNonNull(event, "event");
        if (closed.get()) {
            return;
        }
        for (SubscriptionImpl subscription : subscriptions) {
            subscription.deliverNext(event);
        }
    }

    /** Notifies the listeners on the calling thread, for events that must not wait. */
    private void publishNow(ReplayEvent event) {
        if (closed.get()) {
            return;
        }
        for (SubscriptionImpl subscription : subscriptions) {
            subscription.deliver(event);
        }
    }

    private void logListenerFailure(ReplayEvent event, Throwable failure) {
        try {
            logger.accept("replay event listener failed for "
                    + event.getClass().getSimpleName()
                    + "; cause=" + failure.getClass().getSimpleName());
        } catch (RuntimeException ignored) {
            // Observer diagnostics must never become a recording or playback failure.
        }
    }

    private final class SubscriptionImpl implements Subscription {
        private final Plugin owner;
        private final Consumer<? super ReplayEvent> listener;
        private final AtomicBoolean active = new AtomicBoolean(true);
        private volatile boolean retired;
        /** The delivery that was asked for last. The next one follows it. */
        private CompletionStage<Void> last = CompletableFuture.completedFuture(null);

        private SubscriptionImpl(Plugin owner, Consumer<? super ReplayEvent> listener) {
            this.owner = owner;
            this.listener = listener;
        }

        /** Delivers an event in the background, after all events before it. */
        private synchronized void deliverNext(ReplayEvent event) {
            last = last.thenRunAsync(() -> deliver(event), eventExecutor);
        }

        private void deliver(ReplayEvent event) {
            if (!active.get()) {
                return;
            }
            try {
                listener.accept(event);
            } catch (Throwable failure) {
                // An Error too, otherwise the deliveries after it would never run.
                logListenerFailure(event, failure);
            }
        }

        @Override
        public void close() {
            if (active.compareAndSet(true, false)) {
                subscriptions.remove(this);
            }
        }
    }
}
