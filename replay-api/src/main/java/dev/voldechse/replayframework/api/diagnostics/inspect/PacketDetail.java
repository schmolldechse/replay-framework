package dev.voldechse.replayframework.api.diagnostics.inspect;

import java.util.Objects;
import java.util.Optional;

/**
 * A packet with what it carries.
 *
 * @param summary its metadata
 * @param world world of the packet, when it belongs to one
 * @param payload the first bytes of the payload, up to {@value #MAX_PAYLOAD}
 * @param fields the decoded packet; empty when it could not be decoded
 * @param undecoded why there are no fields
 */
public record PacketDetail(
        PacketSummary summary,
        Optional<String> world,
        byte[] payload,
        Optional<PacketField> fields,
        Optional<String> undecoded) {

    /** Most payload bytes a detail holds. */
    public static final int MAX_PAYLOAD = 64 * 1024;

    /** Copies the payload. */
    public PacketDetail {
        Objects.requireNonNull(summary, "summary");
        Objects.requireNonNull(world, "world");
        payload = payload.clone();
        Objects.requireNonNull(fields, "fields");
        Objects.requireNonNull(undecoded, "undecoded");
    }

    /**
     * The payload bytes held here.
     *
     * @return a copy
     */
    @Override
    public byte[] payload() {
        return payload.clone();
    }

    /**
     * Whether the payload is longer than the bytes held here.
     *
     * @return whether the payload was cut
     */
    public boolean payloadTruncated() {
        return summary.payloadBytes() > payload.length;
    }
}
