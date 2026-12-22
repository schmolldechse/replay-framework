package dev.voldechse.replayframework.adapter.paper.argus.sink;

import dev.voldechse.replayframework.adapter.capture.CaptureSubject;
import java.util.UUID;

/** Receives the subject state and presence observations of a watch. */
public interface SubjectStateSink {

    /**
     * Publishes that a subject became part of the watch's recording or left
     * it, on the server thread. It comes before the first packet of its state
     * and after the last.
     *
     * @param observationId identity of the watch the subject belongs to
     * @param subject the subject
     * @param present {@code true} when it entered, {@code false} when it left
     */
    void presence(UUID observationId, CaptureSubject subject, boolean present);

    /**
     * Publishes one native packet of a subject's state on the server thread.
     *
     * @param observationId identity of the watch the subject belongs to
     * @param subject the subject
     * @param packet native packet object
     */
    void state(UUID observationId, CaptureSubject subject, Object packet);
}
