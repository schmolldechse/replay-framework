package dev.voldechse.replayframework.adapter.paper.v26_3.capture;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ExplosionParticleInfo;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;
import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.paper.argus.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.BossBarRegistry;
import dev.voldechse.replayframework.adapter.paper.capture.CaptureHooks;
import dev.voldechse.replayframework.adapter.paper.channel.PipelineNames;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinitionCatalog;
import dev.voldechse.replayframework.adapter.paper.v26_3.argus.Paper26_3ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.v26_3.checkpoint.Paper26_3NativePacketCodec;
import dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.Paper26_3ClientboundPacketCatalog;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import io.netty.channel.Channel;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.bukkit.entity.Player;

/**
 * The Paper 26.3 half of capture: the live codec and definitions, the Argus
 * platform, the identity of a connection, Paper's hook for new connections,
 * the serverbound definitions and the actor effects.
 */
public final class Paper26_3CaptureHooks implements CaptureHooks {

    private static final Key CONNECTION_LISTENER_KEY = Key.key("replayframework", "capture_handlers");

    private final PaperConnectionAccessor accessor;
    private final PacketRegistry registry;
    private final Paper26_3NativePacketCodec codec;

    /**
     * @param accessor access to Paper connections
     * @param registry the verified 26.3 registry
     * @param codec encodes packets built on the server thread
     */
    public Paper26_3CaptureHooks(
            PaperConnectionAccessor accessor, PacketRegistry registry, Paper26_3NativePacketCodec codec) {
        this.accessor = Objects.requireNonNull(accessor, "accessor");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.codec = Objects.requireNonNull(codec, "codec");
    }

    @Override
    public PacketRegistry registry() {
        return registry;
    }

    @Override
    public ClientboundPacketDefinitionCatalog<?> definitions() {
        return Paper26_3ClientboundPacketCatalog.catalog();
    }

    @Override
    public ArgusPlatform argus(BossBarRegistry bossBars) {
        return new Paper26_3ArgusPlatform(bossBars);
    }

    @Override
    public long serverTick() {
        return accessor.currentServerTick();
    }

    @Override
    public Channel channel(Player player) {
        return accessor.connectionFor(player).channel();
    }

    @Override
    public Optional<ConnectionPlayer> player(Channel channel) {
        if (channel.pipeline().get(PipelineNames.PACKET_HANDLER) instanceof Connection connection
                && connection.getPacketListener() instanceof ServerGamePacketListenerImpl game) {
            return Optional.of(new ConnectionPlayer(game.player.getUUID(), game.player.getGameProfile().name()));
        }
        return Optional.empty();
    }

    @Override
    public List<Object> unbundle(Object message) {
        return Paper26_3ArgusPlatform.unbundlePacket(message);
    }

    @Override
    public Optional<PacketCodec.EncodedPacket> encodeSent(Channel channel, Object message) {
        if (!(message instanceof Packet<?>)) {
            return Optional.empty();
        }
        Optional<ConnectionPlayer> player = player(channel);
        if (player.isEmpty()) {
            return Optional.empty();
        }
        PacketCodec.EncodedPacket wire = accessor.inspectAndEncode(
                new PaperConnectionAccessor.ConnectionHandle(player.get().id(), channel), message, registry);
        return wire.phase() == PacketPhase.PLAY
                ? Optional.of(wire)
                : Optional.empty();
    }

    @Override
    public Optional<PacketCodec.EncodedPacket> encodeObserved(Object packet) {
        return codec.encodeObserved(nativePacket(packet))
                .map(encoded -> clientbound(encoded.packetId(), encoded.payload()));
    }

    @Override
    public PacketCodec.EncodedPacket encodeState(Object packet) {
        Paper26_3NativePacketCodec.EncodedStatePacket encoded = codec.encodeState(nativePacket(packet));
        return clientbound(encoded.packetId(), encoded.payload());
    }

    @Override
    public String dimensionKey(Object dimension) {
        return ((net.minecraft.resources.ResourceKey<?>) dimension).identifier().toString();
    }

    @Override
    public String levelKey(Object level) {
        return ((net.minecraft.server.level.ServerLevel) level).dimension().identifier().toString();
    }

    @Override
    public dev.voldechse.replayframework.api.recording.BlockPosition blockPosition(Object position) {
        net.minecraft.core.BlockPos block = (net.minecraft.core.BlockPos) position;
        return new dev.voldechse.replayframework.api.recording.BlockPosition(
                block.getX(), block.getY(), block.getZ());
    }

    @Override
    public Optional<dev.voldechse.replayframework.adapter.paper.argus.StateChange> stateChange(
            Object owner, Object position, Object state) {
        if (owner instanceof net.minecraft.world.level.chunk.LevelChunk chunk) {
            // A block is about to be set: it matters when it holds a block entity before or after.
            net.minecraft.core.BlockPos block = (net.minecraft.core.BlockPos) position;
            if (!((net.minecraft.world.level.block.state.BlockState) state).hasBlockEntity()
                    && !chunk.getBlockState(block).hasBlockEntity()) {
                return Optional.empty();
            }
            return block(chunk.getLevel(), block);
        }
        if (owner instanceof net.minecraft.world.level.Level level) {
            return block(level, (net.minecraft.core.BlockPos) position);
        }
        if (owner instanceof net.minecraft.world.level.block.entity.BlockEntity blockEntity) {
            return block(blockEntity.getLevel(), blockEntity.getBlockPos());
        }
        return Optional.of(new dev.voldechse.replayframework.adapter.paper.argus.StateChange.Owner(owner));
    }

    private Optional<dev.voldechse.replayframework.adapter.paper.argus.StateChange> block(
            net.minecraft.world.level.Level level, net.minecraft.core.BlockPos position) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel server)) {
            return Optional.empty();
        }
        return Optional.of(new dev.voldechse.replayframework.adapter.paper.argus.StateChange.Block(
                levelKey(server), blockPosition(position)));
    }

    @Override
    public Object blockDestruction(int breakerId, Object position, int progress) {
        return new net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket(
                breakerId, (net.minecraft.core.BlockPos) position, progress);
    }

    @Override
    public Optional<Sent> trackedSound(Object entity, Object packet) {
        if (!(packet instanceof ClientboundSoundEntityPacket)) {
            return Optional.empty();
        }
        Entity tracked = (Entity) entity;
        return Optional.of(new Sent(
                tracked.level().dimension().identifier().toString(),
                tracked.getX(), tracked.getY(), tracked.getZ(), packet));
    }

    @Override
    public Optional<Sent> particles(Object level, Object receivers, Object sent) {
        ServerLevel world = ServerLevel.class.cast(level);
        // A plugin that names receivers of its own shows them their view.
        if (receivers != world.players()) {
            return Optional.empty();
        }
        ClientboundLevelParticlesPacket packet = ClientboundLevelParticlesPacket.class.cast(sent);
        return Optional.of(new Sent(levelKey(world), packet.x(), packet.y(), packet.z(), packet));
    }

    @Override
    public Optional<Sent> explosion(Object level, Object explosion, int blocks, Object smallParticles,
            Object largeParticles, Object blockParticles, Object sound, Object source) {
        ServerExplosion exploded = ServerExplosion.class.cast(explosion);
        if (exploded.wasCanceled) {
            return Optional.empty();
        }
        Vec3 center = exploded.center();
        @SuppressWarnings("unchecked")
        Holder<SoundEvent> explosionSound = (Holder<SoundEvent>) sound;
        @SuppressWarnings("unchecked")
        WeightedList<ExplosionParticleInfo> debris = (WeightedList<ExplosionParticleInfo>) blockParticles;
        ClientboundExplodePacket packet = new ClientboundExplodePacket(
                center,
                exploded.radius(),
                blocks,
                Optional.empty(),
                ParticleOptions.class.cast(exploded.isSmall() ? smallParticles : largeParticles),
                explosionSound,
                debris,
                source == null || !Entity.class.cast(source).isSilent());
        return Optional.of(new Sent(levelKey(level), center.x, center.y, center.z, packet));
    }

    @Override
    public Optional<Sent> globalLevelEvent(Object level, int type, Object position, int data) {
        ServerLevel world = ServerLevel.class.cast(level);
        if (!world.getGameRules().get(GameRules.GLOBAL_SOUND_EVENTS)) {
            return Optional.empty();
        }
        BlockPos block = BlockPos.class.cast(position);
        return Optional.of(new Sent(levelKey(world), block.getX(), block.getY(), block.getZ(),
                new ClientboundLevelEventPacket(type, block, data, true)));
    }

    @Override
    public void watchConnections(Consumer<Channel> action) {
        Objects.requireNonNull(action, "action");
        io.papermc.paper.network.ChannelInitializeListenerHolder.addListener(CONNECTION_LISTENER_KEY, action::accept);
    }

    @Override
    public void stopWatchingConnections() {
        io.papermc.paper.network.ChannelInitializeListenerHolder.removeListener(CONNECTION_LISTENER_KEY);
    }

    private static Packet<?> nativePacket(Object packet) {
        if (!(packet instanceof Packet<?> nativePacket)) {
            throw new IncompatibleAdapterException("capture packet is not a Paper 26.3 packet");
        }
        return nativePacket;
    }

    private static PacketCodec.EncodedPacket clientbound(int packetId, PacketPayload payload) {
        return new PacketCodec.EncodedPacket(
                PacketPhase.PLAY, PacketDescriptor.Direction.CLIENTBOUND, packetId, payload);
    }
}
