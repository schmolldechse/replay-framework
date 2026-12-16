package dev.voldechse.replayframework.core.recording;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.CaptureBridge;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class ResolvedRecordingScopeTest {

    private static final Key OVERWORLD = Key.key("minecraft:overworld");

    @Test
    void controlAndUnsupportedPacketsNeverEnterARecording() {
        ResolvedRecordingScope scope = new ResolvedRecordingScope(
                RecordingScope.builder().build(),
                0L,
                Set.of(),
                List.of(),
                CapturePolicy.builder().build(),
                Set.of());

        assertFalse(scope.accepts(packet(context(PacketDisposition.CONTROL, OVERWORLD, null))));
        assertFalse(scope.accepts(packet(context(PacketDisposition.UNSUPPORTED, OVERWORLD, null))));
        assertTrue(scope.accepts(packet(context(PacketDisposition.STATEFUL, OVERWORLD, null))));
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

    private static CaptureBridge.CapturePacket packet(CaptureContext context) {
        return new CaptureBridge.CapturePacket(0L, 0L, 0, PacketPhase.PLAY, 1, PacketPayload.copyOf(new byte[0]), context);
    }
}
