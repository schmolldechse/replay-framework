package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CheckpointEncoder;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/**
 * Adapter-neutral checkpoint trigger and ordinal state machine for one
 * recording session.
 */
final class CheckpointScheduler {
    private final long intervalNanos;
    private final CheckpointEncoder encoder;
    private final CheckpointRequestSource requestSource;
    private long nextDueNanos;
    private long lastObservedElapsedNanos = -1L;
    private long lastObservedServerTick = -1L;
    private Point pendingPoint;
    private long lastWrittenElapsedNanos = -1L;
    private long lastWrittenServerTick = -1L;
    private int nextOrdinal;

    CheckpointScheduler(
            Duration interval,
            CheckpointEncoder encoder,
            CheckpointRequestSource requestSource) {
        Objects.requireNonNull(interval, "interval");
        if (interval.isZero() || interval.isNegative()) {
            throw new IllegalArgumentException("checkpoint interval must be positive");
        }
        try {
            intervalNanos = interval.toNanos();
        } catch (ArithmeticException overflow) {
            throw new IllegalArgumentException(
                    "checkpoint interval must be representable in nanoseconds", overflow);
        }
        if (intervalNanos <= 0L) {
            throw new IllegalArgumentException("checkpoint interval must be positive");
        }
        this.encoder = Objects.requireNonNull(encoder, "encoder");
        this.requestSource = Objects.requireNonNull(requestSource, "requestSource");
        nextDueNanos = intervalNanos;
    }

    /** Creates one regular request when the next interval has been reached. */
    Optional<CheckpointEncoder.CheckpointRequest> dueForFrame(CaptureBridge.CapturePacket packet) {
        Objects.requireNonNull(packet, "packet");
        return dueForElapsed(packet.captureTimeNanos(), packet.serverTick());
    }

    /** Package-internal variant used after the session clock was rebased. */
    Optional<CheckpointEncoder.CheckpointRequest> dueForElapsed(
            long elapsedNanos,
            long serverTick) {
        validateObservedPoint(elapsedNanos, serverTick);
        if (elapsedNanos < nextDueNanos) {
            return Optional.empty();
        }
        advanceDue(elapsedNanos);
        Point point = new Point(elapsedNanos, serverTick);
        if (isAlreadyPendingOrWritten(point)) {
            return Optional.empty();
        }
        pendingPoint = point;
        return Optional.of(requestSource.create());
    }

    /** Encodes through the adapter port; the caller controls the execution thread. */
    CompletionStage<CheckpointEncoder.CheckpointCapture> capture(
            CheckpointEncoder.CheckpointRequest request) {
        Objects.requireNonNull(request, "request");
        return encoder.capture(request);
    }

    /** The request of the first checkpoint, which starts the recording. */
    CheckpointEncoder.CheckpointRequest first() {
        return requestSource.create();
    }

    /** Commits one checkpoint only after its atomic file write succeeded. */
    void markWritten(int ordinal, long elapsedNanos, long serverTick) {
        if (serverTick < 0L) {
            throw new IllegalArgumentException("serverTick must not be negative");
        }
        if (ordinal != nextOrdinal) {
            throw new IllegalArgumentException(
                    "checkpoint ordinal is not the next session ordinal: " + ordinal);
        }
        if (isBefore(elapsedNanos, serverTick,
                lastWrittenElapsedNanos, lastWrittenServerTick)) {
            throw new IllegalArgumentException("checkpoint time or tick moved backwards");
        }
        if (pendingPoint != null
                && isBefore(elapsedNanos, serverTick,
                pendingPoint.elapsedNanos, pendingPoint.serverTick)) {
            throw new IllegalArgumentException("written checkpoint precedes its pending trigger");
        }
        try {
            nextOrdinal = Math.addExact(nextOrdinal, 1);
        } catch (ArithmeticException overflow) {
            throw new IllegalStateException("checkpoint ordinal overflow", overflow);
        }
        lastWrittenElapsedNanos = elapsedNanos;
        lastWrittenServerTick = serverTick;
        if (nextDueNanos <= elapsedNanos) {
            advanceDue(elapsedNanos);
        }
        lastObservedElapsedNanos = Math.max(lastObservedElapsedNanos, elapsedNanos);
        if (lastObservedElapsedNanos == elapsedNanos) {
            lastObservedServerTick = Math.max(lastObservedServerTick, serverTick);
        }
        pendingPoint = null;
    }

    /** Forgets a requested barrier that will not be written. */
    void abandonPending() {
        pendingPoint = null;
    }

    int nextOrdinal() {
        return nextOrdinal;
    }

    private void validateObservedPoint(long elapsedNanos, long serverTick) {
        if (elapsedNanos < 0L || serverTick < 0L) {
            throw new IllegalArgumentException("checkpoint point must not be negative");
        }
        if (lastObservedElapsedNanos >= 0L
                && isBefore(elapsedNanos, serverTick,
                lastObservedElapsedNanos, lastObservedServerTick)) {
            throw new IllegalArgumentException("checkpoint trigger moved backwards: " + elapsedNanos + "/" + serverTick + " after " + lastObservedElapsedNanos + "/" + lastObservedServerTick);
        }
        lastObservedElapsedNanos = elapsedNanos;
        lastObservedServerTick = serverTick;
    }

    private void advanceDue(long elapsedNanos) {
        long due = nextDueNanos;
        while (due <= elapsedNanos && due <= Long.MAX_VALUE - intervalNanos) {
            due += intervalNanos;
        }
        nextDueNanos = due > elapsedNanos ? due : Long.MAX_VALUE;
    }

    private boolean isAlreadyPendingOrWritten(Point point) {
        return point.equals(pendingPoint)
                || (lastWrittenElapsedNanos >= 0L
                && point.elapsedNanos == lastWrittenElapsedNanos
                && point.serverTick == lastWrittenServerTick);
    }

    private static boolean isBefore(
            long elapsedNanos,
            long serverTick,
            long previousElapsedNanos,
            long previousServerTick) {
        return elapsedNanos < previousElapsedNanos
                || (elapsedNanos == previousElapsedNanos && serverTick < previousServerTick);
    }

    private record Point(long elapsedNanos, long serverTick) {
    }
}

@FunctionalInterface
interface CheckpointRequestSource {
    CheckpointEncoder.CheckpointRequest create();
}
