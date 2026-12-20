package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.format.PacketPayload;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.key.Key;

/**
 * Adapter-supplied semantic facts for one captured event.
 *
 * <p>The values are deliberately optional. An adapter must not invent a
 * world or decoded text when the concrete protocol packet does not expose
 * it safely. The core treats an absent value as unknown and never falls back
 * to packet-name or raw-payload heuristics.</p>
 *
 * <p>The {@link CaptureTarget} is one typed destination instead of an
 * overwritable route: a packet belongs to exactly one target, and a target
 * variant that needs a world validates that the context has one.</p>
 *
 * @param disposition verified packet category, when known
 * @param world packet world, when the adapter can identify it
 * @param normalizedChat normalized chat text, when the packet is chat
 * @param observation the scene observation whose watch delivered the packet;
 *                    empty until the adapter has assigned it
 * @param target the typed track destination of the event
 */
public record CaptureContext(
        Optional<PacketDisposition> disposition,
        Optional<Key> world,
        Optional<String> normalizedChat,
        Optional<UUID> observation,
        CaptureTarget target) {

    /**
     * Creates a context of the scene that belongs to no watch until
     * {@link #observedBy} assigns it. The target follows the world: a packet
     * with a world is a world scene packet, one without a world is a global
     * scene packet.
     */
    public CaptureContext(
            Optional<PacketDisposition> disposition,
            Optional<Key> world,
            Optional<String> normalizedChat) {
        this(disposition, world, normalizedChat, Optional.empty(), targetFor(world));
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
        Objects.requireNonNull(target, "target");
        if (target instanceof CaptureTarget.BlockState && world.isEmpty()) {
            throw new IllegalArgumentException("block state needs a world");
        }
    }

    /**
     * The context of a subject's presence event: it enters the recording of the
     * watch or leaves it. Such an event carries no packet.
     */
    public static CaptureContext presence(CaptureSubject subject, boolean present, UUID observationId) {
        Objects.requireNonNull(subject, "subject");
        return new CaptureContext(
                Optional.of(PacketDisposition.STATEFUL), Optional.empty(), Optional.empty(),
                Optional.of(Objects.requireNonNull(observationId, "observationId")),
                CaptureTarget.presence(subject, present));
    }

    /** Whether this is a presence event, not a packet. */
    public boolean isPresence() {
        return target instanceof CaptureTarget.SubjectPresence;
    }

    /**
     * Returns this context for a packet of one scene observation's watch. Only
     * the recording that opened it accepts the packet.
     */
    public CaptureContext observedBy(UUID observationId) {
        return new CaptureContext(
                disposition, world, normalizedChat,
                Optional.of(Objects.requireNonNull(observationId, "observationId")),
                target);
    }

    /** Returns this context with another typed target. */
    public CaptureContext withTarget(CaptureTarget nextTarget) {
        return new CaptureContext(
                disposition, world, normalizedChat,
                observation, Objects.requireNonNull(nextTarget, "nextTarget"));
    }

    /** Returns this context for a packet of the global scene. */
    public CaptureContext asGlobalScene() {
        return withTarget(CaptureTarget.globalScene());
    }

    /** Returns this context for a packet of a subject's state. */
    public CaptureContext withSubject(CaptureSubject stateSubject) {
        return withTarget(CaptureTarget.subjectState(Objects.requireNonNull(stateSubject, "stateSubject")));
    }

    /**
     * Returns this context for a packet that carries the state of a block of
     * its world that the scene does not show.
     */
    public CaptureContext asBlockState() {
        if (world.isEmpty()) {
            throw new IllegalStateException("block state needs a world");
        }
        return withTarget(CaptureTarget.blockState());
    }

    /** Whether the context has a world-wide scene target. */
    public boolean globalScene() {
        return target instanceof CaptureTarget.GlobalScene;
    }

    /** The payload of a presence event is always empty. */
    public static PacketPayload emptyPresencePayload() {
        return PacketPayload.copyOf(new byte[0]);
    }

    private static CaptureTarget targetFor(Optional<Key> world) {
        return world.isPresent() ? CaptureTarget.worldScene() : CaptureTarget.globalScene();
    }

    private static <T> Optional<T> requireOptional(Optional<T> value, String name) {
        return Objects.requireNonNull(value, name);
    }
}
