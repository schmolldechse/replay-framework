package dev.voldechse.replayframework.adapter.packet;

import dev.voldechse.replayframework.format.PacketPhase;
import java.util.Objects;

/**
 * Immutable, adapter-owned description of one protocol packet type.
 *
 * @param typeName stable adapter packet type name
 * @param phase protocol phase in which the packet is valid
 * @param direction protocol direction
 * @param packetId numeric packet identifier within the phase and direction
 * @param disposition semantic capture and playback classification
 * @param capturedFromTraffic whether capture takes this type from what the
 *     server sends, derived from the adapter definition's capture disposition,
 *     before user policy. It says nothing about state the adapter reads
 *     itself and records as a packet of this type
 * @param replayable structural playback eligibility
 * @param checkpointRelevant whether checkpoint generation considers the packet
 * @param codecKey stable identifier for the version-bound packet codec
 * @param playbackScope isolation treatment at the playback boundary
 */
public record PacketDescriptor(
        String typeName,
        PacketPhase phase,
        Direction direction,
        int packetId,
        PacketDisposition disposition,
        boolean capturedFromTraffic,
        boolean replayable,
        boolean checkpointRelevant,
        String codecKey,
        PlaybackScope playbackScope) {

    /** Keeps older adapter descriptors source-compatible with a safe default. */
    public PacketDescriptor(
            String typeName,
            PacketPhase phase,
            Direction direction,
            int packetId,
            PacketDisposition disposition,
            boolean capturedFromTraffic,
            boolean replayable,
            boolean checkpointRelevant,
            String codecKey) {
        this(typeName, phase, direction, packetId, disposition, capturedFromTraffic,
                replayable, checkpointRelevant, codecKey, PlaybackScope.SAFE);
    }

    /** Validates packet identity, direction and disposition invariants. */
    public PacketDescriptor {
        typeName = requireStableText(typeName, "typeName");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(direction, "direction");
        if (packetId < 0) {
            throw new IllegalArgumentException("packetId must not be negative");
        }
        Objects.requireNonNull(disposition, "disposition");
        codecKey = requireStableText(codecKey, "codecKey");
        Objects.requireNonNull(playbackScope, "playbackScope");

        if (disposition == PacketDisposition.CONTROL
                || disposition == PacketDisposition.UNSUPPORTED) {
            requireNotReplayable(disposition, replayable, checkpointRelevant);
            if (capturedFromTraffic) {
                throw new IllegalArgumentException(
                        disposition + " packets cannot be captured");
            }
        }
        if (direction == Direction.SERVERBOUND) {
            requireDisabled(disposition, capturedFromTraffic, replayable, checkpointRelevant);
        }
    }

    /** Explicit packet treatment at the decoded replay isolation boundary. */
    public enum PlaybackScope {
        /** Packet has no viewer identity or local-state side effects. */
        SAFE,
        /** Packet entity/UUID identities must be rewritten per playback session. */
        REWRITE_IDENTITIES,
        /** Packet mutates state owned by the observing live player and is dropped. */
        VIEWER_LOCAL,
        /** Packet has no safe playback contract and must be rejected. */
        UNSAFE
    }

    private static void requireNotReplayable(
            PacketDisposition disposition,
            boolean replayable,
            boolean checkpointRelevant) {
        if (replayable || checkpointRelevant) {
            throw new IllegalArgumentException(
                    disposition + " packets cannot be replayed or checkpoint-relevant");
        }
    }

    private static void requireDisabled(
            PacketDisposition disposition,
            boolean capturedFromTraffic,
            boolean replayable,
            boolean checkpointRelevant) {
        if (capturedFromTraffic || replayable || checkpointRelevant) {
            throw new IllegalArgumentException(
                    disposition + " serverbound packets cannot be captured, replayed or checkpoint-relevant");
        }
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

    /** Protocol directions with explicit, stable fingerprint wire codes. */
    public enum Direction {
        /** Packet sent from server to client. */
        CLIENTBOUND(1),
        /** Packet sent from client to server; never replayed by this framework. */
        SERVERBOUND(2);

        private final int wireCode;

        Direction(int wireCode) {
            this.wireCode = wireCode;
        }

        /**
         * Returns the stable numeric value used for registry fingerprints.
         *
         * @return stable direction wire code
         */
        public int wireCode() {
            return wireCode;
        }
    }
}
