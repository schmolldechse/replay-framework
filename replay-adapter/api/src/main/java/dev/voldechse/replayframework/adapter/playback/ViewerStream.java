package dev.voldechse.replayframework.adapter.playback;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.PlaybackEmissionMode;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.concurrent.CompletionStage;

/** Writes replay frames to one viewer and keeps the viewer's client apart from the live world. */
public interface ViewerStream {

    /** Activates live replay-packet suppression after observer placement. */
    void activateReplayIsolation();

    /**
     * Sends one validated clientbound replay frame during playback.
     *
     * @param frame raw frame from the matching adapter format
     * @throws IncompatibleAdapterException when the frame is unknown or blocked
     * @throws IllegalStateException after the bridge was closed
     */
    void send(RawPacketFrame frame);

    /**
     * Enqueues an ordered batch for one emission purpose. During
     * reconstruction only packets that restore state are sent.
     *
     * @param frames ordered frames from the matching adapter format
     * @param mode live playback or state reconstruction
     */
    void sendBatch(List<RawPacketFrame> frames, PlaybackEmissionMode mode);

    /**
     * Clears the current replay view using adapter-valid clientbound packets.
     *
     * @throws IllegalStateException after the bridge was closed
     */
    void resetView();

    /**
     * Completes once every view packet queued before was accepted by the
     * viewer's connection and the connection is writable again, so what
     * is left on its way to the client is bounded by the connection's
     * write buffer.
     *
     * @return completes when the viewer's output is idle; fails when the
     *         queued packets were discarded or the connection closed
     */
    CompletionStage<Void> awaitOutboundIdle();

    /**
     * Discards replay packets that were queued before a superseding seek.
     * Only packets the connection has not accepted yet wait in the queue;
     * those it accepted are not discarded.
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
