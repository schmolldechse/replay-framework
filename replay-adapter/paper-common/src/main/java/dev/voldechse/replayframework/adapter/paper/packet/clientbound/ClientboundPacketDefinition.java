package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * One explicit packet implementation. The definition owns descriptor policy
 * and the decoded rewrite hook; the catalog owns lookup and uniqueness.
 *
 * @param <C> playback-session context type
 */
public abstract class ClientboundPacketDefinition<C> {

    private static final String TYPE_PREFIX = "play.clientbound.";

    private final int packetId;
    private final String identifier;
    private final String typeName;
    private final PacketClassification classification;

    protected ClientboundPacketDefinition(
            int packetId,
            String identifier,
            PacketClassification classification) {
        if (packetId < 0) {
            throw new IllegalArgumentException("packetId must not be negative");
        }
        Objects.requireNonNull(identifier, "identifier");
        if (!identifier.startsWith("minecraft:") || identifier.length() == "minecraft:".length()) {
            throw new IllegalArgumentException("identifier must be a Minecraft packet identifier");
        }
        this.packetId = packetId;
        this.identifier = identifier;
        this.typeName = TYPE_PREFIX + identifier;
        this.classification = Objects.requireNonNull(classification, "classification");
    }

    /** Returns the expected numeric ID in this version's PLAY clientbound registry. */
    public final int packetId() {
        return packetId;
    }

    /** Returns the version-independent Minecraft identifier of this packet. */
    public final String identifier() {
        return identifier;
    }

    public final String typeName() {
        return typeName;
    }

    public final PacketClassification classification() {
        return classification;
    }

    /** Whether a snapshot generator writes this packet into a checkpoint. */
    public final CheckpointRestore checkpointRestore() {
        return classification.checkpointRestore();
    }

    /** Returns this packet's checkpoint family when it contributes snapshot state. */
    public Optional<PacketCheckpointFamily> checkpointFamily() {
        return Optional.empty();
    }

    /** How the server distributes this packet; decides whether and how observers deliver it. */
    public PacketDistribution distribution() {
        return PacketDistribution.PLAYER_ONLY;
    }

    /**
     * Whether the packet concerns its whole world instead of a place in it,
     * such as a tab-list entry or public chat. A recording of a region in
     * that world then accepts it wherever its recipient stands.
     */
    public boolean worldWide() {
        return false;
    }

    /**
     * Names the chunk or entity a {@link PacketDistribution#VIEW_MEMBERSHIP}
     * packet adds to or removes from its recipient's view.
     */
    public SceneMembership sceneMembership(Object decodedPacket) {
        throw new IncompatibleAdapterException(
                "packet definition declares no scene membership: " + typeName);
    }

    /**
     * How copies of this packet that several players received are recognized
     * and who the event belongs to. Every definition of a
     * {@link #recordedFromPlayers() packet recorded from player connections}
     * must declare it; the catalog rejects it otherwise.
     */
    public PacketDelivery packetDelivery() {
        return PacketDelivery.undeclared();
    }

    /**
     * Whether this packet describes the state of its recipient, such as its
     * inventory or health. Recordings then keep it in the recipient's state
     * track instead of the scene.
     */
    public RecipientState recipientState() {
        return RecipientState.none();
    }

    /**
     * What capture does with this packet.
     *
     * <p>Connection control, unsupported data and viewer-local packets that
     * describe neither their recipient nor user-configurable data are
     * discarded. A recipient-state packet is captured only when
     * {@link #recipientState()} matches the concrete packet; otherwise the
     * bridge discards it as well. Configurable packets stay subject to the
     * recording's {@code CapturePolicy}.</p>
     */
    public CaptureDisposition captureDisposition() {
        if (classification.disposition() == dev.voldechse.replayframework.adapter.PacketDisposition.CONTROL
                || classification.disposition()
                        == dev.voldechse.replayframework.adapter.PacketDisposition.UNSUPPORTED) {
            return CaptureDisposition.DISCARD;
        }
        if (recipientState() != RecipientState.none()) {
            return CaptureDisposition.RECIPIENT_STATE;
        }
        if (classification.disposition()
                == dev.voldechse.replayframework.adapter.PacketDisposition.CONFIGURABLE) {
            return CaptureDisposition.CONFIGURABLE;
        }
        if (classification.playbackScope()
                        == dev.voldechse.replayframework.adapter.PacketDescriptor.PlaybackScope.VIEWER_LOCAL
                || distribution() == PacketDistribution.VIEW_LOCAL) {
            return CaptureDisposition.DISCARD;
        }
        return CaptureDisposition.SCENE;
    }

    /**
     * Whether recordings take this packet from player connections into the
     * scene: only listed players receive it, and playback replays it to the
     * viewer.
     */
    public final boolean recordedFromPlayers() {
        return distribution() == PacketDistribution.PLAYER_ONLY
                && classification.replayable()
                && classification.playbackScope()
                        != dev.voldechse.replayframework.adapter.PacketDescriptor.PlaybackScope.VIEWER_LOCAL;
    }

    /**
     * Builds capture context from the decoded packet and packet-owned state.
     * Implementations may update the supplied state for later relative packets.
     */
    public CaptureContext captureContext(
            Object decodedPacket,
            PacketDescriptor descriptor,
            UUID connectionId,
            PacketCaptureState state,
            long serverTick) {
        Objects.requireNonNull(decodedPacket, "decodedPacket");
        validateCaptureDescriptor(descriptor);
        Objects.requireNonNull(state, "state");
        if (serverTick < 0L) {
            throw new IllegalArgumentException("serverTick must not be negative");
        }
        return state.contextForConnection(connectionId, descriptor.disposition());
    }

    /**
     * Suppresses an observation that must not become part of the scene, for
     * example a chat message addressed to one player.
     *
     * @param recipientWorld the world of the connection that received the packet;
     *                       may be {@code null} when it is not known yet
     */
    public boolean suppressesRecipientState(
            Object decodedPacket,
            PacketCaptureState state,
            long serverTick,
            String recipientWorld) {
        Objects.requireNonNull(decodedPacket, "decodedPacket");
        Objects.requireNonNull(state, "state");
        if (serverTick < 0L) {
            throw new IllegalArgumentException("serverTick must not be negative");
        }
        return false;
    }

    /**
     * Suppresses a packet a virtual observer saw when it does not change the
     * neutral scene state, such as a per-recipient boss-bar removal while
     * another recipient still has the bar.
     *
     * @param world the world of the observed scene; may be {@code null}
     */
    public boolean suppressesObserved(
            Object decodedPacket,
            PacketCaptureState state,
            long serverTick,
            String world) {
        Objects.requireNonNull(decodedPacket, "decodedPacket");
        Objects.requireNonNull(state, "state");
        if (serverTick < 0L) {
            throw new IllegalArgumentException("serverTick must not be negative");
        }
        return false;
    }

    /** Applies policy, decodes only when permitted, then reads/rewrites/rebuilds the packet. */
    public final PacketRewriteResult handlePlayback(
            RawPacketFrame frame,
            PacketDescriptor descriptor,
            PacketCodec<Object> codec,
            C context) {
        Objects.requireNonNull(frame, "frame");
        validateDescriptor(descriptor);
        Objects.requireNonNull(codec, "codec");
        Objects.requireNonNull(context, "context");
        if (frame.phase() != descriptor.phase() || frame.packetId() != descriptor.packetId()) {
            throw new IncompatibleAdapterException(
                    "replay frame does not match descriptor for " + typeName);
        }
        return switch (classification.playbackScope()) {
            case VIEWER_LOCAL -> PacketRewriteResult.drop(
                    "recorded connection state does not belong to the observer");
            case UNSAFE -> PacketRewriteResult.fail(
                    "unsafe replay packet reached the rewrite boundary");
            case SAFE, REWRITE_IDENTITIES -> rewriteDecoded(
                    Objects.requireNonNull(decode(frame, codec), "decode returned null"), context);
        };
    }

    /** Encodes and validates the rebuilt packet against the same descriptor. */
    public final PacketCodec.EncodedPacket encode(
            Object rebuiltPacket,
            PacketDescriptor descriptor,
            PacketCodec<Object> codec) {
        Objects.requireNonNull(rebuiltPacket, "rebuiltPacket");
        validateDescriptor(descriptor);
        Objects.requireNonNull(codec, "codec");
        PacketCodec.EncodedPacket encoded = Objects.requireNonNull(
                encode(rebuiltPacket, codec), "encode returned null");
        if (encoded.phase() != PacketPhase.PLAY
                || encoded.direction() != PacketDescriptor.Direction.CLIENTBOUND
                || encoded.packetId() != descriptor.packetId()) {
            throw new IncompatibleAdapterException(
                    "rebuilt packet encoded as a different descriptor for " + typeName);
        }
        return encoded;
    }

    /**
     * Applies descriptor policy before invoking a packet-specific rewrite.
     * Viewer-local and unsafe packets are rejected without inspecting payload
     * fields beyond the already decoded object supplied by the bridge.
     */
    public final PacketRewriteResult rewrite(
            Object decodedPacket,
            PacketDescriptor descriptor,
            C context) {
        Objects.requireNonNull(decodedPacket, "decodedPacket");
        validateDescriptor(descriptor);
        Objects.requireNonNull(context, "context");
        return switch (classification.playbackScope()) {
            case VIEWER_LOCAL -> PacketRewriteResult.drop(
                    "recorded connection state does not belong to the observer");
            case UNSAFE -> PacketRewriteResult.fail(
                    "unsafe replay packet reached the rewrite boundary");
            case SAFE -> rewriteSafe(decodedPacket, context);
            case REWRITE_IDENTITIES -> rewriteIdentities(decodedPacket, context);
        };
    }

    protected Object decode(RawPacketFrame frame, PacketCodec<Object> codec) {
        return codec.decode(frame);
    }

    protected PacketCodec.EncodedPacket encode(Object packet, PacketCodec<Object> codec) {
        return codec.encode(packet);
    }

    private PacketRewriteResult rewriteDecoded(Object decodedPacket, C context) {
        return switch (classification.playbackScope()) {
            case SAFE -> rewriteSafe(decodedPacket, context);
            case REWRITE_IDENTITIES -> rewriteIdentities(decodedPacket, context);
            case VIEWER_LOCAL, UNSAFE -> throw new IllegalStateException(
                    "policy packets must be handled before decode");
        };
    }

    private void validateDescriptor(PacketDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        if (!typeName.equals(descriptor.typeName())) {
            throw new IncompatibleAdapterException(
                    "packet definition " + typeName
                            + " does not match descriptor " + descriptor.typeName());
        }
        if (packetId != descriptor.packetId()) {
            throw new IncompatibleAdapterException(
                    "packet definition " + typeName + " expects ID " + packetId
                            + " but descriptor uses " + descriptor.packetId());
        }
        if (descriptor.phase() != PacketPhase.PLAY
                || descriptor.direction() != PacketDescriptor.Direction.CLIENTBOUND
                || !descriptor.replayable()) {
            throw new IncompatibleAdapterException(
                    "packet descriptor is not permitted for playback: " + typeName);
        }
        if (!classification.playbackScope().equals(descriptor.playbackScope())) {
            throw new IncompatibleAdapterException(
                    "packet definition scope differs from descriptor for " + typeName);
        }
    }

    private void validateCaptureDescriptor(PacketDescriptor descriptor) {
        Objects.requireNonNull(descriptor, "descriptor");
        if (!typeName.equals(descriptor.typeName())
                || packetId != descriptor.packetId()
                || descriptor.phase() != PacketPhase.PLAY
                || descriptor.direction() != PacketDescriptor.Direction.CLIENTBOUND) {
            throw new IncompatibleAdapterException(
                    "captured packet does not match definition for " + typeName);
        }
    }

    /** Allows payload-sensitive SAFE implementations to sanitize or drop. */
    protected PacketRewriteResult rewriteSafe(Object decodedPacket, C context) {
        return PacketRewriteResult.send(decodedPacket);
    }

    /** Identity-bearing implementations must rebuild all verified references. */
    protected PacketRewriteResult rewriteIdentities(Object decodedPacket, C context) {
        throw new IncompatibleAdapterException(
                "no identity rewrite is implemented for " + typeName);
    }
}
