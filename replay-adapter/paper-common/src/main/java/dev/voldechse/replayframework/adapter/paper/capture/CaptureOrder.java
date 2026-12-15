package dev.voldechse.replayframework.adapter.paper.capture;

import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** Serializes capture coordinates together with their publication. */
public final class CaptureOrder {
    private final LongSupplier nanoTime;
    private final LongSupplier serverTick;
    private final Object publicationLock = new Object();
    private long sequenceTick = -1L;
    private int nextSequence;

    public CaptureOrder(LongSupplier nanoTime, LongSupplier serverTick) {
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
        this.serverTick = Objects.requireNonNull(serverTick, "serverTick");
    }

    /** Allocates one point and keeps the publication inside the same lock. */
    public void publish(Consumer<CheckpointEncoder.CapturePoint> publication) {
        Objects.requireNonNull(publication, "publication");
        exclusive(publisher -> publisher.publish(publication));
    }

    /**
     * Runs work that may publish zero or more packets while holding the
     * publication lock. Every publication gets its own ordered point.
     */
    public void exclusive(Consumer<Publisher> work) {
        Objects.requireNonNull(work, "work");
        synchronized (publicationLock) {
            work.accept(new Publisher() {
                @Override
                public void publish(Consumer<CheckpointEncoder.CapturePoint> publication) {
                    Objects.requireNonNull(publication, "publication");
                    publication.accept(nextPoint());
                }
            });
        }
    }

    /** Allocates an exclusive checkpoint barrier in publication order. */
    public CheckpointEncoder.CapturePoint barrier() {
        synchronized (publicationLock) {
            return nextPoint();
        }
    }

    /**
     * Publishes packets and allocates the checkpoint barrier in one lock
     * acquisition, so nothing can slip between the flush and the barrier.
     */
    public CheckpointEncoder.CapturePoint barrierAfter(Consumer<Publisher> work) {
        Objects.requireNonNull(work, "work");
        synchronized (publicationLock) {
            work.accept(publication -> publication.accept(nextPoint()));
            return nextPoint();
        }
    }

    /** Allocates points for publications while the capture order lock is held. */
    @FunctionalInterface
    public interface Publisher {
        /** Publishes one callback with a point ordered at the current position. */
        void publish(Consumer<CheckpointEncoder.CapturePoint> publication);
    }

    private CheckpointEncoder.CapturePoint nextPoint() {
        long tick = serverTick.getAsLong();
        if (tick < 0L) {
            throw incompatible("Paper server tick is negative");
        }
        if (tick < sequenceTick) {
            throw incompatible("Paper server tick moved backwards");
        }
        if (tick != sequenceTick) {
            sequenceTick = tick;
            nextSequence = 0;
        }
        if (nextSequence == Integer.MAX_VALUE) {
            throw incompatible("Paper capture sequence overflow");
        }
        return new CheckpointEncoder.CapturePoint(
                nanoTime.getAsLong(), tick, nextSequence++);
    }

    private static IncompatibleAdapterException incompatible(String message) {
        return new IncompatibleAdapterException(message);
    }
}
