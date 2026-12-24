package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor.PlaybackScope;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientCopies;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient.RecipientState;
import java.util.Objects;

/**
 * A packet whose name and policy say everything: one row in an adapter's
 * packet table. A packet that is read, changed or built needs a class of its
 * own.
 *
 * @param <C> playback-session context type
 */
public final class SimplePacketDefinition<C> extends ClientboundPacketDefinition<C> {

    private final PacketDistribution distribution;
    private final RecipientState recipientState;
    private final RecipientCopies recipientCopies;

    private SimplePacketDefinition(
            String name,
            PacketClassification classification,
            PacketDistribution distribution,
            RecipientState recipientState,
            RecipientCopies recipientCopies) {
        super("minecraft:" + Objects.requireNonNull(name, "name"), classification);
        this.distribution = distribution;
        this.recipientState = recipientState;
        this.recipientCopies = recipientCopies;
    }

    /** Belongs to the live connection, such as a keep-alive, never recorded. */
    public static <C> SimplePacketDefinition<C> discarded(String name) {
        return of(name, PacketClassification.control(), PacketDistribution.PLAYER_ONLY);
    }

    /** As {@link #discarded}, for a packet every viewer of a chunk receives for its own view. */
    public static <C> SimplePacketDefinition<C> discardedByView(String name) {
        return of(name, PacketClassification.control(), PacketDistribution.VIEW_LOCAL);
    }

    /** State of the receiving client, such as an open container, not part of the scene. */
    public static <C> SimplePacketDefinition<C> viewerState(String name) {
        return of(name, PacketClassification.stateful(PlaybackScope.VIEWER_LOCAL), PacketDistribution.PLAYER_ONLY);
    }

    /** As {@link #viewerState}, for state that follows the view, such as its center. */
    public static <C> SimplePacketDefinition<C> viewerStateByView(String name) {
        return of(name, PacketClassification.stateful(PlaybackScope.VIEWER_LOCAL), PacketDistribution.VIEW_LOCAL);
    }

    /** Something that happened to the receiving client only, such as a book it opened, not part of the scene. */
    public static <C> SimplePacketDefinition<C> viewerEvent(String name) {
        return of(name, PacketClassification.ephemeral(PlaybackScope.VIEWER_LOCAL), PacketDistribution.PLAYER_ONLY);
    }

    /** State of the player who receives it, such as its health. Recorded in that player's track. */
    public static <C> SimplePacketDefinition<C> recipientState(String name) {
        return new SimplePacketDefinition<>(
                name,
                PacketClassification.stateful(PlaybackScope.VIEWER_LOCAL),
                PacketDistribution.PLAYER_ONLY,
                RecipientState.always(),
                RecipientCopies.undeclared());
    }

    /** Data the recording's capture policy decides about, addressed to one player. */
    public static <C> SimplePacketDefinition<C> configurable(String name) {
        return new SimplePacketDefinition<>(
                name,
                PacketClassification.configurable(PlaybackScope.SAFE),
                PacketDistribution.PLAYER_ONLY,
                RecipientState.none(),
                RecipientCopies.privateView());
    }

    private static <C> SimplePacketDefinition<C> of(
            String name, PacketClassification classification, PacketDistribution distribution) {
        return new SimplePacketDefinition<>(
                name, classification, distribution, RecipientState.none(), RecipientCopies.undeclared());
    }

    @Override
    public PacketDistribution distribution() {
        return distribution;
    }

    @Override
    public RecipientState recipientState() {
        return recipientState;
    }

    @Override
    public RecipientCopies recipientCopies() {
        return recipientCopies;
    }
}
