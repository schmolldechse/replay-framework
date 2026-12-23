package dev.voldechse.replayframework.adapter.paper.packet.clientbound.recipient;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.format.PacketPayload;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * What a copy of a player-only packet at a player connection is. Such a copy
 * never tells whether the server meant it for everyone or for that player, so
 * the kind names where the scene gets the event from instead:
 *
 * <ul>
 *     <li>{@link #sentByServer()}: the server hook reports the send, or the
 *     change it is about; the copies are dropped.</li>
 *     <li>{@link #deliveredByScene()}: Argus reads the value or an eye
 *     receives it; the copies are dropped.</li>
 *     <li>{@link #privateView()}: the server only ever sends it to selected
 *     players; it is not recorded.</li>
 *     <li>{@link #deliveredToAllPlayers()}: chat, which is public only when
 *     every online player received it, and then is one event.</li>
 * </ul>
 */
public abstract sealed class RecipientCopies {

    private static final RecipientCopies UNDECLARED = new Dropped("undeclared");
    private static final RecipientCopies SENT_BY_SERVER = new Dropped("sent by the server");
    private static final RecipientCopies DELIVERED_BY_SCENE = new Dropped("delivered by the scene");
    private static final RecipientCopies PRIVATE_VIEW = new Dropped("private view");
    private static final RecipientCopies ALL_PLAYERS_IDENTICAL_PAYLOAD = new AllPlayers<>(null, null);

    private RecipientCopies() {
    }

    public static RecipientCopies sentByServer() {
        return SENT_BY_SERVER;
    }

    public static RecipientCopies deliveredByScene() {
        return DELIVERED_BY_SCENE;
    }

    public static RecipientCopies privateView() {
        return PRIVATE_VIEW;
    }

    /** Chat whose bytes are equal for every recipient. */
    public static RecipientCopies deliveredToAllPlayers() {
        return ALL_PLAYERS_IDENTICAL_PAYLOAD;
    }

    /** Chat whose bytes differ per recipient; the identity names the message. */
    public static <P> RecipientCopies deliveredToAllPlayers(
            Class<P> packetType, Function<? super P, ?> identity) {
        return new AllPlayers<>(
                Objects.requireNonNull(packetType, "packetType"),
                Objects.requireNonNull(identity, "identity"));
    }

    public static RecipientCopies undeclared() {
        return UNDECLARED;
    }

    public boolean declared() {
        return this != UNDECLARED;
    }

    /** Whether the server hook is the source of this packet. */
    public boolean fromServer() {
        return this == SENT_BY_SERVER;
    }

    /**
     * What names the event among the copies of all players; empty when copies
     * at connections are never recorded.
     */
    public Optional<Object> identity(Object decodedPacket, PacketPayload payload) {
        return Optional.empty();
    }

    private static final class Dropped extends RecipientCopies {
        private final String name;

        private Dropped(String name) {
            this.name = name;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private static final class AllPlayers<P> extends RecipientCopies {
        private final Class<P> packetType;
        private final Function<? super P, ?> identity;

        private AllPlayers(Class<P> packetType, Function<? super P, ?> identity) {
            this.packetType = packetType;
            this.identity = identity;
        }

        @Override
        public Optional<Object> identity(Object decodedPacket, PacketPayload payload) {
            if (packetType == null) {
                return Optional.of(payload);
            }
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
            return packetType == null
                    ? "identical payload to all players"
                    : "to all players, keyed by " + packetType.getSimpleName();
        }
    }
}
