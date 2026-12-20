package dev.voldechse.replayframework.adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class CaptureContextTest {

    private static final Key OVERWORLD = Key.key("minecraft:overworld");
    private static final CaptureSubject ALEX = new CaptureSubject(TrackSubject.player(UUID.randomUUID()), "Alex");

    @Test
    void aContextWithAWorldTargetsTheWorldSceneAndOneWithoutTargetsTheGlobalScene() {
        CaptureContext world = context(Optional.of(OVERWORLD));
        CaptureContext global = context(Optional.empty());

        assertEquals(CaptureTarget.worldScene(), world.target());
        assertFalse(world.globalScene());
        assertEquals(CaptureTarget.globalScene(), global.target());
        assertTrue(global.globalScene());
    }

    @Test
    void theTargetCanBeReplacedByADomainTarget() {
        CaptureContext context = context(Optional.of(OVERWORLD)).withSubject(ALEX);

        assertEquals(CaptureTarget.subjectState(ALEX), context.target());
        assertFalse(context.globalScene());
        assertEquals(CaptureTarget.blockState(), context.asBlockState().target());
        assertTrue(context.asGlobalScene().globalScene());
    }

    @Test
    void otherChangesKeepTheTarget() {
        CaptureContext context = context(Optional.of(OVERWORLD)).asBlockState()
                .observedBy(UUID.randomUUID());

        assertEquals(CaptureTarget.blockState(), context.target());
        assertTrue(context.observedBy(UUID.randomUUID()).target() instanceof CaptureTarget.BlockState);
    }

    @Test
    void blockStateNeedsAWorld() {
        CaptureContext context = context(Optional.empty());

        assertThrows(IllegalStateException.class, context::asBlockState);
        assertThrows(IllegalArgumentException.class, () -> new CaptureContext(
                Optional.of(PacketDisposition.STATEFUL),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                CaptureTarget.blockState()));
    }

    @Test
    void presenceIsAnExplicitTarget() {
        CaptureContext presence = CaptureContext.presence(ALEX, true, UUID.randomUUID());

        assertTrue(presence.isPresence());
        CaptureTarget.SubjectPresence target =
                assertInstanceOf(CaptureTarget.SubjectPresence.class, presence.target());
        assertEquals(ALEX, target.subject());
        assertTrue(target.present());
    }

    private static CaptureContext context(Optional<Key> world) {
        return new CaptureContext(PacketDisposition.STATEFUL, world, Optional.empty());
    }
}
