package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * How copies of one player-only packet are recognized and who the event
 * belongs to.
 *
 * <p>Every definition of a packet recorded from player connections must
 * declare one. The audience decides whether the event is public scene data,
 * shared state or a recipient's private perspective; the identity recognizes
 * copies of one event.</p>
 */
public abstract sealed class PacketDelivery {

    private static final PacketDelivery UNDECLARED = new Unique(false, null);
    private static final PacketDelivery DELIVERED_BY_SCENE = new DeliveredByScene();

    private final boolean declared;
    private final Function<Object, CaptureAudience> audience;

    private PacketDelivery(boolean declared, Function<Object, CaptureAudience> audience) {
        this.declared = declared;
        this.audience = audience;
    }

    /** Every observation is an event of its own. */
    public static PacketDelivery unique(CaptureAudience audience) {
        Objects.requireNonNull(audience, "audience");
        return new Unique(true, ignored -> audience);
    }

    /** The server sends equal bytes to every recipient, often the same packet object. */
    public static PacketDelivery identicalPayload(CaptureAudience audience) {
        Objects.requireNonNull(audience, "audience");
        return new IdenticalPayload(ignored -> audience);
    }

    /**
     * The server builds the packet per recipient with recipient-specific
     * fields. The identity holds only the fields that describe the event.
     */
    public static <P> PacketDelivery keyedBy(
            Class<P> packetType, Function<? super P, ?> identity, CaptureAudience audience) {
        Objects.requireNonNull(audience, "audience");
        return new Keyed<>(packetType, identity, ignored -> audience);
    }

    /**
     * Like {@link #keyedBy(Class, Function, CaptureAudience)} with an audience
     * that depends on the decoded packet, such as global versus local level
     * events.
     */
    public static <P> PacketDelivery keyedBy(
            Class<P> packetType,
            Function<? super P, ?> identity,
            Function<? super P, CaptureAudience> audience) {
        Objects.requireNonNull(audience, "audience function");
        return new Keyed<>(packetType, identity, audience);
    }

    /** The scene delivers this packet itself; observations through players are dropped. */
    public static PacketDelivery deliveredByScene() {
        return DELIVERED_BY_SCENE;
    }

    /** The default of a definition that has not declared its delivery. */
    static PacketDelivery undeclared() {
        return UNDECLARED;
    }

    /** Whether the definition declared how its copies and audience are recognized. */
    public final boolean declared() {
        return declared;
    }

    /** Whether observations through player connections are dropped. */
    public boolean fromSceneOnly() {
        return false;
    }

    /** Returns the audience of the concrete packet. */
    public final CaptureAudience audience(Object decodedPacket) {
        Objects.requireNonNull(decodedPacket, "decodedPacket");
        return Objects.requireNonNull(
                audience.apply(decodedPacket), "packet delivery audience");
    }

    /**
     * Returns what all copies of the observed event share; empty when the
     * observation is an event of its own.
     */
    public abstract Optional<Object> identity(Object decodedPacket, byte[] payload);

    private static final class Unique extends PacketDelivery {
        private Unique(boolean declared, Function<Object, CaptureAudience> audience) {
            super(declared, audience == null ? ignored -> CaptureAudience.SHARED_STATE : audience);
        }

        @Override
        public Optional<Object> identity(Object decodedPacket, byte[] payload) {
            return Optional.empty();
        }

        @Override
        public String toString() {
            return declared() ? "unique" : "undeclared";
        }
    }

    private static final class IdenticalPayload extends PacketDelivery {
        private IdenticalPayload(Function<Object, CaptureAudience> audience) {
            super(true, audience);
        }

        @Override
        public Optional<Object> identity(Object decodedPacket, byte[] payload) {
            return Optional.of(new PayloadIdentity(payload));
        }

        @Override
        public String toString() {
            return "identical payload";
        }
    }

    private static final class DeliveredByScene extends PacketDelivery {
        private DeliveredByScene() {
            super(true, ignored -> CaptureAudience.DELIVERED_BY_SCENE);
        }

        @Override
        public boolean fromSceneOnly() {
            return true;
        }

        @Override
        public Optional<Object> identity(Object decodedPacket, byte[] payload) {
            return Optional.empty();
        }

        @Override
        public String toString() {
            return "delivered by the scene";
        }
    }

    private static final class Keyed<P> extends PacketDelivery {
        private final Class<P> packetType;
        private final Function<? super P, ?> identity;

        private Keyed(
                Class<P> packetType,
                Function<? super P, ?> identity,
                Function<? super P, CaptureAudience> audience) {
            super(true, packet -> {
                if (!packetType.isInstance(packet)) {
                    throw new IncompatibleAdapterException(
                            "packet delivery audience expects " + packetType.getName()
                                    + " but got " + packet.getClass().getName());
                }
                return audience.apply(packetType.cast(packet));
            });
            this.packetType = Objects.requireNonNull(packetType, "packetType");
            this.identity = Objects.requireNonNull(identity, "identity");
        }

        @Override
        public Optional<Object> identity(Object decodedPacket, byte[] payload) {
            if (!packetType.isInstance(decodedPacket)) {
                throw new IncompatibleAdapterException(
                        "packet delivery identity expects " + packetType.getName()
                                + " but got " + decodedPacket.getClass().getName());
            }
            return Optional.of(Objects.requireNonNull(
                    identity.apply(packetType.cast(decodedPacket)), "packet delivery identity"));
        }

        @Override
        public String toString() {
            return "keyed by " + packetType.getSimpleName();
        }
    }

    /** Wire bytes with value equality. */
    private static final class PayloadIdentity {
        private final byte[] payload;
        private final int hashCode;

        private PayloadIdentity(byte[] payload) {
            this.payload = payload.clone();
            this.hashCode = Arrays.hashCode(this.payload);
        }

        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof PayloadIdentity that && Arrays.equals(payload, that.payload);
        }

        @Override
        public int hashCode() {
            return hashCode;
        }
    }
}
