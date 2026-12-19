package dev.voldechse.replayframework.core.failure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.api.failure.ReplayFailureCode;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.CorruptReplayException;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import dev.voldechse.replayframework.format.ReplayFormatVersions;
import dev.voldechse.replayframework.format.UnsupportedReplayFormatException;
import java.io.IOException;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;

class FailureTranslatorTest {

    private static final ReplayId REPLAY = ReplayId.random();

    @Test
    void theFailuresOfTheFormatAndOfFilesBecomeApiFailures() {
        Throwable unsupported = FailureTranslator.translate(REPLAY, new CompletionException(
                new UnsupportedReplayFormatException(ReplayFormatVersions.Artifact.MANIFEST, 99)));
        assertInstanceOf(ReplayCompatibility.UnsupportedFormat.class,
                assertInstanceOf(IncompatibleReplayException.class, unsupported).compatibility());

        Throwable missingFeature = FailureTranslator.translate(REPLAY,
                new UnsupportedReplayFormatException(Set.of("voice")));
        assertEquals(ReplayCompatibility.UnknownRequiredFeatures.of(Set.of("voice")),
                assertInstanceOf(IncompatibleReplayException.class, missingFeature).compatibility());

        assertInstanceOf(CorruptReplayException.class,
                FailureTranslator.translate(REPLAY, new CorruptReplayArtifactException("digest")));
        assertEquals(ReplayFailureCode.STORAGE_ERROR,
                assertInstanceOf(ReplayStorageException.class,
                        FailureTranslator.translate(REPLAY, new IOException("disk"))).code());
    }

    @Test
    void apiFailuresAndMistakesPassUnchangedWithoutWrappers() {
        ReplayNotFoundException missing = new ReplayNotFoundException(REPLAY);
        IllegalArgumentException mistake = new IllegalArgumentException("wrong");

        assertSame(missing, FailureTranslator.translate(REPLAY, new CompletionException(missing)));
        assertSame(mistake, FailureTranslator.translate(REPLAY, mistake));
        assertEquals(ReplayFailureCode.INTERNAL_ERROR, FailureTranslator.codeOf(REPLAY, mistake));
    }

    @Test
    void aTranslatedStageFailsWithThePublicFailure() {
        var stage = FailureTranslator.translated(REPLAY,
                CompletableFuture.failedFuture(new CorruptReplayArtifactException("digest")));

        CompletionException failure = assertThrows(CompletionException.class,
                () -> stage.toCompletableFuture().join());
        assertInstanceOf(CorruptReplayException.class, failure.getCause());
    }
}
