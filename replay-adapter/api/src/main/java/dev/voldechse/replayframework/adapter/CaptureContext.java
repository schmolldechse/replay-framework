package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.key.Key;

/**
 * Adapter-supplied semantic facts for one captured packet.
 *
 * <p>The values are deliberately optional. An adapter must not invent a
 * location or decoded text when the concrete protocol packet does not expose
 * it safely. The core treats an absent value as unknown and never falls back
 * to packet-name or raw-payload heuristics.</p>
 *
 * @param disposition verified packet category, when known
 * @param world packet world, when the adapter can identify it
 * @param position exact packet position, or the position of the packet's
 *                 subject or entity when the packet only identifies it
 * @param normalizedChat normalized chat text, when the packet is chat
 * @param customPayloadChannel exact custom-payload channel, when applicable
 * @param origin source the packet was observed through
 * @param observation the scene observation an {@link CaptureOrigin#OBSERVER}
 *                    packet belongs to; empty for every other origin
 * @param delivery delivery/audience facts, when the packet is a player-only
 *                 or server-sends capture candidate
 * @param chat protocol chat metadata declared by the packet definition
 * @param route the track the packet belongs to
 */
public record CaptureContext(
        Optional<PacketDisposition> disposition,
        Optional<Key> world,
        Optional<BlockPosition> position,
        Optional<String> normalizedChat,
        Optional<Key> customPayloadChannel,
        CaptureOrigin origin,
        Optional<UUID> observation,
        Optional<CaptureDelivery> delivery,
        Optional<CaptureChat> chat,
        TrackRoute route) {

    /**
     * Creates a context for a packet a player's connection received. Its
     * origin is {@link CaptureOrigin#PLAYER_ONLY} until {@link #observedBy}
     * marks it as seen by a virtual observer.
     */
    public CaptureContext(
            Optional<PacketDisposition> disposition,
            Optional<Key> world,
            Optional<BlockPosition> position,
            Optional<String> normalizedChat,
            Optional<Key> customPayloadChannel) {
        this(disposition, world, position, normalizedChat, customPayloadChannel,
                CaptureOrigin.PLAYER_ONLY, Optional.empty(), Optional.empty(), Optional.empty(),
                TrackRoute.SCENE);
    }

    /**
     * Convenience constructor for adapter code with a verified disposition;
     * {@code null} leaves the disposition unknown.
     */
    public CaptureContext(
            PacketDisposition disposition,
            Optional<Key> world,
            Optional<BlockPosition> position,
            Optional<String> normalizedChat,
            Optional<Key> customPayloadChannel) {
        this(Optional.ofNullable(disposition), world, position, normalizedChat, customPayloadChannel);
    }

    /** Validates and freezes all optional semantic values. */
    public CaptureContext {
        disposition = requireOptional(disposition, "disposition");
        world = requireOptional(world, "world");
        position = requireOptional(position, "position");
        normalizedChat = requireOptional(normalizedChat, "normalizedChat");
        customPayloadChannel = requireOptional(customPayloadChannel, "customPayloadChannel");
        Objects.requireNonNull(origin, "origin");
        observation = requireOptional(observation, "observation");
        delivery = requireOptional(delivery, "delivery");
        chat = requireOptional(chat, "chat");
        Objects.requireNonNull(route, "route");
        if (route instanceof TrackRoute.BlockState && world.isEmpty()) {
            throw new IllegalArgumentException("block state needs a world");
        }
    }

    /** Whether the packet concerns its whole world instead of a place in it. */
    public boolean worldWide() {
        return route instanceof TrackRoute.WorldWide;
    }

    /** Returns this context for a packet that concerns its whole world. */
    public CaptureContext asWorldWide() {
        return routedTo(TrackRoute.WORLD_WIDE);
    }

    /**
     * Returns this context for a packet seen by the virtual observers of one
     * scene observation. Only the recording that opened it accepts the packet.
     */
    public CaptureContext observedBy(UUID observationId) {
        return new CaptureContext(
                disposition, world, position, normalizedChat, customPayloadChannel,
                CaptureOrigin.OBSERVER,
                Optional.of(Objects.requireNonNull(observationId, "observationId")),
                delivery, chat, route);
    }

    /** Returns this context for a packet captured by the server-sends hook. */
    public CaptureContext asServerSends() {
        return withOrigin(CaptureOrigin.SERVER_SENDS);
    }

    /** Returns this context for one delivery decision or audience fact. */
    public CaptureContext withDelivery(CaptureDelivery deliveryFact) {
        return new CaptureContext(
                disposition, world, position, normalizedChat, customPayloadChannel,
                origin, observation, Optional.of(Objects.requireNonNull(deliveryFact, "deliveryFact")),
                chat, route);
    }

    /** Returns this context with protocol chat metadata. */
    public CaptureContext withChatMetadata(CaptureChat chatMetadata) {
        return new CaptureContext(
                disposition, world, position, normalizedChat, customPayloadChannel,
                origin, observation, delivery, Optional.of(Objects.requireNonNull(chatMetadata, "chatMetadata")),
                route);
    }

    /** Returns this context with another origin. */
    public CaptureContext withOrigin(CaptureOrigin nextOrigin) {
        return new CaptureContext(
                disposition, world, position, normalizedChat, customPayloadChannel,
                Objects.requireNonNull(nextOrigin, "nextOrigin"), observation, delivery, chat, route);
    }

    /** Returns this context for a packet that describes the state of a subject. */
    public CaptureContext withSubject(CaptureSubject stateSubject) {
        return routedTo(TrackRoute.subject(Objects.requireNonNull(stateSubject, "stateSubject")));
    }

    /**
     * Returns this context for a packet that carries the state of a block of
     * its world that the scene does not show, such as the contents of a chest.
     * Recordings keep it in the block state track of that world.
     */
    public CaptureContext asBlockState() {
        if (world.isEmpty()) {
            throw new IllegalStateException("block state needs a world");
        }
        return routedTo(TrackRoute.BLOCK_STATE);
    }

    /** Returns this context for another track; the route replaces the previous one. */
    public CaptureContext routedTo(TrackRoute nextRoute) {
        return new CaptureContext(
                disposition, world, position, normalizedChat, customPayloadChannel,
                origin, observation, delivery, chat, Objects.requireNonNull(nextRoute, "nextRoute"));
    }

    /** Returns this context with a replaced world (for anchor placement). */
    public CaptureContext withWorld(Key nextWorld) {
        return withWorld(Optional.of(Objects.requireNonNull(nextWorld, "nextWorld")));
    }

    /** Returns this context with a replaced optional world. */
    public CaptureContext withWorld(Optional<Key> nextWorld) {
        return new CaptureContext(
                disposition, requireOptional(nextWorld, "nextWorld"),
                position, normalizedChat, customPayloadChannel,
                origin, observation, delivery, chat, route);
    }

    /** Returns this context with a replaced optional block position. */
    public CaptureContext withPosition(Optional<BlockPosition> nextPosition) {
        return new CaptureContext(
                disposition, world, requireOptional(nextPosition, "nextPosition"),
                normalizedChat, customPayloadChannel,
                origin, observation, delivery, chat, route);
    }

    /** Returns this context with the given block position. */
    public CaptureContext withPosition(BlockPosition nextPosition) {
        return withPosition(Optional.of(Objects.requireNonNull(nextPosition, "nextPosition")));
    }

    private static <T> Optional<T> requireOptional(Optional<T> value, String name) {
        return Objects.requireNonNull(value, name);
    }
}
