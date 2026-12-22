package dev.voldechse.replayframework.core.playback.buffer;

import java.util.concurrent.atomic.AtomicLong;

/**
 * The decoded-frame memory of one playback session, shared by the buffers
 * of all its tracks. A dense track may then use what quiet tracks leave
 * free, instead of each track being held to its own share.
 */
public final class MemoryBudget {

    private final long limitBytes;
    private final AtomicLong usedBytes = new AtomicLong();

    /**
     * Creates a budget.
     *
     * @param limitBytes the most bytes the session's buffers may account for
     */
    public MemoryBudget(long limitBytes) {
        if (limitBytes <= 0L) {
            throw new IllegalArgumentException("limitBytes must be positive");
        }
        this.limitBytes = limitBytes;
    }

    /** The most bytes the session's buffers may account for. */
    public long limitBytes() {
        return limitBytes;
    }

    /** The bytes the session's buffers account for now. */
    public long usedBytes() {
        return usedBytes.get();
    }

    /** Whether the buffers account for more than the limit. */
    boolean exceeded() {
        return usedBytes.get() > limitBytes;
    }

    void add(long bytes) {
        usedBytes.addAndGet(bytes);
    }

    void release(long bytes) {
        usedBytes.addAndGet(-bytes);
    }
}
