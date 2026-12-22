package dev.voldechse.replayframework.adapter.capture;

import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.format.PacketPayload;
import java.util.Optional;
import java.util.UUID;

/** Captured events for tests that care about only some of their facts. */
public final class TestEvents {

    /** The observation of events that name none. */
    public static final UUID OBSERVATION = new UUID(0L, 0L);

    private TestEvents() {
    }

    /** A stateful packet of the global scene. */
    public static CapturedPacket packet(long time, long tick, int sequence, int packetId, byte[] payload) {
        return packet(time, tick, sequence, new TrackTarget.Global(), packetId, payload);
    }

    /** A stateful packet of a track. */
    public static CapturedPacket packet(
            long time, long tick, int sequence, TrackTarget target, int packetId, byte[] payload) {
        return new CapturedPacket(
                new CapturePoint(time, tick, sequence), OBSERVATION, target, PacketDisposition.STATEFUL,
                Optional.empty(), packetId, PacketPayload.copyOf(payload));
    }

    /** A subject entering or leaving the recording. */
    public static SubjectPresence presence(
            long time, long tick, int sequence, CaptureSubject subject, boolean present) {
        return new SubjectPresence(
                new CapturePoint(time, tick, sequence), OBSERVATION, new TrackTarget.Subject(subject), present);
    }
}
