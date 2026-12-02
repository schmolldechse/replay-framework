package dev.voldechse.replayframework.api.diagnostics.inspect;

import java.util.Objects;
import java.util.Optional;

/**
 * The metadata of a recorded packet.
 *
 * @param ref its position
 * @param elapsedNanos recording time
 * @param serverTick server tick at capture
 * @param sequence order within the tick
 * @param packetId numeric packet ID
 * @param name packet name, or {@code #id} when nothing names it
 * @param disposition how the adapter treats the type, for example
 *                    {@code STATEFUL}; empty without a matching adapter
 * @param payloadBytes payload length
 */
public record PacketSummary(
        PacketRef ref,
        long elapsedNanos,
        long serverTick,
        int sequence,
        int packetId,
        String name,
        Optional<String> disposition,
        int payloadBytes) {

    /** Validates the required values. */
    public PacketSummary {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(disposition, "disposition");
    }
}
