package dev.voldechse.replayframework.core.recording;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.core.capture.CapturedPacket;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class RecordingScopeFilterTest {

    private static final Key OVERWORLD = Key.key("minecraft:overworld");
    private static final Key NETHER = Key.key("minecraft:the_nether");
    private static final RecordingScope ARENA = RecordingScope.builder()
            .addWorld(OVERWORLD)
            .addRegion(new CuboidRegion(
                    OVERWORLD, new BlockPosition(0, 60, 0), new BlockPosition(63, 100, 63)))
            .build();

    @Test
    void anObservedRecordingTakesItsSceneFromObservers() {
        assertTrue(RecordingRuntimeModule.acceptsOrigin(true, observed()));
        assertTrue(RecordingRuntimeModule.acceptsOrigin(true, context(OVERWORLD, null)));
        assertTrue(RecordingRuntimeModule.acceptsOrigin(false, context(OVERWORLD, null).asServerSends()));
    }

    @Test
    void aRecordingWithoutObserversTakesOnlyPlayerOnlyPackets() {
        assertFalse(RecordingRuntimeModule.acceptsOrigin(false, observed()));
        assertTrue(RecordingRuntimeModule.acceptsOrigin(false, context(OVERWORLD, null)));
    }

    @Test
    void aRegionAcceptsLocatedPacketsInsideItOnly() {
        assertTrue(RecordingRuntimeModule.acceptsScope(
                ARENA, context(OVERWORLD, new BlockPosition(10, 64, 10))));
        assertFalse(RecordingRuntimeModule.acceptsScope(
                ARENA, context(OVERWORLD, new BlockPosition(200, 64, 10))));
        assertFalse(RecordingRuntimeModule.acceptsScope(
                ARENA, context(OVERWORLD, null)));
    }

    @Test
    void aRegionAcceptsARecipientStatePacketAtItsSubjectsPosition() {
        CaptureSubject subject = new CaptureSubject(
                TrackSubject.player(UUID.fromString("00000000-0000-0000-0000-000000000001")),
                "Alex");

        assertTrue(RecordingRuntimeModule.acceptsScope(
                ARENA,
                context(OVERWORLD, new BlockPosition(10, 64, 10)).withSubject(subject)));
        assertFalse(RecordingRuntimeModule.acceptsScope(
                ARENA,
                context(OVERWORLD, new BlockPosition(200, 64, 10)).withSubject(subject)));
        assertFalse(RecordingRuntimeModule.acceptsScope(
                ARENA, context(OVERWORLD, null).withSubject(subject)));
    }

    @Test
    void aRegionAcceptsWorldWidePacketsOfItsWorldWithoutPosition() {
        assertTrue(RecordingRuntimeModule.acceptsScope(
                ARENA, context(OVERWORLD, null).asWorldWide()));
        assertTrue(RecordingRuntimeModule.acceptsScope(
                ARENA, context(OVERWORLD, new BlockPosition(200, 64, 10)).asWorldWide()));
        assertFalse(RecordingRuntimeModule.acceptsScope(
                ARENA, context(NETHER, null).asWorldWide()));
    }

    @Test
    void aRegionAcceptsEveryPacketOfItsObserversWhereverItHappened() {
        java.util.UUID observation = java.util.UUID.randomUUID();

        assertTrue(RecordingRuntimeModule.acceptsScope(ARENA, context(
                OVERWORLD, new BlockPosition(200, 300, 10)).observedBy(observation)));
        assertTrue(RecordingRuntimeModule.acceptsScope(ARENA, context(
                OVERWORLD, null).observedBy(observation)));
    }

    @Test
    void controlAndUnsupportedPacketsNeverEnterARecording() {
        ResolvedRecordingScope scope = new ResolvedRecordingScope(
                RecordingScope.builder().build(),
                0L,
                Set.of(),
                List.of(),
                CapturePolicy.builder().build(),
                Set.of(),
                packet -> true);

        assertTrue(scope.resolve(packet(context(PacketDisposition.CONTROL, OVERWORLD, null))).isEmpty());
        assertTrue(scope.resolve(packet(context(PacketDisposition.UNSUPPORTED, OVERWORLD, null))).isEmpty());
        assertTrue(scope.resolve(packet(context(PacketDisposition.STATEFUL, OVERWORLD, null))).isPresent());
    }

    private static CaptureContext context(Key world, BlockPosition position) {
        return context(PacketDisposition.STATEFUL, world, position);
    }

    private static CaptureContext context(
            PacketDisposition disposition, Key world, BlockPosition position) {
        return new CaptureContext(
                disposition,
                Optional.of(world),
                Optional.ofNullable(position),
                Optional.empty(),
                Optional.empty());
    }

    private static CaptureContext observed() {
        return context(OVERWORLD, null).observedBy(java.util.UUID.randomUUID());
    }

    private static CapturedPacket packet(CaptureContext context) {
        return new CapturedPacket(0L, 0L, 0, PacketPhase.PLAY, 1, new byte[0], context);
    }
}
