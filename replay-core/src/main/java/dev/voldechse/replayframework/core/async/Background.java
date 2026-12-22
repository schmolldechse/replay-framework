package dev.voldechse.replayframework.core.async;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.failure.FailureTranslator;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;

/**
 * The border between callers that must not wait and the framework, whose work
 * blocks on virtual threads.
 *
 * <p>The public API returns stages, because an integration calls it from the
 * server thread; {@link #supply} makes one from blocking work. Behind that
 * border code is written as it runs, one step after the other. It uses
 * {@link #await} where it depends on something that answers later, such as
 * the server thread.</p>
 */
public final class Background {

    private Background() {
    }

    /** Runs work elsewhere. The stage fails with what the work threw, not with a wrapper around it. */
    public static <T> CompletionStage<T> supply(Executor executor, Callable<T> work) {
        CompletableFuture<T> result = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                try {
                    result.complete(work.call());
                } catch (Throwable failure) {
                    result.completeExceptionally(failure);
                }
            });
        } catch (RuntimeException rejected) {
            result.completeExceptionally(rejected);
        }
        return result;
    }

    /** Like {@link #supply(Executor, Callable)}, failing with the public form of a failure to read a replay. */
    public static <T> CompletionStage<T> supply(Executor executor, ReplayId replayId, Callable<T> work) {
        return FailureTranslator.translated(replayId, supply(executor, work));
    }

    /**
     * Waits for a stage; only on a virtual thread. A failure is thrown as it is.
     *
     * @throws InterruptedIOException when the waiting thread is interrupted
     */
    public static <T> T await(CompletionStage<T> stage) throws IOException {
        try {
            return stage.toCompletableFuture().get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("interrupted while waiting");
        } catch (ExecutionException failure) {
            throw rethrow(failure);
        }
    }

    /** Throws the reason of a failure without completion wrappers; it never returns. */
    static RuntimeException rethrow(Throwable failure) throws IOException {
        switch (FailureTranslator.unwrap(failure)) {
            case IOException io -> throw io;
            case RuntimeException runtime -> throw runtime;
            case Error error -> throw error;
            case Throwable other -> throw new CompletionException(other);
        }
    }
}
