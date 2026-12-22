package dev.voldechse.replayframework.adapter.capture;

import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.format.PacketPayload;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * One clientbound {@code PLAY} packet.
 *
 * @param at when it was captured
 * @param observation the scene observation whose recording it belongs to
 * @param target the track it belongs to
 * @param disposition the verified category of the packet
 * @param chat the text of a chat message, for the recording's chat filter; empty for other packets
 * @param packetId adapter-specific clientbound packet ID
 * @param payload payload before transport compression and encryption
 */
public record CapturedPacket(
        CapturePoint at,
        UUID observation,
        TrackTarget target,
        PacketDisposition disposition,
        Optional<String> chat,
        int packetId,
        PacketPayload payload) implements CaptureEvent {

    public CapturedPacket {
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(observation, "observation");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(disposition, "disposition");
        Objects.requireNonNull(chat, "chat");
        if (packetId < 0) {
            throw new IllegalArgumentException("packetId must not be negative");
        }
        Objects.requireNonNull(payload, "payload");
    }

    @Override
    public int payloadBytes() {
        return payload.length();
    }
}
