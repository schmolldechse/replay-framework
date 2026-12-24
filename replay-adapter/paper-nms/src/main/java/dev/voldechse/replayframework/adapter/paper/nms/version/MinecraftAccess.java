package dev.voldechse.replayframework.adapter.paper.nms.version;

import dev.voldechse.replayframework.adapter.paper.content.SceneChange;
import it.unimi.dsi.fastutil.ints.IntList;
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

/** What Minecraft names or shapes differently from version to version. */
public interface MinecraftAccess {

    IntList entityIds(ClientboundRemoveEntitiesPacket packet);

    /** The total displacement of a relative movement, in blocks. */
    Vec3 displacement(ClientboundMoveEntityPacket packet);

    /** Position and rotation after an absolute movement. */
    SceneChange.Position destination(ClientboundEntityPositionSyncPacket packet);

    int chunkX(ClientboundLevelChunkWithLightPacket packet);

    int chunkZ(ClientboundLevelChunkWithLightPacket packet);

    /** Hands every block entity of the chunk to the output. */
    void blockEntities(
            ClientboundLevelChunkWithLightPacket packet, ClientboundLevelChunkPacketData.BlockEntityTagOutput output);

    InteractionHand hand(ServerboundUseItemOnPacket packet);

    BlockHitResult hitResult(ServerboundUseItemOnPacket packet);

    Vec3 position(ClientboundLevelParticlesPacket packet);

    /**
     * An explosion as a player out of its reach sees it, without knockback.
     *
     * @param playSound whether the client plays the sound, always true in versions without this
     *     field
     */
    ClientboundExplodePacket explosion(
            Vec3 center,
            float radius,
            int blocks,
            ParticleOptions particle,
            Holder<SoundEvent> sound,
            WeightedList<ExplosionParticleInfo> debris,
            boolean playSound);

    /** The tracker of an entity that is refreshed every tick and sends to the given synchronizer. */
    ServerEntity tracker(ServerLevel level, Entity entity, ServerEntity.Synchronizer synchronizer);
}
