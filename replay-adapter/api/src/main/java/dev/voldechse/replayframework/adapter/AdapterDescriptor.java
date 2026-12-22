package dev.voldechse.replayframework.adapter;

import java.util.Objects;
import java.util.Set;

/**
 * Immutable identity and compatibility metadata for one replay adapter.
 *
 * @param adapterId stable adapter identifier, such as {@code paper-26.2}
 * @param protocolVersion Minecraft protocol version of the running server
 * @param payloadVersion how this adapter encodes checkpoints and packets;
 *                       raised when a change would make older replays play wrongly
 * @param registryFingerprint SHA-256 fingerprint of the adapter packet registry
 * @param oldestPlayablePayloadVersion the oldest payload version this adapter still plays
 * @param testedProtocols protocol versions whose recordings were found to be interchangeable
 */
public record AdapterDescriptor(
        String adapterId,
        int protocolVersion,
        int payloadVersion,
        String registryFingerprint,
        int oldestPlayablePayloadVersion,
        Set<Integer> testedProtocols) {

    /** Validates adapter identity and fingerprint invariants. */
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
        registryFingerprint = Objects.requireNonNull(registryFingerprint, "registryFingerprint");
        if (!registryFingerprint.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                    "registryFingerprint must contain 64 lowercase hexadecimal characters");
        }
        testedProtocols = Set.copyOf(testedProtocols);
    }

    /** Creates a descriptor that plays only the payload and the protocol version it writes. */
    public AdapterDescriptor(
            String adapterId, int protocolVersion, int payloadVersion, String registryFingerprint) {
        this(adapterId, protocolVersion, payloadVersion, registryFingerprint, payloadVersion, Set.of(protocolVersion));
    }

    /** Whether this adapter plays replays of the given payload version. */
    public boolean playsPayload(int version) {
        return version >= oldestPlayablePayloadVersion && version <= payloadVersion;
    }

    /**
     * Whether this adapter plays recordings of the given protocol version.
     *
     * <p>The numeric values in recorded packets, such as item IDs, are those
     * of the protocol they were recorded with. A server with the same protocol
     * reads them the same way; with another one, as after some hotfixes, only
     * a test can tell.</p>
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
