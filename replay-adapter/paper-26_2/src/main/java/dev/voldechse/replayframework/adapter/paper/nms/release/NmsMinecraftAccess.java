package dev.voldechse.replayframework.adapter.paper.nms.release;

import dev.voldechse.replayframework.adapter.paper.nms.version.MinecraftAccess;
import dev.voldechse.replayframework.adapter.paper.playback.scene.SceneChange;
import it.unimi.dsi.fastutil.ints.IntList;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ExplosionParticleInfo;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Reads and builds what Minecraft 26.2 names or shapes in its own way. */
public final class NmsMinecraftAccess implements MinecraftAccess {

    /** Relative movement is sent in fixed-point units of 1/4096 block. */
    private static final double UNITS_PER_BLOCK = 4096.0;

    @Override
    public IntList entityIds(ClientboundRemoveEntitiesPacket packet) {
        return packet.getEntityIds();
    }

    @Override
    public int chunkX(ClientboundLevelChunkWithLightPacket packet) {
        return packet.getX();
    }

    @Override
    public int chunkZ(ClientboundLevelChunkWithLightPacket packet) {
        return packet.getZ();
    }

    @Override
    public void blockEntities(
            ClientboundLevelChunkWithLightPacket packet,
            ClientboundLevelChunkPacketData.BlockEntityTagOutput output) {
        packet.getChunkData().getBlockEntitiesTagsConsumer(packet.getX(), packet.getZ()).accept(output);
    }

    @Override
    public InteractionHand hand(ServerboundUseItemOnPacket packet) {
        return packet.getHand();
    }

    @Override
    public BlockHitResult hitResult(ServerboundUseItemOnPacket packet) {
        return packet.getHitResult();
    }

    @Override
    public Vec3 displacement(ClientboundMoveEntityPacket packet) {
        return new Vec3(
                packet.getXa() / UNITS_PER_BLOCK,
                packet.getYa() / UNITS_PER_BLOCK,
                packet.getZa() / UNITS_PER_BLOCK);
    }

    @Override
    public SceneChange.Position destination(ClientboundEntityPositionSyncPacket packet) {
        Vec3 end = packet.values().position();
        return new SceneChange.Position(end.x, end.y, end.z, packet.values().yRot(), packet.values().xRot());
    }

    @Override
    public Vec3 position(ClientboundLevelParticlesPacket packet) {
        return new Vec3(packet.getX(), packet.getY(), packet.getZ());
    }

    @Override
    public ClientboundExplodePacket explosion(
            Vec3 center,
            float radius,
            int blocks,
            ParticleOptions particle,
            Holder<SoundEvent> sound,
            WeightedList<ExplosionParticleInfo> debris,
            boolean playSound) {
        return new ClientboundExplodePacket(
                center, radius, blocks, Optional.empty(), particle, sound, debris);
    }

    @Override
    public ServerEntity tracker(ServerLevel level, Entity entity, ServerEntity.Synchronizer synchronizer) {
        return new ServerEntity(level, entity, 1, false, synchronizer, Set.of());
    }
}
