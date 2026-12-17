package dev.voldechse.replayframework.core.recording;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.core.diagnostics.ServerProbe;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackDescriptor;
import dev.voldechse.replayframework.format.track.TrackSubject;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnosticsCodec;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RecordingDiagnosticsCollectorTest {

    private static final long SECOND = 1_000_000_000L;
    private static final long START = 5_000L;
    private static final TrackDescriptor GLOBAL = TrackDescriptor.global(0);
    private static final TrackDescriptor WORLD = TrackDescriptor.world(1, "minecraft:overworld", new dev.voldechse.replayframework.format.track.WorldDimension("minecraft:overworld", -64, 384));

    @Test
    void aPluginsDataCountsAsFramesButUnderNoPacketType(@TempDir Path workspace) throws Exception {
        RecordingDiagnosticsCollector collector = collector(ServerProbe.NONE);

        collector.frame(GLOBAL, frame(0L, 1, RawPacketFrame.DATA_STATE, 30), true);
        collector.frame(GLOBAL, frame(1L, 1, 10, 5), false);

        RecordingDiagnostics diagnostics = collector.build(List.of(
                artifacts(GLOBAL, List.of(Files.write(workspace.resolve("g.segment"), new byte[3]))),
                artifacts(WORLD, List.of())));

        RecordingDiagnostics.TrackStatistics global = diagnostics.tracks().getFirst();
        assertEquals(2L, global.frames());
        assertEquals(35L, global.payloadBytes());
        assertEquals(List.of(new RecordingDiagnostics.PacketCount(10, 1L, 5L)), global.topPackets());
    }

    @Test
    void countsFramesPerTrackSegmentTickAndPacketType(@TempDir Path workspace) throws Exception {
        RecordingDiagnosticsCollector collector = collector(ServerProbe.NONE);

        collector.frame(GLOBAL, frame(0L, 1, 10, 100), true);
        collector.frame(WORLD, frame(0L, 1, 20, 50), true);
        collector.frame(WORLD, frame(1L, 1, 20, 50), false);
        collector.frame(WORLD, frame(1L, 1, 21, 10), false);
        collector.frame(WORLD, frame(2L, 2, 20, 50), true);

        Path segment0 = Files.write(workspace.resolve("a.segment"), new byte[7]);
        Path segment1 = Files.write(workspace.resolve("b.segment"), new byte[9]);
        RecordingDiagnostics diagnostics = collector.build(List.of(
                artifacts(GLOBAL, List.of(Files.write(workspace.resolve("g.segment"), new byte[3]))),
                artifacts(WORLD, List.of(segment0, segment1))));

        RecordingDiagnostics.TrackStatistics world = diagnostics.tracks().get(1);
        assertEquals(4L, world.frames());
        assertEquals(160L, world.payloadBytes());
        assertEquals(3, world.peakFramesPerTick());
        assertEquals(2, world.segments().size());
        assertEquals(new RecordingDiagnostics.SegmentStatistics(0, 0L, 1L, 3L, 110L, 7L, 1L, 3),
                world.segments().get(0));
        assertEquals(9L, world.segments().get(1).storedBytes());
        assertEquals(new RecordingDiagnostics.PacketCount(20, 3L, 150L), world.topPackets().getFirst());
        assertEquals(1, diagnostics.packets().size());
        assertEquals("set_entity_motion", diagnostics.packets().getFirst().name());
        assertTrue(diagnostics.packets().getFirst().capturedFromTraffic());
    }

    @Test
    void namesTheTracksLikeTheReportDoes() throws Exception {
        TrackDescriptor player = TrackDescriptor.state(1, TrackSubject.player(UUID.randomUUID()), "Steve");
        TrackDescriptor piglin = TrackDescriptor.state(
                2, TrackSubject.entity(UUID.randomUUID()), "minecraft:piglin", "");
        TrackDescriptor named = TrackDescriptor.state(
                3, TrackSubject.entity(UUID.randomUUID()), "minecraft:donkey", "Bank of Steve");

        RecordingDiagnostics diagnostics = collector(ServerProbe.NONE).build(List.of(
                artifacts(player, List.of()), artifacts(piglin, List.of()), artifacts(named, List.of())));

        assertEquals(List.of("Steve", "Piglin", "Bank of Steve (Donkey)"),
                diagnostics.tracks().stream().map(RecordingDiagnostics.TrackStatistics::label).toList());
    }

    @Test
    void closesTenSecondWindowsWithTheServerLoad(@TempDir Path workspace) throws Exception {
        List<long[]> requested = new ArrayList<>();
        ServerProbe probe = new ServerProbe() {
            @Override
            public ServerInfo info() {
                return new ServerInfo("1.0", "26.3", "Paper");
            }

            @Override
            public LoadSample load(long fromNanoTime, long toNanoTime) {
                requested.add(new long[] {fromNanoTime, toNanoTime});
                return new LoadSample(new long[] {40_000_000L, 10_000_000L, 20_000_000L},
                        OptionalInt.of(7), OptionalInt.of(3), OptionalInt.of(1));
            }
        };
        RecordingDiagnosticsCollector collector = collector(probe);

        collector.frame(GLOBAL, frame(SECOND, 1, 10, 4), true);
        collector.frame(GLOBAL, frame(25 * SECOND, 500, 10, 4), false);
        RecordingDiagnostics diagnostics = collector.build(List.of(artifacts(GLOBAL, List.of())));
        collector.write(workspace, List.of(artifacts(GLOBAL, List.of())));

        List<RecordingDiagnostics.Window> windows = diagnostics.timeline();
        assertEquals(2, windows.size());
        assertEquals(START, requested.getFirst()[0]);
        assertEquals(START + 10 * SECOND, requested.getFirst()[1]);
        RecordingDiagnostics.Window first = windows.getFirst();
        assertEquals(1L, first.frames());
        assertEquals(10.0, first.msptMin());
        assertEquals(20.0, first.msptMedian());
        assertEquals(40.0, first.msptMax());
        assertEquals(7, first.entities());
        assertEquals(0L, windows.get(1).frames());
        assertEquals("26.3", diagnostics.environment().minecraftVersion());
        RecordingDiagnostics written = new RecordingDiagnosticsCodec().read(workspace.resolve("diagnostics.json"));
        assertEquals(3, written.timeline().size());
        assertEquals(1L, written.timeline().get(2).frames());
    }

    @Test
    void windowsWithoutProbeDataHaveNoLoad() throws Exception {
        RecordingDiagnosticsCollector collector = collector(ServerProbe.NONE);
        collector.frame(GLOBAL, frame(11 * SECOND, 1, 10, 4), true);

        RecordingDiagnostics.Window window = collector.build(List.of(artifacts(GLOBAL, List.of())))
                .timeline().getFirst();

        assertEquals(0, window.ticks());
        assertNull(window.msptMedian());
        assertNull(window.entities());
    }

    @Test
    void timelineCoversTheRecordingAfterItsLastFrame(@TempDir Path workspace) throws Exception {
        RecordingDiagnosticsCollector collector = collector(ServerProbe.NONE, 35 * SECOND);

        collector.write(workspace, List.of(artifacts(GLOBAL, List.of())));

        List<RecordingDiagnostics.Window> windows =
                new RecordingDiagnosticsCodec().read(workspace.resolve("diagnostics.json")).timeline();
        assertEquals(4, windows.size());
        assertEquals(30 * SECOND, windows.get(3).startNanos());
        assertEquals(35 * SECOND, windows.get(3).endNanos());
    }

    private static RecordingDiagnosticsCollector collector(ServerProbe probe) {
        return collector(probe, 0L);
    }

    private static RecordingDiagnosticsCollector collector(ServerProbe probe, long sealedAfterNanos) {
        var registry = dev.voldechse.replayframework.adapter.PacketRegistry.of(List.of(
                new dev.voldechse.replayframework.adapter.PacketDescriptor(
                        "set_entity_motion",
                        PacketPhase.PLAY,
                        dev.voldechse.replayframework.adapter.PacketDescriptor.Direction.CLIENTBOUND,
                        20,
                        dev.voldechse.replayframework.adapter.PacketDisposition.STATEFUL,
                        true, true, true, "set_entity_motion")));
        RecordingDiagnosticsCollector.Fixed fixed = RecordingDiagnosticsCollector.Fixed.of(
                new AdapterDescriptor("paper-26.3", 776, 1, "a".repeat(64)),
                registry,
                dev.voldechse.replayframework.api.recording.ReplayBudget.builder().maxSegmentBytes(1024).build(),
                java.time.Duration.ofSeconds(30));
        return new RecordingDiagnosticsCollector(fixed, probe, START,
                () -> new RecordingDiagnostics.Health(0L, null, 0L),
                () -> START + sealedAfterNanos);
    }

    private static TrackWriter.TrackArtifacts artifacts(TrackDescriptor track, List<Path> segments) {
        return new TrackWriter.TrackArtifacts(track, segments, java.util.Map.of(),
                dev.voldechse.replayframework.format.index.ReplayIndex.of(
                        List.of(new dev.voldechse.replayframework.format.index.SeekPoint(0L, 0, 0, 0L, false)),
                        List.of()));
    }

    private static RawPacketFrame frame(long elapsed, long tick, int packetId, int payloadBytes) {
        return new RawPacketFrame(elapsed, tick, 0, PacketPhase.PLAY, packetId, PacketPayload.copyOf(new byte[payloadBytes]));
    }
}
