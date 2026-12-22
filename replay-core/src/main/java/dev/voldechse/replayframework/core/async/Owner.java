package dev.voldechse.replayframework.core.async;

import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * The one thread something belongs to. What it owns needs no locks, because
 * nobody else touches it: others hand work to the owner, and what blocks runs
 * elsewhere and comes back to it.
 */
public interface Owner extends Executor {

    /** What a pass returns when only new work gives it something to do. */
    long IDLE = Long.MAX_VALUE;

    /**
     * Sets what the owner does by itself.
     *
     * @param pass runs after every piece of work and returns after how many nanoseconds to run again
     * @param failed is told of anything that work or a pass threw; it must not throw
     */
    void bind(LongSupplier pass, Consumer<Throwable> failed);

    /** Runs work on the owner's thread, after all work handed over before. */
    @Override
    void execute(Runnable work);

    /**
     * Runs work that blocks on another thread and hands its result to the owner.
     *
     * @param work what blocks
     * @param then runs on the owner's thread with the result, or with the failure
     */
    <T> void elsewhere(Callable<T> work, BiConsumer<? super T, Throwable> then);

    /**
     * Ends the owner after the work it is doing; called by that work.
     * Whatever still runs elsewhere is interrupted.
     */
    void end();
}
