package dev.voldechse.replayframework.adapter.paper.nms.release;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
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
import net.minecraft.network.protocol.game.VecDelta;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.UpdateInterval;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** Reads and builds what Minecraft 26.3 names or shapes in its own way. */
public final class NmsMinecraftAccess implements MinecraftAccess {

    /** Relative movement is sent in fixed-point units of 1/4096 block. */
    private static final double UNITS_PER_BLOCK = 4096.0;

    @Override
    public IntList entityIds(ClientboundRemoveEntitiesPacket packet) {
        return packet.entityIds();
    }

    @Override
    public int chunkX(ClientboundLevelChunkWithLightPacket packet) {
        return packet.x();
    }

    @Override
    public int chunkZ(ClientboundLevelChunkWithLightPacket packet) {
        return packet.z();
    }

    @Override
    public void blockEntities(
            ClientboundLevelChunkWithLightPacket packet,
            ClientboundLevelChunkPacketData.BlockEntityTagOutput output) {
        packet.chunkData().forEachBlockEntityTag(packet.x(), packet.z(), output);
    }

    @Override
    public InteractionHand hand(ServerboundUseItemOnPacket packet) {
        return packet.hand();
    }

    @Override
    public BlockHitResult hitResult(ServerboundUseItemOnPacket packet) {
        return packet.hitResult();
    }

    /**
     * {@inheritDoc}
     *
     * <p>A {@link VecDelta} is one linear step or a list of steps, each
     * relative to the one before; the total is their sum.</p>
     */
    @Override
    public Vec3 displacement(ClientboundMoveEntityPacket packet) {
        long x = 0;
        long y = 0;
        long z = 0;
        switch (packet.getPositionDelta()) {
            case VecDelta.Linear linear -> {
                x = linear.xa();
                y = linear.ya();
                z = linear.za();
            }
            case VecDelta.Stepped stepped -> {
                for (VecDelta.Stepped.DeltaStep step : stepped.steps()) {
                    x += step.xa();
                    y += step.ya();
                    z += step.za();
                }
            }
            case VecDelta unknown -> throw new IncompatibleAdapterException(
                    "unknown relative movement delta " + unknown.getClass().getName());
        }
        return new Vec3(x / UNITS_PER_BLOCK, y / UNITS_PER_BLOCK, z / UNITS_PER_BLOCK);
    }

    @Override
    public SceneChange.Position destination(ClientboundEntityPositionSyncPacket packet) {
        Vec3 end = packet.position().endPosition();
        return new SceneChange.Position(end.x, end.y, end.z, packet.yRot(), packet.xRot());
    }

    @Override
    public Vec3 position(ClientboundLevelParticlesPacket packet) {
        return new Vec3(packet.x(), packet.y(), packet.z());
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
                center, radius, blocks, Optional.empty(), particle, sound, debris, playSound);
    }

    @Override
    public ServerEntity tracker(ServerLevel level, Entity entity, ServerEntity.Synchronizer synchronizer) {
        return new ServerEntity(level, entity, UpdateInterval.periodic(1), false, synchronizer, Set.of());
    }
}
