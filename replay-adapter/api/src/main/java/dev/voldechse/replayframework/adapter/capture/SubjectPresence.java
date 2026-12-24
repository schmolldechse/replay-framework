package dev.voldechse.replayframework.adapter.capture;

import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import java.util.Objects;
import java.util.UUID;

/**
 * A subject became part of a recording or left it. It comes before the first
 * state of the subject and after the last.
 *
 * @param at when it happened
 * @param observation the scene observation whose recording it belongs to
 * @param target the subject's track
 * @param present {@code true} when the subject entered, {@code false} when it left
 */
public record SubjectPresence(CapturePoint at, UUID observation, TrackTarget.Subject target, boolean present)
        implements CaptureEvent {

    public SubjectPresence {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(observation, "observation");
        Objects.requireNonNull(target, "target");
    }

    @Override
    public PacketDisposition disposition() {
        return PacketDisposition.STATEFUL;
    }

    @Override
    public int payloadBytes() {
        return 0;
    }
}
