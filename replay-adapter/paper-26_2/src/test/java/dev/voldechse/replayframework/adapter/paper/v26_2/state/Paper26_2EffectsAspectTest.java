package dev.voldechse.replayframework.adapter.paper.v26_2.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.protocol.game.ClientboundRemoveMobEffectPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateMobEffectPacket;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import org.bukkit.potion.PotionEffectType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class Paper26_2EffectsAspectTest {

    private static final RecordedSubject PLAYER = RecordedSubject.player(UUID.randomUUID());
    private final Paper26_2EffectsAspect aspect = new Paper26_2EffectsAspect();

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void anEffectThatRunsDownIsNoChange() {
        Paper26_2EffectsAspect.Reading before = reading(100L, speed(1200, 1));
        Paper26_2EffectsAspect.Reading now = reading(160L, speed(1140, 1));

        assertTrue(aspect.changes(before, now).isEmpty());
    }

    @Test
    void aRefreshedEffectIsAChange() {
        Paper26_2EffectsAspect.Reading before = reading(100L, speed(1200, 1));
        Paper26_2EffectsAspect.Reading now = reading(160L, speed(1800, 1));

        List<Object> changes = aspect.changes(before, now);

        assertEquals(1, changes.size());
        assertEquals(1800, assertInstanceOf(ClientboundUpdateMobEffectPacket.class, changes.get(0)).getEffectDurationTicks());
    }

    @Test
    void aNewAndAnEndedEffectAreChanges() {
        Paper26_2EffectsAspect.Reading before = reading(100L, speed(1200, 1));
        Paper26_2EffectsAspect.Reading now = reading(110L, new MobEffectInstance(MobEffects.NIGHT_VISION, 600, 0));

        List<Object> changes = aspect.changes(before, now);

        assertEquals(2, changes.size());
        assertInstanceOf(ClientboundUpdateMobEffectPacket.class, changes.get(0));
        assertInstanceOf(ClientboundRemoveMobEffectPacket.class, changes.get(1));
    }

    @Test
    void theEffectsOfAPlayerReadBackAsTheyWere() {
        List<Object> packets = new ArrayList<>(aspect.packets(reading(100L, speed(1200, 1))));

        SubjectState.Effects effects = decode(packets).aspect(SubjectState.EFFECTS).orElseThrow();

        assertEquals(1, effects.effects().size());
        assertEquals(PotionEffectType.SPEED, effects.effects().get(0).getType());
        assertEquals(1, effects.effects().get(0).getAmplifier());
        assertEquals(1200, effects.effects().get(0).getDuration());
    }

    @Test
    void aRemovedEffectIsGone() {
        Paper26_2EffectsAspect.Reading first = reading(100L, speed(1200, 1));
        List<Object> packets = new ArrayList<>(aspect.packets(first));
        packets.addAll(aspect.changes(first, reading(120L)));

        assertTrue(decode(packets).aspect(SubjectState.EFFECTS).orElseThrow().effects().isEmpty());
    }

    private SubjectState decode(List<Object> packets) {
        return Paper26_2StateAspects.ALL.decode(PLAYER.kind(), packets).orElseThrow();
    }

    private static Paper26_2EffectsAspect.Reading reading(long gameTime, MobEffectInstance... effects) {
        return new Paper26_2EffectsAspect.Reading(7, gameTime, List.of(effects));
    }

    private static MobEffectInstance speed(int duration, int amplifier) {
        return new MobEffectInstance(MobEffects.SPEED, duration, amplifier);
    }
}
