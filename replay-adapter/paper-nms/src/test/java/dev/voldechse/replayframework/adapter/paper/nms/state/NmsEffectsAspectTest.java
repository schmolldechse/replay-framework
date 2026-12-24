package dev.voldechse.replayframework.adapter.paper.nms.state;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class NmsEffectsAspectTest {

    private static final RecordedSubject PLAYER = RecordedSubject.player(UUID.randomUUID());

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void theEffectsOfAPlayerReadBackAsTheyWere() {
        SubjectState.Effects effects = decode(NmsEffects.active(7, List.of(speed(1200, 1))));

        assertEquals(1, effects.effects().size());
        assertEquals(PotionEffectType.SPEED, effects.effects().getFirst().getType());
        assertEquals(1, effects.effects().getFirst().getAmplifier());
        assertEquals(1200, effects.effects().getFirst().getDuration());
    }

    @Test
    void aChangedEffectTakesThePlaceOfTheOldOneAndAnEndedOneIsGone() {
        List<Object> packets = new ArrayList<>(NmsEffects.active(7, List.of(
                speed(1200, 1), new MobEffectInstance(MobEffects.NIGHT_VISION, 600, 0))));
        packets.addAll(NmsEffects.active(7, List.of(speed(1800, 2))));
        packets.addAll(NmsEffects.ended(7, List.of(new MobEffectInstance(MobEffects.NIGHT_VISION, 0, 0))));

        assertEquals(List.of(new PotionEffect(PotionEffectType.SPEED, 1800, 2, false, true)), decode(packets).effects());
    }

    private static SubjectState.Effects decode(List<Object> packets) {
        return NmsStateAspects.ALL.decode(PLAYER.kind(), packets).orElseThrow()
                .aspect(SubjectState.EFFECTS).orElseThrow();
    }

    private static MobEffectInstance speed(int duration, int amplifier) {
        return new MobEffectInstance(MobEffects.SPEED, duration, amplifier);
    }
}
