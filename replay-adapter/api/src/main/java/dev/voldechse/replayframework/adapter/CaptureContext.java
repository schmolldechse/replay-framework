package dev.voldechse.replayframework.adapter;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.key.Key;

/**
 * Adapter-supplied semantic facts for one captured packet.
 *
 * <p>The values are deliberately optional. An adapter must not invent a
 * world or decoded text when the concrete protocol packet does not expose
 * it safely. The core treats an absent value as unknown and never falls back
 * to packet-name or raw-payload heuristics.</p>
 *
 * @param disposition verified packet category, when known
 * @param world packet world, when the adapter can identify it
 * @param normalizedChat normalized chat text, when the packet is chat
 * @param observation the scene observation whose watch delivered the packet;
 *                    empty until the adapter has assigned it
 * @param route the track the packet belongs to
 */
public record CaptureContext(
        Optional<PacketDisposition> disposition,
        Optional<Key> world,
        Optional<String> normalizedChat,
        Optional<UUID> observation,
        TrackRoute route) {

    /**
     * Creates a context that belongs to no watch until {@link #observedBy}
     * assigns it to one.
     */
    public CaptureContext(
            Optional<PacketDisposition> disposition,
            Optional<Key> world,
            Optional<String> normalizedChat) {
        this(disposition, world, normalizedChat, Optional.empty(), TrackRoute.SCENE);
    }

    /**
     * Convenience constructor for adapter code with a verified disposition;
     * {@code null} leaves the disposition unknown.
     */
    public CaptureContext(
            PacketDisposition disposition,
            Optional<Key> world,
            Optional<String> normalizedChat) {
        this(Optional.ofNullable(disposition), world, normalizedChat);
    }

    /** Validates and freezes all optional semantic values. */
    public CaptureContext {
        disposition = requireOptional(disposition, "disposition");
        world = requireOptional(world, "world");
        normalizedChat = requireOptional(normalizedChat, "normalizedChat");
        observation = requireOptional(observation, "observation");
        Objects.requireNonNull(route, "route");
        if (route instanceof TrackRoute.BlockState && world.isEmpty()) {
            throw new IllegalArgumentException("block state needs a world");
        }
    }

    /**
     * The context of a subject's presence event: it enters the recording of the
     * watch or leaves it. Such an event carries no packet.
     */
    public static CaptureContext presence(CaptureSubject subject, boolean present, UUID observationId) {
        return new CaptureContext(
                Optional.of(PacketDisposition.STATEFUL), Optional.empty(), Optional.empty(),
                Optional.of(Objects.requireNonNull(observationId, "observationId")),
                TrackRoute.presence(subject, present));
    }

    /** Whether this is a presence event, not a packet. */
    public boolean isPresence() {
        return route instanceof TrackRoute.Presence;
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
     * Returns this context for a packet of one scene observation's watch. Only
     * the recording that opened it accepts the packet.
     */
    public CaptureContext observedBy(UUID observationId) {
        return new CaptureContext(
                disposition, world, normalizedChat,
                Optional.of(Objects.requireNonNull(observationId, "observationId")),
                route);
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
                disposition, world, normalizedChat,
                observation, Objects.requireNonNull(nextRoute, "nextRoute"));
    }

    private static <T> Optional<T> requireOptional(Optional<T> value, String name) {
        return Objects.requireNonNull(value, name);
    }
}
