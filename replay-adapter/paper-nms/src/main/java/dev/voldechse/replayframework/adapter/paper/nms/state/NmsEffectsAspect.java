package dev.voldechse.replayframework.adapter.paper.nms.state;

import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.state.StateAspect;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.bukkit.craftbukkit.potion.CraftPotionEffectType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * The status effects of a player. The server hook reports each change of them,
 * and they are read here for a checkpoint and for the first reading of the
 * player.
 */
final class NmsEffectsAspect implements StateAspect<Entity, List<Object>> {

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
        return Optional.empty();
    }

    @Override
    public long signature(Entity subject) {
        throw new UnsupportedOperationException("the server hook reports the effects");
    }

    @Override
    public List<Object> read(Entity subject) {
        return NmsEffects.active(subject.getId(), NmsEffects.of(subject));
    }

    @Override
    public List<Object> packets(List<Object> reading) {
        return reading;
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
}
