package dev.voldechse.replayframework.core.recording.session;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.capture.CapturePoint;
import dev.voldechse.replayframework.adapter.capture.CapturedPacket;
import dev.voldechse.replayframework.adapter.capture.TestEvents;
import dev.voldechse.replayframework.adapter.capture.TrackTarget;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.format.PacketPayload;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ResolvedRecordingScopeTest {

    @Test
    void controlAndUnsupportedPacketsNeverEnterARecording() {
        ResolvedRecordingScope scope = new ResolvedRecordingScope(
                RecordingScope.builder().build(),
                Set.of(),
                List.of(),
                CapturePolicy.builder().build(),
                Set.of());

        assertFalse(scope.accepts(packet(PacketDisposition.CONTROL)));
        assertFalse(scope.accepts(packet(PacketDisposition.UNSUPPORTED)));
        assertTrue(scope.accepts(packet(PacketDisposition.STATEFUL)));
    }

    private static CapturedPacket packet(PacketDisposition disposition) {
        return new CapturedPacket(
                new CapturePoint(0L, 0L, 0), TestEvents.OBSERVATION, new TrackTarget.World("minecraft:overworld"),
                disposition, Optional.empty(), 1, PacketPayload.copyOf(new byte[0]));
    }
}
