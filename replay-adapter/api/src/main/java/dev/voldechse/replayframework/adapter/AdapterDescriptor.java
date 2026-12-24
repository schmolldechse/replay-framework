package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable identity and compatibility metadata for one replay adapter.
 *
 * @param adapterId stable adapter identifier, such as {@code paper-26.2}
 * @param protocolVersion Minecraft protocol version of the running server
 * @param payloadVersion how this adapter encodes checkpoints and packets,
 *                       raised when a change would make older replays play wrongly
 * @param numbers what the numbers in the packets of this server mean
 * @param oldestPlayablePayloadVersion the oldest payload version this adapter still plays
 * @param testedProtocols protocol versions whose recordings were found to be interchangeable
 */
public record AdapterDescriptor(
        String adapterId,
        int protocolVersion,
        int payloadVersion,
        PayloadNumbers numbers,
        int oldestPlayablePayloadVersion,
        Set<Integer> testedProtocols) {

    /** Validates the adapter identity. */
    public AdapterDescriptor {
        adapterId = requireStableText(adapterId, "adapterId");
        if (protocolVersion < 0) {
            throw new IllegalArgumentException("protocolVersion must not be negative");
        }
        if (payloadVersion < 0) {
            throw new IllegalArgumentException("payloadVersion must not be negative");
        }
        if (oldestPlayablePayloadVersion < 0 || oldestPlayablePayloadVersion > payloadVersion) {
            throw new IllegalArgumentException(
                    "oldestPlayablePayloadVersion must lie between 0 and payloadVersion");
        }
        Objects.requireNonNull(numbers, "numbers");
        testedProtocols = Set.copyOf(testedProtocols);
    }

    /** Creates a descriptor that plays only the payload and the protocol version it writes. */
    public AdapterDescriptor(
            String adapterId, int protocolVersion, int payloadVersion, PayloadNumbers numbers) {
        this(adapterId, protocolVersion, payloadVersion, numbers, payloadVersion, Set.of(protocolVersion));
    }

    /** Whether this adapter plays replays of the given payload version. */
    public boolean playsPayload(int version) {
        return version >= oldestPlayablePayloadVersion && version <= payloadVersion;
    }

    /**
     * Whether this adapter plays recordings of the given protocol version.
     *
     * <p>The numbers of items, blocks and everything else that comes with the Minecraft version are
     * those of the protocol. A server with the same protocol reads them the same way. For another
     * protocol, for example after a hotfix, this has to be tested. The replay contains names for
     * the numbers that depend on data packs.</p>
     */
    public boolean playsProtocol(int version) {
        return version == protocolVersion
                || (testedProtocols.contains(version) && testedProtocols.contains(protocolVersion));
    }

    private static String requireStableText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(field + " must not be empty");
        }
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (Character.isWhitespace(character) || Character.isISOControl(character)) {
                throw new IllegalArgumentException(field + " must not contain whitespace or control characters");
            }
        }
        return value;
    }
}
