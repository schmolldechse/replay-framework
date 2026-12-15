package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * How copies of a player-only packet that several players received are
 * recognized, and where the scene takes the event from.
 *
 * <p>The server sends sounds, particles, chat and similar events to every
 * player in range. A recording observes such a packet once per recipient and
 * must keep one event. Every definition of a recorded player-only packet
 * names one of these kinds; there is no default, because only the packet's
 * server code tells which one applies.</p>
 *
 * <p>A copy at a connection does not tell whether the server meant it for
 * everyone or for that player only. The kinds therefore name the source of the
 * scene event instead of inferring it from who received a copy:</p>
 *
 * <ul>
 *   <li>{@link #identicalPayload()} and {@link #keyedBy(Class, Function)}: a
 *       copy at any connection is the event, and the copies merge;</li>
 *   <li>{@link #sentByServer()}: the server hands the packet to a path the
 *       server hook watches, so the hook is the only source and every copy at
 *       a connection is dropped as a private effect;</li>
 *   <li>{@link #deliveredToAllPlayers()}: the event is public only when every
 *       online player received it, and then it is one event.</li>
 * </ul>
 */
public abstract sealed class RecipientCopies {

    private static final RecipientCopies UNDECLARED = new Unique(false);
    private static final RecipientCopies UNIQUE = new Unique(true);
    private static final RecipientCopies IDENTICAL_PAYLOAD = new IdenticalPayload(false);
    private static final RecipientCopies ALL_PLAYERS_IDENTICAL_PAYLOAD = new IdenticalPayload(true);
    private static final RecipientCopies SENT_BY_SERVER = new SentByServer();
    private static final RecipientCopies DELIVERED_BY_SCENE = new DeliveredByScene();

    private RecipientCopies() {
    }

    /** Every observation is an event of its own; the server never sends it to several players. */
    public static RecipientCopies unique() {
        return UNIQUE;
    }

    /** The server sends equal bytes to every recipient, often the same packet object. */
    public static RecipientCopies identicalPayload() {
        return IDENTICAL_PAYLOAD;
    }

    /**
     * The server builds the packet per recipient with recipient-specific
     * fields. The identity holds only the fields that describe the event and
     * must implement value equality.
     *
     * @param packetType the native packet class
     * @param identity the event's identity
     */
    public static <P> RecipientCopies keyedBy(Class<P> packetType, Function<? super P, ?> identity) {
        return new Keyed<>(packetType, identity, false);
    }

    /**
     * The server hands this packet to a path the server hook watches, such as
     * the sound of a block that is broken. The hook reports every such event,
     * with or without a player in range, so it is the only source of the scene
     * event. A copy a connection receives is never scene data, because a
     * plugin can send the same packet to one player.
     */
    public static RecipientCopies sentByServer() {
        return SENT_BY_SERVER;
    }

    /**
     * Like {@link #sentByServer()}, except for packets the server builds per
     * recipient and no hook sees. Those merge like
     * {@link #keyedBy(Class, Function)}.
     *
     * @param packetType the native packet class
     * @param builtPerRecipient whether the server builds this packet per recipient
     * @param identity the identity of such a packet; it must implement value equality
     */
    public static <P> RecipientCopies sentByServerUnless(
            Class<P> packetType,
            Predicate<? super P> builtPerRecipient,
            Function<? super P, ?> identity) {
        return new SentByServerUnless<>(packetType, builtPerRecipient, identity);
    }

    /**
     * The server sends equal bytes to every recipient, and the event is public
     * only when every online player received it, such as a message to all
     * players. Of several copies a recording keeps one event.
     */
    public static RecipientCopies deliveredToAllPlayers() {
        return ALL_PLAYERS_IDENTICAL_PAYLOAD;
    }

    /**
     * Like {@link #deliveredToAllPlayers()} for a packet the server builds per
     * recipient. The identity holds only the fields that describe the event and
     * must implement value equality.
     */
    public static <P> RecipientCopies deliveredToAllPlayers(
            Class<P> packetType, Function<? super P, ?> identity) {
        return new Keyed<>(packetType, identity, true);
    }

    /**
     * The scene delivers this packet itself, for example time and weather
     * sampled by the virtual observers. Observations through player
     * connections are dropped.
     */
    public static RecipientCopies deliveredByScene() {
        return DELIVERED_BY_SCENE;
    }

    /** The default of a definition that has not declared its copies. */
    static RecipientCopies undeclared() {
        return UNDECLARED;
    }

    /** Whether the definition declared how its copies are recognized. */
    public boolean declared() {
        return this != UNDECLARED;
    }

    /** Whether observations through player connections are dropped. */
    public boolean fromSceneOnly() {
        return false;
    }

    /** Whether the server hook is the only source of the scene event of this packet. */
    public boolean sentByServer(Object decodedPacket) {
        return false;
    }

    /** Whether the event is public only when every online player received it. */
    public boolean needsAllPlayers() {
        return false;
    }

    /**
     * Returns what all copies of the observed event share; empty when the
     * observation is an event of its own.
     *
     * @param decodedPacket the native packet
     * @param payload the packet's wire payload
     */
    public abstract Optional<Object> identity(Object decodedPacket, byte[] payload);

    private static final class Unique extends RecipientCopies {
        private final boolean declared;

        private Unique(boolean declared) {
            this.declared = declared;
        }

        @Override
        public Optional<Object> identity(Object decodedPacket, byte[] payload) {
            return Optional.empty();
        }

        @Override
        public String toString() {
            return declared ? "unique" : "undeclared";
        }
    }

    private static final class IdenticalPayload extends RecipientCopies {
        private final boolean toAllPlayers;

        private IdenticalPayload(boolean toAllPlayers) {
            this.toAllPlayers = toAllPlayers;
        }

        @Override
        public boolean needsAllPlayers() {
            return toAllPlayers;
        }

        @Override
        public Optional<Object> identity(Object decodedPacket, byte[] payload) {
            return Optional.of(new PayloadIdentity(payload));
        }

        @Override
        public String toString() {
            return toAllPlayers ? "identical payload to all players" : "identical payload";
        }
    }

    private static final class DeliveredByScene extends RecipientCopies {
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

    private static final class SentByServer extends RecipientCopies {
        @Override
        public boolean sentByServer(Object decodedPacket) {
            return true;
        }

        @Override
        public Optional<Object> identity(Object decodedPacket, byte[] payload) {
            return Optional.empty();
        }

        @Override
        public String toString() {
            return "sent by the server";
        }
    }

    private static final class SentByServerUnless<P> extends RecipientCopies {
        private final Class<P> packetType;
        private final Predicate<? super P> builtPerRecipient;
        private final Keyed<P> perRecipient;

        private SentByServerUnless(
                Class<P> packetType,
                Predicate<? super P> builtPerRecipient,
                Function<? super P, ?> identity) {
            this.packetType = Objects.requireNonNull(packetType, "packetType");
            this.builtPerRecipient = Objects.requireNonNull(builtPerRecipient, "builtPerRecipient");
            this.perRecipient = new Keyed<>(packetType, identity, false);
        }

        @Override
        public boolean sentByServer(Object decodedPacket) {
            if (!packetType.isInstance(decodedPacket)) {
                throw new IncompatibleAdapterException(
                        "recipient copy source expects " + packetType.getName()
                                + " but got " + decodedPacket.getClass().getName());
            }
            return !builtPerRecipient.test(packetType.cast(decodedPacket));
        }

        @Override
        public Optional<Object> identity(Object decodedPacket, byte[] payload) {
            return perRecipient.identity(decodedPacket, payload);
        }

        @Override
        public String toString() {
            return "sent by the server unless keyed by " + packetType.getSimpleName();
        }
    }

    private static final class Keyed<P> extends RecipientCopies {
        private final Class<P> packetType;
        private final Function<? super P, ?> identity;
        private final boolean toAllPlayers;

        private Keyed(Class<P> packetType, Function<? super P, ?> identity, boolean toAllPlayers) {
            this.packetType = Objects.requireNonNull(packetType, "packetType");
            this.identity = Objects.requireNonNull(identity, "identity");
            this.toAllPlayers = toAllPlayers;
        }

        @Override
        public boolean needsAllPlayers() {
            return toAllPlayers;
        }

        @Override
        public Optional<Object> identity(Object decodedPacket, byte[] payload) {
            if (!packetType.isInstance(decodedPacket)) {
                throw new IncompatibleAdapterException(
                        "recipient copy identity expects " + packetType.getName()
                                + " but got " + decodedPacket.getClass().getName());
            }
            return Optional.of(Objects.requireNonNull(
                    identity.apply(packetType.cast(decodedPacket)), "recipient copy identity"));
        }

        @Override
        public String toString() {
            return (toAllPlayers ? "to all players, keyed by " : "keyed by ")
                    + packetType.getSimpleName();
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
