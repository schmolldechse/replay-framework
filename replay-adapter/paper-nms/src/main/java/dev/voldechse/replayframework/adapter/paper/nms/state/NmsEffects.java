package dev.voldechse.replayframework.adapter.paper.nms.state;

import java.util.Collection;
import java.util.List;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;

/**
 * The status effects of an entity as the packets a recording keeps. The server
 * sends them only to the player who has them and to who rides the entity.
 */
public final class NmsEffects {

    private NmsEffects() {
    }

    /** What an entity has now; nothing when it cannot have any. */
    public static Collection<MobEffectInstance> of(Entity entity) {
        return entity instanceof LivingEntity living ? living.getActiveEffects() : List.of();
    }

    /** The packets that say an entity has these effects, new or changed. */
    public static List<Object> active(int entityId, Collection<MobEffectInstance> effects) {
        return effects.stream()
                .<Object>map(effect -> new ClientboundUpdateMobEffectPacket(entityId, effect, false))
                .toList();
    }

    /** The packets that say an entity does not have these effects any more. */
    public static List<Object> ended(int entityId, Collection<MobEffectInstance> effects) {
        return effects.stream()
                .<Object>map(effect -> new ClientboundRemoveMobEffectPacket(entityId, effect.getEffect()))
                .toList();
    }
}
