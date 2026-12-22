package dev.voldechse.replayframework.core.failure;

import dev.voldechse.replayframework.api.failure.ReplayException;
import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayFailureException;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.CorruptReplayException;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.UnsupportedReplayFormatException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;

/**
 * The one place where failures of the replay format and of file access become
 * the failures of the public API. Every public stage that reads a replay ends
 * here.
 */
public final class FailureTranslator {
    private FailureTranslator() {
    }

    /**
     * The public form of a failure. A failure that already is one, and a
     * failure that reports a mistake of the caller or of this framework, is
     * returned as it is, without completion wrappers.
     */
    public static Throwable translate(ReplayId replayId, Throwable failure) {
        Throwable cause = unwrap(failure);
        if (cause instanceof ReplayException) {
            return cause;
        }
        if (cause instanceof UnsupportedReplayFormatException unsupported) {
            return new IncompatibleReplayException(replayId, unsupported.unknownFeatures().isEmpty()
                    ? new ReplayCompatibility.UnsupportedFormat(
                            unsupported.version(), unsupported.artifact().current())
                    : ReplayCompatibility.UnknownRequiredFeatures.of(unsupported.unknownFeatures()));
        }
        if (cause instanceof CorruptReplayArtifactException) {
            return new CorruptReplayException("replay " + replayId + ": " + cause.getMessage(), cause);
        }
        if (cause instanceof IOException || cause instanceof UncheckedIOException) {
            return ReplayStorageException.storage("replay " + replayId + " could not be read or written", cause);
        }
        return cause;
    }

    /** The same stage, failing with the public form of its failure. */
    public static <T> CompletionStage<T> translated(ReplayId replayId, CompletionStage<T> stage) {
        CompletableFuture<T> result = new CompletableFuture<>();
        stage.whenComplete((value, failure) -> {
            if (failure == null) {
                result.complete(value);
            } else {
                result.completeExceptionally(translate(replayId, failure));
            }
        });
        return result;
    }

    /** The classification that events report for a failure. */
    public static ReplayFailureCode codeOf(ReplayId replayId, Throwable failure) {
        return translate(replayId, failure) instanceof ReplayFailureException classified
                ? classified.code()
                : ReplayFailureCode.INTERNAL_ERROR;
    }

    /** The reason of a failure without the wrappers of a completion. */
    public static Throwable unwrap(Throwable failure) {
        Throwable current = failure;
        while ((current instanceof CompletionException || current instanceof ExecutionException)
                && current.getCause() != null) {
            current = current.getCause();
        }
        return current;
    }
}
