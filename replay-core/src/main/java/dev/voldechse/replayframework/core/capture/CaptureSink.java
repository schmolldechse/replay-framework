package dev.voldechse.replayframework.core.capture;

import dev.voldechse.replayframework.api.id.RecordingSessionId;
import java.util.Optional;

/**
 * Non-blocking destination for one recording session in the central capture route.
 *
 * <p>Implementations are called from a Netty event loop and must perform only
 * bounded in-memory work. Queue reservation and overflow reporting remain the
 * responsibility of the recording session.</p>
 */
public interface CaptureSink {

    /** Returns the unique recording session represented by this sink. */
    RecordingSessionId sessionId();

    /**
     * Resolves the packet's scope and capture policy into the captured packet
     * with its final track route, or empty when this session does not record
     * it.
     */
    Optional<CapturedPacket> resolve(CapturedPacket packet);

    /** Enqueues an accepted packet without blocking the caller. */
    void enqueue(CapturedPacket packet);
}
