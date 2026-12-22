package dev.voldechse.replayframework.format;

import java.util.Objects;

/**
 * One recorded packet and when it was captured. What it belongs to is not
 * part of it: that is its track, which says the world and what the packet IDs
 * mean.
 *
 * <p>The frames of a recording are ordered by time, server tick and sequence,
 * across all of its tracks.</p>
 *
 * @param elapsedNanos time since the start of the recording in nanoseconds
 * @param serverTick server tick at capture time
 * @param sequence sequence within the server tick
 * @param packetId what the payload is; in tracks of packets the ID of a clientbound PLAY packet
 * @param payload the packet without its ID, before transport compression and encryption
 */
public record RawPacketFrame(
        long elapsedNanos,
        long serverTick,
        int sequence,
        int packetId,
        PacketPayload payload) {

    /** Validates the coordinates and the packet ID. */
    public RawPacketFrame {
        if (elapsedNanos < 0) {
            throw new IllegalArgumentException("elapsedNanos must not be negative");
        }
        if (serverTick < 0) {
            throw new IllegalArgumentException("serverTick must not be negative");
        }
        if (sequence < 0) {
            throw new IllegalArgumentException("sequence must not be negative");
        }
        if (packetId < 0) {
            throw new IllegalArgumentException("packetId must not be negative");
        }
        Objects.requireNonNull(payload, "payload");
    }

    /**
     * A packet that describes a state instead of something that happened, as
     * in a checkpoint. It has no time; its place among the others orders it.
     */
    public static RawPacketFrame untimed(int packetId, PacketPayload payload) {
        return new RawPacketFrame(0L, 0L, 0, packetId, payload);
    }

    @Override
    public String toString() {
        return "RawPacketFrame[elapsedNanos=" + elapsedNanos
                + ", serverTick=" + serverTick
                + ", sequence=" + sequence
                + ", packetId=" + packetId
                + ", payloadLength=" + payload.length()
                + "]";
    }
}
