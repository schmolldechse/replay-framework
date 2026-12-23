package dev.voldechse.replayframework.adapter.paper.nms.capture;

import dev.voldechse.replayframework.adapter.paper.argus.state.StateChange;
import dev.voldechse.replayframework.adapter.paper.capture.ServerReport;
import dev.voldechse.replayframework.adapter.paper.nms.argus.state.NmsSubjectStates;
import dev.voldechse.replayframework.adapter.paper.nms.state.NmsEffects;
import dev.voldechse.replayframework.adapter.paper.nms.version.MinecraftAccess;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.hook.event.ServerEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ExplosionParticleInfo;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.protocol.game.ClientboundBlockDestructionPacket;
import net.minecraft.network.protocol.game.ClientboundExplodePacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;

/**
 * Knows what the objects of a {@link ServerEvent} are, and says what the event
 * means to a recording.
 */
final class NmsServerReports {

    private final MinecraftAccess minecraft;

    NmsServerReports(MinecraftAccess minecraft) {
        this.minecraft = Objects.requireNonNull(minecraft, "minecraft");
    }

    /** What an event means; empty when a recording keeps nothing of it. */
    List<ServerReport> of(ServerEvent event) {
        return switch (event) {
            case ServerEvent.SentAround sent -> List.of(new ServerReport.Sent(
                    ((ResourceKey<?>) sent.dimension()).identifier().toString(),
                    sent.x(), sent.y(), sent.z(), sent.packet(), false));
            case ServerEvent.BlockBreaking breaking -> blockBreaking(breaking);
            case ServerEvent.SentToTrackers sent -> sentToTrackers((Entity) sent.entity(), sent.packet());
            case ServerEvent.ParticlesSent sent -> particles(
                    (ServerLevel) sent.level(), sent.receivers(), (ClientboundLevelParticlesPacket) sent.packet());
            case ServerEvent.Exploded exploded -> explosion(exploded);
            case ServerEvent.AnnouncedToAll announced -> announcement(announced);
            case ServerEvent.BlockEntityChanged changed ->
                    blockChanged((Level) changed.level(), (BlockPos) changed.position());
            case ServerEvent.BlockSet set ->
                    blockSet((LevelChunk) set.chunk(), (BlockPos) set.position(), (BlockState) set.state());
            case ServerEvent.ContentsChanged changed -> changed.owner() instanceof BlockEntity block
                    ? blockChanged(block.getLevel(), block.getBlockPos())
                    : List.of(new ServerReport.Changed(new StateChange.Owner(changed.owner())));
            // What it had goes with the old data, and what it has now comes with the new.
            case ServerEvent.EntityLoading loading -> changed(loading.entity(), entity ->
                    NmsEffects.ended(entity.getId(), NmsEffects.of(entity)));
            case ServerEvent.EntityLoaded loaded -> {
                List<ServerReport> reports = new ArrayList<>(changed(loaded.entity(), entity ->
                        NmsEffects.active(entity.getId(), NmsEffects.of(entity))));
                reports.add(new ServerReport.Changed(new StateChange.Owner(loaded.entity())));
                yield reports;
            }
            case ServerEvent.EffectActive active -> changed(active.entity(), entity ->
                    NmsEffects.active(entity.getId(), List.of((MobEffectInstance) active.effect())));
            case ServerEvent.EffectsEnded ended -> changed(ended.entity(), entity -> NmsEffects.ended(
                    entity.getId(), ended.effects().stream().map(MobEffectInstance.class::cast).toList()));
            // The bridge keeps the bars itself, whether a recording runs or not.
            case ServerEvent.BossBarShown shown -> List.of();
        };
    }

    /**
     * A change of an entity. While the world is generated on other threads an
     * entity belongs to no scene yet; what it has then is read when it appears.
     */
    private static List<ServerReport> changed(Object changed, Function<Entity, List<Object>> packets) {
        Entity entity = (Entity) changed;
        if (!(entity.level() instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            return List.of();
        }
        List<Object> said = packets.apply(entity);
        return said.isEmpty() ? List.of() : List.of(new ServerReport.EntityChanged(
                key(level),
                entity.getId(),
                entity instanceof ServerPlayer
                        ? Optional.of(NmsSubjectStates.subject(entity))
                        : Optional.empty(),
                said));
    }

    private static List<ServerReport> blockBreaking(ServerEvent.BlockBreaking breaking) {
        BlockPos block = (BlockPos) breaking.position();
        return List.of(new ServerReport.Sent(
                key((ServerLevel) breaking.level()), block.getX(), block.getY(), block.getZ(),
                new ClientboundBlockDestructionPacket(breaking.breakerId(), block, breaking.progress()), false));
    }

    /** The sound a plugin plays on an entity; anything else its trackers get is seen by the eyes. */
    private static List<ServerReport> sentToTrackers(Entity entity, Object packet) {
        return packet instanceof ClientboundSoundEntityPacket
                ? List.of(new ServerReport.Sent(
                        key(entity.level()), entity.getX(), entity.getY(), entity.getZ(), packet, false))
                : List.of();
    }

    /** Particles where they appear, unless a plugin names receivers of its own: those get their view. */
    private List<ServerReport> particles(ServerLevel level, Object receivers, ClientboundLevelParticlesPacket packet) {
        if (receivers != level.players()) {
            return List.of();
        }
        Vec3 at = minecraft.position(packet);
        return List.of(new ServerReport.Sent(key(level), at.x, at.y, at.z, packet, false));
    }

    /** An explosion at its center, without any player's knockback, unless it was cancelled. */
    private List<ServerReport> explosion(ServerEvent.Exploded event) {
        ServerExplosion explosion = (ServerExplosion) event.explosion();
        if (explosion.wasCanceled) {
            return List.of();
        }
        Vec3 center = explosion.center();
        @SuppressWarnings("unchecked")
        Holder<SoundEvent> sound = (Holder<SoundEvent>) event.sound();
        @SuppressWarnings("unchecked")
        WeightedList<ExplosionParticleInfo> debris = (WeightedList<ExplosionParticleInfo>) event.blockParticles();
        ClientboundExplodePacket packet = minecraft.explosion(
                center,
                explosion.radius(),
                event.blocks(),
                (ParticleOptions) (explosion.isSmall() ? event.smallParticles() : event.largeParticles()),
                sound,
                debris,
                event.source() == null || !((Entity) event.source()).isSilent());
        return List.of(new ServerReport.Sent(
                key((ServerLevel) event.level()), center.x, center.y, center.z, packet, false));
    }

    /** An event for every player, unless the game rule keeps it local: then it is sent around its position. */
    private static List<ServerReport> announcement(ServerEvent.AnnouncedToAll event) {
        ServerLevel level = (ServerLevel) event.level();
        if (!level.getGameRules().get(GameRules.GLOBAL_SOUND_EVENTS)) {
            return List.of();
        }
        BlockPos block = (BlockPos) event.position();
        return List.of(new ServerReport.Sent(key(level), block.getX(), block.getY(), block.getZ(),
                new ClientboundLevelEventPacket(event.type(), block, event.data(), true), true));
    }

    /** A block about to be set matters when it holds a block entity before or after. */
    private static List<ServerReport> blockSet(LevelChunk chunk, BlockPos position, BlockState state) {
        return state.hasBlockEntity() || chunk.getBlockState(position).hasBlockEntity()
                ? blockChanged(chunk.getLevel(), position)
                : List.of();
    }

    private static List<ServerReport> blockChanged(Level level, BlockPos position) {
        return level instanceof ServerLevel
                ? List.of(new ServerReport.Changed(new StateChange.Block(
                        key(level), new BlockPosition(position.getX(), position.getY(), position.getZ()))))
                : List.of();
    }

    private static String key(Level level) {
        return level.dimension().identifier().toString();
    }
}
