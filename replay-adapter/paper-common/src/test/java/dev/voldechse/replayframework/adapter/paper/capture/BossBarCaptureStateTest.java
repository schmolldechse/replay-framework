package dev.voldechse.replayframework.adapter.paper.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;

final class BossBarCaptureStateTest {

    private static final UUID BAR = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-000000000005");

    @Test
    void keepsOneBarWhileAnotherRecipientInTheSameWorldHasIt() {
        BossBarCaptureState state = new BossBarCaptureState();
        state.add(ALEX, "minecraft:overworld", BAR, bar("fight", 0.5f));
        state.add(STEVE, "minecraft:overworld", BAR, bar("fight", 0.5f));

        state.remove(ALEX, BAR);

        assertTrue(state.activeInWorld(BAR, "minecraft:overworld"));
        assertEquals(1, state.activeInWorld("minecraft:overworld").size());

        state.remove(STEVE, BAR);

        assertFalse(state.activeInWorld(BAR, "minecraft:overworld"));
        assertTrue(state.activeInWorld("minecraft:overworld").isEmpty());
    }

    @Test
    void keepsWorldsIndependent() {
        BossBarCaptureState state = new BossBarCaptureState();
        state.add(ALEX, "minecraft:overworld", BAR, bar("fight", 0.5f));
        state.add(STEVE, "minecraft:the_nether", BAR, bar("fight", 0.5f));

        state.remove(ALEX, BAR);

        assertFalse(state.activeInWorld(BAR, "minecraft:overworld"));
        assertTrue(state.activeInWorld(BAR, "minecraft:the_nether"));
    }

    @Test
    void appliesUpdatesToTheDetachedStateAndIgnoresUnknownBars() {
        BossBarCaptureState state = new BossBarCaptureState();
        state.add(ALEX, "minecraft:overworld", BAR, bar("fight", 0.5f));

        state.update(BAR, bar -> bar.progress(0.9f).name(Component.text("last stand")));

        BossBarSnapshot snapshot = state.activeInWorld("minecraft:overworld").getFirst();
        assertEquals(0.9f, snapshot.bar().progress());
        assertEquals(Component.text("last stand"), snapshot.bar().name());

        assertFalse(state.update(UUID.randomUUID(), bar -> { }));
    }

    @Test
    void reportsOnlyBarsWhoseLastRecipientCloses() {
        BossBarCaptureState state = new BossBarCaptureState();
        state.add(ALEX, "minecraft:overworld", BAR, bar("fight", 0.5f));
        state.add(STEVE, "minecraft:overworld", BAR, bar("fight", 0.5f));

        assertTrue(state.lastRecipientRemovals(ALEX).isEmpty());
        state.remove(STEVE, BAR);
        assertEquals(
                List.of(new BossBarCaptureState.Removal(BAR, java.util.Set.of("minecraft:overworld"))),
                state.lastRecipientRemovals(ALEX));
    }

    @Test
    void movesRecipientsWithTheirWorldAndForgetsDisconnectedOnes() {
        BossBarCaptureState state = new BossBarCaptureState();
        state.add(ALEX, "minecraft:overworld", BAR, bar("fight", 0.5f));

        state.moveRecipient(ALEX, "minecraft:the_nether");

        assertFalse(state.activeInWorld(BAR, "minecraft:overworld"));
        assertTrue(state.activeInWorld(BAR, "minecraft:the_nether"));

        state.removeRecipient(ALEX);

        assertTrue(state.activeInWorld("minecraft:the_nether").isEmpty());
    }

    @Test
    void snapshotsAreDetachedFromLaterUpdates() {
        BossBarCaptureState state = new BossBarCaptureState();
        state.add(ALEX, "minecraft:overworld", BAR, bar("fight", 0.5f));

        List<BossBarSnapshot> snapshots = state.activeInWorld("minecraft:overworld");
        state.update(BAR, bar -> bar.progress(0.1f));

        assertEquals(0.5f, snapshots.getFirst().bar().progress());
        assertEquals(0.1f, state.activeInWorld("minecraft:overworld").getFirst().bar().progress());
    }

    private static BossBar bar(String name, float progress) {
        BossBar bar = BossBar.bossBar(
                Component.text(name), progress, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        bar.addFlag(BossBar.Flag.PLAY_BOSS_MUSIC);
        return bar;
    }
}
