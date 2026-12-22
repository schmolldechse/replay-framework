package dev.voldechse.replayframework.core.recording;

import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.capture.CaptureRouter;
import dev.voldechse.replayframework.core.recording.session.RecordingCoordinator;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;

/** Owns installation and removal of the single adapter capture route. */
public final class RecordingRuntimeLifecycle {
    private final ReplayAdapter adapter;
    private final CaptureRouter captureRouter;
    private final RecordingCoordinator coordinator;
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    public RecordingRuntimeLifecycle(
            ReplayAdapter adapter,
            CaptureRouter captureRouter,
            RecordingCoordinator coordinator) {
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.captureRouter = Objects.requireNonNull(captureRouter, "captureRouter");
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
    }

    /** Installs the adapter hook exactly once. */
    public void start() {
        if (closed.get()) {
            throw new IllegalStateException("recording runtime lifecycle is closed");
        }
        if (!started.compareAndSet(false, true)) {
            return;
        }
        try {
            adapter.captureBridge().install(
                    captureRouter,
                    coordinator::onAdapterFailure);
        } catch (Throwable failure) {
            started.set(false);
            throw failure;
        }
    }

    /**
     * Ends every recording because the server stops. Nothing is captured any
     * more when this waits for the recordings to be published. Blocks.
     *
     * @throws IOException when a publication failed
     */
    public void shutdownForServer() throws IOException {
        closed.set(true);
        CompletionStage<Void> finished = coordinator.stopForServer();
        uninstallCaptureRoute();
        Background.await(finished);
    }

    /** Fails what is still recording when the time for the shutdown is up. Blocks. */
    public void failOutstandingForShutdownTimeout() {
        closed.set(true);
        coordinator.failOutstandingForShutdownTimeout();
    }

    private void uninstallCaptureRoute() {
        try {
            if (started.compareAndSet(true, false)) {
                adapter.captureBridge().uninstall();
            }
        } finally {
            captureRouter.close();
        }
    }
}
