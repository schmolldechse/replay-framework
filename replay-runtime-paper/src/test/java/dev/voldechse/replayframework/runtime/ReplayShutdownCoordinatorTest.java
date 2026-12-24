package dev.voldechse.replayframework.runtime;

import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnosticsSnapshot;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayShutdownCoordinatorTest {

    @Test
    void shutdownIsIdempotentAndClosesResourcesAfterSuccessfulPhases() {
        Steps steps = new Steps();
        ReplayShutdownCoordinator coordinator = new ReplayShutdownCoordinator(
                Duration.ofSeconds(10), steps, ReplayShutdownCoordinatorTest::snapshot);

        CompletableFuture<ReplayShutdownCoordinator.ShutdownResult> first =
                coordinator.shutdown().toCompletableFuture();
        assertSame(first, coordinator.shutdown().toCompletableFuture());
        ReplayShutdownCoordinator.ShutdownResult result = coordinator.await().orElseThrow();

        assertTrue(result.completedWithinTimeout());
        assertEquals(Set.of("recording", "playback"), Set.copyOf(steps.calls.subList(0, 2)));
        assertEquals(List.of("leases", "resources"), steps.calls.subList(2, steps.calls.size()));
    }

    @Test
    void timeoutFailsOutstandingRecordingsBeforeSharedResourcesClose() {
        Steps steps = new Steps() {
            @Override
            public void endRecordings() throws InterruptedException {
                super.endRecordings();
                new CountDownLatch(1).await();
            }
        };
        ReplayShutdownCoordinator coordinator = new ReplayShutdownCoordinator(
                Duration.ofMillis(20), steps, ReplayShutdownCoordinatorTest::snapshot);

        ReplayShutdownCoordinator.ShutdownResult result = coordinator.await().orElseThrow();

        assertFalse(result.completedWithinTimeout());
        assertEquals(Set.of("recording", "playback"), Set.copyOf(steps.calls.subList(0, 2)));
        assertEquals(List.of("fail", "leases", "resources"), steps.calls.subList(2, steps.calls.size()));
    }

    @Test
    void aFailedStepDoesNotKeepTheNextOnesFromRunning() {
        Steps steps = new Steps() {
            @Override
            public void releaseLeases() {
                super.releaseLeases();
                throw new IllegalStateException("the database is away");
            }
        };

        new ReplayShutdownCoordinator(Duration.ofSeconds(10), steps, ReplayShutdownCoordinatorTest::snapshot)
                .await().orElseThrow();

        assertEquals("resources", steps.calls.getLast());
    }

    /** Writes down which steps ran. */
    private static class Steps implements ReplayShutdownCoordinator.ShutdownActions {
        final List<String> calls = new CopyOnWriteArrayList<>();

        @Override
        public void endRecordings() throws InterruptedException {
            calls.add("recording");
        }

        @Override
        public void failOutstandingRecordings() {
            calls.add("fail");
        }

        @Override
        public void endPlaybacks() {
            calls.add("playback");
        }

        @Override
        public void releaseLeases() {
            calls.add("leases");
        }

        @Override
        public void closeSharedResources() {
            calls.add("resources");
        }
    }

    private static ReplayDiagnosticsSnapshot snapshot() {
        return new ReplayDiagnosticsSnapshot(
                java.time.Instant.now(),
                List.of(),
                List.of(),
                0L,
                0L,
                0L,
                0L,
                0L,
                Optional.empty());
    }
}
