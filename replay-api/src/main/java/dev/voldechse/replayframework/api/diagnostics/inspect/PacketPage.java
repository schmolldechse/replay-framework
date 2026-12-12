package dev.voldechse.replayframework.api.diagnostics.inspect;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * One page of packets.
 *
 * @param packets the matching packets in recording order
 * @param next where the next page continues; empty after the last one
 */
public record PacketPage(List<PacketSummary> packets, Optional<PacketRef> next) {

    /** Copies the list. */
    public PacketPage {
        packets = List.copyOf(packets);
        Objects.requireNonNull(next, "next");
    }
}
