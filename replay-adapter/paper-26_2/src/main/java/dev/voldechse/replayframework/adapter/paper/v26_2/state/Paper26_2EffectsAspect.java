package dev.voldechse.replayframework.adapter.paper.v26_2.state;

import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.state.StateAspect;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import org.bukkit.craftbukkit.potion.CraftPotionEffectType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * The status effects of a player.
 *
 * <p>The server tells only the player itself about its effects, so the
 * observer that records the world never receives them, and the world track
 * has them only in its checkpoints. They are looked at every tick instead.
 * An effect that runs down is not a change: the signature holds the tick an
 * effect ends at, which stays the same while it counts down and moves when it
 * is refreshed.</p>
 */
final class Paper26_2EffectsAspect implements StateAspect<Entity, Paper26_2EffectsAspect.Reading> {

    /** The effects of a player and the game time they were read at. */
    record Reading(int entityId, long gameTime, List<MobEffectInstance> effects) {
    }

    @Override
    public RecordedSubject.Kind kind() {
        return RecordedSubject.Kind.PLAYER;
    }

    @Override
    public boolean appliesTo(Entity subject) {
        return subject instanceof ServerPlayer;
    }

    @Override
    public Optional<SubjectSample.Cadence> cadence() {
        return Optional.of(SubjectSample.Cadence.EVERY_TICK);
    }

    @Override
    public long signature(Entity subject) {
        ServerPlayer player = (ServerPlayer) subject;
        long gameTime = player.level().getGameTime();
        long signature = 1L;
        for (MobEffectInstance effect : player.getActiveEffects()) {
            signature = 31L * signature + effect.getEffect().hashCode();
            signature = 31L * signature + effect.getAmplifier();
            signature = 31L * signature + (effect.isAmbient() ? 1 : 0) + (effect.isVisible() ? 2 : 0)
                    + (effect.showIcon() ? 4 : 0);
            signature = 31L * signature + endsAt(effect, gameTime);
        }
        return signature;
    }

    @Override
    public Reading read(Entity subject) {
        ServerPlayer player = (ServerPlayer) subject;
        List<MobEffectInstance> copies = new ArrayList<>();
        player.getActiveEffects().forEach(effect -> copies.add(new MobEffectInstance(effect)));
        return new Reading(player.getId(), player.level().getGameTime(), copies);
    }

    @Override
    public List<Object> packets(Reading reading) {
        List<Object> packets = new ArrayList<>();
        reading.effects().forEach(effect ->
                packets.add(new ClientboundUpdateMobEffectPacket(reading.entityId(), effect, false)));
        return packets;
    }

    @Override
    public List<Object> changes(Reading before, Reading now) {
        List<Object> changes = new ArrayList<>();
        for (MobEffectInstance effect : now.effects()) {
            Optional<MobEffectInstance> earlier = find(before, effect.getEffect());
            if (earlier.isEmpty() || differs(earlier.get(), before.gameTime(), effect, now.gameTime())) {
                changes.add(new ClientboundUpdateMobEffectPacket(now.entityId(), effect, false));
            }
        }
        for (MobEffectInstance effect : before.effects()) {
            if (find(now, effect.getEffect()).isEmpty()) {
                changes.add(new ClientboundRemoveMobEffectPacket(now.entityId(), effect.getEffect()));
            }
        }
        return changes;
    }

    @Override
    public Decoding decoding() {
        return new Decoding() {
            private final Map<PotionEffectType, PotionEffect> effects = new LinkedHashMap<>();

            @Override
            public boolean accept(Object packet) {
                if (packet instanceof ClientboundUpdateMobEffectPacket update) {
                    PotionEffectType type = CraftPotionEffectType.minecraftHolderToBukkit(update.getEffect());
                    effects.put(type, new PotionEffect(
                            type,
                            update.getEffectDurationTicks(),
                            update.getEffectAmplifier(),
                            update.isEffectAmbient(),
                            update.isEffectVisible(),
                            update.effectShowsIcon()));
                    return true;
                }
                if (packet instanceof ClientboundRemoveMobEffectPacket removed) {
                    effects.remove(CraftPotionEffectType.minecraftHolderToBukkit(removed.effect()));
                    return true;
                }
                return false;
            }

            @Override
            public void finish(SubjectState.Builder state) {
                // A player without a packet has no effects; that is known, not missing.
                state.put(SubjectState.EFFECTS, new SubjectState.Effects(List.copyOf(effects.values())));
            }
        };
    }

    private static Optional<MobEffectInstance> find(Reading reading, Holder<MobEffect> type) {
        return reading.effects().stream().filter(effect -> effect.getEffect().equals(type)).findFirst();
    }

    private static boolean differs(MobEffectInstance before, long beforeTime, MobEffectInstance now, long nowTime) {
        return before.getAmplifier() != now.getAmplifier()
                || before.isAmbient() != now.isAmbient()
                || before.isVisible() != now.isVisible()
                || before.showIcon() != now.showIcon()
                || endsAt(before, beforeTime) != endsAt(now, nowTime);
    }

    /** The game time an effect ends at, or -1 if it never does. */
    private static long endsAt(MobEffectInstance effect, long gameTime) {
        return effect.isInfiniteDuration() ? -1L : gameTime + effect.getDuration();
    }
}
