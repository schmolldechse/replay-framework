package dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of one decoded packet implementation at the neutral-observer boundary.
 *
 * <p>{@code outputType} is empty when the rebuilt packet uses the source
 * descriptor. Definitions that transform one native packet into another
 * registered packet type name that type, so the adapter can validate and
 * encode it through the target definition.</p>
 */
public record PacketRewriteResult(
        Decision decision,
        Optional<Object> packet,
        Optional<String> outputType,
        String reason) {

    /** Keeps the original same-packet emission contract source-compatible. */
    public PacketRewriteResult(Decision decision, Optional<Object> packet, String reason) {
        this(decision, packet, Optional.empty(), reason);
    }

    public PacketRewriteResult {
        Objects.requireNonNull(decision, "decision");
        packet = Objects.requireNonNull(packet, "packet");
        outputType = Objects.requireNonNull(outputType, "outputType");
        reason = Objects.requireNonNull(reason, "reason");
        if ((decision == Decision.SEND) != packet.isPresent()) {
            throw new IllegalArgumentException("only SEND may carry a packet");
        }
        if (outputType.isPresent() && decision != Decision.SEND) {
            throw new IllegalArgumentException("only SEND may declare an output type");
        }
    }

    public static PacketRewriteResult send(Object packet) {
        return new PacketRewriteResult(
                Decision.SEND,
                Optional.of(Objects.requireNonNull(packet, "packet")),
                Optional.empty(),
                "send");
    }

    /**
     * Sends a rebuilt packet as another packet type.
     *
     * @param packet the rebuilt native packet
     * @param identifier the name of its type, such as {@code minecraft:disguised_chat}
     */
    public static PacketRewriteResult sendAs(Object packet, String identifier) {
        return new PacketRewriteResult(
                Decision.SEND,
                Optional.of(Objects.requireNonNull(packet, "packet")),
                Optional.of("play.clientbound." + Objects.requireNonNull(identifier, "identifier")),
                "send");
    }

    public static PacketRewriteResult drop(String reason) {
        return new PacketRewriteResult(
                Decision.DROP_LOCAL, Optional.empty(), Optional.empty(), reason);
    }

    public static PacketRewriteResult fail(String reason) {
        return new PacketRewriteResult(Decision.FAIL, Optional.empty(), Optional.empty(), reason);
    }

    public enum Decision {
        SEND,
        DROP_LOCAL,
        FAIL
    }
}
