package dev.voldechse.replayframework.core.playback.timeline;

import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.scene.ShownScene;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.playback.PlaybackEndReason;
import dev.voldechse.replayframework.api.playback.PlaybackSnapshot;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.playback.PlaybackStatus;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.async.Owner;
import dev.voldechse.replayframework.core.failure.FailureTranslator;
import dev.voldechse.replayframework.core.playback.buffer.BufferWindow;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackState.Ended;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackState.Opening;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackState.Over;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackState.Paused;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackState.Playing;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackState.Seek;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackState.Seeking;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackState.Stalled;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackState.Step;
import dev.voldechse.replayframework.core.playback.timeline.PlaybackState.WorldChange;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * One viewer's playback: where it is, what it does and what the viewer sees.
 *
 * <p>All of it belongs to one thread, the {@link Owner}. Commands are handed
 * to it and take effect in the order they were given; what blocks, such as
 * reading a scene or moving the viewer, runs elsewhere and comes back to it.
 * Other threads only see the last {@link View} it published.</p>
 *
 * <p>The one exception is {@link #closeNow}: it ends the playback on the
 * calling thread, by publishing the last view there is. The owner publishes
 * nothing after it and frees what the playback held.</p>
 */
public final class PlaybackTimeline {

    /** Internal observer for state transitions produced by the timeline. */
    public interface Listener {
        default void onStatusChanged(
                PlaybackStatus previous,
                PlaybackStatus current,
                PlaybackSnapshot snapshot) {
        }

        default void onSpeedChanged(
                PlaybackSpeed previous,
                PlaybackSpeed current,
                PlaybackSnapshot snapshot) {
        }

        default void onSeeked(Duration requestedPosition, PlaybackSnapshot snapshot) {
        }

        default void onBufferChanged(PlaybackSnapshot snapshot) {
        }

        /**
         * The session ended: it was closed or it failed. Called once.
         * Reaching the end of the recording is a status change, not a
         * completion.
         */
        default void onCompleted(PlaybackSnapshot snapshot, PlaybackEndReason reason, Throwable failure) {
        }
    }

    /** How long a playing replay rests between two looks at what is due. */
    private static final long PLAYING_PAUSE_NANOS = 1_000_000L;
    /** How long a replay that waits for its viewer's connection rests between two looks at it. */
    private static final long VIEWER_PAUSE_NANOS = 5_000_000L;

    private final long durationNanos;
    private final BarrierTimeline barriers;
    private final PlaybackData data;
    private final PlaybackBridge viewer;
    private final AutoCloseable resources;
    private final Owner owner;
    private final Executor callbacks;
    private final LongSupplier nowNanos;
    private final Listener listener;
    private final PlaybackObserver observer;
    private final LiveEmission emission;
    private final long preloadStepNanos;
    private final long resumeNanos;
    private final long maximumOutboundDelayNanos;
    private final AtomicReference<View> view;
    private final CompletableFuture<PlaybackSnapshot> closed = new CompletableFuture<>();

    // Everything below belongs to the owner.
    private PlaybackState state = new Opening(false);
    private PlaybackClock clock;
    /** The position from which the data is moved on again. */
    private long moveAtNanos;
    /** A seek whose viewer is on its way into another world, also after a newer seek replaced it. */
    private Seek moving;

    /**
     * @param duration the duration of the replay
     * @param barriers its barriers
     * @param data its frames
     * @param viewer the viewer
     * @param resources what else is freed with the playback
     * @param options the buffer options of the session
     * @param owner the thread of the playback
     * @param callbacks runs what waits for the answer to a command
     * @param nowNanos the time
     * @param listener hears of every change
     * @param observer takes the measurements
     */
    public PlaybackTimeline(
            Duration duration,
            BarrierTimeline barriers,
            PlaybackData data,
            PlaybackBridge viewer,
            AutoCloseable resources,
            PlaybackBufferOptions options,
            Owner owner,
            Executor callbacks,
            LongSupplier nowNanos,
            Listener listener,
            PlaybackObserver observer) {
        this.durationNanos = duration.toNanos();
        this.barriers = Objects.requireNonNull(barriers, "barriers");
        this.data = Objects.requireNonNull(data, "data");
        this.viewer = Objects.requireNonNull(viewer, "viewer");
        this.resources = Objects.requireNonNull(resources, "resources");
        this.owner = Objects.requireNonNull(owner, "owner");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.nowNanos = Objects.requireNonNull(nowNanos, "nowNanos");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.observer = Objects.requireNonNull(observer, "observer");
        this.emission = new LiveEmission(data, viewer, observer);
        this.preloadStepNanos = Math.max(1L, options.preloadAhead().toNanos() / 2L);
        this.resumeNanos = options.minimumResumeBuffer().toNanos();
        this.maximumOutboundDelayNanos = options.maximumOutboundDelay().toNanos();
        this.clock = PlaybackClock.atStart(durationNanos);
        this.view = new AtomicReference<>(new View(state.status(), clock, new BufferWindow(0L, 0L)));
        owner.bind(this::pass, this::fail);
    }

    /** What other threads see of the playback; always replaced as a whole. */
    private record View(PlaybackStatus status, PlaybackClock clock, BufferWindow window) {

        boolean over() {
            return status == PlaybackStatus.CLOSED || status == PlaybackStatus.FAILED;
        }

        PlaybackSnapshot at(long nowNanos) {
            long positionNanos = clock.positionAt(nowNanos);
            return new PlaybackSnapshot(
                    Duration.ofNanos(positionNanos),
                    Duration.ofNanos(clock.durationNanos()),
                    clock.speed(),
                    status,
                    Duration.ofNanos(window.behind(positionNanos)),
                    Duration.ofNanos(window.ahead(positionNanos)));
        }
    }

    /** Where the playback is now. */
    public PlaybackSnapshot snapshot() {
        return view.get().at(nowNanos.getAsLong());
    }

    /** What the viewer's scene shows, as one consistent copy. */
    public ShownScene shownScene() {
        return viewer.shown();
    }

    // Commands, from any thread.

    /** Shows the scene at the beginning. */
    public CompletionStage<PlaybackSnapshot> prepare() {
        return command(answer -> begin(new Seek(0L, Optional.empty(), Optional.empty(), false, answer)));
    }

    public void play() {
        owner.execute(() -> {
            switch (state) {
                case Opening opening -> state = new Opening(true);
                case Seeking seeking -> state = new Seeking(seeking.seek(), seeking.step(), true);
                case Paused paused -> resume();
                case Playing _, Stalled _, Ended _, Over _ -> {
                    // It plays already, or there is nothing left to play.
                }
            }
        });
    }

    public void pause() {
        owner.execute(() -> {
            switch (state) {
                case Opening opening -> state = new Opening(false);
                case Seeking seeking -> state = new Seeking(seeking.seek(), seeking.step(), false);
                case Playing _, Stalled _ -> {
                    clock = clock.stopped(nowNanos.getAsLong());
                    enter(new Paused());
                }
                case Paused _, Ended _, Over _ -> {
                    // It stands already.
                }
            }
        });
    }

    public void speed(PlaybackSpeed speed) {
        Objects.requireNonNull(speed, "speed");
        owner.execute(() -> {
            PlaybackSpeed previous = clock.speed();
            if (previous == speed || view.get().over()) {
                return;
            }
            clock = clock.at(speed, nowNanos.getAsLong());
            // The window to load ahead changes with the speed.
            moveAtNanos = 0L;
            if (publish()) {
                viewer.simulate(state instanceof Playing, speed);
                tell(() -> listener.onSpeedChanged(previous, speed, snapshot()));
            }
        });
    }

    public CompletionStage<PlaybackSnapshot> restart() {
        return seekTo(Duration.ZERO);
    }

    public CompletionStage<PlaybackSnapshot> seekTo(Duration position) {
        long targetNanos = nanos(Objects.requireNonNull(position, "position"));
        return command(answer -> seek(targetNanos, answer));
    }

    public CompletionStage<PlaybackSnapshot> seekBy(Duration delta) {
        long deltaNanos = nanos(Objects.requireNonNull(delta, "delta"));
        return command(answer -> {
            long positionNanos = clock.positionAt(nowNanos.getAsLong());
            // The position is never negative, so only a sum above it can overflow.
            seek(deltaNanos > Long.MAX_VALUE - positionNanos ? Long.MAX_VALUE : positionNanos + deltaNanos, answer);
        });
    }

    /**
     * Switches the recorded world the viewer watches as one operation: what
     * was sent for the old world is taken by the viewer first, then the
     * integration moves the viewer, and the scene of the new world is built at
     * the same position. Seeks that begin meanwhile wait until the viewer's
     * world is settled, so nothing of the old world reaches a viewer that has
     * moved.
     *
     * @param world the recorded world to show
     * @param move moves the viewer; its failure leaves the old world in place
     * @param select checks the viewer's world and plays the tracks of the new
     *               one; its failure fails the playback, because the client may
     *               be in a world the scene cannot be shown in
     */
    public CompletionStage<PlaybackSnapshot> switchWorld(
            String world, Supplier<CompletionStage<Void>> move, Runnable select) {
        WorldChange change = new WorldChange(
                Objects.requireNonNull(world, "world"),
                Objects.requireNonNull(move, "move"),
                Objects.requireNonNull(select, "select"));
        return command(answer -> begin(new Seek(
                clock.positionAt(nowNanos.getAsLong()), Optional.empty(), Optional.of(change), false, answer)));
    }

    /** Fails the playback when the viewer's connection reports an error. */
    public void failFromBridge(Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        owner.execute(() -> fail(failure));
    }

    /**
     * Closes the playback after the commands given before, frees what it held
     * and then reports its end.
     *
     * @return completes once everything is freed
     */
    public CompletionStage<PlaybackSnapshot> close(PlaybackEndReason reason) {
        Objects.requireNonNull(reason, "reason");
        owner.execute(() -> {
            if (publishEnd(PlaybackStatus.CLOSED)) {
                Throwable leftOpen = release(Optional.empty());
                tell(() -> listener.onCompleted(snapshot(), reason, leftOpen));
                answerClosed(leftOpen);
            }
        });
        return closed;
    }

    /**
     * Ends the playback on the calling thread and reports its end before
     * returning; what it held is freed afterwards. For a viewer that leaves the
     * server and for the shutdown of the runtime, where the end must reach
     * listeners in the same server tick.
     *
     * @return completes once everything is freed
     */
    public CompletionStage<PlaybackSnapshot> closeNow(PlaybackEndReason reason) {
        Objects.requireNonNull(reason, "reason");
        if (publishEnd(PlaybackStatus.CLOSED)) {
            tell(() -> listener.onCompleted(snapshot(), reason, null));
            owner.execute(() -> answerClosed(release(Optional.empty())));
        }
        return closed;
    }

    private CompletionStage<PlaybackSnapshot> command(Consumer<CompletableFuture<PlaybackSnapshot>> command) {
        CompletableFuture<PlaybackSnapshot> answer = new CompletableFuture<>();
        owner.execute(() -> {
            if (view.get().over()) {
                answer(answer, new IllegalStateException("the playback is over"));
            } else {
                command.accept(answer);
            }
        });
        return answer;
    }

    // From here on everything runs on the owner's thread.

    /** Does what is due now and tells the owner when to look again. */
    private long pass() {
        if (view.get().over()) {
            return Owner.IDLE;
        }
        long pause = switch (state) {
            case Playing _ -> playOn();
            case Stalled _ -> tryResume();
            default -> Owner.IDLE;
        };
        publish();
        return pause;
    }

    private long playOn() {
        long now = nowNanos.getAsLong();
        if (viewer.outboundBacklog().oldestWait().toNanos() > maximumOutboundDelayNanos) {
            // The frames due wait until the viewer caught up, so what it sees never falls further behind.
            return stall(PlaybackObserver.BufferingCause.VIEWER, now);
        }
        long positionNanos = clock.positionAt(now);
        if (positionNanos >= moveAtNanos) {
            move(positionNanos);
        }
        return switch (emission.showUpTo(positionNanos)) {
            case MORE -> 0L;
            case MISSING -> stall(PlaybackObserver.BufferingCause.DATA, now);
            case COMPLETE -> {
                if (positionNanos < durationNanos) {
                    yield PLAYING_PAUSE_NANOS;
                }
                clock = clock.stopped(now);
                enter(new Ended());
                yield Owner.IDLE;
            }
        };
    }

    private long stall(PlaybackObserver.BufferingCause cause, long now) {
        clock = clock.stopped(now);
        observer.bufferingCause(cause);
        enter(new Stalled());
        return tryResume();
    }

    /** Plays on once enough is loaded and the viewer took everything that was sent. */
    private long tryResume() {
        if (!loaded()) {
            // What is missing is being loaded, and its arrival is the next pass.
            return Owner.IDLE;
        }
        if (viewer.outboundBacklog().operations() > 0) {
            return VIEWER_PAUSE_NANOS;
        }
        start();
        return 0L;
    }

    /** Plays from where the playback stands, at once when it can. */
    private void resume() {
        move(clock.positionNanos());
        if (loaded() && viewer.outboundBacklog().operations() == 0) {
            start();
        } else {
            enter(new Stalled());
        }
    }

    private void start() {
        clock = clock.started(nowNanos.getAsLong());
        enter(new Playing());
    }

    /** Whether everything from what was shown last to the least a replay resumes with is in memory. */
    private boolean loaded() {
        long positionNanos = clock.positionNanos();
        return data.holds(
                Math.min(positionNanos, LiveEmission.unshownFrom(viewer.shownPosition())),
                Math.min(durationNanos, positionNanos + resumeNanos) + 1L);
    }

    private void move(long positionNanos) {
        data.move(positionNanos, clock.speed());
        moveAtNanos = positionNanos + preloadStepNanos;
    }

    private void seek(long targetNanos, CompletableFuture<PlaybackSnapshot> answer) {
        begin(new Seek(
                Math.clamp(targetNanos, 0L, durationNanos),
                Optional.of(Duration.ofNanos(Math.max(0L, targetNanos))),
                Optional.empty(),
                state instanceof Playing || state instanceof Stalled || state instanceof Paused,
                answer));
    }

    /** Begins a seek in place of whatever the playback does. */
    private void begin(Seek seek) {
        boolean play = switch (state) {
            case Opening opening -> opening.play();
            case Seeking seeking -> seeking.play();
            case Playing _, Stalled _ -> true;
            case Paused _, Ended _, Over _ -> false;
        };
        if (state instanceof Seeking replaced) {
            viewer.discardQueuedReplayPackets();
            if (replaced.seek() != moving) {
                answer(replaced.seek(), Optional.empty());
            }
        }
        clock = clock.stopped(nowNanos.getAsLong());
        enter(new Seeking(seek, Step.DRAINING, play));
        onceDelivered(seek, () -> settleWorld(seek));
    }

    /** Goes on once it is known which world the viewer is in. */
    private void settleWorld(Seek seek) {
        if (moving != null) {
            // The viewer of an earlier seek is still on its way.
            state = current().at(Step.MOVING);
        } else if (seek.worldChange.isPresent()) {
            moveViewer(seek);
        } else {
            read(seek);
        }
    }

    /** Goes on once the viewer's connection took what was sent, unless another seek took over. */
    private void onceDelivered(Seek seek, Runnable next) {
        viewer.awaitOutboundIdle().whenComplete((ignored, failure) -> owner.execute(() -> {
            if (!isCurrent(seek)) {
                return;
            }
            if (failure == null) {
                next.run();
            } else {
                fail(failure);
            }
        }));
    }

    private void moveViewer(Seek seek) {
        WorldChange change = seek.worldChange.orElseThrow();
        moving = seek;
        state = current().at(Step.MOVING);
        owner.elsewhere(() -> Background.await(change.move().get()), (ignored, failure) -> {
            if (view.get().over()) {
                return;
            }
            if (failure == null) {
                // The viewer is there; whatever is shown next is shown in the new world.
                change.select().run();
                viewer.viewWorld(change.world());
            } else {
                seek.notMoved = FailureTranslator.unwrap(failure);
            }
            moving = null;
            if (isCurrent(seek)) {
                read(seek);
                return;
            }
            answer(seek, Optional.empty());
            if (current().step() == Step.MOVING) {
                settleWorld(current().seek());
            }
        });
    }

    private void read(Seek seek) {
        state = current().at(Step.READING);
        SceneRoute route = SceneRoute.to(seek.targetNanos, barriers, viewer.shownPosition(), seek.intact);
        owner.elsewhere(route.read(data), (read, failure) -> {
            if (!isCurrent(seek)) {
                return;
            }
            if (failure != null) {
                fail(failure);
                return;
            }
            move(seek.targetNanos);
            read.keep().run();
            route.show(read, viewer);
            state = current().at(Step.DELIVERING);
            onceDelivered(seek, () -> finish(seek));
        });
    }

    private void finish(Seek seek) {
        boolean play = current().play();
        clock = clock.movedTo(seek.targetNanos, nowNanos.getAsLong());
        if (seek.targetNanos >= durationNanos) {
            enter(new Ended());
        } else if (play) {
            resume();
        } else {
            enter(new Paused());
        }
        seek.requested.ifPresent(requested -> tell(() -> listener.onSeeked(requested, snapshot())));
        answer(seek, Optional.empty());
    }

    private Seeking current() {
        return (Seeking) state;
    }

    private boolean isCurrent(Seek seek) {
        return state instanceof Seeking seeking && seeking.seek() == seek && !view.get().over();
    }

    /** Ends the playback because of a failure; the first one counts. */
    private void fail(Throwable cause) {
        Throwable failure = FailureTranslator.unwrap(cause);
        if (publishEnd(PlaybackStatus.FAILED)) {
            Throwable leftOpen = release(Optional.of(failure));
            if (leftOpen != null && leftOpen != failure) {
                failure.addSuppressed(leftOpen);
            }
            tell(() -> listener.onCompleted(snapshot(), PlaybackEndReason.FAILED, failure));
            answerClosed(null);
        }
    }

    /**
     * Frees what the playback held and ends its thread.
     *
     * @param failure why the playback ended, for whoever still waits for a seek
     * @return why something could not be freed, or {@code null}
     */
    private Throwable release(Optional<Throwable> failure) {
        PlaybackState last = state;
        state = new Over(view.get().status());
        if (last instanceof Seeking seeking && seeking.seek() != moving) {
            answer(seeking.seek(), failure);
        }
        if (moving != null) {
            answer(moving, failure);
        }
        Throwable leftOpen = null;
        for (AutoCloseable resource : List.<AutoCloseable>of(data, resources, viewer::close)) {
            try {
                resource.close();
            } catch (Exception unfreed) {
                if (leftOpen == null) {
                    leftOpen = unfreed;
                } else {
                    leftOpen.addSuppressed(unfreed);
                }
            }
        }
        owner.end();
        return leftOpen;
    }

    // Publishing.

    private void enter(PlaybackState next) {
        state = next;
        publish();
    }

    /**
     * Shows other threads what the playback is now and tells the listener what
     * changed.
     *
     * @return whether the playback goes on; nothing is published after its end
     */
    private boolean publish() {
        View previous = view.get();
        if (previous.over()) {
            return false;
        }
        long positionNanos = clock.positionAt(nowNanos.getAsLong());
        View next = new View(state.status(), clock, data.window(positionNanos));
        if (next.equals(previous)) {
            return true;
        }
        if (!view.compareAndSet(previous, next)) {
            // Only the end of the playback is published by another thread.
            return false;
        }
        if (previous.status() != next.status()) {
            // The viewer's client runs while the replay does, and stands otherwise.
            viewer.simulate(state instanceof Playing, clock.speed());
            tell(() -> listener.onStatusChanged(previous.status(), next.status(), snapshot()));
        }
        if (!previous.window().equals(next.window())) {
            tell(() -> listener.onBufferChanged(snapshot()));
        }
        return true;
    }

    /** Publishes the end of the playback, from any thread; whether this call was the one to end it. */
    private boolean publishEnd(PlaybackStatus status) {
        long now = nowNanos.getAsLong();
        View previous = view.getAndUpdate(last -> last.over()
                ? last
                : new View(status, last.clock().stopped(now), last.window()));
        if (previous.over()) {
            return false;
        }
        tell(() -> listener.onStatusChanged(previous.status(), status, snapshot()));
        return true;
    }

    /** A listener that fails must not change the playback. */
    private static void tell(Runnable listener) {
        try {
            listener.run();
        } catch (RuntimeException ignored) {
            // It is told of the next change as well.
        }
    }

    /** Answers a seek with where the playback is now, which is elsewhere when another seek took over. */
    private void answer(Seek seek, Optional<Throwable> failure) {
        if (seek.notMoved != null) {
            answer(seek.answer, seek.notMoved);
        } else if (failure.isPresent()) {
            answer(seek.answer, failure.get());
        } else {
            answer(seek.answer, null);
        }
    }

    private void answerClosed(Throwable failure) {
        answer(closed, failure);
    }

    /** What waits for the answer runs elsewhere, so it cannot hold the playback up. */
    private void answer(CompletableFuture<PlaybackSnapshot> answer, Throwable failure) {
        PlaybackSnapshot now = snapshot();
        Runnable reply = () -> {
            if (failure == null) {
                answer.complete(now);
            } else {
                answer.completeExceptionally(failure);
            }
        };
        try {
            callbacks.execute(reply);
        } catch (RuntimeException shutDown) {
            reply.run();
        }
    }

    private static long nanos(Duration duration) {
        try {
            return duration.toNanos();
        } catch (ArithmeticException beyond) {
            return duration.isNegative() ? Long.MIN_VALUE : Long.MAX_VALUE;
        }
    }
}
