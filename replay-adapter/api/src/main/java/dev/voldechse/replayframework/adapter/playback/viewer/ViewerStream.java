package dev.voldechse.replayframework.adapter.playback.viewer;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.concurrent.CompletionStage;

/** Writes replay frames to one viewer and keeps the viewer's client apart from the live world. */
public interface ViewerStream {

    /** Activates live replay-packet suppression after observer placement. */
    void activateReplayIsolation();

    /**
     * Hands frames to the viewer when the playback reaches them and applies them to the viewer's
     * scene. The scene and {@code through} change together. Every frame up to {@code
     * through.positionNanos()} was handed over after the call.
     *
     * @param frames ordered frames from the matching adapter format
     * @param mode live playback or state reconstruction
     * @param through how far the viewer is served once the frames are handed over
     * @throws IncompatibleAdapterException when a frame is unknown or blocked
     * @throws IllegalStateException after the bridge was closed
     */
    void show(List<RawPacketFrame> frames, PlaybackEmissionMode mode, ShownPosition through);

    /**
     * Replaces the viewer's view: clears it with adapter-valid clientbound
     * packets and hands the frames that rebuild it. Until the call returns,
     * {@link #shownPosition()} still describes the old view. Afterwards it
     * describes the new one.
     *
     * @param frames ordered checkpoint and delta frames
     * @param through how far the rebuilt view is served
     * @throws IllegalStateException after the bridge was closed
     */
    void rebuild(List<RawPacketFrame> frames, ShownPosition through);

    /**
     * What the frames handed over show the viewer, as one consistent copy at
     * the position it was served up to.
     */
    ShownScene shown();

    /**
     * The position up to which the viewer has received frames.
     *
     * @return the position now
     */
    ShownPosition shownPosition();

    /**
     * Completes once every view packet queued before was accepted by the
     * viewer's connection and the connection is writable again, so what
     * is left on its way to the client is bounded by the connection's
     * write buffer.
     *
     * @return completes when the viewer's output is idle, fails when the
     *         queued packets were discarded or the connection closed
     */
    CompletionStage<Void> awaitOutboundIdle();

    /**
     * Discards replay packets that were queued before a superseding seek.
     * Only packets the connection has not accepted yet wait in the queue.
     * Those it accepted are not discarded.
     */
    void discardQueuedReplayPackets();

    /**
     * Returns what waits for the viewer's connection. The playback pauses
     * when its oldest operation waited too long, and the measurements report
     * it.
     *
     * @return the backlog now
     */
    OutboundBacklog outboundBacklog();
}
