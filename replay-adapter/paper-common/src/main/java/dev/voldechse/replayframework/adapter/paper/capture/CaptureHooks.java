package dev.voldechse.replayframework.adapter.paper.capture;

import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.paper.argus.platform.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.state.StateChange;
import dev.voldechse.replayframework.adapter.paper.argus.value.BossBarRegistry;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import io.netty.channel.Channel;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.bukkit.entity.Player;

/**
 * The version-specific half of capture, implemented once per Minecraft
 * version. Everything else, from the connection handlers to Argus and the
 * capture order, is shared in {@link PaperCaptureBridge}.
 */
public interface CaptureHooks {

    /** The live packet registry the adapter verified. */
    PacketRegistry registry();

    /** One definition per clientbound PLAY packet of this version. */
    ClientboundPacketDefinitionCatalog<?> definitions();

    /** The eyes, sampled state and platform queries of this version. */
    ArgusPlatform argus(BossBarRegistry bossBars);

    /** The current server tick. */
    long serverTick();

    /** The open connection of an online player. */
    Channel channel(Player player);

    /** The player a connection belongs to, once it is in the game. */
    Optional<ConnectionPlayer> player(Channel channel);

    /** The packets of a bundle, or the message itself. */
    List<Object> unbundle(Object message);

    /**
     * Encodes a packet a connection is sent, with that connection's live
     * codec. Empty when the message is not a PLAY packet of this version.
     */
    Optional<PacketCodec.EncodedPacket> encodeSent(Channel channel, Object message);

    /**
     * Encodes a PLAY packet built on the server thread, such as one of an
     * eye. Empty when the packet's definition is not observable by eyes.
     */
    Optional<PacketCodec.EncodedPacket> encodeObserved(Object packet);

    /** Encodes a PLAY packet that carries state or an actor effect. */
    PacketCodec.EncodedPacket encodeState(Object packet);

    /** Calls the action with every connection opened from now on, until {@link #stopWatchingConnections()}. */
    void watchConnections(Consumer<Channel> action);

    /** Stops calling the action of {@link #watchConnections}. */
    void stopWatchingConnections();

    /** The key of a native dimension, such as {@code minecraft:overworld}. */
    String dimensionKey(Object dimension);

    /** The dimension key of a native level. */
    String levelKey(Object level);

    /** The coordinates of a native block position. */
    BlockPosition blockPosition(Object position);

    /**
     * What the server changed, as a recording sees it: a block that may hold
     * state, or an object that holds the state of a subject. Empty when it
     * concerns nothing a recording keeps. Called on whatever thread the server
     * changes the state, for every block set in a world.
     *
     * @param owner what the server changed
     * @param position the block position the change names, or {@code null}
     * @param state the block state that is about to be set, or {@code null}
     */
    Optional<StateChange> stateChange(
            Object owner, Object position, Object state);

    /** The native packet of a block-breaking progress. */
    Object blockDestruction(int breakerId, Object position, int progress);

    /**
     * The sound a packet to an entity's trackers plays on that entity; empty
     * for any other packet.
     */
    Optional<Sent> trackedSound(Object entity, Object packet);

    /**
     * The particles the level sends to these players, placed where they
     * appear; empty when only selected players get them, which is their view.
     */
    Optional<Sent> particles(Object level, Object receivers, Object packet);

    /**
     * The packet of an explosion at its center, without any player's
     * knockback; empty when the explosion was cancelled.
     */
    Optional<Sent> explosion(Object level, Object explosion, int blocks, Object smallParticles,
            Object largeParticles, Object blockParticles, Object sound, Object source);

    /**
     * An event the level announces to every player; empty when the game rule
     * keeps it local, where the server broadcasts it around its position.
     */
    Optional<Sent> globalLevelEvent(Object level, int type, Object position, int data);

    /**
     * A packet the server sends from a place.
     *
     * @param world the dimension key
     * @param x the x coordinate of the place
     * @param y the y coordinate of the place
     * @param z the z coordinate of the place
     * @param packet the native packet
     */
    record Sent(String world, double x, double y, double z, Object packet) {
    }

    /**
     * The player of a connection.
     *
     * @param id the profile UUID
     * @param name the profile name
     */
    record ConnectionPlayer(UUID id, String name) {
    }
}

