package dev.voldechse.replayframework.adapter.playback;

import dev.voldechse.replayframework.adapter.playback.viewer.OutboundBacklog;
import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.adapter.playback.viewer.ShownPosition;
import dev.voldechse.replayframework.adapter.playback.viewer.ShownScene;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;

/**
 * A playback bridge for tests that does nothing: it shows no scene and
 * sends nothing. Tests override what they observe.
 */
public class StubPlaybackBridge implements PlaybackBridge {

    private volatile ShownPosition position = ShownPosition.START;

    @Override
    public void setIdentityContext(PlaybackIdentityContext context) {
    }

    @Override
    public void setFailureHandler(Consumer<Throwable> failureHandler) {
    }

    @Override
    public void activateReplayIsolation() {
    }

    @Override
    public final void show(List<RawPacketFrame> frames, PlaybackEmissionMode mode, ShownPosition through) {
        deliver(List.copyOf(frames), mode);
        position = through;
    }

    @Override
    public final void rebuild(List<RawPacketFrame> frames, ShownPosition through) {
        resetView();
        deliver(List.copyOf(frames), PlaybackEmissionMode.RECONSTRUCTION);
        position = through;
    }

    @Override
    public ShownPosition shownPosition() {
        return position;
    }

    /** Sets how far the viewer was served, as if frames up to there were shown. */
    public final void shownAt(ShownPosition shown) {
        position = shown;
    }

    /** What tests observe: the frames handed over, in order. */
    protected void deliver(List<RawPacketFrame> frames, PlaybackEmissionMode mode) {
    }

    /** What tests observe: the view was cleared for a rebuild. */
    protected void resetView() {
    }

    @Override
    public CompletionStage<Void> awaitOutboundIdle() {
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void discardQueuedReplayPackets() {
    }

    @Override
    public OutboundBacklog outboundBacklog() {
        return OutboundBacklog.EMPTY;
    }

    @Override
    public void viewWorld(String recordedWorld) {
    }

    @Override
    public void simulate(boolean running, PlaybackSpeed speed) {
    }

    @Override
    public ShownScene shown() {
        return new ShownScene(position, Optional.empty(), List.of(), id -> Optional.empty());
    }

    @Override
    public void setInteractionHandler(Consumer<EntityInteraction> handler) {
    }

    @Override
    public void setBlockInteractionHandler(Consumer<BlockInteraction> handler) {
    }

    @Override
    public void close() {
    }
}
